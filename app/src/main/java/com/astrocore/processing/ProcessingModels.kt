package com.astrocore.processing

import java.io.File

/** Native stacking mode values must remain aligned with StackMode in stacking.h. */
enum class StackMode(val nativeValue: Int) {
    AVERAGE(0),
    MEDIAN(1),
    SIGMA_CLIPPED(2)
}

data class ProcessingSettings(
    val stackMode: StackMode = StackMode.AVERAGE,
    val sigma: Float = 2.5f,
    val tileSize: Int = 96,
    val maxFrames: Int = 12,
    val maxPixelsPerFrame: Int = 24_000_000,
    val maxAnalysisDimension: Int = 384,
    val maxJpegPixels: Int = 2_000_000,
    val starThresholdSigma: Float = 8.0f,
    val maxRotationDegrees: Float = 5.0f,
    val maxTranslationPixels: Float = 160.0f,
    val alignmentTolerancePixels: Float = 4.0f,
    val denoiseStrength: Float = 0.25f,
    val denoiseEdgeThreshold: Float = 0.08f,
    val exposure: Float = 1.0f,
    val gamma: Float = 1.0f
) {
    init {
        require(sigma.isFinite() && sigma > 0.0f) { "Sigma must be positive and finite" }
        require(tileSize in 32..256) { "Tile size must be between 32 and 256 pixels" }
        require(maxFrames in 2..32) { "A job requires between 2 and 32 frames" }
        require(maxPixelsPerFrame in 1..24_000_000) { "Frame pixel limit is outside the supported range" }
        require(maxAnalysisDimension in 128..1024) { "Analysis dimension is outside the supported range" }
        require(maxJpegPixels in 16_384..8_000_000) { "JPEG export pixel limit is outside the supported range" }
        require(starThresholdSigma.isFinite() && starThresholdSigma > 0.0f)
        require(maxRotationDegrees.isFinite() && maxRotationDegrees in 0.0f..30.0f)
        require(maxTranslationPixels.isFinite() && maxTranslationPixels >= 0.0f)
        require(alignmentTolerancePixels.isFinite() && alignmentTolerancePixels > 0.0f)
        require(denoiseStrength.isFinite() && denoiseStrength in 0.0f..1.0f)
        require(denoiseEdgeThreshold.isFinite() && denoiseEdgeThreshold > 0.0f)
        require(exposure.isFinite() && exposure > 0.0f)
        require(gamma.isFinite() && gamma > 0.0f)
    }
}

data class ProcessingFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long
) {
    val file: File
        get() = File(path)
}

data class FrameAlignment(
    val frameName: String,
    val starCount: Int,
    val inlierCount: Int,
    val residualPixels: Float,
    val translationX: Float,
    val translationY: Float,
    val rotationDegrees: Float
)

data class ProcessingResult(
    val pngPath: String,
    val jpegPath: String?,
    val reportPath: String,
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val alignments: List<FrameAlignment>,
    val elapsedMillis: Long,
    val settings: ProcessingSettings
)

enum class ProcessingStatus {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

data class ProcessingUiState(
    val status: ProcessingStatus = ProcessingStatus.IDLE,
    val progress: Float = 0.0f,
    val message: String = "Select at least two captured DNG frames",
    val availableFiles: List<ProcessingFile> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val result: ProcessingResult? = null,
    val error: String? = null
) {
    val running: Boolean
        get() = status == ProcessingStatus.RUNNING
}
