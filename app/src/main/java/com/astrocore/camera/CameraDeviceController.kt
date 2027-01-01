package com.astrocore.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Opens and closes one Camera2 device on the camera background handler. */
class CameraDeviceController(
    private val context: Context,
    private val handler: Handler,
    private val onDeviceDisconnected: (String) -> Unit,
    private val onDeviceError: (String, String) -> Unit
) {
    private val lock = Any()
    private var device: CameraDevice? = null
    private var generation = 0L

    @SuppressLint("MissingPermission") // The explicit permission check is below.
    suspend fun open(cameraId: String): CameraDevice = suspendCancellableCoroutine { continuation ->
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            continuation.resumeWithException(
                SecurityException("Camera permission has not been granted")
            )
            return@suspendCancellableCoroutine
        }

        val manager = context.getSystemService(CameraManager::class.java)
            ?: throw IllegalStateException("CameraManager is not available")
        val requestGeneration = synchronized(lock) { ++generation }
        val openedDevice = AtomicReference<CameraDevice?>()

        val callback = object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                openedDevice.set(camera)
                val current = synchronized(lock) { requestGeneration == generation }
                if (!current || !continuation.isActive) {
                    camera.close()
                    synchronized(lock) {
                        if (device === camera) device = null
                    }
                    return
                }
                synchronized(lock) { device = camera }
                continuation.resume(camera)
            }

            override fun onDisconnected(camera: CameraDevice) {
                val current = synchronized(lock) {
                    val isCurrent = requestGeneration == generation
                    if (isCurrent) {
                        generation++
                        if (device === camera) device = null
                    }
                    isCurrent
                }
                camera.close()
                if (!current) return
                onDeviceDisconnected(camera.id)
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IOException("Camera $cameraId disconnected")
                    )
                }
            }

            override fun onError(camera: CameraDevice, error: Int) {
                val current = synchronized(lock) {
                    val isCurrent = requestGeneration == generation
                    if (isCurrent) {
                        generation++
                        if (device === camera) device = null
                    }
                    isCurrent
                }
                camera.close()
                if (!current) return
                val errorName = cameraErrorName(error)
                onDeviceError(camera.id, errorName)
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IOException("Camera $cameraId error: $errorName")
                    )
                }
            }
        }

        continuation.invokeOnCancellation {
            val camera = openedDevice.getAndSet(null)
            camera?.close()
            synchronized(lock) {
                // An old cancelled open must not invalidate a newer open request.
                if (requestGeneration == generation) {
                    generation++
                    if (device === camera) device = null
                }
            }
        }

        try {
            manager.openCamera(cameraId, callback, handler)
        } catch (error: Exception) {
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }

    fun close() {
        val camera = synchronized(lock) {
            generation++
            device.also { device = null }
        }
        camera?.close()
    }

    private fun cameraErrorName(error: Int): String = when (error) {
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE -> "camera already in use"
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "too many cameras in use"
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "camera disabled"
        CameraDevice.StateCallback.ERROR_CAMERA_SERVICE -> "camera service failure"
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "camera device failure"
        else -> "unknown error $error"
    }
}
