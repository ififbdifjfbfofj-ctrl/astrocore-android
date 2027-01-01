package com.astrocore.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Coordinates Camera2 resources and exposes immutable state to Compose.
 * Camera callbacks run on [cameraHandler]; public operations are serialized on the main scope.
 */
class CameraRepository(context: Context) {
    private val appContext = context.applicationContext
    private val managerController = CameraManagerController(appContext)
    private val cameraThread = HandlerThread("AstroCoreCamera").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val deviceController = CameraDeviceController(
        appContext,
        cameraHandler,
        ::onDeviceDisconnected,
        ::onDeviceError
    )
    private val sessionController = CameraSessionController(cameraHandler)
    private val rawCaptureController = RawCaptureController(appContext, cameraHandler)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operationMutex = Mutex()
    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var operationJob: Job? = null
    private var operationGeneration = 0L
    private var started = false
    private var closed = false
    private var captureInFlight = false
    private var captureGeneration: Long? = null

    private var previewTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var previewWidth = 0
    private var previewHeight = 0
    private var currentDevice: CameraDevice? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var currentCapabilities: CameraCapabilities? = null

    /** Starts discovery and, when permission and a preview surface exist, opens the camera. */
    fun start() {
        if (closed) return
        invalidateCapture()
        if (currentDevice != null || sessionController.current != null) {
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
        }
        started = true
        if (previewSurface != null) publish(CameraEvent.PreviewSurfaceChanged(true))
        launchOperation { generation ->
            if (!managerController.hasCameraPermission) {
                discoverLocked(generation)
                if (isCurrent(generation)) publish(CameraEvent.PermissionChanged(false))
            } else {
                if (isCurrent(generation)) publish(CameraEvent.PermissionChanged(true))
                discoverLocked(generation)
                openSelectedIfPossibleLocked(generation)
            }
        }
    }

    /** Releases the camera but keeps a valid preview SurfaceTexture for a later ON_START. */
    fun stop() {
        if (closed) return
        started = false
        invalidateCapture()
        operationGeneration++
        operationJob?.cancel()
        closeCameraResources()
        publish(CameraEvent.ConnectionChanged(CameraConnectionState.IDLE, "Camera stopped"))
    }

    fun close() {
        if (closed) return
        closed = true
        started = false
        invalidateCapture()
        operationGeneration++
        operationJob?.cancel()
        scope.cancel()
        closeCameraResources()
        previewSurface?.release()
        previewSurface = null
        previewTexture = null
        cameraThread.quitSafely()
    }

    fun onPermissionResult(granted: Boolean) {
        if (closed) return
        if (granted) {
            publish(CameraEvent.PermissionChanged(true))
            start()
        } else {
            started = false
            invalidateCapture()
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
            publish(CameraEvent.PermissionChanged(false))
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.PERMISSION_REQUIRED,
                    "Camera permission denied; RAW capture is unavailable"
                )
            )
        }
    }

    fun refreshCameras() {
        if (closed || captureInFlight) return
        if (started) {
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.DISCOVERING,
                    "Refreshing cameras and capabilities…"
                )
            )
        }
        launchOperation { generation ->
            discoverLocked(generation)
            if (started) {
                openSelectedIfPossibleLocked(generation)
            } else if (isCurrent(generation)) {
                publish(CameraEvent.ConnectionChanged(CameraConnectionState.IDLE, "Camera stopped"))
            }
        }
    }

    fun selectCamera(cameraId: String) {
        if (closed || captureInFlight) return
        if (started) {
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.CONNECTING,
                    "Switching camera…"
                )
            )
        }
        publish(CameraEvent.CameraSelected(cameraId))
        if (started) start()
    }

    /** Called by CameraPreview when a new TextureView SurfaceTexture becomes available. */
    fun setPreviewSurface(texture: SurfaceTexture, width: Int, height: Int) {
        if (closed) return
        val newSurface = try {
            Surface(texture)
        } catch (error: Exception) {
            Log.e(TAG, "Could not create preview surface", error)
            publish(CameraEvent.Error("Could not create camera preview surface: ${error.displayMessage()}"))
            return
        }

        if (captureInFlight) invalidateCapture()
        if (currentDevice != null || sessionController.current != null) {
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
        }
        val oldSurface = previewSurface
        previewTexture = texture
        previewWidth = width
        previewHeight = height
        previewSurface = newSurface
        oldSurface?.release()
        publish(CameraEvent.PreviewSizeChanged(null))
        publish(CameraEvent.PreviewSurfaceChanged(true))

        if (started) {
            // Discover first if the surface arrived while the initial discovery was running.
            start()
        }
    }

    fun onPreviewSurfaceDestroyed() {
        if (closed) return
        invalidateCapture()
        operationGeneration++
        operationJob?.cancel()
        closeCameraResources()
        previewSurface?.release()
        previewSurface = null
        previewTexture = null
        previewWidth = 0
        previewHeight = 0
        publish(CameraEvent.PreviewSizeChanged(null))
        publish(CameraEvent.PreviewSurfaceChanged(false))
        if (started) {
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.IDLE,
                    "Preview surface unavailable; waiting for the camera view"
                )
            )
        }
    }

    fun captureRaw() {
        if (closed || captureInFlight) return
        val state = uiState.value
        val capabilities = state.selectedCamera
        if (capabilities == null) {
            publish(CameraEvent.CaptureFailed("Select a camera before capturing RAW"))
            return
        }
        when {
            !state.permissionGranted -> {
                publish(CameraEvent.CaptureFailed("Grant camera permission before capturing RAW"))
                return
            }
            !capabilities.canCaptureRaw -> {
                publish(
                    CameraEvent.CaptureFailed(
                        "Camera ${capabilities.cameraId} does not expose a usable RAW_SENSOR output"
                    )
                )
                return
            }
            !state.canCapture -> {
                publish(CameraEvent.CaptureFailed("Wait for the live preview before capturing RAW"))
                return
            }
        }

        captureInFlight = true
        publish(CameraEvent.CaptureStarted)
        launchCaptureOperation(capabilities)
    }

    /** Cancels the active capture and restores the preview when the camera is still started. */
    fun cancelCapture() {
        if (closed || !captureInFlight) return
        invalidateCapture()
        if (started) {
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.CONNECTING,
                    "Restoring preview after capture cancellation…"
                )
            )
            launchOperation { generation -> restartPreviewLocked(generation) }
        } else {
            publish(CameraEvent.ConnectionChanged(CameraConnectionState.IDLE, "Capture cancelled"))
        }
    }

    private suspend fun discoverLocked(generation: Long) {
        if (!isCurrent(generation)) return
        publish(
            CameraEvent.ConnectionChanged(
                CameraConnectionState.DISCOVERING,
                "Discovering cameras and reading capabilities…"
            )
        )
        val result = withContext(Dispatchers.IO) { managerController.discover() }
        if (!isCurrent(generation)) return
        publish(CameraEvent.CamerasDiscovered(result.cameras, result.errors))
    }

    private suspend fun openSelectedIfPossibleLocked(generation: Long) {
        if (!isCurrent(generation) || !started) return
        if (!managerController.hasCameraPermission) {
            publish(CameraEvent.PermissionChanged(false))
            return
        }
        val capabilities = uiState.value.selectedCamera
        if (capabilities == null) {
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.IDLE,
                    "No camera is available"
                )
            )
            return
        }
        if (previewSurface == null || previewTexture == null) {
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.IDLE,
                    "Waiting for the camera preview surface"
                )
            )
            return
        }
        openCameraLocked(capabilities, generation)
    }

    private suspend fun openCameraLocked(capabilities: CameraCapabilities, generation: Long) {
        if (!isCurrent(generation) || !started) return
        closeCameraResources()
        currentCapabilities = capabilities
        if (!managerController.hasCameraPermission) {
            publish(CameraEvent.PermissionChanged(false))
            return
        }
        val texture = previewTexture
        val oldSurface = previewSurface
        if (texture == null || oldSurface == null) {
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.IDLE,
                    "Waiting for the camera preview surface"
                )
            )
            return
        }

        publish(
            CameraEvent.ConnectionChanged(
                CameraConnectionState.CONNECTING,
                "Opening camera ${capabilities.cameraId}…"
            )
        )
        try {
            val characteristics = withContext(Dispatchers.IO) {
                managerController.characteristics(capabilities.cameraId)
            }
            if (!isCurrent(generation) || !started) return
            val device = deviceController.open(capabilities.cameraId)
            if (!isCurrent(generation) || !started) {
                device.close()
                return
            }
            currentDevice = device
            currentCharacteristics = characteristics

            val previewSize = choosePreviewSize(capabilities, previewWidth, previewHeight)
            val surface = replacePreviewSurface(texture, previewSize)
            startPreviewSession(device, surface, generation)
            if (!isCurrent(generation) || !started) {
                sessionController.close()
                device.close()
                return
            }
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.PREVIEW_ACTIVE,
                    "Preview active · camera ${capabilities.cameraId}"
                )
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e(TAG, "Could not open camera ${capabilities.cameraId}", error)
            if (isCurrent(generation)) {
                closeCameraResources()
                if (started) {
                    publish(
                        CameraEvent.Error(
                            "Could not open camera ${capabilities.cameraId}: ${error.displayMessage()}"
                        )
                    )
                }
            }
        }
    }

    private suspend fun startPreviewSession(
        device: CameraDevice,
        surface: Surface,
        generation: Long
    ) {
        if (!isCurrent(generation)) return
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
        }.build()
        sessionController.create(device, listOf(surface))
        if (!isCurrent(generation)) {
            sessionController.close()
            return
        }
        sessionController.setRepeating(request)
    }

    private suspend fun performCaptureLocked(capabilities: CameraCapabilities, generation: Long) {
        if (!isCurrent(generation) || !started) return
        try {
            val device = currentDevice
                ?: throw IOException("The selected camera is not connected")
            val characteristics = currentCharacteristics ?: withContext(Dispatchers.IO) {
                managerController.characteristics(capabilities.cameraId)
            }
            rawCaptureController.configure(capabilities, characteristics)
            val rawSurface = rawCaptureController.rawSurface
                ?: throw IOException("The RAW ImageReader did not provide a surface")
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(rawSurface)
            }.build()

            // A dedicated RAW session avoids assuming support for combined RAW + preview outputs.
            sessionController.create(device, listOf(rawSurface))
            if (!isCurrent(generation) || !started) return
            val deferred = rawCaptureController.beginCapture()
            sessionController.capture(
                request,
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: android.hardware.camera2.TotalCaptureResult
                    ) {
                        rawCaptureController.onCaptureCompleted(result)
                    }

                    override fun onCaptureFailed(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        failure: CaptureFailure
                    ) {
                        rawCaptureController.onCaptureFailed(failure.reason)
                    }
                }
            )

            val frame = try {
                withTimeout(CAPTURE_TIMEOUT_MS) { deferred.await() }
            } catch (error: TimeoutCancellationException) {
                rawCaptureController.failCapture("RAW capture timed out before image and metadata arrived")
                throw IOException("RAW capture timed out before image and metadata arrived", error)
            }
            if (!isCurrent(generation) || !started) {
                frame.image.close()
                return
            }
            val info = withContext(Dispatchers.IO) { rawCaptureController.writeDng(frame) }
            if (isCurrent(generation)) publish(CameraEvent.CaptureSucceeded(info))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e(TAG, "RAW capture failed", error)
            if (isCurrent(generation) && started) {
                publish(CameraEvent.CaptureFailed(error.displayMessage()))
            }
        }
    }

    private suspend fun restartPreviewLocked(generation: Long) {
        if (!isCurrent(generation) || !started) return
        val device = currentDevice
            ?: throw IOException("Cannot restore preview because the camera is not connected")
        val capabilities = currentCapabilities
            ?: throw IOException("Cannot restore preview because camera capabilities are unavailable")
        val texture = previewTexture
            ?: throw IOException("Cannot restore preview because the preview surface is unavailable")
        sessionController.close()
        val previewSize = choosePreviewSize(capabilities, previewWidth, previewHeight)
        val surface = replacePreviewSurface(texture, previewSize)
        startPreviewSession(device, surface, generation)
        if (isCurrent(generation) && started) {
            publish(
                CameraEvent.ConnectionChanged(
                    CameraConnectionState.PREVIEW_ACTIVE,
                    "Preview restored · camera ${capabilities.cameraId}"
                )
            )
        }
    }

    private fun replacePreviewSurface(texture: SurfaceTexture, size: CameraDimension): Surface {
        texture.setDefaultBufferSize(size.width, size.height)
        val newSurface = Surface(texture)
        val oldSurface = previewSurface
        previewSurface = newSurface
        oldSurface?.release()
        publish(CameraEvent.PreviewSizeChanged(size))
        return newSurface
    }

    private fun choosePreviewSize(
        capabilities: CameraCapabilities,
        viewWidth: Int,
        viewHeight: Int
    ): CameraDimension {
        val reported = capabilities.previewSizes.ifEmpty {
            capabilities.activeArraySize?.let(::listOf).orEmpty()
        }
        if (reported.isEmpty()) {
            throw IOException("Camera ${capabilities.cameraId} reported no preview output sizes")
        }
        val viewTargetWidth = if (viewWidth > 0) viewWidth else reported.maxOf { it.width }
        val viewTargetHeight = if (viewHeight > 0) viewHeight else reported.maxOf { it.height }
        val rotated = isPreviewRotated(capabilities)
        val targetWidth = if (rotated) viewTargetHeight else viewTargetWidth
        val targetHeight = if (rotated) viewTargetWidth else viewTargetHeight
        val targetArea = targetWidth.toLong() * targetHeight.toLong()
        val targetAspect = targetWidth.toDouble() / targetHeight.toDouble()
        return reported.minByOrNull { size ->
            val aspect = size.width.toDouble() / size.height.toDouble()
            val aspectPenalty = abs(aspect - targetAspect)
            val sizeArea = size.width.toLong() * size.height.toLong()
            val areaPenalty = abs(sizeArea - targetArea).toDouble() / targetArea.toDouble()
            aspectPenalty * 1000.0 + areaPenalty
        } ?: throw IOException("Camera ${capabilities.cameraId} reported no usable preview size")
    }

    @Suppress("DEPRECATION") // defaultDisplay is compatible with minSdk 26.
    private fun isPreviewRotated(capabilities: CameraCapabilities): Boolean {
        val sensorOrientation = capabilities.sensorOrientationDegrees ?: return false
        val displayRotation = appContext.getSystemService(WindowManager::class.java)
            ?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val displayDegrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val relativeRotation = if (capabilities.lensFacing.equals("Front", ignoreCase = true)) {
            (sensorOrientation + displayDegrees) % 360
        } else {
            (sensorOrientation - displayDegrees + 360) % 360
        }
        return relativeRotation == 90 || relativeRotation == 270
    }

    private fun invalidateCapture() {
        if (!captureInFlight && captureGeneration == null) return
        operationGeneration++
        operationJob?.cancel()
        captureGeneration = null
        captureInFlight = false
        rawCaptureController.close()
        publish(CameraEvent.CaptureCancelled)
    }

    private fun closeCameraResources() {
        sessionController.close()
        deviceController.close()
        rawCaptureController.close()
        currentDevice = null
        currentCharacteristics = null
    }

    private fun onDeviceDisconnected(cameraId: String) {
        if (closed) return
        scope.launch {
            if (!started || cameraId != uiState.value.selectedCameraId) return@launch
            invalidateCapture()
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
            publish(CameraEvent.Error("Camera $cameraId disconnected"))
        }
    }

    private fun onDeviceError(cameraId: String, error: String) {
        if (closed) return
        scope.launch {
            if (!started || cameraId != uiState.value.selectedCameraId) return@launch
            invalidateCapture()
            operationGeneration++
            operationJob?.cancel()
            closeCameraResources()
            publish(CameraEvent.Error("Camera $cameraId error: $error"))
        }
    }

    private fun launchCaptureOperation(capabilities: CameraCapabilities) {
        if (closed) return
        operationJob?.cancel()
        val generation = ++operationGeneration
        captureGeneration = generation
        operationJob = scope.launch {
            try {
                operationMutex.withLock { performCaptureLocked(capabilities, generation) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "RAW capture operation failed", error)
                if (isCurrent(generation) && started) {
                    publish(CameraEvent.CaptureFailed(error.displayMessage()))
                }
            } finally {
                if (captureGeneration == generation) {
                    captureGeneration = null
                    captureInFlight = false
                    rawCaptureController.close()
                    if (isCurrent(generation) && started) {
                        try {
                            restartPreviewLocked(generation)
                        } catch (error: Exception) {
                            Log.e(TAG, "Could not restore camera preview", error)
                            if (isCurrent(generation)) {
                                publish(
                                    CameraEvent.Error(
                                        "Could not restore preview: ${error.displayMessage()}"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun launchOperation(block: suspend (Long) -> Unit) {
        if (closed) return
        invalidateCapture()
        val generation = ++operationGeneration
        operationJob?.cancel()
        operationJob = scope.launch {
            try {
                operationMutex.withLock { block(generation) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Camera operation failed", error)
                if (isCurrent(generation)) publish(CameraEvent.Error(error.displayMessage()))
            }
        }
    }

    private fun isCurrent(generation: Long): Boolean = !closed && generation == operationGeneration

    private fun publish(event: CameraEvent) {
        if (closed) return
        _uiState.update { state -> CameraStateReducer.reduce(state, event) }
    }

    private fun Throwable.displayMessage(): String {
        val detail = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
        return when (this) {
            is SecurityException -> "Camera permission was denied or revoked ($detail)"
            is CameraAccessException -> "Camera2 access failed: $detail"
            else -> detail
        }
    }

    private companion object {
        const val TAG = "AstroCoreCamera"
        const val CAPTURE_TIMEOUT_MS = 60_000L
    }
}
