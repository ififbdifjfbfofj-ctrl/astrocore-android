package com.astrocore.processing

import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProcessingComponentsTest {
    @Test
    fun jpegDimensionsNeverExceedBudget() {
        listOf(
            Triple(4000, 3000, 1_000_000),
            Triple(1, 100_000, 16_384),
            Triple(32, 32, 16_384),
            Triple(100_000, 1, 16_384)
        ).forEach { (fullWidth, fullHeight, budget) ->
            val (width, height) = boundedExportSize(fullWidth, fullHeight, budget)
            assertTrue(width > 0 && height > 0)
            assertTrue(width.toLong() * height.toLong() <= budget.toLong())
        }
        val small = boundedExportSize(32, 32, 16_384)
        assertEquals(32 to 32, small)
    }

    @Test
    fun settingsRejectInvalidProcessingParameters() {
        try {
            ProcessingSettings(sigma = 0.0f)
            fail("Expected sigma validation")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Sigma"))
        }
        try {
            ProcessingSettings(maxFrames = 1)
            fail("Expected frame-count validation")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("frames"))
        }
    }

    @Test
    fun cancellationIsCooperativeAndExplicit() {
        val cancellation = ProcessingCancellation()
        cancellation.cancel()
        try {
            cancellation.check()
            fail("Expected cancellation")
        } catch (expected: CancellationException) {
            assertTrue(cancellation.isCancelled)
        }
    }
}
