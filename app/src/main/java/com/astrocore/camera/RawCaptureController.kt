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
    private var configuredSize: CameraDimension? = null
    private var captureDeferred: CompletableDeferred<RawFrame>? = null
    private val frames = RawCaptureMatcher<Image, TotalCaptureResult>()

    val rawSurface
        get() = synchronized(lock) { imageReader?.surface }

    /** Configures a reader only after the device has explicitly reported RAW support. */
    fun configure(capabilities: CameraCapabilities, cameraCharacteristics: CameraCharacteristics) {
        close()
        if (!capabilities.canCaptureRaw) {
            throw IOException("The selected camera does not expose a usable RAW_SENSOR output")
        }
        val size = capabilities.rawCaptureSize
            ?: throw IOException("No reported RAW output size matches the camera's DNG metadata")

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
            configuredSize = size
        }
    }

    internal fun beginCapture(): CompletableDeferred<RawFrame> = synchronized(lock) {
        if (captureDeferred != null) {
            throw IllegalStateException("A RAW capture is already in progress")
        }
        if (imageReader == null || characteristics == null || configuredSize == null) {
            throw IllegalStateException("The RAW ImageReader is not configured")
        }
        // A previous capture must never be allowed to satisfy this capture's timestamp.
        closePendingLocked()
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
            frames.putResult(timestamp, result)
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

        synchronized(lock) {
            val deferred = captureDeferred
            if (deferred == null || !deferred.isActive) {
                image.close()
                return@synchronized
            }
            // A duplicate timestamp is closed immediately rather than leaked.
            frames.putImage(image.timestamp, image)?.close()
            drainLocked()
        }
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
            configuredSize = null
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
            if (frame.image.format != ImageFormat.RAW_SENSOR) {
                throw IOException("Refusing to write a non-RAW_SENSOR image as DNG")
            }
            val expectedSize = synchronized(lock) { configuredSize }
                ?: throw IOException("The RAW capture is no longer configured")
            if (frame.image.width != expectedSize.width || frame.image.height != expectedSize.height) {
                throw IOException(
                    "RAW image dimensions ${frame.image.width}×${frame.image.height} " +
                        "do not match the configured ${expectedSize.width}×${expectedSize.height}"
                )
            }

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
        val match = frames.takeMatch()
        if (match == null) return
        if (cameraCharacteristics == null) {
            match.image.close()
            closePendingLocked()
            captureDeferred = null
            deferred.completeExceptionally(IOException("Camera characteristics are no longer available"))
            return
        }

        captureDeferred = null
        // Remove and close any unrelated frames left by this single-capture operation.
        closePendingLocked()
        deferred.complete(RawFrame(match.image, match.result, cameraCharacteristics))
    }

    private fun closePendingLocked() {
        frames.clear().forEach { image -> image.close() }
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
