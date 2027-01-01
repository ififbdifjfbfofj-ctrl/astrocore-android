package com.astrocore.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RawCaptureMatcherTest {

    @Test
    fun matchesResultThatArrivesBeforeImage() {
        val matcher = RawCaptureMatcher<String, String>()
        matcher.putResult(10L, "result")

        assertNull(matcher.takeMatch())
        matcher.putImage(10L, "image")

        assertEquals(RawFrameMatch(10L, "image", "result"), matcher.takeMatch())
        assertNull(matcher.takeMatch())
    }

    @Test
    fun matchesImageThatArrivesBeforeResult() {
        val matcher = RawCaptureMatcher<String, String>()
        matcher.putImage(20L, "image")

        assertNull(matcher.takeMatch())
        matcher.putResult(20L, "result")

        assertEquals("image", matcher.takeMatch()?.image)
    }

    @Test
    fun doesNotPairDifferentTimestamps() {
        val matcher = RawCaptureMatcher<String, String>()
        matcher.putImage(1L, "image")
        matcher.putResult(2L, "result")

        assertNull(matcher.takeMatch())
        assertEquals(1, matcher.pendingImageCount)
        assertEquals(1, matcher.pendingResultCount)
    }

    @Test
    fun duplicateImageReturnsPreviousImageForCleanup() {
        val matcher = RawCaptureMatcher<String, String>()
        matcher.putImage(1L, "old")

        assertEquals("old", matcher.putImage(1L, "new"))
        matcher.putResult(1L, "result")
        assertEquals("new", matcher.takeMatch()?.image)
    }

    @Test
    fun clearReturnsEveryPendingImageAndClearsResults() {
        val matcher = RawCaptureMatcher<String, String>()
        matcher.putImage(1L, "one")
        matcher.putImage(2L, "two")
        matcher.putResult(3L, "unmatched")

        assertEquals(setOf("one", "two"), matcher.clear().toSet())
        assertEquals(0, matcher.pendingImageCount)
        assertEquals(0, matcher.pendingResultCount)
        assertTrue(matcher.takeMatch() == null)
    }
}
