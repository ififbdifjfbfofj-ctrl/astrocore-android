package com.astrocore.camera

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A real Camera2 preview surface. The repository owns the Surface and camera session;
 * this composable only owns the TextureView and its SurfaceTexture callbacks.
 */
@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    sensorOrientationDegrees: Int?,
    lensFacing: String,
    previewSize: CameraDimension?,
    onSurfaceReady: (SurfaceTexture, Int, Int) -> Unit,
    onSurfaceDestroyed: () -> Unit
) {
    val context = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            TextureView(viewContext).apply {
                val textureView = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        texture: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        updatePreviewTransform(
                            textureView,
                            width,
                            height,
                            sensorOrientationDegrees,
                            lensFacing,
                            previewSize,
                            viewContext
                        )
                        onSurfaceReady(texture, width, height)
                    }

                    override fun onSurfaceTextureSizeChanged(
                        texture: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        updatePreviewTransform(
                            textureView,
                            width,
                            height,
                            sensorOrientationDegrees,
                            lensFacing,
                            previewSize,
                            textureView.context
                        )
                    }

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        onSurfaceDestroyed()
                        // Release the SurfaceTexture after the camera surface is released.
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        update = { view ->
            updatePreviewTransform(
                view,
                view.width,
                view.height,
                sensorOrientationDegrees,
                lensFacing,
                previewSize,
                context
            )
        }
    )
}

@Suppress("DEPRECATION") // defaultDisplay is the compatible API for minSdk 26.
private fun updatePreviewTransform(
    view: TextureView,
    width: Int,
    height: Int,
    sensorOrientationDegrees: Int?,
    lensFacing: String,
    previewSize: CameraDimension?,
    context: Context
) {
    if (width <= 0 || height <= 0 || previewSize == null) return
    val sensorOrientation = sensorOrientationDegrees ?: return
    val windowManager = context.getSystemService(WindowManager::class.java)
    val displayRotation = windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    val displayDegrees = when (displayRotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }
    val frontFacing = lensFacing.equals("Front", ignoreCase = true)
    val relativeRotation = if (frontFacing) {
        (sensorOrientation + displayDegrees) % 360
    } else {
        (sensorOrientation - displayDegrees + 360) % 360
    }

    val bufferWidth = previewSize.width.toDouble()
    val bufferHeight = previewSize.height.toDouble()
    val angle = relativeRotation * (PI / 180.0)
    val cosine = cos(angle)
    val sine = sin(angle)
    val rotatedWidth = abs(bufferWidth * cosine) + abs(bufferHeight * sine)
    val rotatedHeight = abs(bufferWidth * sine) + abs(bufferHeight * cosine)
    val scale = maxOf(width.toDouble() / rotatedWidth, height.toDouble() / rotatedHeight)
    val centerX = width / 2.0
    val centerY = height / 2.0

    fun destination(x: Double, y: Double): Pair<Double, Double> {
        val centeredX = x - bufferWidth / 2.0
        val centeredY = y - bufferHeight / 2.0
        val rotatedX = centeredX * cosine - centeredY * sine
        val rotatedY = centeredX * sine + centeredY * cosine
        return (centerX + rotatedX * scale) to (centerY + rotatedY * scale)
    }

    val topLeft = destination(0.0, 0.0)
    val topRight = destination(bufferWidth, 0.0)
    val bottomRight = destination(bufferWidth, bufferHeight)
    val bottomLeft = destination(0.0, bufferHeight)
    val source = floatArrayOf(
        0.0f, 0.0f,
        bufferWidth.toFloat(), 0.0f,
        bufferWidth.toFloat(), bufferHeight.toFloat(),
        0.0f, bufferHeight.toFloat()
    )
    val destinationPoints = floatArrayOf(
        topLeft.first.toFloat(), topLeft.second.toFloat(),
        topRight.first.toFloat(), topRight.second.toFloat(),
        bottomRight.first.toFloat(), bottomRight.second.toFloat(),
        bottomLeft.first.toFloat(), bottomLeft.second.toFloat()
    )
    val matrix = Matrix()
    matrix.setPolyToPoly(source, 0, destinationPoints, 0, 4)
    if (frontFacing) {
        matrix.postScale(-1.0f, 1.0f, centerX.toFloat(), centerY.toFloat())
    }
    view.setTransform(matrix)
}
