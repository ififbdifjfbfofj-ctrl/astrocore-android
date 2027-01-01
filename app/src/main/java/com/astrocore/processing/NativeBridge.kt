package com.astrocore.processing

/**
 * Phase 1 JNI bridge. Loads libastrocore-native.so built from app/src/main/cpp.
 *
 * JNI symbol: Java_com_astrocore_processing_NativeBridge_engineVersion
 * (object declaration => second JNI parameter is jclass).
 */
object NativeBridge {
    init {
        System.loadLibrary("astrocore-native")
    }

    external fun engineVersion(): String
}
