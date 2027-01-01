package com.astrocore.processing

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

internal data class TileRecord(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val offset: Long
)

internal data class CachedFrameTile(
    val record: TileRecord,
    val pixels: FloatArray
)

internal data class CachedRenderedTile(
    val record: TileRecord,
    val pixels: IntArray
)

/** Writes one frame's preprocessed tiles without retaining the full frame in memory. */
internal class FrameTileCacheWriter(
    private val file: File
) : Closeable {
    private val output = RandomAccessFile(file, "rw").also { it.setLength(0L) }
    private val records = mutableListOf<TileRecord>()
    private var closed = false

    fun write(x: Int, y: Int, width: Int, height: Int, pixels: FloatArray) {
        checkOpen()
        require(width > 0 && height > 0 && pixels.size == width * height * 3)
        val record = TileRecord(x, y, width, height, output.filePointer)
        output.writeInt(x)
        output.writeInt(y)
        output.writeInt(width)
        output.writeInt(height)
        for (value in pixels) output.writeFloat(value)
        records.add(record)
    }

    fun finish(): FrameTileCacheIndex {
        checkOpen()
        output.close()
        closed = true
        return FrameTileCacheIndex(file = file, records = records.toList())
    }

    override fun close() {
        if (!closed) {
            output.close()
            closed = true
        }
    }

    private fun checkOpen() {
        if (closed) throw IOException("Tile cache is closed")
    }
}

internal class FrameTileCacheIndex(
    val file: File,
    val records: List<TileRecord>
) {
    fun openReader(): FrameTileCacheReader = FrameTileCacheReader(this)
}

internal class FrameTileCacheReader internal constructor(
    private val index: FrameTileCacheIndex
) : Closeable {
    private val input = RandomAccessFile(index.file, "r")

    fun readTile(record: TileRecord): CachedFrameTile {
        input.seek(record.offset)
        val x = input.readInt()
        val y = input.readInt()
        val width = input.readInt()
        val height = input.readInt()
        if (x != record.x || y != record.y || width != record.width || height != record.height) {
            throw IOException("Frame tile cache header does not match its index")
        }
        val pixels = FloatArray(width * height * 3)
        for (indexInTile in pixels.indices) pixels[indexInTile] = input.readFloat()
        return CachedFrameTile(record, pixels)
    }

    override fun close() = input.close()
}

/** Writes packed ARGB tiles for streamed PNG and bounded-size JPEG export. */
internal class RenderedTileCacheWriter(
    private val file: File,
    private val tileSize: Int
) : Closeable {
    private val output = RandomAccessFile(file, "rw").also { it.setLength(0L) }
    private val records = mutableListOf<TileRecord>()
    private var closed = false

    fun write(x: Int, y: Int, width: Int, height: Int, pixels: IntArray) {
        checkOpen()
        require(width > 0 && height > 0 && pixels.size == width * height)
        val record = TileRecord(x, y, width, height, output.filePointer)
        output.writeInt(x)
        output.writeInt(y)
        output.writeInt(width)
        output.writeInt(height)
        for (value in pixels) output.writeInt(value)
        records.add(record)
    }

    fun finish(): RenderedTileCacheIndex {
        checkOpen()
        output.close()
        closed = true
        return RenderedTileCacheIndex(file, records.toList(), tileSize)
    }

    override fun close() {
        if (!closed) {
            output.close()
            closed = true
        }
    }

    private fun checkOpen() {
        if (closed) throw IOException("Rendered tile cache is closed")
    }
}

internal class RenderedTileCacheIndex(
    val file: File,
    val records: List<TileRecord>,
    val tileSize: Int
) {
    fun openReader(): RenderedTileCacheReader = RenderedTileCacheReader(this)
}

internal class RenderedTileCacheReader internal constructor(
    private val index: RenderedTileCacheIndex
) : Closeable {
    private val input = RandomAccessFile(index.file, "r")

    fun readTile(record: TileRecord): CachedRenderedTile {
        input.seek(record.offset)
        readHeader(record)
        val pixels = IntArray(record.width * record.height)
        for (indexInTile in pixels.indices) pixels[indexInTile] = input.readInt()
        return CachedRenderedTile(record, pixels)
    }

    /** Reads only one row, which keeps PNG encoding memory bounded by a tile row. */
    fun readTileRow(record: TileRecord, row: Int): IntArray {
        if (row !in 0 until record.height) throw IOException("Rendered tile row is outside the tile")
        input.seek(record.offset)
        readHeader(record)
        input.seek(input.filePointer + row.toLong() * record.width * 4L)
        val pixels = IntArray(record.width)
        for (indexInRow in pixels.indices) pixels[indexInRow] = input.readInt()
        return pixels
    }

    private fun readHeader(record: TileRecord) {
        val x = input.readInt()
        val y = input.readInt()
        val width = input.readInt()
        val height = input.readInt()
        if (x != record.x || y != record.y || width != record.width || height != record.height) {
            throw IOException("Rendered tile cache header does not match its index")
        }
    }

    override fun close() = input.close()
}
