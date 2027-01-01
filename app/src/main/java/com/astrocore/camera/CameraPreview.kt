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

/**
 * A real Camera2 preview surface. The repository owns the Surface and camera session;
 * this composable only owns the TextureView and its SurfaceTexture callbacks.
 */
@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    sensorOrientationDegrees: Int?,
    lensFacing: String,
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
    context: Context
) {
    if (width <= 0 || height <= 0) return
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

    val centerX = width / 2.0f
    val centerY = height / 2.0f
    val matrix = Matrix()
    when (relativeRotation) {
        90, 270 -> {
            matrix.setRotate(relativeRotation.toFloat(), centerX, centerY)
            // Fill the view while retaining the rotated camera aspect ratio.
            val scale = maxOf(width.toFloat() / height, height.toFloat() / width)
            matrix.postScale(scale, scale, centerX, centerY)
        }
        180 -> matrix.setRotate(180.0f, centerX, centerY)
        else -> Unit
    }
    if (frontFacing) {
        matrix.postScale(-1.0f, 1.0f, centerX, centerY)
    }
    view.setTransform(matrix)
}
