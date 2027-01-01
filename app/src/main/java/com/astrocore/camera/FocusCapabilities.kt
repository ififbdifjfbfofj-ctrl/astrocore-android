package com.astrocore.camera

/** Camera2 CONTROL_AF_MODE values, without assuming that every lens supports AF. */
enum class FocusMode {
    OFF,
    AUTO,
    MACRO,
    CONTINUOUS_VIDEO,
    CONTINUOUS_PICTURE,
    EDOF,
    UNKNOWN
}

enum class FocusDistanceCalibration {
    UNCALIBRATED,
    APPROXIMATE,
    CALIBRATED,
    UNKNOWN
}

enum class FocusType {
    AUTOFOCUS,
    MANUAL_FOCUS,
    FIXED_FOCUS,
    UNKNOWN
}

/**
 * Focus information reported by one camera.
 *
 * A null AF-mode list means that Camera2 did not report the key. This is deliberately
 * different from a reported list containing only OFF. A positive minimum focus distance
 * indicates application-controllable focus; zero indicates a fixed-focus lens.
 */
data class FocusCapabilities(
    val availableAfModes: List<FocusMode>? = null,
    val minimumFocusDistance: Float? = null,
    val hyperfocalDistance: Float? = null,
    val focusDistanceCalibration: FocusDistanceCalibration = FocusDistanceCalibration.UNKNOWN
) {
    val supportsAutofocus: Boolean
        get() = availableAfModes?.any {
            it != FocusMode.OFF && it != FocusMode.UNKNOWN
        } == true

    val supportsManualFocus: Boolean
        get() = minimumFocusDistance?.let { it > 0.0f } == true

    val isFixedFocus: Boolean
        get() = availableAfModes?.isNotEmpty() == true &&
            availableAfModes.all { it == FocusMode.OFF } &&
            minimumFocusDistance == 0.0f

    /**
     * AUTOFOCUS takes precedence when a camera supports both AF and application focus
     * control; [supportsManualFocus] retains that additional information.
     */
    val type: FocusType
        get() = when {
            isFixedFocus -> FocusType.FIXED_FOCUS
            supportsAutofocus -> FocusType.AUTOFOCUS
            supportsManualFocus -> FocusType.MANUAL_FOCUS
            else -> FocusType.UNKNOWN
        }
}
