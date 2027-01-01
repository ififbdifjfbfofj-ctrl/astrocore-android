package com.astrocore.processing

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DngDecoderTest {
    @Test
    fun decodesUnsignedSamplesAndMetadata() {
        val samples = ShortArray(16) { index ->
            when (index) {
                0 -> 1000
                1 -> 0x8000.toShort()
                2 -> 0xFFFF.toShort()
                else -> (index * 100).toShort()
            }
        }
        val decoded = decode(DngTestFixtures.createDng(samples = samples))
        assertEquals(8, decoded.width)
        assertEquals(8, decoded.height)
        assertEquals(16, decoded.metadata.bitsPerSample)
        assertEquals(0.0f, decoded.metadata.blackLevel, 0.0f)
        assertEquals(65535.0f, decoded.metadata.whiteLevel, 0.0f)
        assertEquals(listOf(0, 1, 1, 2), decoded.metadata.cfaPattern)
        assertEquals(10_000_000L, decoded.metadata.exposureTimeNanos ?: -1L)
        assertEquals(400, decoded.metadata.iso ?: -1)
        assertEquals("Test", decoded.metadata.make)
        assertEquals("Synthetic", decoded.metadata.model)
        assertEquals(listOf(1.0f, 1.0f, 1.0f), decoded.metadata.whiteBalance)
        assertEquals(samples[1].toInt() and 0xFFFF, decoded.samples[1].toInt() and 0xFFFF)
        assertEquals(0xFFFF, decoded.samples[2].toInt() and 0xFFFF)
    }

    @Test
    fun decodesBigEndianAndDefaultSamplesPerPixel() {
        val samples = shortArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val decoded = decode(
            DngTestFixtures.createDng(
                width = 4,
                height = 4,
                samples = samples,
                bigEndian = true,
                includeSamplesPerPixel = false
            )
        )
        assertTrue(samples.indices.all { decoded.samples[it] == samples[it] })
    }

    @Test
    fun cropsActiveAreaAndPreservesCfaOrigin() {
        val samples = ShortArray(16) { it.toShort() }
        val decoded = decode(
            DngTestFixtures.createDng(
                width = 4,
                height = 4,
                samples = samples,
                activeArea = intArrayOf(1, 1, 3, 3)
            )
        )
        assertEquals(2, decoded.width)
        assertEquals(2, decoded.height)
        assertEquals(1, decoded.metadata.cfaOriginX)
        assertEquals(1, decoded.metadata.cfaOriginY)
        assertTrue(intArrayOf(5, 6, 9, 10).indices.all { index ->
            decoded.samples[index] == samples[intArrayOf(5, 6, 9, 10)[index]]
        })
    }

    @Test
    fun readsCameraStyleBlackLevelPattern() {
        val decoded = decode(
            DngTestFixtures.createDng(
                width = 4,
                height = 4,
                samples = ShortArray(16) { 1000 },
                blackPattern = intArrayOf(100, 200, 300, 400)
            )
        )
        assertEquals(2, decoded.metadata.blackLevelPatternWidth)
        assertEquals(2, decoded.metadata.blackLevelPatternHeight)
        assertEquals(listOf(100.0f, 200.0f, 300.0f, 400.0f), decoded.metadata.blackLevels)
        assertEquals(250.0f, decoded.metadata.blackLevel, 0.0f)
    }

    @Test
    fun decodesPackBitsAndDeflateStrips() {
        listOf(32773, 8, 32946).forEach { compression ->
            val decoded = decode(
                DngTestFixtures.createDng(compression = compression)
            )
            assertEquals(64, decoded.samples.size)
            assertEquals(1000, decoded.samples[0].toInt() and 0xFFFF)
        }
    }

    @Test
    fun rejectsUnsupportedCompressionAndTruncation() {
        assertIOException(
            DngTestFixtures.createDng(compression = 6),
            "compression"
        )
        val valid = DngTestFixtures.createDng()
        assertIOException(valid.copyOf(valid.size - 1), "DNG")
    }

    @Test
    fun enforcesPixelBudget() {
        val file = File.createTempFile("astrocore-budget", ".dng")
        try {
            file.writeBytes(DngTestFixtures.createDng(width = 4, height = 4))
            try {
                DngDecoder(maxPixels = 3).decode(file)
                fail("Expected pixel budget rejection")
            } catch (expected: IOException) {
                assertTrue(expected.message.orEmpty().contains("pixel"))
            }
        } finally {
            file.delete()
        }
    }

    private fun decode(bytes: ByteArray): DecodedDng {
        val file = File.createTempFile("astrocore-decoder", ".dng")
        try {
            file.writeBytes(bytes)
            return DngDecoder().decode(file)
        } finally {
            file.delete()
        }
    }

    private fun assertIOException(bytes: ByteArray, messagePart: String) {
        try {
            decode(bytes)
            fail("Expected IOException containing $messagePart")
        } catch (expected: IOException) {
            assertTrue(
                "Unexpected error: ${expected.message}",
                expected.message.orEmpty().contains(messagePart, ignoreCase = true)
            )
        }
    }
}
