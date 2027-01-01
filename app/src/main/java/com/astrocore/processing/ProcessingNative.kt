package com.astrocore.processing

/** Native operations used by the bounded processing pipeline. */
interface ProcessingNative {
    fun preprocessTile(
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

    fun preprocessTileWithBlackPattern(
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

    fun detectStars(
        input: FloatArray,
        width: Int,
        height: Int,
        thresholdSigma: Float,
        minRadius: Int,
        maxRadius: Int,
        maxStars: Int
    ): FloatArray

    fun estimateTransform(
        reference: FloatArray,
        moving: FloatArray,
        maxRotationDegrees: Float,
        maxTranslationPixels: Float,
        tolerancePixels: Float
    ): FloatArray

    fun resampleTile(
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

    fun stackTile(
        input: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        mode: Int,
        sigma: Float
    ): FloatArray

    fun conservativeDenoise(
        input: FloatArray,
        width: Int,
        height: Int,
        strength: Float,
        edgeThreshold: Float
    ): FloatArray

    fun renderTile(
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
}

/** Production adapter; the library is loaded only when a native operation is first used. */
class JniProcessingNative : ProcessingNative {
    override fun preprocessTile(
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
    ): FloatArray = NativeBridge.preprocessTile(
        raw, width, height, originX, originY, patternWidth, patternHeight, pattern,
        blackLevel, whiteLevel, whiteBalanceR, whiteBalanceG, whiteBalanceB
    )

    override fun preprocessTileWithBlackPattern(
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
    ): FloatArray = NativeBridge.preprocessTileWithBlackPattern(
        raw, width, height, originX, originY, patternWidth, patternHeight, pattern,
        blackLevel, whiteLevel, whiteBalanceR, whiteBalanceG, whiteBalanceB,
        blackPatternWidth, blackPatternHeight, blackLevels
    )

    override fun detectStars(
        input: FloatArray,
        width: Int,
        height: Int,
        thresholdSigma: Float,
        minRadius: Int,
        maxRadius: Int,
        maxStars: Int
    ): FloatArray = NativeBridge.detectStars(
        input, width, height, thresholdSigma, minRadius, maxRadius, maxStars
    )

    override fun estimateTransform(
        reference: FloatArray,
        moving: FloatArray,
        maxRotationDegrees: Float,
        maxTranslationPixels: Float,
        tolerancePixels: Float
    ): FloatArray = NativeBridge.estimateTransform(
        reference, moving, maxRotationDegrees, maxTranslationPixels, tolerancePixels
    )

    override fun resampleTile(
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
    ): FloatArray = NativeBridge.resampleTile(
        input, inputWidth, inputHeight, inputOriginX, inputOriginY,
        outputWidth, outputHeight, outputOriginX, outputOriginY,
        translationX, translationY, rotationRadians
    )

    override fun stackTile(
        input: FloatArray,
        frameCount: Int,
        width: Int,
        height: Int,
        mode: Int,
        sigma: Float
    ): FloatArray = NativeBridge.stackTile(input, frameCount, width, height, mode, sigma)

    override fun conservativeDenoise(
        input: FloatArray,
        width: Int,
        height: Int,
        strength: Float,
        edgeThreshold: Float
    ): FloatArray = NativeBridge.conservativeDenoise(
        input, width, height, strength, edgeThreshold
    )

    override fun renderTile(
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
    ): IntArray = NativeBridge.renderTile(
        input, width, height, blackPoint, whitePoint, exposure,
        whiteBalanceR, whiteBalanceG, whiteBalanceB, gamma
    )
}
