package com.astrocore.processing

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PngWriterTest {
    @Test
    fun streamsValidRgbPngRows() {
        val output = ByteArrayOutputStream()
        PngWriter(output, 2, 2).use { png ->
            png.beginRow()
            png.writePixels(intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()))
            png.endRow()
            png.beginRow()
            png.writePixels(intArrayOf(0xFF0000FF.toInt(), 0xFFFFFFFF.toInt()))
            png.endRow()
            png.finish()
        }
        val bytes = output.toByteArray()
        assertArrayEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            bytes.copyOf(8)
        )
        var offset = 8
        var width = 0
        var height = 0
        val compressed = ByteArrayOutputStream()
        var sawEnd = false
        while (offset < bytes.size) {
            val length = readInt(bytes, offset)
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val dataStart = offset + 8
            when (type) {
                "IHDR" -> {
                    width = readInt(bytes, dataStart)
                    height = readInt(bytes, dataStart + 4)
                    assertEquals(8, bytes[dataStart + 8].toInt())
                    assertEquals(2, bytes[dataStart + 9].toInt())
                }
                "IDAT" -> compressed.write(bytes, dataStart, length)
                "IEND" -> sawEnd = true
            }
            offset = dataStart + length + 4
        }
        assertEquals(2, width)
        assertEquals(2, height)
        assertTrue(sawEnd)

        val inflater = Inflater()
        try {
            inflater.setInput(compressed.toByteArray())
            val raw = ByteArray(height * (1 + width * 3))
            var destination = 0
            while (destination < raw.size) {
                val count = inflater.inflate(raw, destination, raw.size - destination)
                if (count <= 0) break
                destination += count
            }
            assertEquals(raw.size, destination)
            assertArrayEquals(
                byteArrayOf(
                    0, 255.toByte(), 0, 0, 0, 255.toByte(),
                    0, 0, 0, 255.toByte(), 255.toByte(), 255.toByte(), 255.toByte()
                ),
                raw
            )
        } finally {
            inflater.end()
        }
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int
}
