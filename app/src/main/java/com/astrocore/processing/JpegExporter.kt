package com.astrocore.processing

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

internal interface JpegExporter {
    fun export(
        cache: RenderedTileCacheIndex,
        fullWidth: Int,
        fullHeight: Int,
        tileSize: Int,
        output: File,
        maxPixels: Int
    )
}

/** Android bitmap encoder for the small, downsampled export image only. */
internal class AndroidJpegExporter : JpegExporter {
    override fun export(
        cache: RenderedTileCacheIndex,
        fullWidth: Int,
        fullHeight: Int,
        tileSize: Int,
        output: File,
        maxPixels: Int
    ) {
        require(fullWidth > 0 && fullHeight > 0 && tileSize > 0 && maxPixels > 0)
        val exportSize = boundedExportSize(fullWidth, fullHeight, maxPixels)
        val pixels = RenderedTileSampler(
            cache, fullWidth, fullHeight, tileSize
        ).sample(exportSize.first, exportSize.second)
        val bitmap = Bitmap.createBitmap(
            exportSize.first, exportSize.second, Bitmap.Config.ARGB_8888
        )
        var completed = false
        try {
            bitmap.setPixels(
                pixels, 0, exportSize.first,
                0, 0, exportSize.first, exportSize.second
            )
            val parent = output.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs() && !parent.isDirectory) {
                throw IOException("Could not create JPEG output directory")
            }
            FileOutputStream(output).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)) {
                    throw IOException("Android JPEG encoder failed")
                }
            }
            completed = true
        } finally {
            bitmap.recycle()
            if (!completed && output.exists() && !output.delete()) {
                // The original error is more useful than a secondary cleanup error.
            }
        }
    }
}

internal fun boundedExportSize(fullWidth: Int, fullHeight: Int, maxPixels: Int): Pair<Int, Int> {
    require(fullWidth > 0 && fullHeight > 0 && maxPixels > 0)
    val fullPixels = fullWidth.toDouble() * fullHeight.toDouble()
    val scale = min(1.0, sqrt(maxPixels.toDouble() / fullPixels))
    var width = maxOf(1, floor(fullWidth * scale).toInt())
    var height = maxOf(1, floor(fullHeight * scale).toInt())
    // Rounding must never exceed the configured export budget.
    while (width.toLong() * height.toLong() > maxPixels.toLong()) {
        if (width >= height && width > 1) width-- else if (height > 1) height-- else break
    }
    return width to height
}

/** Nearest-neighbor sampling is deliberate for a bounded preview/export thumbnail. */
internal class RenderedTileSampler(
    private val cache: RenderedTileCacheIndex,
    private val fullWidth: Int,
    private val fullHeight: Int,
    private val tileSize: Int
) {
    private val tilesPerRow = (fullWidth + tileSize - 1) / tileSize

    fun sample(exportWidth: Int, exportHeight: Int): IntArray {
        require(exportWidth > 0 && exportHeight > 0)
        require(exportWidth.toLong() * exportHeight.toLong() <= Int.MAX_VALUE)
        val output = IntArray(exportWidth * exportHeight)
        cache.openReader().use { reader ->
            var currentRecord: TileRecord? = null
            var currentPixels: IntArray? = null
            for (y in 0 until exportHeight) {
                val sourceY = (((y + 0.5) * fullHeight / exportHeight).toInt())
                    .coerceIn(0, fullHeight - 1)
                for (x in 0 until exportWidth) {
                    val sourceX = (((x + 0.5) * fullWidth / exportWidth).toInt())
                        .coerceIn(0, fullWidth - 1)
                    val record = recordAt(sourceX, sourceY)
                    if (record !== currentRecord) {
                        currentRecord = record
                        currentPixels = reader.readTile(record).pixels
                    }
                    val pixels = currentPixels
                        ?: throw IOException("Rendered tile sampler has no pixel data")
                    val localX = sourceX - record.x
                    val localY = sourceY - record.y
                    if (localX !in 0 until record.width || localY !in 0 until record.height) {
                        throw IOException("Rendered tile sample is outside its tile")
                    }
                    output[y * exportWidth + x] = pixels[localY * record.width + localX]
                }
            }
        }
        return output
    }

    private fun recordAt(x: Int, y: Int): TileRecord {
        val tileX = x / tileSize
        val tileY = y / tileSize
        val index = tileY * tilesPerRow + tileX
        val record = cache.records.getOrNull(index)
            ?: throw IOException("Rendered tile cache is incomplete")
        if (record.x != tileX * tileSize || record.y != tileY * tileSize ||
            x !in record.x until record.x + record.width ||
            y !in record.y until record.y + record.height
        ) {
            throw IOException("Rendered tile cache does not match the image grid")
        }
        return record
    }
}
