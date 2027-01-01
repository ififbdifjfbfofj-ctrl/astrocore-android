package com.astrocore.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.view.Surface
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Creates, configures, and closes Camera2 capture sessions off the UI thread. */
class CameraSessionController(private val handler: Handler) {
    private val lock = Any()
    private var session: CameraCaptureSession? = null
    private var generation = 0L

    val current: CameraCaptureSession?
        get() = synchronized(lock) { session }

    @Suppress("DEPRECATION") // The legacy entry point is still available on minSdk 26.
    suspend fun create(device: CameraDevice, outputs: List<Surface>): CameraCaptureSession {
        require(outputs.isNotEmpty()) { "A capture session needs at least one output" }
        close()
        return suspendCancellableCoroutine { continuation ->
            val requestGeneration = synchronized(lock) { ++generation }
            val configuredSession = AtomicReference<CameraCaptureSession?>()
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    configuredSession.set(session)
                    val current = synchronized(lock) {
                        if (requestGeneration == generation) {
                            this@CameraSessionController.session = session
                            true
                        } else {
                            false
                        }
                    }
                    if (!current || !continuation.isActive) {
                        session.close()
                        synchronized(lock) {
                            if (this@CameraSessionController.session === session) {
                                this@CameraSessionController.session = null
                            }
                        }
                        return
                    }
                    continuation.resume(session)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    configuredSession.set(session)
                    val current = synchronized(lock) {
                        val isCurrent = requestGeneration == generation
                        if (isCurrent) {
                            generation++
                            if (this@CameraSessionController.session === session) {
                                this@CameraSessionController.session = null
                            }
                        }
                        isCurrent
                    }
                    if (!current) {
                        session.close()
                    } else if (continuation.isActive) {
                        continuation.resumeWithException(
                            IOException("Camera2 could not configure the requested output surfaces")
                        )
                    } else {
                        session.close()
                    }
                }
            }

            continuation.invokeOnCancellation {
                val cameraSession = configuredSession.getAndSet(null)
                cameraSession?.close()
                synchronized(lock) {
                    // Do not let an old cancelled session clear a newer session.
                    if (requestGeneration == generation) {
                        generation++
                        if (this@CameraSessionController.session === cameraSession) {
                            this@CameraSessionController.session = null
                        }
                    }
                }
            }

            try {
                device.createCaptureSession(outputs, callback, handler)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

    fun setRepeating(request: CaptureRequest) {
        val currentSession = current ?: throw IllegalStateException("Capture session is not configured")
        currentSession.setRepeatingRequest(request, null, handler)
    }

    fun capture(request: CaptureRequest, callback: CameraCaptureSession.CaptureCallback) {
        val currentSession = current ?: throw IllegalStateException("Capture session is not configured")
        currentSession.capture(request, callback, handler)
    }

    fun close() {
        val currentSession = synchronized(lock) {
            generation++
            session.also { session = null }
        }
        currentSession?.close()
    }
}
