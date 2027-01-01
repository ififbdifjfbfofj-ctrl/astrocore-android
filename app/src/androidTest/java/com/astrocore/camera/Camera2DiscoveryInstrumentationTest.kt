package com.astrocore.camera

import android.hardware.camera2.CameraManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device-side Camera2 smoke tests. Grant CAMERA permission before running them:
 * adb shell pm grant com.astrocore android.permission.CAMERA
 *
 * These tests are compiled by CI but are not executed without a physical device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class Camera2DiscoveryInstrumentationTest {

    @Test
    fun cameraManagerCanEnumerateCameraIds() {
        val manager = requireNotNull(targetContext().getSystemService(CameraManager::class.java))
        assertNotNull(manager.cameraIdList)
    }

    @Test
    fun publicCameraCharacteristicsCanBeRead() {
        val manager = requireNotNull(targetContext().getSystemService(CameraManager::class.java))
        manager.cameraIdList.forEach { cameraId ->
            assertNotNull(manager.getCameraCharacteristics(cameraId))
        }
    }

    private fun targetContext() = InstrumentationRegistry.getInstrumentation().targetContext
}
