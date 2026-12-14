// 游典's Java 手机游戏 as a libretro core (Apache 2.0, as the runtime): to the player it is a core like any
// other; the game itself runs in this process's own Android runtime (J2ME Loader's MIDP classes, loaded by the
// App: J2meCore.kt), and this hands its picture and its keys across. Sound is the runtime's own (Oboe, MediaPlayer),
// so the player is given silence to keep time by. No save states: a running Java game can't be put in a file.
#include <jni.h>
#include <android/log.h>
#include <cstdlib>
#include <cstring>
#include <vector>
#include "libretro.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "YoudianJ2me", __VA_ARGS__)

namespace {
JavaVM *vm = nullptr;
jclass core = nullptr;
jmethodID openM = nullptr, frameM = nullptr, closeM = nullptr;
jobject pixels = nullptr;
jintArray sizeArr = nullptr;
std::vector<uint32_t> raw, shown;
unsigned width = 240, height = 320;
bool dupe = false, have = false;
retro_environment_t env_cb;
retro_video_refresh_t video_cb;
retro_audio_sample_batch_t audio_cb;
retro_input_poll_t poll_cb;
retro_input_state_t state_cb;
constexpr int kRate = 44100, kFps = 60, kMax = 1024;

JNIEnv *env() {
    JNIEnv *e = nullptr;
    if (vm && vm->GetEnv(reinterpret_cast<void **>(&e), JNI_VERSION_1_6) != JNI_OK) vm->AttachCurrentThread(&e, nullptr);
    return e;
}
bool threw(JNIEnv *e) {
    if (!e->ExceptionCheck()) return false;
    e->ExceptionDescribe();
    e->ExceptionClear();
    return true;
}
}

// The player hands its Java VM to a core that exports this (Play!'s name for it: player.cpp nativeLoadCore).
extern "C" RETRO_API void youdianSetVm(JavaVM *v) __asm__("_ZN9Framework7CJavaVM9SetJavaVMEP7_JavaVM");
extern "C" RETRO_API void youdianSetVm(JavaVM *v) { vm = v; }

extern "C" {
RETRO_API unsigned retro_api_version() { return RETRO_API_VERSION; }
RETRO_API void retro_set_environment(retro_environment_t cb) { env_cb = cb; }
RETRO_API void retro_set_video_refresh(retro_video_refresh_t cb) { video_cb = cb; }
RETRO_API void retro_set_audio_sample(retro_audio_sample_t) {}
RETRO_API void retro_set_audio_sample_batch(retro_audio_sample_batch_t cb) { audio_cb = cb; }
RETRO_API void retro_set_input_poll(retro_input_poll_t cb) { poll_cb = cb; }
RETRO_API void retro_set_input_state(retro_input_state_t cb) { state_cb = cb; }
RETRO_API void retro_set_controller_port_device(unsigned, unsigned) {}

RETRO_API void retro_init() {
    JNIEnv *e = env();
    if (!e) return;
    // Called from the player's own Java thread: the App's classes are found from here.
    jclass c = e->FindClass("com/youdian/youdian_app/J2meCore");
    if (threw(e) || !c) { LOGE("no J2meCore"); return; }
    core = static_cast<jclass>(e->NewGlobalRef(c));
    openM = e->GetStaticMethodID(core, "open", "(Ljava/lang/String;)Z");
    frameM = e->GetStaticMethodID(core, "frame", "(ILjava/nio/ByteBuffer;[IZ)Z");
    closeM = e->GetStaticMethodID(core, "close", "()V");
    if (threw(e)) { core = nullptr; return; }
    raw.resize(kMax * kMax);
    shown.assign(kMax * kMax, 0);
    pixels = e->NewGlobalRef(e->NewDirectByteBuffer(raw.data(), (jlong)(raw.size() * 4)));
    sizeArr = static_cast<jintArray>(e->NewGlobalRef(e->NewIntArray(3)));
}
RETRO_API void retro_deinit() {}

RETRO_API void retro_get_system_info(retro_system_info *i) {
    memset(i, 0, sizeof *i);
    i->library_name = "J2ME Loader";
    i->library_version = "1.9.1";
    i->valid_extensions = "jar|jad";
    i->need_fullpath = true;
    i->block_extract = true;
}
static void geometry(retro_game_geometry &g) {
    g.base_width = width;
    g.base_height = height;
    g.max_width = g.max_height = kMax;
    g.aspect_ratio = (float)width / (float)height;
}
RETRO_API void retro_get_system_av_info(retro_system_av_info *i) {
    memset(i, 0, sizeof *i);
    geometry(i->geometry);
    i->timing.fps = kFps;
    i->timing.sample_rate = kRate;
}

RETRO_API bool retro_load_game(const retro_game_info *game) {
    JNIEnv *e = env();
    if (!e || !core || !game || !game->path) return false;
    retro_pixel_format format = RETRO_PIXEL_FORMAT_XRGB8888;
    if (!env_cb(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &format)) return false;
    env_cb(RETRO_ENVIRONMENT_GET_CAN_DUPE, &dupe);
    jstring path = e->NewStringUTF(game->path);
    bool ok = e->CallStaticBooleanMethod(core, openM, path);
    if (threw(e)) ok = false;
    e->DeleteLocalRef(path);
    return ok;
}
RETRO_API bool retro_load_game_special(unsigned, const retro_game_info *, size_t) { return false; }
RETRO_API void retro_unload_game() {
    JNIEnv *e = env();
    if (!e || !core) return;
    e->CallStaticVoidMethod(core, closeM);
    threw(e);
}

RETRO_API void retro_run() {
    static const int16_t silence[kRate / kFps * 2] = {};
    poll_cb();
    int bits = 0;
    for (unsigned id = 0; id < 16; id++) if (state_cb(0, RETRO_DEVICE_JOYPAD, 0, id)) bits |= 1 << id;
    auto stick = [](unsigned which, unsigned axis) { return state_cb(0, RETRO_DEVICE_ANALOG, which, axis); };
    constexpr int half = 16000;
    int lx = stick(RETRO_DEVICE_INDEX_ANALOG_LEFT, RETRO_DEVICE_ID_ANALOG_X), ly = stick(RETRO_DEVICE_INDEX_ANALOG_LEFT, RETRO_DEVICE_ID_ANALOG_Y);
    int rx = stick(RETRO_DEVICE_INDEX_ANALOG_RIGHT, RETRO_DEVICE_ID_ANALOG_X), ry = stick(RETRO_DEVICE_INDEX_ANALOG_RIGHT, RETRO_DEVICE_ID_ANALOG_Y);
    if (ly < -half) bits |= 1 << RETRO_DEVICE_ID_JOYPAD_UP;
    if (ly > half) bits |= 1 << RETRO_DEVICE_ID_JOYPAD_DOWN;
    if (lx < -half) bits |= 1 << RETRO_DEVICE_ID_JOYPAD_LEFT;
    if (lx > half) bits |= 1 << RETRO_DEVICE_ID_JOYPAD_RIGHT;
    if (ry < -half) bits |= 1 << 16;
    if (ry > half) bits |= 1 << 17;
    if (rx < -half) bits |= 1 << 18;
    if (rx > half) bits |= 1 << 19;

    JNIEnv *e = env();
    bool fresh = e && core && e->CallStaticBooleanMethod(core, frameM, bits, pixels, sizeArr, have ? JNI_FALSE : JNI_TRUE);
    if (e && threw(e)) fresh = false;
    if (fresh) {
        jint s[3];
        e->GetIntArrayRegion(sizeArr, 0, 3, s);
        unsigned w = (unsigned)s[0], h = (unsigned)s[1], stride = (unsigned)s[2];
        if (w && h && w <= kMax && h <= kMax && (size_t)stride * h <= raw.size()) {
            if (w != width || h != height) {
                width = w;
                height = h;
                retro_game_geometry g;
                geometry(g);
                env_cb(RETRO_ENVIRONMENT_SET_GEOMETRY, &g);
            }
            // Android's bitmap is R G B A in memory, libretro's XRGB8888 B G R X.
            for (unsigned y = 0; y < h; y++) {
                const uint32_t *in = &raw[(size_t)y * stride];
                uint32_t *out = &shown[(size_t)y * w];
                for (unsigned x = 0; x < w; x++) {
                    uint32_t p = in[x];
                    out[x] = (p & 0x0000FF00u) | (p & 0xFFu) << 16 | (p >> 16 & 0xFFu);
                }
            }
            have = true;
        } else fresh = false;
    }
    video_cb(!fresh && dupe && have ? nullptr : shown.data(), width, height, width * 4);
    audio_cb(silence, kRate / kFps);
}
RETRO_API void retro_reset() {}
RETRO_API size_t retro_serialize_size() { return 0; }
RETRO_API bool retro_serialize(void *, size_t) { return false; }
RETRO_API bool retro_unserialize(const void *, size_t) { return false; }
RETRO_API void retro_cheat_reset() {}
RETRO_API void retro_cheat_set(unsigned, bool, const char *) {}
RETRO_API unsigned retro_get_region() { return RETRO_REGION_NTSC; }
RETRO_API void *retro_get_memory_data(unsigned) { return nullptr; }
RETRO_API size_t retro_get_memory_size(unsigned) { return 0; }
}
