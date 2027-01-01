package com.astrocore.processing

import java.io.File
import java.io.IOException
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProcessingEngineTest {
    @Test
    fun syntheticDngSequenceRunsThroughBoundedJobAndPreservesSources() {
        val directory = temporaryDirectory("engine")
        try {
            val first = File(directory, "first.dng")
            val second = File(directory, "second.dng")
            first.writeBytes(DngTestFixtures.createDng())
            second.writeBytes(DngTestFixtures.createDng(samples = ShortArray(64) { 2000 }))
            val originalFirst = first.readBytes()
            val originalSecond = second.readBytes()
            val files = listOf(first, second).map { file ->
                ProcessingFile(file.name, file.absolutePath, file.length(), file.lastModified())
            }
            val jpeg = FakeJpegExporter()
            val engine = ProcessingEngine(
                native = FakeProcessingNative(),
                jpegExporter = jpeg
            )
            val result = engine.process(
                files = files,
                settings = ProcessingSettings(
                    maxFrames = 2,
                    tileSize = 32,
                    maxAnalysisDimension = 128,
                    maxJpegPixels = 16_384
                ),
                outputDirectory = File(directory, "output")
            )

            assertEquals(2, result.frameCount)
            assertEquals(8, result.width)
            assertEquals(8, result.height)
            assertEquals(2, result.alignments.size)
            assertTrue(File(result.pngPath).isFile)
            assertTrue(File(result.jpegPath!!).isFile)
            assertTrue(File(result.reportPath).isFile)
            assertArrayEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
                File(result.pngPath).readBytes().copyOf(8)
            )
            assertEquals(16_384, jpeg.maxPixels)
            assertArrayEquals(originalFirst, first.readBytes())
            assertArrayEquals(originalSecond, second.readBytes())
            assertTrue(File(result.reportPath).readText().contains("AstroCore processing report"))
            assertTrue(directory.listFiles().orEmpty().none { it.name.startsWith(".processing-") })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun alignmentFailureDoesNotProduceAnIdentityFallback() {
        val directory = temporaryDirectory("alignment-failure")
        try {
            val first = File(directory, "first.dng")
            val second = File(directory, "second.dng")
            first.writeBytes(DngTestFixtures.createDng())
            second.writeBytes(DngTestFixtures.createDng())
            val files = listOf(first, second).map {
                ProcessingFile(it.name, it.absolutePath, it.length(), it.lastModified())
            }
            val engine = ProcessingEngine(
                native = FakeProcessingNative(failAlignment = true),
                jpegExporter = FakeJpegExporter()
            )
            try {
                engine.process(
                    files = files,
                    settings = ProcessingSettings(
                        maxFrames = 2,
                        tileSize = 32,
                        maxAnalysisDimension = 128,
                        maxJpegPixels = 16_384
                    ),
                    outputDirectory = File(directory, "output")
                )
                fail("Expected alignment failure")
            } catch (expected: IOException) {
                assertTrue(expected.message.orEmpty().contains("align"))
            }
            assertTrue(File(directory, "output").listFiles().orEmpty().none { it.extension == "png" })
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun temporaryDirectory(label: String): File {
        val file = File.createTempFile("astrocore-$label", "")
        check(file.delete() && file.mkdir())
        return file
    }

    private class FakeJpegExporter : JpegExporter {
        var maxPixels: Int = 0

        override fun export(
            cache: RenderedTileCacheIndex,
            fullWidth: Int,
            fullHeight: Int,
            tileSize: Int,
            output: File,
            maxPixels: Int
        ) {
            this.maxPixels = maxPixels
            output.writeBytes(byteArrayOf(1, 2, 3, 4))
        }
    }

    private class FakeProcessingNative(
        private val failAlignment: Boolean = false
    ) : ProcessingNative {
        override fun preprocessTile(
            raw: ShortArray,
            width: Int,
            height: Int,
            originX: Int,
            originY: Int,
            patternWidth: Int,
            patternHeight: Int,
            pattern: IntArray,
            blackLevel: Float,
            whiteLevel: Float,
            whiteBalanceR: Float,
            whiteBalanceG: Float,
            whiteBalanceB: Float
        ): FloatArray {
            val result = FloatArray(width * height * 3)
            for (index in raw.indices) {
                val value = (raw[index].toInt() and 0xFFFF) / 65535.0f
                result[index * 3] = value
                result[index * 3 + 1] = value
                result[index * 3 + 2] = value
            }
            return result
        }

        override fun preprocessTileWithBlackPattern(
            raw: ShortArray,
            width: Int,
            height: Int,
            originX: Int,
            originY: Int,
            patternWidth: Int,
            patternHeight: Int,
            pattern: IntArray,
            blackLevel: Float,
            whiteLevel: Float,
            whiteBalanceR: Float,
            whiteBalanceG: Float,
            whiteBalanceB: Float,
            blackPatternWidth: Int,
            blackPatternHeight: Int,
            blackLevels: FloatArray
        ): FloatArray = preprocessTile(
            raw, width, height, originX, originY, patternWidth, patternHeight, pattern,
            blackLevel, whiteLevel, whiteBalanceR, whiteBalanceG, whiteBalanceB
        )

        override fun detectStars(
            input: FloatArray,
            width: Int,
            height: Int,
            thresholdSigma: Float,
            minRadius: Int,
            maxRadius: Int,
            maxStars: Int
        ): FloatArray {
            if (width < 4 || height < 4) return floatArrayOf()
            return floatArrayOf(
                1.0f, 1.0f, 20.0f,
                (width - 2).toFloat(), 1.0f, 20.0f,
                1.0f, (height - 2).toFloat(), 20.0f
            )
        }

        override fun estimateTransform(
            reference: FloatArray,
            moving: FloatArray,
            maxRotationDegrees: Float,
            maxTranslationPixels: Float,
            tolerancePixels: Float
        ): FloatArray {
            if (failAlignment) throw IOException("synthetic alignment failure")
            return floatArrayOf(0.0f, 0.0f, 0.0f, 0.0f, 3.0f)
        }

        override fun resampleTile(
            input: FloatArray,
            inputWidth: Int,
            inputHeight: Int,
            inputOriginX: Int,
            inputOriginY: Int,
            outputWidth: Int,
            outputHeight: Int,
            outputOriginX: Int,
            outputOriginY: Int,
            translationX: Float,
            translationY: Float,
            rotationRadians: Float
        ): FloatArray {
            val result = FloatArray(outputWidth * outputHeight * 3) { Float.NaN }
            val cosine = cos(rotationRadians.toDouble())
            val sine = sin(rotationRadians.toDouble())
            for (y in 0 until outputHeight) {
                for (x in 0 until outputWidth) {
                    val dx = outputOriginX + x - translationX
                    val dy = outputOriginY + y - translationY
                    val sourceX = (cosine * dx + sine * dy).roundToInt()
                    val sourceY = (-sine * dx + cosine * dy).roundToInt()
                    val localX = sourceX - inputOriginX
                    val localY = sourceY - inputOriginY
                    if (localX in 0 until inputWidth && localY in 0 until inputHeight) {
                        val source = (localY * inputWidth + localX) * 3
                        val destination = (y * outputWidth + x) * 3
                        for (channel in 0 until 3) result[destination + channel] = input[source + channel]
                    }
                }
            }
            return result
        }

        override fun stackTile(
            input: FloatArray,
            frameCount: Int,
            width: Int,
            height: Int,
            mode: Int,
            sigma: Float
        ): FloatArray {
            val pixels = width * height
            val result = FloatArray(pixels * 3) { Float.NaN }
            for (pixel in 0 until pixels) {
                for (channel in 0 until 3) {
                    var sum = 0.0
                    var count = 0
                    for (frame in 0 until frameCount) {
                        val value = input[(frame * pixels + pixel) * 3 + channel]
                        if (value.isFinite()) {
                            sum += value
                            count++
                        }
                    }
                    if (count > 0) result[pixel * 3 + channel] = (sum / count).toFloat()
                }
            }
            return result
        }

        override fun conservativeDenoise(
            input: FloatArray,
            width: Int,
            height: Int,
            strength: Float,
            edgeThreshold: Float
        ): FloatArray = input.copyOf()

        override fun renderTile(
            input: FloatArray,
            width: Int,
            height: Int,
            blackPoint: Float,
            whitePoint: Float,
            exposure: Float,
            whiteBalanceR: Float,
            whiteBalanceG: Float,
            whiteBalanceB: Float,
            gamma: Float
        ): IntArray {
            val result = IntArray(width * height)
            for (pixel in result.indices) {
                val red = byte(input[pixel * 3])
                val green = byte(input[pixel * 3 + 1])
                val blue = byte(input[pixel * 3 + 2])
                result[pixel] = 0xFF000000.toInt() or (red shl 16) or (green shl 8) or blue
            }
            return result
        }

        private fun byte(value: Float): Int = (value.coerceIn(0.0f, 1.0f) * 255.0f).toInt()
    }
}
