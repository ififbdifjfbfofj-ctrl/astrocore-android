package com.astrocore.processing

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Streaming, non-interlaced 8-bit RGB PNG writer. Call beginRow/writePixels/endRow
 * for rows in top-to-bottom order. No full-image bitmap is required.
 */
internal class PngWriter(
    output: OutputStream,
    private val width: Int,
    private val height: Int
) : Closeable {
    private val output = BufferedOutputStream(output)
    private val deflater = Deflater()
    private val compressedBuffer = ByteArray(32 * 1024)
    private var rowOpen = false
    private var finished = false
    private var wroteIdat = false

    init {
        require(width > 0 && height > 0) { "PNG dimensions must be positive" }
        output.write(PNG_SIGNATURE)
        val header = ByteArray(13)
        putInt(header, 0, width)
        putInt(header, 4, height)
        header[8] = 8 // bit depth
        header[9] = 2 // truecolor RGB
        header[10] = 0 // deflate
        header[11] = 0 // adaptive filtering (we explicitly use filter 0)
        header[12] = 0 // no interlace
        writeChunk(IHDR, header, 0, header.size)
    }

    fun beginRow() {
        checkOpen()
        if (rowOpen) throw IOException("Previous PNG row was not ended")
        rowOpen = true
        deflate(byteArrayOf(0), 0, 1) // PNG filter type None
    }

    fun writePixels(pixels: IntArray) {
        checkOpen()
        if (!rowOpen) throw IOException("PNG row has not been started")
        val rgb = ByteArray(pixels.size * 3)
        var destination = 0
        for (pixel in pixels) {
            rgb[destination++] = ((pixel ushr 16) and 0xFF).toByte()
            rgb[destination++] = ((pixel ushr 8) and 0xFF).toByte()
            rgb[destination++] = (pixel and 0xFF).toByte()
        }
        deflate(rgb, 0, rgb.size)
    }

    fun endRow() {
        checkOpen()
        if (!rowOpen) throw IOException("PNG row has not been started")
        rowOpen = false
    }

    fun finish() {
        checkOpen()
        if (finished) return
        if (rowOpen) throw IOException("Cannot finish PNG with an open row")
        deflater.finish()
        while (!deflater.finished()) {
            val count = deflater.deflate(compressedBuffer)
            if (count > 0) {
                writeIdat(compressedBuffer, count)
            } else if (!deflater.finished()) {
                throw IOException("PNG compressor made no progress")
            }
        }
        if (!wroteIdat) writeChunk(IDAT, ByteArray(0), 0, 0)
        writeChunk(IEND, ByteArray(0), 0, 0)
        output.flush()
        finished = true
    }

    override fun close() {
        if (!finished) {
            try {
                finish()
            } finally {
                deflater.end()
                output.close()
            }
        } else {
            deflater.end()
            output.close()
        }
    }

    private fun deflate(input: ByteArray, offset: Int, length: Int) {
        deflater.setInput(input, offset, length)
        while (!deflater.needsInput()) {
            val count = deflater.deflate(compressedBuffer)
            if (count > 0) {
                writeIdat(compressedBuffer, count)
            } else if (!deflater.finished()) {
                throw IOException("PNG compressor made no progress")
            }
        }
    }

    private fun writeIdat(data: ByteArray, count: Int) {
        writeChunk(IDAT, data, 0, count)
        wroteIdat = true
    }

    private fun writeChunk(type: String, data: ByteArray, offset: Int, length: Int) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        writeInt(length)
        output.write(typeBytes)
        output.write(data, offset, length)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data, offset, length)
        writeInt(crc.value.toInt())
    }

    private fun writeInt(value: Int) {
        output.write((value ushr 24) and 0xFF)
        output.write((value ushr 16) and 0xFF)
        output.write((value ushr 8) and 0xFF)
        output.write(value and 0xFF)
    }

    private fun checkOpen() {
        if (finished) throw IOException("PNG writer is finished")
    }

    private companion object {
        val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        const val IHDR = "IHDR"
        const val IDAT = "IDAT"
        const val IEND = "IEND"

        fun putInt(target: ByteArray, offset: Int, value: Int) {
            target[offset] = ((value ushr 24) and 0xFF).toByte()
            target[offset + 1] = ((value ushr 16) and 0xFF).toByte()
            target[offset + 2] = ((value ushr 8) and 0xFF).toByte()
            target[offset + 3] = (value and 0xFF).toByte()
        }
    }
}
