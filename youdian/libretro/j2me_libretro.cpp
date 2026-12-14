// 游典's Java 手机游戏 as a libretro core (Apache 2.0, as the runtime): to the player it is a core like any
// other; the game itself runs in this process's own Android runtime (J2ME Loader's MIDP classes, loaded by the
// App: J2meCore.kt), and this hands its picture and its keys across. Sound is the runtime's own (Oboe, MediaPlayer),
// so the player is given silence to keep time by.
#include <jni.h>
#include <android/log.h>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include "libretro.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "YoudianJ2me", __VA_ARGS__)

namespace {
JavaVM *vm = nullptr;
jclass core = nullptr;
jmethodID openM = nullptr, frameM = nullptr, closeM = nullptr, namesM = nullptr, saveM = nullptr, loadM = nullptr;
std::vector<std::string> names;
int way = -1; // the right stick's, an index into the keypad without its 5 (-1: let go)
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
    frameM = e->GetStaticMethodID(core, "frame", "(IIIZLjava/nio/ByteBuffer;[IZ)Z");
    namesM = e->GetStaticMethodID(core, "names", "()[Ljava/lang/String;");
    closeM = e->GetStaticMethodID(core, "close", "()V");
    saveM = e->GetStaticMethodID(core, "saveState", "()[B");
    loadM = e->GetStaticMethodID(core, "loadState", "([B)Z");
    if (threw(e)) { core = nullptr; return; }
    raw.resize(kMax * kMax);
    shown.assign(kMax * kMax, 0);
    pixels = e->NewGlobalRef(e->NewDirectByteBuffer(raw.data(), (jlong)(raw.size() * 4)));
    sizeArr = static_cast<jintArray>(e->NewGlobalRef(e->NewIntArray(4)));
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
    uint64_t quirks = RETRO_SERIALIZATION_QUIRK_CORE_VARIABLE_SIZE | RETRO_SERIALIZATION_QUIRK_MUST_INITIALIZE;
    env_cb(RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS, &quirks);
    // What each button is on the phone, for the player's 按键映射 (the D-pad aside).
    if (auto list = static_cast<jobjectArray>(e->CallStaticObjectMethod(core, namesM)); !threw(e) && list) {
        std::vector<retro_input_descriptor> d;
        names.clear();
        for (jsize i = 0; i < 16 && i < e->GetArrayLength(list); i++) {
            auto s = static_cast<jstring>(e->GetObjectArrayElement(list, i));
            const char *c = e->GetStringUTFChars(s, nullptr);
            names.emplace_back(c);
            e->ReleaseStringUTFChars(s, c);
            e->DeleteLocalRef(s);
        }
        for (unsigned i = 0; i < names.size(); i++)
            if (!names[i].empty()) d.push_back({0, RETRO_DEVICE_JOYPAD, 0, i, names[i].c_str()});
        d.push_back({});
        env_cb(RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS, d.data());
    }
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
    // The right stick is the keypad: eight ways round the 5 (pressed in). Held till it's well back.
    float far = std::sqrt((float)rx * rx + (float)ry * ry) / 32767.f;
    if (far < (way < 0 ? 0.6f : 0.35f)) {
        way = -1;
    } else {
        float angle = std::atan2((float)-ry, (float)rx) * 180.f / (float)M_PI; // 0 right, 90 up
        if (angle < 0) angle += 360;
        static const int keypad[8] = {4 /*6*/, 2 /*3*/, 1 /*2*/, 0 /*1*/, 3 /*4*/, 5 /*7*/, 6 /*8*/, 7 /*9*/};
        static const float middle[8] = {0, 45, 90, 135, 180, 225, 270, 315};
        int at = (int)std::lround(angle / 45) % 8;
        if (way < 0) {
            way = at;
        } else if (at != way) { // a little past the line before it changes
            float off = std::fabs(angle - middle[way]);
            if (off > 180) off = 360 - off;
            if (off > 30) way = at;
        }
        bits |= 1 << (16 + keypad[way]);
    }
    int px = state_cb(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_X), py = state_cb(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_Y);
    bool down = state_cb(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) != 0;
    px = (px + 0x7fff) * 1000 / 0xfffe;
    py = (py + 0x7fff) * 1000 / 0xfffe;

    JNIEnv *e = env();
    bool fresh = e && core && e->CallStaticBooleanMethod(core, frameM, bits, px, py, down ? JNI_TRUE : JNI_FALSE, pixels, sizeArr, have ? JNI_FALSE : JNI_TRUE);
    if (e && threw(e)) fresh = false;
    if (fresh) {
        jint s[4];
        e->GetIntArrayRegion(sizeArr, 0, 4, s);
        unsigned w = (unsigned)s[0], h = (unsigned)s[1], stride = (unsigned)s[2];
        if (w && h && w <= kMax && h <= kMax && (size_t)stride * h <= raw.size()) {
            unsigned tw = s[3] ? h : w, th = s[3] ? w : h; // as shown: 旋转画面 stands a picture drawn on its side up
            if (tw != width || th != height) {
                width = tw;
                height = th;
                retro_game_geometry g;
                geometry(g);
                env_cb(RETRO_ENVIRONMENT_SET_GEOMETRY, &g);
            }
            // Android's bitmap is R G B A in memory, libretro's XRGB8888 B G R X.
            for (unsigned y = 0; y < h; y++) {
                const uint32_t *in = &raw[(size_t)y * stride];
                for (unsigned x = 0; x < w; x++) {
                    uint32_t p = in[x];
                    size_t at = s[3] == 1 ? (size_t)(w - 1 - x) * tw + y : s[3] == 2 ? (size_t)x * tw + (h - 1 - y) : (size_t)y * tw + x;
                    shown[at] = (p & 0x0000FF00u) | (p & 0xFFu) << 16 | (p >> 16 & 0xFFu);
                }
            }
            have = true;
        } else fresh = false;
    }
    video_cb(!fresh && dupe && have ? nullptr : shown.data(), width, height, width * 4);
    audio_cb(silence, kRate / kFps);
}
RETRO_API void retro_reset() {}
// 即时存档: the size asked makes the state (it is another size each time), taken by the serialize that follows.
static std::vector<uint8_t> made;
RETRO_API size_t retro_serialize_size() {
    made.clear();
    JNIEnv *e = env();
    if (!e || !core) return 0;
    auto b = static_cast<jbyteArray>(e->CallStaticObjectMethod(core, saveM));
    if (threw(e) || !b) return 0;
    made.resize((size_t)e->GetArrayLength(b));
    e->GetByteArrayRegion(b, 0, (jsize)made.size(), reinterpret_cast<jbyte *>(made.data()));
    e->DeleteLocalRef(b);
    return made.size();
}
RETRO_API bool retro_serialize(void *out, size_t size) {
    if (made.empty() || size < made.size()) return false;
    memcpy(out, made.data(), made.size());
    made.clear();
    made.shrink_to_fit();
    return true;
}
RETRO_API bool retro_unserialize(const void *in, size_t size) {
    JNIEnv *e = env();
    if (!e || !core || !size) return false;
    jbyteArray b = e->NewByteArray((jsize)size);
    if (threw(e) || !b) return false;
    e->SetByteArrayRegion(b, 0, (jsize)size, static_cast<const jbyte *>(in));
    bool ok = e->CallStaticBooleanMethod(core, loadM, b);
    if (threw(e)) ok = false;
    e->DeleteLocalRef(b);
    have = false; // its picture, whatever was up
    return ok;
}
RETRO_API void retro_cheat_reset() {}
RETRO_API void retro_cheat_set(unsigned, bool, const char *) {}
RETRO_API unsigned retro_get_region() { return RETRO_REGION_NTSC; }
RETRO_API void *retro_get_memory_data(unsigned) { return nullptr; }
RETRO_API size_t retro_get_memory_size(unsigned) { return 0; }
}
