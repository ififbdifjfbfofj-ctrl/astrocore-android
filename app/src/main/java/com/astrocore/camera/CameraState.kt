package com.astrocore.camera

/** Pure state machine input, kept separate from Android camera callbacks. */
sealed interface CameraEvent {
    data class CamerasDiscovered(
        val cameras: List<CameraCapabilities>,
        val errors: List<String> = emptyList()
    ) : CameraEvent

    data class CameraSelected(val cameraId: String) : CameraEvent
    data class PermissionChanged(val granted: Boolean) : CameraEvent
    data class ConnectionChanged(val connection: CameraConnectionState, val message: String) : CameraEvent
    data class PreviewSurfaceChanged(val ready: Boolean) : CameraEvent
    data class PreviewSizeChanged(val size: CameraDimension?) : CameraEvent
    data object CaptureStarted : CameraEvent
    data class CaptureSucceeded(val info: CaptureInfo) : CameraEvent
    data class CaptureFailed(val message: String) : CameraEvent
    data object CaptureCancelled : CameraEvent
    data class Error(val message: String) : CameraEvent
}

enum class CameraConnectionState {
    IDLE,
    DISCOVERING,
    PERMISSION_REQUIRED,
    CONNECTING,
    PREVIEW_ACTIVE,
    CAPTURING,
    ERROR
}

data class CaptureMetadata(
    val sensorTimestampNanos: Long? = null,
    val iso: Int? = null,
    val exposureTimeNanos: Long? = null
) {
    fun exposureTimeText(): String {
        val value = exposureTimeNanos ?: return "Not reported"
        val seconds = value / 1_000_000_000.0
        return if (seconds < 1.0) {
            "${String.format(java.util.Locale.US, "%.3f", seconds * 1000.0)} ms"
        } else {
            "${String.format(java.util.Locale.US, "%.3f", seconds)} s"
        }
    }
}

data class CaptureInfo(
    val status: String = "No capture yet",
    val fileName: String? = null,
    val filePath: String? = null,
    val format: String = "DNG · RAW_SENSOR",
    val capturedAt: String? = null,
    val error: String? = null,
    val metadata: CaptureMetadata? = null
)

data class CameraUiState(
    val connection: CameraConnectionState = CameraConnectionState.IDLE,
    val cameras: List<CameraCapabilities> = emptyList(),
    val selectedCameraId: String? = null,
    val message: String = "Camera is not started",
    val permissionGranted: Boolean = false,
    val previewReady: Boolean = false,
    val previewSize: CameraDimension? = null,
    val capture: CaptureInfo = CaptureInfo()
) {
    val selectedCamera: CameraCapabilities?
        get() = cameras.firstOrNull { it.cameraId == selectedCameraId }

    val busy: Boolean
        get() = connection == CameraConnectionState.CONNECTING ||
            connection == CameraConnectionState.CAPTURING ||
            connection == CameraConnectionState.DISCOVERING

    val canCapture: Boolean
        get() = permissionGranted && previewReady && !busy &&
            connection == CameraConnectionState.PREVIEW_ACTIVE &&
            selectedCamera?.canCaptureRaw == true
}

/** Reducer for camera state transitions; all rules are testable on a JVM. */
object CameraStateReducer {
    fun reduce(state: CameraUiState, event: CameraEvent): CameraUiState = when (event) {
        is CameraEvent.CamerasDiscovered -> {
            val selected = CameraSelector.selectDefault(event.cameras, state.selectedCameraId)
            state.copy(
                cameras = event.cameras,
                selectedCameraId = selected?.cameraId,
                connection = if (event.cameras.isEmpty() && state.connection != CameraConnectionState.PERMISSION_REQUIRED) {
                    CameraConnectionState.IDLE
                } else {
                    state.connection
                },
                message = if (event.errors.isEmpty()) {
                    if (event.cameras.isEmpty()) "No cameras are available on this device" else state.message
                } else {
                    "Some cameras could not be read: ${event.errors.joinToString()}"
                }
            )
        }

        is CameraEvent.CameraSelected -> state.copy(
            selectedCameraId = if (state.cameras.any { it.cameraId == event.cameraId }) {
                event.cameraId
            } else {
                state.selectedCameraId
            },
            connection = if (state.connection == CameraConnectionState.PREVIEW_ACTIVE ||
                state.connection == CameraConnectionState.CAPTURING
            ) {
                CameraConnectionState.CONNECTING
            } else {
                state.connection
            },
            capture = CaptureInfo(),
            message = "Selected camera ${event.cameraId}"
        )

        is CameraEvent.PermissionChanged -> state.copy(
            permissionGranted = event.granted,
            connection = if (!event.granted) {
                CameraConnectionState.PERMISSION_REQUIRED
            } else if (state.connection == CameraConnectionState.PERMISSION_REQUIRED) {
                CameraConnectionState.IDLE
            } else {
                state.connection
            },
            previewReady = if (event.granted) state.previewReady else false,
            message = if (event.granted) {
                "Camera permission granted"
            } else {
                "Camera permission is required to open a camera"
            }
        )

        is CameraEvent.ConnectionChanged -> state.copy(
            connection = event.connection,
            message = event.message
        )

        is CameraEvent.PreviewSurfaceChanged -> state.copy(previewReady = event.ready)

        is CameraEvent.PreviewSizeChanged -> state.copy(previewSize = event.size)

        CameraEvent.CaptureStarted -> state.copy(
            connection = CameraConnectionState.CAPTURING,
            capture = CaptureInfo(status = "Capturing RAW sensor data…")
        )

        is CameraEvent.CaptureSucceeded -> state.copy(
            connection = if (state.connection == CameraConnectionState.CAPTURING) {
                if (state.previewReady && state.permissionGranted) {
                    CameraConnectionState.PREVIEW_ACTIVE
                } else {
                    CameraConnectionState.IDLE
                }
            } else {
                state.connection
            },
            capture = event.info
        )

        is CameraEvent.CaptureFailed -> state.copy(
            connection = if (state.connection == CameraConnectionState.CAPTURING) {
                if (state.previewReady && state.permissionGranted) {
                    CameraConnectionState.PREVIEW_ACTIVE
                } else {
                    CameraConnectionState.IDLE
                }
            } else {
                state.connection
            },
            capture = CaptureInfo(status = "Capture failed", error = event.message)
        )

        CameraEvent.CaptureCancelled -> state.copy(
            connection = if (state.connection == CameraConnectionState.CAPTURING) {
                CameraConnectionState.CONNECTING
            } else {
                state.connection
            },
            capture = CaptureInfo(status = "Cancelled", error = "RAW capture cancelled")
        )

        is CameraEvent.Error -> state.copy(
            connection = CameraConnectionState.ERROR,
            message = event.message
        )
    }
}

/**
 * Matches asynchronous RAW images and capture results by the sensor timestamp.
 * The matcher is generic so the ordering behavior can be tested without Android objects.
 * Callers synchronize access when sharing it between threads.
 */
class TimestampMatcher<T> {
    private val values = mutableMapOf<Long, T>()

    fun put(timestamp: Long, value: T) {
        values[timestamp] = value
    }

    fun get(timestamp: Long): T? = values[timestamp]

    fun remove(timestamp: Long): T? = values.remove(timestamp)

    fun keys(): List<Long> = values.keys.toList()

    fun clear() = values.clear()

    fun isEmpty(): Boolean = values.isEmpty()
}
