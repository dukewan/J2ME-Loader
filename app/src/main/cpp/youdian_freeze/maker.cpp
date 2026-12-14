// 游典: an object of a game's class without running the game's constructor (Maker.java). Apache 2.0.
#include <jni.h>

extern "C" JNIEXPORT jobject JNICALL Java_javax_microedition_shell_freeze_Maker_make(JNIEnv *e, jclass, jclass c, jclass base, jobject ctor, jboolean arg) {
    jobject o = e->AllocObject(c);
    if (o && ctor) e->CallNonvirtualVoidMethod(o, base, e->FromReflectedMethod(ctor), arg);
    return o;
}
