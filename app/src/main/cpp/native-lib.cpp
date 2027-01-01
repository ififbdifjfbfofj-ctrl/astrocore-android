#include <jni.h>

extern "C" JNIEXPORT jstring JNICALL
Java_com_astrocore_processing_NativeBridge_engineVersion(JNIEnv* env, jclass /* clazz */) {
    const char* version = "AstroCore Native Engine 0.1.0";
    return env->NewStringUTF(version);
}
