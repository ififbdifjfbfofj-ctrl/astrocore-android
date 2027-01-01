package com.astrocore.camera

import android.hardware.camera2.CameraManager
import android.test.InstrumentationTestCase

/**
 * Device-side Camera2 smoke tests. Grant CAMERA permission before running them:
 * adb shell pm grant com.astrocore android.permission.CAMERA
 *
 * These tests are compiled by CI but are not executed without a physical device/emulator.
 */
class Camera2DiscoveryInstrumentationTest : InstrumentationTestCase() {

    fun testCameraManagerCanEnumerateCameraIds() {
        val manager = getInstrumentation().targetContext.getSystemService(CameraManager::class.java)
        assertNotNull(manager)
        assertNotNull(manager.cameraIdList)
    }

    fun testPublicCameraCharacteristicsCanBeRead() {
        val manager = getInstrumentation().targetContext.getSystemService(CameraManager::class.java)
        assertNotNull(manager)
        manager.cameraIdList.forEach { cameraId ->
            assertNotNull(manager.getCameraCharacteristics(cameraId))
        }
    }
}
