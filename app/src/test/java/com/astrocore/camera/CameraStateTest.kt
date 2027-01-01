package com.astrocore.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraStateTest {

    @Test
    fun captureIsEnabledOnlyForReadyRawPreview() {
        val ready = readyState(raw = true)
        assertTrue(ready.canCapture)

        val capturing = CameraStateReducer.reduce(ready, CameraEvent.CaptureStarted)
        assertEquals(CameraConnectionState.CAPTURING, capturing.connection)
        assertFalse(capturing.canCapture)

        val info = CaptureInfo(status = "Saved", fileName = "frame.dng")
        val finished = CameraStateReducer.reduce(capturing, CameraEvent.CaptureSucceeded(info))
        assertEquals(CameraConnectionState.PREVIEW_ACTIVE, finished.connection)
        assertEquals(info, finished.capture)
        assertTrue(finished.canCapture)
    }

    @Test
    fun nonRawCameraCannotCaptureEvenWithPreview() {
        val state = readyState(raw = false)

        assertFalse(state.selectedCamera?.canCaptureRaw == true)
        assertFalse(state.canCapture)
    }

    @Test
    fun selectionStopsCaptureEligibilityWhileTheNewCameraOpens() {
        val state = CameraStateReducer.reduce(
            readyState(raw = true),
            CameraEvent.CameraSelected("runtime-camera")
        )

        assertEquals(CameraConnectionState.CONNECTING, state.connection)
        assertFalse(state.canCapture)
    }

    @Test
    fun permissionDenialClosesPreviewAndCaptureEligibility() {
        val state = CameraStateReducer.reduce(
            readyState(raw = true),
            CameraEvent.PermissionChanged(false)
        )

        assertEquals(CameraConnectionState.PERMISSION_REQUIRED, state.connection)
        assertFalse(state.permissionGranted)
        assertFalse(state.previewReady)
        assertFalse(state.canCapture)
    }

    @Test
    fun cancellationDoesNotLeaveTheCameraInCapturingState() {
        val capturing = CameraStateReducer.reduce(readyState(raw = true), CameraEvent.CaptureStarted)
        val cancelled = CameraStateReducer.reduce(capturing, CameraEvent.CaptureCancelled)

        assertEquals(CameraConnectionState.CONNECTING, cancelled.connection)
        assertEquals("Cancelled", cancelled.capture.status)
        assertFalse(cancelled.canCapture)

        val restored = CameraStateReducer.reduce(
            cancelled,
            CameraEvent.ConnectionChanged(CameraConnectionState.PREVIEW_ACTIVE, "Preview restored")
        )
        assertTrue(restored.canCapture)
    }

    @Test
    fun staleCaptureEventsDoNotOverwriteAnErrorConnection() {
        val error = CameraStateReducer.reduce(
            readyState(raw = true),
            CameraEvent.Error("camera disconnected")
        )
        val afterStaleFailure = CameraStateReducer.reduce(
            error,
            CameraEvent.CaptureFailed("late failure")
        )

        assertEquals(CameraConnectionState.ERROR, afterStaleFailure.connection)
        assertEquals("late failure", afterStaleFailure.capture.error)
    }

    @Test
    fun captureFailureIsVisibleAndDoesNotFabricateAFile() {
        val state = CameraStateReducer.reduce(
            readyState(raw = true),
            CameraEvent.CaptureFailed("sensor unavailable")
        )

        assertEquals("Capture failed", state.capture.status)
        assertEquals("sensor unavailable", state.capture.error)
        assertEquals(null, state.capture.fileName)
    }

    private fun readyState(raw: Boolean): CameraUiState {
        val camera = CameraCapabilities(
            cameraId = "runtime-camera",
            supportsRaw = raw,
            activeArraySize = CameraDimension(4000, 3000),
            rawOutputSizes = if (raw) listOf(CameraDimension(4000, 3000)) else emptyList()
        )
        return CameraUiState(
            connection = CameraConnectionState.PREVIEW_ACTIVE,
            cameras = listOf(camera),
            selectedCameraId = camera.cameraId,
            permissionGranted = true,
            previewReady = true
        )
    }
}
