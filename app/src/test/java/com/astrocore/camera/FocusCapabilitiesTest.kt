package com.astrocore.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusCapabilitiesTest {

    @Test
    fun autofocusAndApplicationFocusAreBothRetained() {
        val focus = FocusCapabilities(
            availableAfModes = listOf(FocusMode.OFF, FocusMode.AUTO),
            minimumFocusDistance = 1.5f,
            hyperfocalDistance = 10.0f,
            focusDistanceCalibration = FocusDistanceCalibration.CALIBRATED
        )

        assertEquals(FocusType.AUTOFOCUS, focus.type)
        assertTrue(focus.supportsAutofocus)
        assertTrue(focus.supportsManualFocus)
        assertFalse(focus.isFixedFocus)
    }

    @Test
    fun offOnlyWithZeroDistanceIsFixedFocus() {
        val focus = FocusCapabilities(
            availableAfModes = listOf(FocusMode.OFF),
            minimumFocusDistance = 0.0f
        )

        assertEquals(FocusType.FIXED_FOCUS, focus.type)
        assertFalse(focus.supportsAutofocus)
        assertFalse(focus.supportsManualFocus)
        assertTrue(focus.isFixedFocus)
    }

    @Test
    fun offOnlyWithPositiveDistanceIsManualFocus() {
        val focus = FocusCapabilities(
            availableAfModes = listOf(FocusMode.OFF),
            minimumFocusDistance = 0.5f
        )

        assertEquals(FocusType.MANUAL_FOCUS, focus.type)
        assertTrue(focus.supportsManualFocus)
        assertFalse(focus.isFixedFocus)
    }

    @Test
    fun missingOrUnknownModesAreNotAssumedToBeFixedFocus() {
        val missing = FocusCapabilities(minimumFocusDistance = 0.0f)
        val unknown = FocusCapabilities(
            availableAfModes = listOf(FocusMode.UNKNOWN),
            minimumFocusDistance = 0.0f
        )

        assertEquals(FocusType.UNKNOWN, missing.type)
        assertEquals(FocusType.UNKNOWN, unknown.type)
        assertFalse(missing.isFixedFocus)
        assertFalse(unknown.isFixedFocus)
    }
}
