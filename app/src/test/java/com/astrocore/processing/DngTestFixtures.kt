package com.astrocore.processing

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

/** Minimal, valid single-sample CFA TIFF/DNG writer used only by JVM tests. */
internal object DngTestFixtures {
    private data class Entry(val tag: Int, val type: Int, val count: Int, val data: ByteArray)

    fun createDng(
        width: Int = 8,
        height: Int = 8,
        samples: ShortArray = ShortArray(width * height) { (it * 137 + 1000).toShort() },
        compression: Int = 1,
        bigEndian: Boolean = false,
        activeArea: IntArray? = null,
        includeSamplesPerPixel: Boolean = true,
        blackPattern: IntArray? = null
    ): ByteArray {
        require(samples.size == width * height)
        val blackValues = blackPattern ?: intArrayOf(0)
        val order = if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        fun short(value: Int): ByteArray = ByteBuffer.allocate(2).order(order)
            .putShort(value.toShort()).array()
        fun long(value: Long): ByteArray = ByteBuffer.allocate(4).order(order)
            .putInt(value.toInt()).array()
        fun longs(values: IntArray): ByteArray = ByteBuffer.allocate(values.size * 4).order(order)
            .apply { values.forEach { putInt(it) } }.array()
        fun rational(numerator: Int, denominator: Int): ByteArray = ByteBuffer.allocate(8).order(order)
            .putInt(numerator).putInt(denominator).array()
        fun rationals(values: List<Pair<Int, Int>>): ByteArray {
            val output = ByteArrayOutputStream()
            values.forEach { output.write(rational(it.first, it.second)) }
            return output.toByteArray()
        }
        fun ascii(value: String): ByteArray = (value + "\u0000").toByteArray(Charsets.US_ASCII)
        fun entry(tag: Int, type: Int, count: Int, data: ByteArray) = Entry(tag, type, count, data)

        val rawPixels = ByteBuffer.allocate(samples.size * 2).order(order)
            .apply { samples.forEach { putShort(it) } }.array()
        val encodedPixels = when (compression) {
            1 -> rawPixels
            32773 -> packBits(rawPixels)
            8, 32946 -> deflate(rawPixels)
            else -> rawPixels
        }
        val entries = mutableListOf(
            entry(256, 4, 1, long(width.toLong())),
            entry(257, 4, 1, long(height.toLong())),
            entry(258, 3, 1, short(16)),
            entry(259, 3, 1, short(compression)),
            entry(262, 3, 1, short(32803)),
            entry(273, 4, 1, long(0L)),
            entry(278, 4, 1, long(height.toLong())),
            entry(279, 4, 1, long(encodedPixels.size.toLong())),
            entry(284, 3, 1, short(1)),
            entry(33421, 3, 2, short(2) + short(2)),
            entry(33422, 1, 4, byteArrayOf(0, 1, 1, 2)),
            entry(33434, 5, 1, rational(1, 100)),
            entry(34855, 3, 1, short(400)),
            entry(50706, 1, 4, byteArrayOf(1, 4, 0, 0)),
            entry(
                50714,
                if (blackValues.size == 1) 3 else 5,
                blackValues.size,
                if (blackValues.size == 1) short(blackValues[0]) else
                    rationals(blackValues.map { it to 1 })
            ),
            entry(50717, 3, 1, short(65535)),
            entry(50728, 5, 3, rationals(listOf(1 to 1, 1 to 1, 1 to 1))),
            entry(50829, 4, 4, longs(activeArea ?: intArrayOf(0, 0, height, width))),
            entry(271, 2, ascii("Test").size, ascii("Test")),
            entry(272, 2, ascii("Synthetic").size, ascii("Synthetic"))
        )
        if (blackValues.size > 1) {
            entries.add(entry(50713, 3, 2, short(2) + short(2)))
        }
        if (includeSamplesPerPixel) entries.add(entry(277, 3, 1, short(1)))
        val sorted = entries.sortedBy { it.tag }
        val pixelOffset = layout(sorted).second
        val finalEntries = sorted.map { item ->
            if (item.tag == 273) item.copy(data = long(pixelOffset)) else item
        }
        return assemble(finalEntries, encodedPixels, bigEndian)
    }

    /** Returns external-data size and the resulting pixel offset. */
    private fun layout(entries: List<Entry>): Pair<Int, Long> {
        var offset = 8L + 2L + entries.size * 12L + 4L
        var externalBytes = 0
        entries.forEach { entry ->
            if (entry.data.size > 4) {
                externalBytes += entry.data.size
                offset += entry.data.size
            }
        }
        return externalBytes to offset
    }

    private fun assemble(entries: List<Entry>, pixels: ByteArray, bigEndian: Boolean): ByteArray {
        val order = if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val output = ByteArrayOutputStream()
        fun short(value: Int) {
            val bytes = ByteBuffer.allocate(2).order(order).putShort(value.toShort()).array()
            output.write(bytes)
        }
        fun long(value: Long) {
            val bytes = ByteBuffer.allocate(4).order(order).putInt(value.toInt()).array()
            output.write(bytes)
        }
        output.write(if (bigEndian) 'M'.code else 'I'.code)
        output.write(if (bigEndian) 'M'.code else 'I'.code)
        short(42)
        long(8L)
        short(entries.size)
        val externalOffsets = mutableMapOf<Int, Long>()
        var nextExternal = 8L + 2L + entries.size * 12L + 4L
        entries.forEach { entry ->
            if (entry.data.size > 4) {
                externalOffsets[entry.tag] = nextExternal
                nextExternal += entry.data.size
            }
        }
        entries.forEach { entry ->
            short(entry.tag)
            short(entry.type)
            long(entry.count.toLong())
            if (entry.data.size <= 4) {
                output.write(entry.data)
                repeat(4 - entry.data.size) { output.write(0) }
            } else {
                long(externalOffsets.getValue(entry.tag))
            }
        }
        long(0L)
        entries.forEach { entry ->
            if (entry.data.size > 4) output.write(entry.data)
        }
        check(output.size().toLong() == nextExternal)
        output.write(pixels)
        return output.toByteArray()
    }

    private fun packBits(input: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        var offset = 0
        while (offset < input.size) {
            val count = minOf(128, input.size - offset)
            output.write(count - 1)
            output.write(input, offset, count)
            offset += count
        }
        return output.toByteArray()
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater()
        try {
            deflater.setInput(input)
            deflater.finish()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(256)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        } finally {
            deflater.end()
        }
    }
}
