package com.astrocore.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/** Owns CameraManager discovery and permission queries. */
class CameraManagerController(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(CameraManager::class.java)
        ?: throw IllegalStateException("CameraManager is not available")
    private val characteristicsProvider = CameraCharacteristicsProvider()

    val hasCameraPermission: Boolean
        get() = appContext.checkSelfPermission(Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun discover(): CameraDiscoveryResult {
        val cameraIds = try {
            manager.cameraIdList.toList()
        } catch (error: Exception) {
            return CameraDiscoveryResult(
                cameras = emptyList(),
                errors = listOf("Could not list cameras: ${error.displayMessage()}")
            )
        }

        val cameras = mutableListOf<CameraCapabilities>()
        val errors = mutableListOf<String>()
        for (cameraId in cameraIds) {
            try {
                cameras += characteristicsProvider.read(manager, cameraId)
            } catch (error: Exception) {
                // Keep other logical/physical cameras usable and surface the failed one.
                errors += "Camera $cameraId: ${error.displayMessage()}"
            }
        }
        return CameraDiscoveryResult(cameras, errors)
    }

    fun characteristics(cameraId: String): CameraCharacteristics =
        manager.getCameraCharacteristics(cameraId)

    private fun Throwable.displayMessage(): String =
        message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}

data class CameraDiscoveryResult(
    val cameras: List<CameraCapabilities>,
    val errors: List<String>
)
