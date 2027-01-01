package com.astrocore.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.media.ImageReader
import android.os.Environment
import android.os.Handler
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred

internal data class RawFrame(
    val image: Image,
    val result: TotalCaptureResult,
    val characteristics: CameraCharacteristics
)

/** Owns the RAW ImageReader and writes genuine RAW_SENSOR frames through DngCreator. */
class RawCaptureController(
    private val context: Context,
    private val handler: Handler
) {
    private val lock = Any()
    private var imageReader: ImageReader? = null
    private var characteristics: CameraCharacteristics? = null
    private var captureDeferred: CompletableDeferred<RawFrame>? = null
    private val results = TimestampMatcher<TotalCaptureResult>()
    private val images = TimestampMatcher<Image>()

    val rawSurface
        get() = synchronized(lock) { imageReader?.surface }

    /** Configures a reader only after the device has explicitly reported RAW support. */
    fun configure(capabilities: CameraCapabilities, cameraCharacteristics: CameraCharacteristics) {
        close()
        if (!capabilities.canCaptureRaw) {
            throw IOException("The selected camera does not expose a usable RAW_SENSOR output")
        }
        val size = capabilities.rawOutputSizes.firstOrNull {
            it == capabilities.activeArraySize
        } ?: capabilities.rawOutputSizes.maxByOrNull {
            it.width.toLong() * it.height.toLong()
        } ?: throw IOException("The camera reported RAW support without a RAW output size")

        val reader = ImageReader.newInstance(
            size.width,
            size.height,
            ImageFormat.RAW_SENSOR,
            2
        )
        reader.setOnImageAvailableListener({ source -> onImageAvailable(source) }, handler)
        synchronized(lock) {
            imageReader = reader
            characteristics = cameraCharacteristics
        }
    }

    internal fun beginCapture(): CompletableDeferred<RawFrame> = synchronized(lock) {
        if (captureDeferred != null) {
            throw IllegalStateException("A RAW capture is already in progress")
        }
        if (imageReader == null || characteristics == null) {
            throw IllegalStateException("The RAW ImageReader is not configured")
        }
        CompletableDeferred<RawFrame>().also { captureDeferred = it }
    }

    /** Called by the capture callback; images and results can arrive in either order. */
    fun onCaptureCompleted(result: TotalCaptureResult) {
        val timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP)
        if (timestamp == null) {
            failCapture("The camera returned no sensor timestamp for the RAW capture")
            return
        }
        synchronized(lock) {
            if (captureDeferred == null) return@synchronized
            results.put(timestamp, result)
            drainLocked()
        }
    }

    fun onImageAvailable(reader: ImageReader) {
        val currentReader = synchronized(lock) { imageReader }
        if (currentReader !== reader) return
        val image = try {
            reader.acquireNextImage()
        } catch (error: Exception) {
            failCapture("Could not acquire the RAW image: ${error.displayMessage()}")
            return
        } ?: return

        val queued = synchronized(lock) {
            val deferred = captureDeferred
            if (deferred == null || !deferred.isActive) {
                false
            } else {
                images.put(image.timestamp, image)
                drainLocked()
                true
            }
        }
        if (!queued) image.close()
    }

    fun onCaptureFailed(failure: Int) {
        failCapture("Camera2 RAW capture failed with code $failure")
    }

    fun failCapture(message: String) {
        val deferred = synchronized(lock) {
            val current = captureDeferred
            captureDeferred = null
            closePendingLocked()
            current
        }
        deferred?.completeExceptionally(IOException(message))
    }

    fun close() {
        val reader: ImageReader?
        val deferred: CompletableDeferred<RawFrame>?
        synchronized(lock) {
            reader = imageReader
            imageReader = null
            characteristics = null
            deferred = captureDeferred
            captureDeferred = null
            closePendingLocked()
        }
        reader?.close()
        deferred?.completeExceptionally(IOException("RAW capture was closed"))
    }

    /** Writes the sensor image and its matching capture metadata to an app-specific DNG file. */
    internal fun writeDng(frame: RawFrame): CaptureInfo {
        var outputFile: File? = null
        try {
            val directory = outputDirectory()
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                throw IOException("Could not create capture directory ${directory.absolutePath}")
            }

            val captureTime = System.currentTimeMillis()
            val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
            val sensorTimestamp = frame.result.get(CaptureResult.SENSOR_TIMESTAMP) ?: captureTime
            val file = File(
                directory,
                "astrocore_${dateFormat.format(Date(captureTime))}_$sensorTimestamp.dng"
            )
            outputFile = file

            FileOutputStream(file).use { output ->
                val creator = DngCreator(frame.characteristics, frame.result)
                try {
                    creator.setDescription("AstroCore RAW_SENSOR capture")
                    creator.writeImage(output, frame.image)
                } finally {
                    creator.close()
                }
            }
            if (!file.isFile || file.length() == 0L) {
                throw IOException("DngCreator did not produce a non-empty DNG file")
            }

            val displayDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            return CaptureInfo(
                status = "Saved",
                fileName = file.name,
                filePath = file.absolutePath,
                capturedAt = displayDateFormat.format(Date(captureTime)),
                metadata = CaptureMetadata(
                    sensorTimestampNanos = frame.result.get(CaptureResult.SENSOR_TIMESTAMP),
                    iso = frame.result.get(CaptureResult.SENSOR_SENSITIVITY),
                    exposureTimeNanos = frame.result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                )
            )
        } catch (error: Exception) {
            outputFile?.let { file ->
                if (file.exists() && !file.delete()) {
                    Log.w(TAG, "Could not remove incomplete DNG ${file.absolutePath}")
                }
            }
            throw IOException("Could not write DNG: ${error.displayMessage()}", error)
        } finally {
            frame.image.close()
        }
    }

    private fun drainLocked() {
        val deferred = captureDeferred ?: return
        if (!deferred.isActive) {
            closePendingLocked()
            captureDeferred = null
            return
        }
        val cameraCharacteristics = characteristics
        if (cameraCharacteristics == null) {
            closePendingLocked()
            captureDeferred = null
            deferred.completeExceptionally(IOException("Camera characteristics are no longer available"))
            return
        }

        for (timestamp in images.keys()) {
            val result = results.get(timestamp) ?: continue
            val image = images.remove(timestamp) ?: continue
            results.remove(timestamp)
            if (!deferred.isActive) {
                image.close()
                continue
            }
            captureDeferred = null
            deferred.complete(RawFrame(image, result, cameraCharacteristics))
            return
        }
    }

    private fun closePendingLocked() {
        for (timestamp in images.keys()) {
            images.remove(timestamp)?.close()
        }
        images.clear()
        results.clear()
    }

    private fun outputDirectory(): File {
        val pictures = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        val base = pictures ?: File(context.filesDir, "pictures")
        return File(base, "AstroCore")
    }

    private fun Throwable.displayMessage(): String =
        message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

    private companion object {
        const val TAG = "AstroCoreRawCapture"
    }
}
