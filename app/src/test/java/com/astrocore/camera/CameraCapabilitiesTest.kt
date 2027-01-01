package com.astrocore.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCapabilitiesTest {

    @Test
    fun rawCaptureRequiresExplicitCapabilityAndOutputMetadata() {
        val withoutRaw = camera(supportsRaw = false)
        val withoutOutput = camera(supportsRaw = true, rawOutputSizes = emptyList())
        val withoutActiveArray = camera(
            supportsRaw = true,
            activeArraySize = null
        )
        val usable = camera(supportsRaw = true)

        assertFalse(withoutRaw.canCaptureRaw)
        assertFalse(withoutOutput.canCaptureRaw)
        assertFalse(withoutActiveArray.canCaptureRaw)
        assertTrue(usable.canCaptureRaw)
    }

    @Test
    fun unreportedHardwareValuesStayExplicitlyUnknown() {
        val capabilities = CameraCapabilities(cameraId = "runtime-id")

        assertEquals("Unknown", capabilities.lensFacing)
        assertEquals("Unknown", capabilities.hardwareLevel)
        assertNull(capabilities.isoRange)
        assertNull(capabilities.exposureTimeRange)
        assertNull(capabilities.minimumFocusDistance)
        assertTrue(capabilities.focalLengthsMm.isEmpty())
    }

    @Test
    fun rawCaptureSizeMatchesDngMetadata() {
        val active = CameraDimension(4000, 3000)
        val preCorrection = CameraDimension(4096, 3072)
        val capabilities = camera().copy(
            activeArraySize = active,
            preCorrectionActiveArraySize = preCorrection,
            rawOutputSizes = listOf(active, preCorrection)
        )

        assertEquals(preCorrection, capabilities.rawCaptureSize)
        assertFalse(camera(rawOutputSizes = listOf(CameraDimension(1, 1))).canCaptureRaw)
    }

    @Test
    fun rawDetectionHandlesMissingAndAmbiguousMetadata() {
        val noCapability = camera(supportsRaw = false)
        val noArrays = camera(
            supportsRaw = true,
            activeArraySize = null,
            rawOutputSizes = listOf(CameraDimension(4000, 3000))
        )
        val ambiguous = camera().copy(
            activeArraySize = CameraDimension(4000, 3000),
            preCorrectionActiveArraySize = CameraDimension(4096, 3072),
            rawOutputSizes = listOf(CameraDimension(1920, 1080), CameraDimension(1280, 720))
        )

        assertFalse(noCapability.canCaptureRaw)
        assertFalse(noArrays.canCaptureRaw)
        assertNull(ambiguous.rawCaptureSize)
        assertFalse(ambiguous.canCaptureRaw)
    }

    @Test
    fun rawDetectionParsesReportedCapabilityNames() {
        assertTrue(rawSupportFromCapabilityNames(listOf("BACKWARD_COMPATIBLE", "RAW_SENSOR")))
        assertFalse(rawSupportFromCapabilityNames(listOf("BACKWARD_COMPATIBLE")))
    }

    @Test
    fun selectionUsesRuntimeIdsAndPrefersUsableRawCamera() {
        val ordinary = camera(cameraId = "front-runtime", lensFacing = "Front", supportsRaw = false)
        val raw = camera(cameraId = "rear-runtime", lensFacing = "Back", supportsRaw = true)

        val selected = CameraSelector.selectDefault(listOf(ordinary, raw))

        assertEquals("rear-runtime", selected?.cameraId)
        assertEquals(ordinary, CameraSelector.selectDefault(listOf(ordinary, raw), "front-runtime"))
    }

    @Test
    fun nextSelectionWrapsWithoutHardcodedCameraIds() {
        val first = camera(cameraId = "camera-a")
        val second = camera(cameraId = "camera-b")
        val cameras = listOf(first, second)

        assertEquals(second, CameraSelector.next(cameras, first.cameraId))
        assertEquals(first, CameraSelector.next(cameras, second.cameraId))
        assertEquals(first, CameraSelector.next(cameras, "removed-camera"))
    }

    private fun camera(
        cameraId: String = "camera",
        lensFacing: String = "Back",
        supportsRaw: Boolean = true,
        activeArraySize: CameraDimension? = CameraDimension(4000, 3000),
        rawOutputSizes: List<CameraDimension> = listOf(CameraDimension(4000, 3000))
    ) = CameraCapabilities(
        cameraId = cameraId,
        lensFacing = lensFacing,
        supportsRaw = supportsRaw,
        activeArraySize = activeArraySize,
        rawOutputSizes = rawOutputSizes
    )
}
