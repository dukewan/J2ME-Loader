// 游典: an object of a game's class without running the game's constructor (Maker.java). Apache 2.0.
#include <jni.h>

extern "C" JNIEXPORT jobject JNICALL Java_javax_microedition_shell_freeze_Maker_make__Ljava_lang_Class_2Ljava_lang_Class_2Ljava_lang_reflect_Constructor_2Ljava_lang_String_2_3I_3Ljava_lang_Object_2(
        JNIEnv *e, jclass, jclass c, jclass base, jobject ctor, jstring types, jintArray ints, jobjectArray objects) {
    jobject o = e->AllocObject(c);
    if (!o || !ctor) return o;
    jvalue v[8] = {};
    jint a[8] = {};
    int n = e->GetArrayLength(ints);
    if (n > 8) return nullptr;
    e->GetIntArrayRegion(ints, 0, n, a);
    const char *t = e->GetStringUTFChars(types, nullptr);
    for (int i = 0; i < n; i++) {
        if (t[i] == 'I') v[i].i = a[i];
        else if (t[i] == 'Z') v[i].z = a[i] != 0;
        else v[i].l = e->GetObjectArrayElement(objects, i);
    }
    e->ReleaseStringUTFChars(types, t);
    e->CallNonvirtualVoidMethodA(o, base, e->FromReflectedMethod(ctor), v);
    return o;
}
