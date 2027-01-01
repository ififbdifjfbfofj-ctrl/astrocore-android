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

    /** Stacks one controlled tile of frame-major, NaN-validity linear RGB data. */
    external fun stackTile(
        input: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        mode: Int,
        sigma: Float
    ): FloatArray

    /** Renders linear RGB to packed 0xAARRGGBB pixels for PNG/JPEG export. */
    external fun renderTile(
        input: FloatArray,
        width: Int,
        height: Int,
        blackPoint: Float,
        whitePoint: Float,
        exposure: Float,
        whiteBalanceR: Float,
        whiteBalanceG: Float,
        whiteBalanceB: Float,
        gamma: Float
    ): IntArray

    external fun preprocessTile(
        raw: ShortArray,
        width: Int,
        height: Int,
        originX: Int,
        originY: Int,
        patternWidth: Int,
        patternHeight: Int,
        pattern: IntArray,
        blackLevel: Float,
        whiteLevel: Float,
        whiteBalanceR: Float,
        whiteBalanceG: Float,
        whiteBalanceB: Float
    ): FloatArray

    /** DNG variant with BlackLevelRepeatDim/BlackLevel calibration values. */
    external fun preprocessTileWithBlackPattern(
        raw: ShortArray,
        width: Int,
        height: Int,
        originX: Int,
        originY: Int,
        patternWidth: Int,
        patternHeight: Int,
        pattern: IntArray,
        blackLevel: Float,
        whiteLevel: Float,
        whiteBalanceR: Float,
        whiteBalanceG: Float,
        whiteBalanceB: Float,
        blackPatternWidth: Int,
        blackPatternHeight: Int,
        blackLevels: FloatArray
    ): FloatArray

    /** Returns flattened x, y, SNR triplets in analysis-image coordinates. */
    external fun detectStars(
        input: FloatArray,
        width: Int,
        height: Int,
        thresholdSigma: Float,
        minRadius: Int,
        maxRadius: Int,
        maxStars: Int
    ): FloatArray

    /** Returns translationX, translationY, rotationRadians, residual, inlierCount. */
    external fun estimateTransform(
        reference: FloatArray,
        moving: FloatArray,
        maxRotationDegrees: Float,
        maxTranslationPixels: Float,
        tolerancePixels: Float
    ): FloatArray

    external fun resampleTile(
        input: FloatArray,
        inputWidth: Int,
        inputHeight: Int,
        inputOriginX: Int,
        inputOriginY: Int,
        outputWidth: Int,
        outputHeight: Int,
        outputOriginX: Int,
        outputOriginY: Int,
        translationX: Float,
        translationY: Float,
        rotationRadians: Float
    ): FloatArray

    external fun conservativeDenoise(
        input: FloatArray,
        width: Int,
        height: Int,
        strength: Float,
        edgeThreshold: Float
    ): FloatArray
}
