package com.astrocore.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureMetadataTest {

    @Test
    fun timestampMatcherHandlesResultsArrivingBeforeImages() {
        val matcher = TimestampMatcher<String>()
        matcher.put(42L, "capture-result")

        assertEquals("capture-result", matcher.get(42L))
        assertNull(matcher.remove(41L))
        assertEquals("capture-result", matcher.remove(42L))
        assertTrue(matcher.isEmpty())
    }

    @Test
    fun timestampMatcherHandlesImagesArrivingBeforeResults() {
        val matcher = TimestampMatcher<String>()
        matcher.put(99L, "raw-image")

        assertEquals("raw-image", matcher.remove(99L))
        assertNull(matcher.get(99L))
    }

    @Test
    fun captureMetadataRetainsReportedValuesAndFormatsExposure() {
        val metadata = CaptureMetadata(
            sensorTimestampNanos = 123L,
            iso = 800,
            exposureTimeNanos = 500_000_000L
        )

        assertEquals(Long.valueOf(123L), metadata.sensorTimestampNanos)
        assertEquals(Integer.valueOf(800), metadata.iso)
        assertEquals("500.000 ms", metadata.exposureTimeText())
        assertEquals("Not reported", CaptureMetadata().exposureTimeText())
    }
}
