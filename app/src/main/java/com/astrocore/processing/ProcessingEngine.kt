package com.astrocore.processing

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlin.math.floor
import kotlin.math.min

/** A cooperative cancellation token shared by the UI and a synchronous IO job. */
class ProcessingCancellation {
    @Volatile
    private var cancelled = false

    val isCancelled: Boolean
        get() = cancelled

    fun cancel() {
        cancelled = true
    }

    fun check() {
        if (cancelled) throw CancellationException("Processing was cancelled")
    }
}

/**
 * File-backed DNG stacking prototype. Only one decoded raw frame and one tile
 * working set are retained at a time; calibrated frames and rendered output are
 * cached on disk. The source DNGs are opened read-only and are never modified.
 */
internal class ProcessingEngine(
    private val native: ProcessingNative = JniProcessingNative(),
    private val jpegExporter: JpegExporter = AndroidJpegExporter(),
    private val decoderFactory: (Int) -> DngDecoder = { maxPixels ->
        DngDecoder(maxPixels = maxPixels)
    }
) {
    fun process(
        files: List<ProcessingFile>,
        settings: ProcessingSettings,
        outputDirectory: File,
        cancellation: ProcessingCancellation = ProcessingCancellation(),
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ProcessingResult {
        val startedAt = System.currentTimeMillis()
        validateInput(files, settings)
        if (!outputDirectory.isDirectory && !outputDirectory.mkdirs() && !outputDirectory.isDirectory) {
            throw IOException("Could not create processing output directory ${outputDirectory.absolutePath}")
        }
        val workDirectory = createWorkDirectory(outputDirectory)
        var png: File? = null
        var jpeg: File? = null
        var report: File? = null
        try {
            cancellation.check()
            val prepared = mutableListOf<PreparedFrame>()
            val decoder = decoderFactory(settings.maxPixelsPerFrame)
            files.forEachIndexed { index, source ->
                cancellation.check()
                onProgress(
                    0.05f + 0.30f * index.toFloat() / files.size,
                    "Reading ${source.name} (${index + 1}/${files.size})"
                )
                val decoded = try {
                    decoder.decode(source.file)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    throw IOException("Could not decode ${source.name}: ${error.displayMessage()}", error)
                }
                if (prepared.isNotEmpty()) {
                    val first = prepared.first()
                    if (decoded.width != first.metadata.width || decoded.height != first.metadata.height) {
                        throw IOException(
                            "All frames must have the same active-image dimensions; " +
                                "${source.name} is ${decoded.width}×${decoded.height}, " +
                                "expected ${first.metadata.width}×${first.metadata.height}"
                        )
                    }
                    if (decoded.metadata.cfaPattern != first.metadata.cfaPattern ||
                        decoded.metadata.cfaPatternWidth != first.metadata.cfaPatternWidth ||
                        decoded.metadata.cfaPatternHeight != first.metadata.cfaPatternHeight
                    ) {
                        throw IOException("All frames must use the same CFA pattern: ${source.name}")
                    }
                }
                val frame = try {
                    prepareFrame(
                        decoded = decoded,
                        source = source,
                        frameIndex = index,
                        settings = settings,
                        workDirectory = workDirectory,
                        cancellation = cancellation,
                        onProgress = onProgress
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    throw IOException("Could not preprocess ${source.name}: ${error.displayMessage()}", error)
                }
                prepared.add(frame)
            }
            cancellation.check()
            onProgress(0.36f, "Detecting stars and estimating alignment")
            val alignments = alignFrames(prepared, settings, cancellation, onProgress)
            cancellation.check()

            val baseName = uniqueBaseName(outputDirectory)
            png = File(outputDirectory, "$baseName.png")
            jpeg = File(outputDirectory, "$baseName.jpg")
            report = File(outputDirectory, "$baseName.json")
            onProgress(0.46f, "Registering and stacking tiles")
            val renderedCache = stackFrames(
                prepared = prepared,
                alignments = alignments,
                settings = settings,
                workDirectory = workDirectory,
                cancellation = cancellation,
                onProgress = onProgress
            )
            cancellation.check()
            onProgress(0.88f, "Writing streamed PNG")
            writePng(renderedCache, prepared.first().metadata.width, prepared.first().metadata.height, png!!)
            cancellation.check()
            onProgress(0.94f, "Writing bounded JPEG export")
            jpegExporter.export(
                cache = renderedCache,
                fullWidth = prepared.first().metadata.width,
                fullHeight = prepared.first().metadata.height,
                tileSize = settings.tileSize,
                output = jpeg!!,
                maxPixels = settings.maxJpegPixels
            )
            val elapsed = System.currentTimeMillis() - startedAt
            cancellation.check()
            onProgress(0.98f, "Writing processing report")
            writeProcessingReport(
                file = report!!,
                files = files,
                metadata = prepared.map { it.metadata },
                alignments = alignments,
                settings = settings,
                png = png!!,
                jpeg = jpeg,
                elapsedMillis = elapsed
            )
            val result = ProcessingResult(
                pngPath = png!!.absolutePath,
                jpegPath = jpeg?.absolutePath,
                reportPath = report!!.absolutePath,
                width = prepared.first().metadata.width,
                height = prepared.first().metadata.height,
                frameCount = prepared.size,
                alignments = alignments,
                elapsedMillis = elapsed,
                settings = settings
            )
            cancellation.check()
            onProgress(1.0f, "Processing complete")
            return result
        } catch (error: CancellationException) {
            png?.deleteQuietly()
            jpeg?.deleteQuietly()
            report?.deleteQuietly()
            throw error
        } catch (error: Exception) {
            png?.deleteQuietly()
            jpeg?.deleteQuietly()
            report?.deleteQuietly()
            throw error
        } finally {
            workDirectory.deleteRecursively()
        }
    }

    private fun validateInput(files: List<ProcessingFile>, settings: ProcessingSettings) {
        if (files.size < 2) throw IllegalArgumentException("Select at least two DNG frames")
        if (files.size > settings.maxFrames) {
            throw IllegalArgumentException("Select no more than ${settings.maxFrames} frames")
        }
        val paths = mutableSetOf<String>()
        files.forEach { source ->
            val file = source.file
            if (!file.isFile || !file.canRead()) {
                throw IOException("DNG file is not readable: ${file.absolutePath}")
            }
            val canonical = file.canonicalPath
            if (!paths.add(canonical)) throw IllegalArgumentException("Duplicate source frame: ${source.name}")
        }
    }

    private fun prepareFrame(
        decoded: DecodedDng,
        source: ProcessingFile,
        frameIndex: Int,
        settings: ProcessingSettings,
        workDirectory: File,
        cancellation: ProcessingCancellation,
        onProgress: (Float, String) -> Unit
    ): PreparedFrame {
        val metadata = decoded.metadata
        val width = decoded.width
        val height = decoded.height
        val (analysisWidth, analysisHeight) = analysisDimensions(width, height, settings.maxAnalysisDimension)
        val accumulator = AnalysisAccumulator(
            width, height, analysisWidth, analysisHeight
        )
        val cacheFile = File(workDirectory, "frame_${frameIndex}_${source.name.hashCode()}.rgb")
        val writer = FrameTileCacheWriter(cacheFile)
        try {
            for (tileY in 0 until height step settings.tileSize) {
                for (tileX in 0 until width step settings.tileSize) {
                    cancellation.check()
                    val tileWidth = min(settings.tileSize, width - tileX)
                    val tileHeight = min(settings.tileSize, height - tileY)
                    val raw = ShortArray(tileWidth * tileHeight)
                    for (row in 0 until tileHeight) {
                        val sourceStart = (tileY + row) * width + tileX
                        decoded.samples.copyInto(
                            raw,
                            destinationOffset = row * tileWidth,
                            startIndex = sourceStart,
                            endIndex = sourceStart + tileWidth
                        )
                    }
                    // Keep RGB linear and apply the camera white balance once,
                    // during rendering, rather than applying it in both stages.
                    val rgb = native.preprocessTileWithBlackPattern(
                        raw = raw,
                        width = tileWidth,
                        height = tileHeight,
                        originX = metadata.cfaOriginX + tileX,
                        originY = metadata.cfaOriginY + tileY,
                        patternWidth = metadata.cfaPatternWidth,
                        patternHeight = metadata.cfaPatternHeight,
                        pattern = metadata.cfaPattern.toIntArray(),
                        blackLevel = metadata.blackLevel,
                        whiteLevel = metadata.whiteLevel,
                        whiteBalanceR = 1.0f,
                        whiteBalanceG = 1.0f,
                        whiteBalanceB = 1.0f,
                        blackPatternWidth = metadata.blackLevelPatternWidth,
                        blackPatternHeight = metadata.blackLevelPatternHeight,
                        blackLevels = metadata.blackLevels.ifEmpty { listOf(metadata.blackLevel) }.toFloatArray()
                    )
                    if (rgb.size != tileWidth * tileHeight * 3) {
                        throw IOException("Native preprocessing returned an invalid tile size")
                    }
                    accumulator.add(tileX, tileY, tileWidth, tileHeight, rgb)
                    writer.write(tileX, tileY, tileWidth, tileHeight, rgb)
                }
            }
            val analysis = accumulator.finish()
            val cache = writer.finish()
            return PreparedFrame(
                source = source,
                metadata = metadata,
                cache = cache,
                analysis = analysis,
                analysisWidth = analysisWidth,
                analysisHeight = analysisHeight
            )
        } finally {
            writer.close()
        }
    }

    private fun alignFrames(
        frames: List<PreparedFrame>,
        settings: ProcessingSettings,
        cancellation: ProcessingCancellation,
        onProgress: (Float, String) -> Unit
    ): List<FrameAlignment> {
        val detected = frames.map { frame ->
            cancellation.check()
            val stars = native.detectStars(
                input = frame.analysis,
                width = frame.analysisWidth,
                height = frame.analysisHeight,
                thresholdSigma = settings.starThresholdSigma,
                minRadius = 1,
                maxRadius = 3,
                maxStars = 256
            )
            if (stars.size % 3 != 0) throw IOException("Native star detector returned invalid data")
            val result = mutableListOf<NativeStar>()
            for (index in stars.indices step 3) {
                val analysisX = stars[index]
                val analysisY = stars[index + 1]
                val fullX = ((analysisX + 0.5f) * frame.metadata.width.toFloat() /
                    frame.analysisWidth - 0.5f)
                val fullY = ((analysisY + 0.5f) * frame.metadata.height.toFloat() /
                    frame.analysisHeight - 0.5f)
                if (!fullX.isFinite() || !fullY.isFinite() ||
                    fullX < 0.0f || fullY < 0.0f ||
                    fullX >= frame.metadata.width || fullY >= frame.metadata.height
                ) {
                    throw IOException("Native star detector returned an out-of-frame coordinate")
                }
                result.add(NativeStar(fullX, fullY, stars[index + 2]))
            }
            result
        }
        val referenceIndex = detected.indices.maxByOrNull { detected[it].size } ?: -1
        if (referenceIndex < 0 || detected[referenceIndex].size < 2) {
            throw IOException(
                "At least two detected stars are required in every usable reference frame; " +
                    "no alignment was fabricated"
            )
        }
        val referenceStars = flattenStars(detected[referenceIndex])
        val alignments = mutableListOf<FrameAlignment>()
        frames.forEachIndexed { index, frame ->
            cancellation.check()
            onProgress(
                0.38f + 0.07f * index.toFloat() / frames.size,
                "Aligning ${frame.source.name} (${index + 1}/${frames.size})"
            )
            if (index == referenceIndex) {
                // This is a self-registration, not a fallback for a failed match.
                alignments.add(
                    FrameAlignment(
                        frameName = frame.source.name,
                        starCount = detected[index].size,
                        inlierCount = detected[index].size,
                        residualPixels = 0.0f,
                        translationX = 0.0f,
                        translationY = 0.0f,
                        rotationDegrees = 0.0f
                    )
                )
                return@forEachIndexed
            }
            if (detected[index].size < 2) {
                throw IOException("Could not align ${frame.source.name}: fewer than two stars were detected")
            }
            val values = try {
                native.estimateTransform(
                    reference = referenceStars,
                    moving = flattenStars(detected[index]),
                    maxRotationDegrees = settings.maxRotationDegrees,
                    maxTranslationPixels = settings.maxTranslationPixels,
                    tolerancePixels = settings.alignmentTolerancePixels
                )
            } catch (error: Exception) {
                throw IOException(
                    "Could not align ${frame.source.name}: ${error.displayMessage()}. " +
                        "The frame was not silently left unregistered.",
                    error
                )
            }
            if (values.size != 5 || values.any { !it.isFinite() }) {
                throw IOException("Could not align ${frame.source.name}: invalid native transform")
            }
            val inlierCount = values[4].toInt()
            if (inlierCount < 2 || values[4] != inlierCount.toFloat()) {
                throw IOException("Could not align ${frame.source.name}: invalid star inlier count")
            }
            alignments.add(
                FrameAlignment(
                    frameName = frame.source.name,
                    starCount = detected[index].size,
                    inlierCount = inlierCount,
                    residualPixels = values[3],
                    translationX = values[0],
                    translationY = values[1],
                    rotationDegrees = Math.toDegrees(values[2].toDouble()).toFloat()
                )
            )
        }
        return alignments
    }

    private fun stackFrames(
        prepared: List<PreparedFrame>,
        alignments: List<FrameAlignment>,
        settings: ProcessingSettings,
        workDirectory: File,
        cancellation: ProcessingCancellation,
        onProgress: (Float, String) -> Unit
    ): RenderedTileCacheIndex {
        val width = prepared.first().metadata.width
        val height = prepared.first().metadata.height
        val tilesPerRow = (width + settings.tileSize - 1) / settings.tileSize
        val tileRows = (height + settings.tileSize - 1) / settings.tileSize
        val readers = prepared.map { it.cache.openReader() }
        val writer = RenderedTileCacheWriter(
            File(workDirectory, "rendered.argb"),
            settings.tileSize
        )
        try {
            var completedTiles = 0
            val totalTiles = tilesPerRow * tileRows
            for (tileRow in 0 until tileRows) {
                for (tileColumn in 0 until tilesPerRow) {
                    cancellation.check()
                    val tileIndex = tileRow * tilesPerRow + tileColumn
                    val x = tileColumn * settings.tileSize
                    val y = tileRow * settings.tileSize
                    val tileWidth = min(settings.tileSize, width - x)
                    val tileHeight = min(settings.tileSize, height - y)
                    val registered = FloatArray(prepared.size * tileWidth * tileHeight * 3)
                    prepared.forEachIndexed { frameIndex, frame ->
                        val record = frame.cache.records.getOrNull(tileIndex)
                            ?: throw IOException("Frame tile cache is incomplete for ${frame.source.name}")
                        if (record.x != x || record.y != y ||
                            record.width != tileWidth || record.height != tileHeight
                        ) {
                            throw IOException("Frame tile grid does not match the reference frame")
                        }
                        val transform = registerTile(
                            frame = frame,
                            reader = readers[frameIndex],
                            outputX = x,
                            outputY = y,
                            outputWidth = tileWidth,
                            outputHeight = tileHeight,
                            alignment = alignments[frameIndex],
                            tileSize = settings.tileSize
                        )
                        if (transform.size != tileWidth * tileHeight * 3) {
                            throw IOException("Native resampling returned an invalid tile size")
                        }
                        transform.copyInto(
                            registered,
                            destinationOffset = frameIndex * tileWidth * tileHeight * 3
                        )
                    }
                    val stacked = native.stackTile(
                        input = registered,
                        frameCount = prepared.size,
                        width = tileWidth,
                        height = tileHeight,
                        mode = settings.stackMode.nativeValue,
                        sigma = settings.sigma
                    )
                    val denoised = native.conservativeDenoise(
                        input = stacked,
                        width = tileWidth,
                        height = tileHeight,
                        strength = settings.denoiseStrength,
                        edgeThreshold = settings.denoiseEdgeThreshold
                    )
                    val whiteBalance = prepared.first().metadata.whiteBalance
                    if (whiteBalance.size != 3) throw IOException("Invalid camera white-balance metadata")
                    val rendered = native.renderTile(
                        input = denoised,
                        width = tileWidth,
                        height = tileHeight,
                        blackPoint = 0.0f,
                        whitePoint = 1.0f,
                        exposure = settings.exposure,
                        whiteBalanceR = whiteBalance[0],
                        whiteBalanceG = whiteBalance[1],
                        whiteBalanceB = whiteBalance[2],
                        gamma = settings.gamma
                    )
                    if (rendered.size != tileWidth * tileHeight) {
                        throw IOException("Native renderer returned an invalid tile size")
                    }
                    writer.write(x, y, tileWidth, tileHeight, rendered)
                    completedTiles++
                    onProgress(
                        0.46f + 0.40f * completedTiles.toFloat() / totalTiles,
                        "Stacked tile $completedTiles/$totalTiles"
                    )
                }
            }
            return writer.finish()
        } finally {
            writer.close()
            readers.forEach { reader ->
                try {
                    reader.close()
                } catch (_: IOException) {
                    // Preserve the processing result or the original failure.
                }
            }
        }
    }

    /**
     * Builds only the source halo needed by this output tile. The inverse transform
     * of a small output tile remains small even when its absolute translation is
     * large, so this does not reintroduce a full-frame working buffer.
     */
    private fun registerTile(
        frame: PreparedFrame,
        reader: FrameTileCacheReader,
        outputX: Int,
        outputY: Int,
        outputWidth: Int,
        outputHeight: Int,
        alignment: FrameAlignment,
        tileSize: Int
    ): FloatArray {
        val rotation = Math.toRadians(alignment.rotationDegrees.toDouble())
        val cosine = kotlin.math.cos(rotation)
        val sine = kotlin.math.sin(rotation)
        var minimumX = Double.POSITIVE_INFINITY
        var minimumY = Double.POSITIVE_INFINITY
        var maximumX = Double.NEGATIVE_INFINITY
        var maximumY = Double.NEGATIVE_INFINITY
        val outputCorners = arrayOf(
            outputX to outputY,
            (outputX + outputWidth - 1) to outputY,
            outputX to (outputY + outputHeight - 1),
            (outputX + outputWidth - 1) to (outputY + outputHeight - 1)
        )
        for ((referenceX, referenceY) in outputCorners) {
            val dx = referenceX - alignment.translationX
            val dy = referenceY - alignment.translationY
            val movingX = cosine * dx + sine * dy
            val movingY = -sine * dx + cosine * dy
            if (!movingX.isFinite() || !movingY.isFinite()) {
                throw IOException("Alignment produced a non-finite source coordinate")
            }
            minimumX = min(minimumX, movingX)
            minimumY = min(minimumY, movingY)
            maximumX = maxOf(maximumX, movingX)
            maximumY = maxOf(maximumY, movingY)
        }
        // One extra source pixel on each side supports bilinear interpolation.
        val left = maxOf(0, floor(minimumX).toInt() - 1)
        val top = maxOf(0, floor(minimumY).toInt() - 1)
        val right = min(frame.metadata.width - 1, kotlin.math.ceil(maximumX).toInt() + 1)
        val bottom = min(frame.metadata.height - 1, kotlin.math.ceil(maximumY).toInt() + 1)
        val outputSize = outputWidth * outputHeight * 3
        if (left > right || top > bottom) {
            return FloatArray(outputSize) { Float.NaN }
        }
        val regionWidth = right - left + 1
        val regionHeight = bottom - top + 1
        val expanded = FloatArray(regionWidth * regionHeight * 3) { Float.NaN }
        val firstTileX = left / tileSize
        val lastTileX = right / tileSize
        val firstTileY = top / tileSize
        val lastTileY = bottom / tileSize
        val tilesPerRow = (frame.metadata.width + tileSize - 1) / tileSize
        for (tileY in firstTileY..lastTileY) {
            for (tileX in firstTileX..lastTileX) {
                val record = frame.cache.records.getOrNull(tileY * tilesPerRow + tileX)
                    ?: throw IOException("Frame tile cache does not cover the registration halo")
                if (record.x != tileX * tileSize || record.y != tileY * tileSize) {
                    throw IOException("Frame tile cache grid is inconsistent")
                }
                val cached = reader.readTile(record)
                val copyLeft = maxOf(left, record.x)
                val copyRight = min(right, record.x + record.width - 1)
                val copyTop = maxOf(top, record.y)
                val copyBottom = min(bottom, record.y + record.height - 1)
                for (sourceY in copyTop..copyBottom) {
                    for (sourceX in copyLeft..copyRight) {
                        val source = ((sourceY - record.y) * record.width + (sourceX - record.x)) * 3
                        val destination = ((sourceY - top) * regionWidth + (sourceX - left)) * 3
                        for (channel in 0 until 3) {
                            expanded[destination + channel] = cached.pixels[source + channel]
                        }
                    }
                }
            }
        }
        return native.resampleTile(
            input = expanded,
            inputWidth = regionWidth,
            inputHeight = regionHeight,
            inputOriginX = left,
            inputOriginY = top,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            outputOriginX = outputX,
            outputOriginY = outputY,
            translationX = alignment.translationX,
            translationY = alignment.translationY,
            rotationRadians = rotation.toFloat()
        )
    }

    private fun writePng(cache: RenderedTileCacheIndex, width: Int, height: Int, output: File) {
        val tileSize = cache.tileSize
        val tilesPerRow = (width + tileSize - 1) / tileSize
        cache.openReader().use { reader ->
            FileOutputStream(output).use { stream ->
                PngWriter(stream, width, height).use { png ->
                    for (tileRow in 0 until (height + tileSize - 1) / tileSize) {
                        val rowHeight = min(tileSize, height - tileRow * tileSize)
                        for (localY in 0 until rowHeight) {
                            png.beginRow()
                            for (tileColumn in 0 until tilesPerRow) {
                                val index = tileRow * tilesPerRow + tileColumn
                                val record = cache.records.getOrNull(index)
                                    ?: throw IOException("Rendered tile cache is incomplete")
                                png.writePixels(reader.readTileRow(record, localY))
                            }
                            png.endRow()
                        }
                    }
                    png.finish()
                }
            }
        }
    }

    private fun analysisDimensions(width: Int, height: Int, maximum: Int): Pair<Int, Int> {
        val scale = min(1.0, maximum.toDouble() / maxOf(width, height))
        return maxOf(1, floor(width * scale).toInt()) to
            maxOf(1, floor(height * scale).toInt())
    }

    private fun flattenStars(stars: List<NativeStar>): FloatArray {
        val result = FloatArray(stars.size * 3)
        stars.forEachIndexed { index, star ->
            result[index * 3] = star.x
            result[index * 3 + 1] = star.y
            result[index * 3 + 2] = star.snr
        }
        return result
    }

    private fun createWorkDirectory(outputDirectory: File): File {
        for (attempt in 0 until 100) {
            val candidate = File(
                outputDirectory,
                ".processing-${System.nanoTime()}-$attempt"
            )
            if (candidate.mkdir()) return candidate
        }
        throw IOException("Could not create a bounded processing work directory")
    }

    private fun uniqueBaseName(outputDirectory: File): String {
        val base = "astrocore_stacked_${System.currentTimeMillis()}"
        var candidate = base
        var suffix = 1
        while (File(outputDirectory, "$candidate.png").exists() ||
            File(outputDirectory, "$candidate.jpg").exists() ||
            File(outputDirectory, "$candidate.json").exists()
        ) {
            candidate = "$base-$suffix"
            suffix++
        }
        return candidate
    }

    private fun File.deleteQuietly() {
        if (exists() && !delete()) {
            // Best-effort cleanup must not hide the original processing error.
        }
    }

    private fun Throwable.displayMessage(): String =
        message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

    private data class NativeStar(val x: Float, val y: Float, val snr: Float)

    private data class PreparedFrame(
        val source: ProcessingFile,
        val metadata: DngMetadata,
        val cache: FrameTileCacheIndex,
        val analysis: FloatArray,
        val analysisWidth: Int,
        val analysisHeight: Int
    )

    private class AnalysisAccumulator(
        private val width: Int,
        private val height: Int,
        private val analysisWidth: Int,
        private val analysisHeight: Int
    ) {
        private val sums = DoubleArray(analysisWidth * analysisHeight)
        private val counts = IntArray(analysisWidth * analysisHeight)

        fun add(x: Int, y: Int, tileWidth: Int, tileHeight: Int, rgb: FloatArray) {
            for (localY in 0 until tileHeight) {
                val fullY = y + localY
                val analysisY = (((fullY + 0.5) * analysisHeight.toDouble() / height).toInt())
                    .coerceIn(0, analysisHeight - 1)
                for (localX in 0 until tileWidth) {
                    val fullX = x + localX
                    val analysisX = (((fullX + 0.5) * analysisWidth.toDouble() / width).toInt())
                        .coerceIn(0, analysisWidth - 1)
                    val source = (localY * tileWidth + localX) * 3
                    var weighted = 0.0
                    var weight = 0.0
                    val red = rgb[source].toDouble()
                    val green = rgb[source + 1].toDouble()
                    val blue = rgb[source + 2].toDouble()
                    if (red.isFinite()) {
                        weighted += red * 0.2126
                        weight += 0.2126
                    }
                    if (green.isFinite()) {
                        weighted += green * 0.7152
                        weight += 0.7152
                    }
                    if (blue.isFinite()) {
                        weighted += blue * 0.0722
                        weight += 0.0722
                    }
                    if (weight > 0.0) {
                        val destination = analysisY * analysisWidth + analysisX
                        sums[destination] += weighted / weight
                        counts[destination]++
                    }
                }
            }
        }

        fun finish(): FloatArray {
            val result = FloatArray(analysisWidth * analysisHeight) { Float.NaN }
            for (index in result.indices) {
                if (counts[index] > 0) result[index] = (sums[index] / counts[index]).toFloat()
            }
            return result
        }
    }
}
