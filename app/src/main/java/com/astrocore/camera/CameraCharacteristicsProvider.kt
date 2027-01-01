package com.astrocore.camera

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Size

/** Converts Camera2 characteristics into hardware-independent, displayable values. */
class CameraCharacteristicsProvider {

    fun read(manager: CameraManager, cameraId: String): CameraCapabilities {
        val characteristics = manager.getCameraCharacteristics(cameraId)
        val capabilityValues = characteristics.get(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
        )?.toList().orEmpty()
        val capabilityNames = capabilityValues.map(::capabilityName)
        val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)

        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            ?.let { rect -> rect.toCameraDimension() }
        val preCorrectionActiveArray = characteristics.get(
            CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE
        )?.let { rect -> rect.toCameraDimension() }
        // SENSOR_INFO_PIXEL_ARRAY_SIZE has been part of CameraCharacteristics since API 21.
        val pixelArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            ?.let { size -> size.toCameraDimension() }
        val afModeValues = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)

        val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            ?.let { range -> CameraValueRange(range.lower.toFloat(), range.upper.toFloat()) }
        val exposureRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            ?.let { range ->
                CameraValueRange(
                    range.lower.toFloat() / NANOS_PER_SECOND,
                    range.upper.toFloat() / NANOS_PER_SECOND
                )
            }

        val rawSizes = streamMap?.getOutputSizes(ImageFormat.RAW_SENSOR)
            ?.map { it.toCameraDimension() }
            .orEmpty()
        val previewSizes = streamMap?.getOutputSizes(SurfaceTexture::class.java)
            ?.map { it.toCameraDimension() }
            .orEmpty()

        return CameraCapabilities(
            cameraId = cameraId,
            lensFacing = lensFacingName(
                characteristics.get(CameraCharacteristics.LENS_FACING)
            ),
            hardwareLevel = hardwareLevelName(
                characteristics.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            ),
            sensorOrientationDegrees = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION),
            activeArraySize = activeArray,
            preCorrectionActiveArraySize = preCorrectionActiveArray,
            pixelArraySize = pixelArray,
            capabilities = capabilityNames,
            supportsRaw = rawSupportFromCapabilityNames(capabilityNames),
            isoRange = isoRange,
            exposureTimeRange = exposureRange,
            minimumFocusDistance = characteristics.get(
                CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
            ),
            hyperfocalDistance = characteristics.get(
                CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE
            ),
            afModes = afModeValues?.map(::focusModeName),
            focusDistanceCalibration = focusDistanceCalibrationName(
                characteristics.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)
            ),
            focalLengthsMm = characteristics.get(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            )?.toList().orEmpty(),
            physicalCameraIds = if (Build.VERSION.SDK_INT >= 28) {
                characteristics.getPhysicalCameraIds().toList().orEmpty()
            } else {
                emptyList()
            },
            rawOutputSizes = rawSizes,
            previewSizes = previewSizes
        )
    }

    private fun Rect.toCameraDimension(): CameraDimension = CameraDimension(width(), height())

    private fun Size.toCameraDimension(): CameraDimension = CameraDimension(width, height)

    private fun lensFacingName(value: Int?): String = when (value) {
        CameraCharacteristics.LENS_FACING_BACK -> "Back"
        CameraCharacteristics.LENS_FACING_FRONT -> "Front"
        CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
        else -> "Unknown"
    }

    private fun hardwareLevelName(value: Int?): String = when (value) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
        else -> "Unknown"
    }

    private fun focusModeName(value: Int): FocusMode = when (value) {
        CameraCharacteristics.CONTROL_AF_MODE_OFF -> FocusMode.OFF
        CameraCharacteristics.CONTROL_AF_MODE_AUTO -> FocusMode.AUTO
        CameraCharacteristics.CONTROL_AF_MODE_MACRO -> FocusMode.MACRO
        CameraCharacteristics.CONTROL_AF_MODE_CONTINUOUS_VIDEO -> FocusMode.CONTINUOUS_VIDEO
        CameraCharacteristics.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> FocusMode.CONTINUOUS_PICTURE
        CameraCharacteristics.CONTROL_AF_MODE_EDOF -> FocusMode.EDOF
        else -> FocusMode.UNKNOWN
    }

    private fun focusDistanceCalibrationName(value: Int?): FocusDistanceCalibration = when (value) {
        CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED ->
            FocusDistanceCalibration.UNCALIBRATED
        CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE ->
            FocusDistanceCalibration.APPROXIMATE
        CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED ->
            FocusDistanceCalibration.CALIBRATED
        else -> FocusDistanceCalibration.UNKNOWN
    }

    private fun capabilityName(value: Int): String = when (value) {
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE ->
            "BACKWARD_COMPATIBLE"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW_SENSOR"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> "SYSTEM_CAMERA"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA ->
            "SECURE_IMAGE_DATA"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH_OUTPUT"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA ->
            "LOGICAL_MULTI_CAMERA"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO ->
            "CONSTRAINED_HIGH_SPEED_VIDEO"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> "MONOCHROME"
        else -> "UNKNOWN($value)"
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000.0f
    }
}
