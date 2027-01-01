package com.astrocore.camera

import java.util.Locale

/** A hardware-independent representation of a pixel dimension. */
data class CameraDimension(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "Camera dimensions must be positive" }
    }

    override fun toString(): String = "${width} × ${height} px"
}

/** A range reported by the camera, rather than a value inferred by the application. */
data class CameraValueRange(val minimum: Float, val maximum: Float)

fun CameraValueRange.format(unit: String = "", decimals: Int = 2): String {
    fun number(value: Float): String = String.format(Locale.US, "%.${decimals}f", value)
    val suffix = if (unit.isEmpty()) "" else " $unit"
    return "${number(minimum)} – ${number(maximum)}$suffix"
}

/**
 * Runtime information read from one logical Camera2 camera.
 *
 * Null values mean that the device did not report a value. In particular, [supportsRaw]
 * is derived from REQUEST_AVAILABLE_CAPABILITIES_RAW and is never inferred from the
 * camera ID, lens facing, or hardware level.
 */
data class CameraCapabilities(
    val cameraId: String,
    val lensFacing: String = "Unknown",
    val hardwareLevel: String = "Unknown",
    val sensorOrientationDegrees: Int? = null,
    val activeArraySize: CameraDimension? = null,
    val preCorrectionActiveArraySize: CameraDimension? = null,
    val pixelArraySize: CameraDimension? = null,
    val capabilities: List<String> = emptyList(),
    val supportsRaw: Boolean = false,
    val isoRange: CameraValueRange? = null,
    val exposureTimeRange: CameraValueRange? = null,
    val minimumFocusDistance: Float? = null,
    val hyperfocalDistance: Float? = null,
    val afModes: List<FocusMode>? = null,
    val focusDistanceCalibration: FocusDistanceCalibration = FocusDistanceCalibration.UNKNOWN,
    val focalLengthsMm: List<Float> = emptyList(),
    val physicalCameraIds: List<String> = emptyList(),
    val rawOutputSizes: List<CameraDimension> = emptyList(),
    val previewSizes: List<CameraDimension> = emptyList()
) {
    /** The RAW output size that matches the metadata DngCreator will write. */
    val rawCaptureSize: CameraDimension?
        get() = preCorrectionActiveArraySize?.takeIf { rawOutputSizes.contains(it) }
            ?: activeArraySize?.takeIf { rawOutputSizes.contains(it) }

    /**
     * RAW can only be offered when the device explicitly exposes the RAW capability and
     * a RAW output size matching its sensor metadata. No size is invented as a fallback.
     */
    val canCaptureRaw: Boolean
        get() = supportsRaw && rawCaptureSize != null

    val focusCapabilities: FocusCapabilities
        get() = FocusCapabilities(
            availableAfModes = afModes,
            minimumFocusDistance = minimumFocusDistance,
            hyperfocalDistance = hyperfocalDistance,
            focusDistanceCalibration = focusDistanceCalibration
        )
}

/** RAW support is derived only from the capability reported by Camera2. */
fun rawSupportFromCapabilityNames(capabilities: List<String>): Boolean =
    capabilities.contains("RAW_SENSOR")

/** Selects cameras by their runtime IDs; no camera ID is hardcoded. */
object CameraSelector {
    fun selectDefault(
        cameras: List<CameraCapabilities>,
        preferredCameraId: String? = null
    ): CameraCapabilities? {
        if (cameras.isEmpty()) return null
        preferredCameraId?.let { id ->
            cameras.firstOrNull { it.cameraId == id }?.let { return it }
        }
        return cameras.firstOrNull { it.canCaptureRaw && it.lensFacing == "Back" }
            ?: cameras.firstOrNull { it.canCaptureRaw }
            ?: cameras.firstOrNull { it.lensFacing == "Back" }
            ?: cameras.first()
    }

    fun next(
        cameras: List<CameraCapabilities>,
        currentCameraId: String?
    ): CameraCapabilities? {
        if (cameras.isEmpty()) return null
        val currentIndex = cameras.indexOfFirst { it.cameraId == currentCameraId }
        return if (currentIndex < 0) cameras.first() else cameras[(currentIndex + 1) % cameras.size]
    }
}
