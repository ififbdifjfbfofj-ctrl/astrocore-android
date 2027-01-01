package com.astrocore.processing

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

private fun ByteArray.chunks(chunkSize: Int): List<ByteArray> {
    require(chunkSize > 0)
    return indices.step(chunkSize).map { start ->
        copyOfRange(start, minOf(start + chunkSize, size))
    }
}

/** Metadata needed by the raw preprocessing and export stages. */
data class DngMetadata(
    val width: Int,
    val height: Int,
    val bitsPerSample: Int,
    val blackLevel: Float,
    val whiteLevel: Float,
    val cfaPatternWidth: Int,
    val cfaPatternHeight: Int,
    val cfaPattern: List<Int>,
    val cfaOriginX: Int,
    val cfaOriginY: Int,
    val orientation: Int,
    val exposureTimeNanos: Long?,
    val iso: Int?,
    val dateTime: String?,
    val make: String?,
    val model: String?,
    val whiteBalance: List<Float>,
    val blackLevelPatternWidth: Int = 1,
    val blackLevelPatternHeight: Int = 1,
    val blackLevels: List<Float> = emptyList()
)

data class DecodedDng(
    val width: Int,
    val height: Int,
    /** Unsigned 16-bit samples stored in the bits of each Short. */
    val samples: ShortArray,
    val metadata: DngMetadata
)

/**
 * Small, bounded TIFF/DNG reader for the RAW_SENSOR DNGs produced by Camera2.
 *
 * It deliberately supports one-sample, 16-bit CFA images with strip offsets.
 * Uncompressed, PackBits, and Deflate strips are decoded. Other compression,
 * tiled images, predictors, and non-CFA photometric interpretations fail with
 * an IOException instead of being relabeled or silently decoded incorrectly.
 */
class DngDecoder(
    private val maxPixels: Int = 24_000_000,
    private val maxFileBytes: Long = 512L * 1024L * 1024L
) {
    init {
        require(maxPixels in 1..24_000_000) { "maxPixels must be between 1 and 24,000,000" }
        require(maxFileBytes in 8L..(512L * 1024L * 1024L)) { "Invalid DNG file-size limit" }
    }

    fun decode(file: File): DecodedDng {
        if (!file.isFile || !file.canRead()) {
            throw IOException("DNG file is not readable: ${file.absolutePath}")
        }
        val fileLength = file.length()
        if (fileLength < 8L || fileLength > maxFileBytes) {
            throw IOException("DNG file size is outside the supported limit")
        }
        RandomAccessFile(file, "r").use { input ->
            val reader = TiffReader(input, fileLength)
            val rootOffset = reader.readHeader()
            val ifds = reader.readIfds(rootOffset)
            val rawIfd = ifds.firstOrNull { ifd ->
                val photometric = ifd.entries[PHOTOMETRIC_INTERPRETATION]
                    ?.longValues(reader)?.firstOrNull()
                // TIFF defines SamplesPerPixel's default as one.
                val samples = ifd.entries[SAMPLES_PER_PIXEL]
                    ?.longValues(reader)?.firstOrNull() ?: 1L
                photometric == 32803L && samples == 1L
            } ?: throw IOException("No single-sample CFA RAW image was found in the DNG")

            val width = rawIfd.entries[IMAGE_WIDTH]?.longValues(reader)?.firstOrNull()?.toIntExact()
                ?: throw IOException("DNG is missing ImageWidth")
            val height = rawIfd.entries[IMAGE_LENGTH]?.longValues(reader)?.firstOrNull()?.toIntExact()
                ?: throw IOException("DNG is missing ImageLength")
            if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > maxPixels) {
                throw IOException("DNG dimensions exceed the configured pixel limit")
            }
            val bits = rawIfd.entries[BITS_PER_SAMPLE]?.longValues(reader)?.firstOrNull()?.toInt()
                ?: throw IOException("DNG is missing BitsPerSample")
            if (bits != 16) {
                throw IOException("Only 16-bit CFA DNG samples are supported; found $bits bits")
            }
            val sampleFormat = rawIfd.entries[SAMPLE_FORMAT]
                ?.longValues(reader)?.firstOrNull() ?: 1L
            if (sampleFormat != 1L) {
                throw IOException("Only unsigned DNG samples are supported")
            }
            val fillOrder = rawIfd.entries[FILL_ORDER]
                ?.longValues(reader)?.firstOrNull() ?: 1L
            if (fillOrder != 1L) {
                throw IOException("Reversed DNG bit fill order is not supported")
            }
            val compression = rawIfd.entries[COMPRESSION]?.longValues(reader)?.firstOrNull() ?: 1L
            if (compression !in SUPPORTED_COMPRESSIONS) {
                throw IOException("Unsupported DNG compression: $compression")
            }
            val planarConfiguration = rawIfd.entries[PLANAR_CONFIGURATION]
                ?.longValues(reader)?.firstOrNull()
            if (planarConfiguration != null && planarConfiguration != 1L) {
                throw IOException("Planar DNG images are not supported")
            }
            val predictor = rawIfd.entries[PREDICTOR]
                ?.longValues(reader)?.firstOrNull()
            if (predictor != null && predictor != 1L) {
                throw IOException("DNG predictors are not supported")
            }
            if (rawIfd.entries.containsKey(TILE_WIDTH) || rawIfd.entries.containsKey(TILE_LENGTH)) {
                throw IOException("Tiled DNG images are not supported; strip-based DNG is required")
            }

            val patternDimensions = rawIfd.entries[CFA_REPEAT_PATTERN_DIM]
                ?.longValues(reader)?.takeIf { it.size >= 2 }
                ?: throw IOException("DNG is missing CFARepeatPatternDim")
            val patternHeight = patternDimensions[0].toIntExact()
            val patternWidth = patternDimensions[1].toIntExact()
            if (patternWidth <= 0 || patternHeight <= 0 ||
                patternWidth.toLong() * patternHeight.toLong() > 256L
            ) {
                throw IOException("DNG CFA pattern dimensions are invalid or too large")
            }
            val pattern = rawIfd.entries[CFA_PATTERN]?.longValues(reader)
                ?.takeIf { it.size.toLong() == patternWidth.toLong() * patternHeight.toLong() }
                ?.map { it.toInt() }
                ?: throw IOException("DNG is missing a valid CFAPattern")
            if (pattern.any { it !in 0..2 }) {
                throw IOException("DNG contains an invalid CFA pattern")
            }

            val activeArea = rawIfd.entries[ACTIVE_AREA]?.longValues(reader)?.takeIf { it.size >= 4 }
            val crop = activeArea?.let { values ->
                val top = values[0].toIntExact()
                val left = values[1].toIntExact()
                val bottom = values[2].toIntExact()
                val right = values[3].toIntExact()
                if (top < 0 || left < 0 || bottom <= top || right <= left ||
                    bottom > height || right > width
                ) {
                    throw IOException("DNG ActiveArea is outside the image")
                }
                Crop(top, left, bottom, right)
            } ?: Crop(0, 0, height, width)
            val outputWidth = crop.right - crop.left
            val outputHeight = crop.bottom - crop.top
            if (outputWidth.toLong() * outputHeight.toLong() > maxPixels) {
                throw IOException("Cropped DNG dimensions exceed the configured pixel limit")
            }

            val blackCalibration = readBlackCalibration(rawIfd, ifds, reader)
            val blackLevel = blackCalibration.representative
            val whiteLevel = scalarLevel(
                metadataValues(rawIfd, ifds, WHITE_LEVEL, reader),
                ((1 shl bits) - 1).toFloat(),
                "white"
            )
            if (!whiteLevel.isFinite() || !blackLevel.isFinite() || whiteLevel <= blackLevel ||
                blackCalibration.values.any { it >= whiteLevel }
            ) {
                throw IOException("DNG black/white levels are invalid")
            }
            val exposureNanos = metadataNumber(rawIfd, ifds, EXPOSURE_TIME, reader, null)?.let { seconds ->
                if (!seconds.isFinite() || seconds <= 0.0) null else (seconds * 1_000_000_000.0).toLong()
            }
            val iso = metadataNumber(rawIfd, ifds, ISO_SPEED, reader, null)?.toInt()
            val orientation = metadataNumber(rawIfd, ifds, ORIENTATION, reader, 1.0f)?.toInt() ?: 1
            if (orientation != 1) {
                throw IOException("Only top-left DNG orientation is supported; normalize orientation before processing")
            }
            val whiteBalance = readWhiteBalance(rawIfd, ifds, reader)
            val metadata = DngMetadata(
                width = outputWidth,
                height = outputHeight,
                bitsPerSample = bits,
                blackLevel = blackLevel,
                whiteLevel = whiteLevel,
                cfaPatternWidth = patternWidth,
                cfaPatternHeight = patternHeight,
                cfaPattern = pattern,
                cfaOriginX = crop.left,
                cfaOriginY = crop.top,
                orientation = orientation,
                exposureTimeNanos = exposureNanos,
                iso = iso,
                dateTime = metadataString(rawIfd, ifds, DATE_TIME, reader),
                make = metadataString(rawIfd, ifds, MAKE, reader),
                model = metadataString(rawIfd, ifds, MODEL, reader) ?:
                    metadataString(rawIfd, ifds, UNIQUE_CAMERA_MODEL, reader),
                whiteBalance = whiteBalance,
                blackLevelPatternWidth = blackCalibration.width,
                blackLevelPatternHeight = blackCalibration.height,
                blackLevels = blackCalibration.values
            )
            val samples = decodeStrips(reader, rawIfd, width, height, crop, compression.toInt())
            return DecodedDng(outputWidth, outputHeight, samples, metadata)
        }
    }

    private fun decodeStrips(
        reader: TiffReader,
        ifd: Ifd,
        width: Int,
        height: Int,
        crop: Crop,
        compression: Int
    ): ShortArray {
        val offsets = ifd.entries[STRIP_OFFSETS]?.longValues(reader)
            ?: throw IOException("DNG is missing StripOffsets")
        val counts = ifd.entries[STRIP_BYTE_COUNTS]?.longValues(reader)
            ?: throw IOException("DNG is missing StripByteCounts")
        val rowsPerStrip = ifd.entries[ROWS_PER_STRIP]?.longValues(reader)?.firstOrNull() ?: height.toLong()
        if (rowsPerStrip <= 0L || rowsPerStrip > Int.MAX_VALUE) {
            throw IOException("DNG RowsPerStrip is invalid")
        }
        val expectedStripCount = (height.toLong() + rowsPerStrip - 1L) / rowsPerStrip
        if (expectedStripCount <= 0L || expectedStripCount > 1_000_000L) {
            throw IOException("DNG has an unreasonable number of strips")
        }
        val expectedStrips = expectedStripCount.toInt()
        if (offsets.size < expectedStrips || counts.size < expectedStrips) {
            throw IOException("DNG strip tables are incomplete")
        }
        val outputWidth = crop.right - crop.left
        val outputHeight = crop.bottom - crop.top
        val output = ShortArray(outputWidth * outputHeight)
        val rowBytes = width.toLong() * 2L
        var outputRow = 0
        for (stripIndex in 0 until expectedStrips) {
            val firstRow = stripIndex * rowsPerStrip.toInt()
            val rows = minOf(rowsPerStrip.toInt(), height - firstRow)
            val expectedBytesLong = rows.toLong() * rowBytes
            if (expectedBytesLong <= 0L || expectedBytesLong > maxPixels.toLong() * 2L ||
                expectedBytesLong > Int.MAX_VALUE
            ) {
                throw IOException("DNG strip is too large")
            }
            val expectedBytes = expectedBytesLong.toInt()
            val offset = offsets[stripIndex]
            val count = counts[stripIndex]
            if (offset < 0L || count < 0L || offset > reader.length || count > reader.length - offset) {
                throw IOException("DNG strip points outside the file")
            }
            val decoded = when (compression) {
                1 -> {
                    if (count < expectedBytesLong) {
                        throw IOException("DNG uncompressed strip is shorter than expected")
                    }
                    reader.readBytes(offset, expectedBytesLong)
                }
                32773 -> decodePackBits(reader.readBytes(offset, count), expectedBytes)
                8, 32946 -> decodeDeflate(reader.readBytes(offset, count), expectedBytes)
                else -> throw IOException("Unsupported DNG compression: $compression")
            }
            if (decoded.size < expectedBytes) {
                throw IOException("DNG strip decoded to fewer bytes than expected")
            }
            for (row in 0 until rows) {
                val sensorY = firstRow + row
                if (sensorY < crop.top || sensorY >= crop.bottom) continue
                val rowStart = row * rowBytes
                for (x in crop.left until crop.right) {
                    val byteIndex = (rowStart + x.toLong() * 2L).toInt()
                    val value = reader.u16(decoded, byteIndex)
                    output[(outputRow * outputWidth) + (x - crop.left)] = value.toShort()
                }
                outputRow++
            }
        }
        if (outputRow != outputHeight) {
            throw IOException("DNG strips did not cover the complete active area")
        }
        return output
    }

    private fun decodePackBits(input: ByteArray, expectedSize: Int): ByteArray {
        val output = ByteArray(expectedSize)
        var source = 0
        var destination = 0
        while (source < input.size && destination < expectedSize) {
            val control = input[source++].toInt()
            when {
                control in 0..127 -> {
                    val count = control + 1
                    if (source + count > input.size || destination + count > expectedSize) {
                        throw IOException("Invalid PackBits literal run")
                    }
                    input.copyInto(output, destination, source, source + count)
                    source += count
                    destination += count
                }
                control in -127..-1 -> {
                    val count = 1 - control
                    if (source >= input.size || destination + count > expectedSize) {
                        throw IOException("Invalid PackBits repeat run")
                    }
                    val value = input[source++]
                    repeat(count) {
                        output[destination++] = value
                    }
                }
                else -> { // -128 is a no-op.
                }
            }
        }
        if (destination != expectedSize) {
            throw IOException("PackBits strip ended before the expected pixel data")
        }
        return output
    }

    private fun decodeDeflate(input: ByteArray, expectedSize: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(input)
            val output = ByteArray(expectedSize)
            var offset = 0
            while (offset < expectedSize) {
                val count = inflater.inflate(output, offset, expectedSize - offset)
                if (count > 0) {
                    offset += count
                } else if (inflater.finished() || inflater.needsDictionary() || inflater.needsInput()) {
                    throw IOException("Deflate strip ended before the expected pixel data")
                }
            }
            return output
        } catch (error: java.util.zip.DataFormatException) {
            throw IOException("Invalid Deflate strip in DNG", error)
        } finally {
            inflater.end()
        }
    }

    private fun readWhiteBalance(rawIfd: Ifd, ifds: List<Ifd>, reader: TiffReader): List<Float> {
        val neutral = rawIfd.entries[AS_SHOT_NEUTRAL]?.doubleValues(reader)
            ?: ifds.firstNotNullOfOrNull { it.entries[AS_SHOT_NEUTRAL]?.doubleValues(reader) }
            ?: return listOf(1.0f, 1.0f, 1.0f)
        if (neutral.size < 3 || neutral.take(3).any { !it.isFinite() || it <= 0.0 }) {
            return listOf(1.0f, 1.0f, 1.0f)
        }
        // AsShotNeutral describes the camera RGB to neutral transform. Convert
        // it to multiplicative gains and normalize green to one.
        val gains = FloatArray(3) { channel ->
            (neutral[1] / neutral[channel]).toFloat()
        }
        return gains.toList()
    }

    private data class BlackCalibration(
        val representative: Float,
        val width: Int,
        val height: Int,
        val values: List<Float>
    )

    private fun readBlackCalibration(
        rawIfd: Ifd,
        ifds: List<Ifd>,
        reader: TiffReader
    ): BlackCalibration {
        val numericValues = metadataValues(rawIfd, ifds, BLACK_LEVEL, reader)
        if (numericValues.isEmpty()) {
            return BlackCalibration(0.0f, 1, 1, listOf(0.0f))
        }
        if (numericValues.any { !it.isFinite() }) {
            throw IOException("DNG black level is not finite")
        }
        val repeat = rawIfd.entries[BLACK_LEVEL_REPEAT_DIM]
            ?.longValues(reader)?.takeIf { it.size >= 2 }
        val height: Int
        val width: Int
        if (repeat == null) {
            if (numericValues.size != 1) {
                throw IOException("DNG BlackLevelRepeatDim is required for a black-level pattern")
            }
            width = 1
            height = 1
        } else {
            height = repeat[0].toIntExact()
            width = repeat[1].toIntExact()
        }
        if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > 256L ||
            width.toLong() * height.toLong() != numericValues.size.toLong()
        ) {
            throw IOException("DNG black-level pattern dimensions are invalid")
        }
        val values = numericValues.map { it.toFloat() }
        val representative = (numericValues.sum() / numericValues.size).toFloat()
        return BlackCalibration(representative, width, height, values)
    }

    private fun metadataValues(
        rawIfd: Ifd,
        ifds: List<Ifd>,
        tag: Int,
        reader: TiffReader
    ): List<Double> = rawIfd.entries[tag]?.doubleValues(reader)
        ?: ifds.firstNotNullOfOrNull { it.entries[tag]?.doubleValues(reader) }
        ?: emptyList()

    private fun scalarLevel(values: List<Double>, default: Float, label: String): Float {
        if (values.isEmpty()) return default
        if (values.any { !it.isFinite() }) {
            throw IOException("DNG $label level is not finite")
        }
        val first = values.first()
        if (values.any { it != first }) {
            throw IOException("Per-channel DNG $label levels are not supported")
        }
        return first.toFloat()
    }

    private fun metadataNumber(
        rawIfd: Ifd,
        ifds: List<Ifd>,
        tag: Int,
        reader: TiffReader,
        default: Float?
    ): Float? {
        val entry = rawIfd.entries[tag] ?: ifds.firstNotNullOfOrNull { it.entries[tag] } ?: return default
        return entry.doubleValues(reader).firstOrNull()?.toFloat() ?: default
    }

    private fun metadataString(rawIfd: Ifd, ifds: List<Ifd>, tag: Int, reader: TiffReader): String? {
        val entry = rawIfd.entries[tag] ?: ifds.firstNotNullOfOrNull { it.entries[tag] } ?: return null
        return entry.stringValue(reader).trim('\u0000', ' ', '\t', '\r', '\n').ifEmpty { null }
    }

    private data class Crop(val top: Int, val left: Int, val bottom: Int, val right: Int)

    private class Ifd(val entries: Map<Int, TiffEntry>, val nextOffset: Long)

    private class TiffEntry(val type: Int, val count: Long, val data: ByteArray) {
        fun longValues(reader: TiffReader): List<Long> = when (type) {
            TYPE_BYTE, TYPE_UNDEFINED -> data.map { (it.toInt() and 0xFF).toLong() }
            TYPE_SHORT -> data.chunks(2).map { reader.u16(it, 0).toLong() }
            TYPE_LONG -> data.chunks(4).map { reader.u32(it, 0) }
            TYPE_SBYTE -> data.map { it.toLong() }
            TYPE_SSHORT -> data.chunks(2).map { reader.i16(it, 0).toLong() }
            TYPE_SLONG -> data.chunks(4).map { reader.i32(it, 0).toLong() }
            else -> throw IOException("TIFF tag contains a non-integer value type $type")
        }

        fun doubleValues(reader: TiffReader): List<Double> = when (type) {
            TYPE_RATIONAL -> data.chunks(8).map { chunk ->
                val numerator = reader.u32(chunk, 0)
                val denominator = reader.u32(chunk, 4)
                if (denominator == 0L) Double.NaN else numerator.toDouble() / denominator.toDouble()
            }
            TYPE_SRATIONAL -> data.chunks(8).map { chunk ->
                val numerator = reader.i32(chunk, 0)
                val denominator = reader.i32(chunk, 4)
                if (denominator == 0) Double.NaN else numerator.toDouble() / denominator.toDouble()
            }
            TYPE_FLOAT -> data.chunks(4).map { chunk ->
                ByteBuffer.wrap(chunk).order(reader.order).float.toDouble()
            }
            TYPE_DOUBLE -> data.chunks(8).map { chunk ->
                ByteBuffer.wrap(chunk).order(reader.order).double
            }
            else -> longValues(reader).map { it.toDouble() }
        }

        fun stringValue(reader: TiffReader): String {
            if (type != TYPE_ASCII) return ""
            return String(data, Charsets.US_ASCII)
        }
    }

    private class TiffReader(private val input: RandomAccessFile, val length: Long) {
        var order: ByteOrder = ByteOrder.LITTLE_ENDIAN
            private set
        private val littleEndian: Boolean
            get() = order == ByteOrder.LITTLE_ENDIAN

        fun readHeader(): Long {
            input.seek(0)
            val header = readBytes(0, 8)
            littleEndianHeader = when (String(header, 0, 2, Charsets.US_ASCII)) {
                "II" -> true
                "MM" -> false
                else -> throw IOException("Not a TIFF/DNG file")
            }
            order = if (littleEndianHeader) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            if (u16(header, 2) != 42) throw IOException("Unsupported TIFF header")
            return u32(header, 4)
        }

        private var littleEndianHeader = true

        fun readIfds(rootOffset: Long): List<Ifd> {
            val result = mutableListOf<Ifd>()
            val pending = ArrayDeque<Long>()
            val visited = mutableSetOf<Long>()
            pending.add(rootOffset)
            while (pending.isNotEmpty() && result.size < 32) {
                val offset = pending.removeFirst()
                if (offset == 0L || !visited.add(offset)) continue
                if (offset < 8L || offset + 2L > length) throw IOException("Invalid TIFF IFD offset")
                input.seek(offset)
                val count = u16(readBytes(offset, 2), 0)
                if (count > 4096) throw IOException("TIFF IFD has too many entries")
                val entries = mutableMapOf<Int, TiffEntry>()
                for (index in 0 until count) {
                    val entryOffset = offset + 2L + index * 12L
                    val entryBytes = readBytes(entryOffset, 12)
                    val tag = u16(entryBytes, 0)
                    val type = u16(entryBytes, 2)
                    val valueCount = u32(entryBytes, 4)
                    val typeSize = typeSize(type) ?: throw IOException("Unsupported TIFF field type $type")
                    val byteCount = typeSize.toLong() * valueCount
                    if (byteCount < 0L || byteCount > length || byteCount > 16L * 1024L * 1024L) {
                        throw IOException("TIFF tag $tag is too large")
                    }
                    val data = if (byteCount <= 4L) {
                        entryBytes.copyOfRange(8, 8 + byteCount.toInt())
                    } else {
                        val valueOffset = u32(entryBytes, 8)
                        if (valueOffset < 8L || valueOffset + byteCount > length) {
                            throw IOException("TIFF tag $tag points outside the file")
                        }
                        readBytes(valueOffset, byteCount)
                    }
                    entries[tag] = TiffEntry(type, valueCount, data)
                }
                val nextOffset = u32(readBytes(offset + 2L + count * 12L, 4), 0)
                val ifd = Ifd(entries, nextOffset)
                result.add(ifd)
                if (nextOffset != 0L) pending.add(nextOffset)
                entries[SUB_IFDS]?.longValues(this)?.forEach { pending.add(it) }
                entries[EXIF_IFD]?.longValues(this)?.forEach { pending.add(it) }
            }
            if (result.isEmpty()) throw IOException("DNG contains no readable IFD")
            return result
        }

        fun readBytes(offset: Long, count: Long): ByteArray {
            if (offset < 0L || count < 0L || offset + count > length || count > Int.MAX_VALUE) {
                throw IOException("Unexpected end of DNG file")
            }
            val bytes = ByteArray(count.toInt())
            input.seek(offset)
            try {
                input.readFully(bytes)
            } catch (error: EOFException) {
                throw IOException("Unexpected end of DNG file", error)
            }
            return bytes
        }

        fun u16(bytes: ByteArray, offset: Int): Int {
            if (offset < 0 || offset + 2 > bytes.size) throw IOException("Truncated TIFF value")
            return if (littleEndian) {
                (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
            } else {
                ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
            }
        }

        fun i16(bytes: ByteArray, offset: Int): Short = u16(bytes, offset).toShort()

        fun u32(bytes: ByteArray, offset: Int): Long {
            if (offset < 0 || offset + 4 > bytes.size) throw IOException("Truncated TIFF value")
            return if (littleEndian) {
                (bytes[offset].toLong() and 0xFF) or
                    ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
                    ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
                    ((bytes[offset + 3].toLong() and 0xFF) shl 24)
            } else {
                ((bytes[offset].toLong() and 0xFF) shl 24) or
                    ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
                    ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
                    (bytes[offset + 3].toLong() and 0xFF)
            }
        }

        fun i32(bytes: ByteArray, offset: Int): Int = u32(bytes, offset).toInt()

        private fun typeSize(type: Int): Int? = when (type) {
            TYPE_BYTE, TYPE_ASCII, TYPE_SBYTE, TYPE_UNDEFINED -> 1
            TYPE_SHORT, TYPE_SSHORT -> 2
            TYPE_LONG, TYPE_SLONG, TYPE_FLOAT -> 4
            TYPE_RATIONAL, TYPE_SRATIONAL, TYPE_DOUBLE -> 8
            else -> null
        }
    }

    private fun Long.toIntExact(): Int {
        if (this < Int.MIN_VALUE.toLong() || this > Int.MAX_VALUE.toLong()) {
            throw IOException("TIFF integer does not fit in a 32-bit value")
        }
        return toInt()
    }

    private companion object {
        const val IMAGE_WIDTH = 256
        const val IMAGE_LENGTH = 257
        const val BITS_PER_SAMPLE = 258
        const val FILL_ORDER = 266
        const val SAMPLE_FORMAT = 339
        const val COMPRESSION = 259
        const val PHOTOMETRIC_INTERPRETATION = 262
        const val STRIP_OFFSETS = 273
        const val ORIENTATION = 274
        const val SAMPLES_PER_PIXEL = 277
        const val ROWS_PER_STRIP = 278
        const val STRIP_BYTE_COUNTS = 279
        const val PLANAR_CONFIGURATION = 284
        const val PREDICTOR = 317
        const val TILE_WIDTH = 322
        const val TILE_LENGTH = 323
        const val SUB_IFDS = 330
        const val EXIF_IFD = 34665
        const val CFA_REPEAT_PATTERN_DIM = 33421
        const val CFA_PATTERN = 33422
        const val DATE_TIME = 306
        const val MAKE = 271
        const val MODEL = 272
        const val EXPOSURE_TIME = 33434
        const val ISO_SPEED = 34855
        const val BLACK_LEVEL_REPEAT_DIM = 50713
        const val BLACK_LEVEL = 50714
        const val WHITE_LEVEL = 50717
        const val ACTIVE_AREA = 50829
        const val AS_SHOT_NEUTRAL = 50728
        const val UNIQUE_CAMERA_MODEL = 50708

        const val TYPE_BYTE = 1
        const val TYPE_ASCII = 2
        const val TYPE_SHORT = 3
        const val TYPE_LONG = 4
        const val TYPE_RATIONAL = 5
        const val TYPE_SBYTE = 6
        const val TYPE_UNDEFINED = 7
        const val TYPE_SSHORT = 8
        const val TYPE_SLONG = 9
        const val TYPE_SRATIONAL = 10
        const val TYPE_FLOAT = 11
        const val TYPE_DOUBLE = 12

        val SUPPORTED_COMPRESSIONS = setOf(1L, 8L, 32946L, 32773L)
    }
}
