package com.astrocore.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.astrocore.camera.CameraConnectionState
import com.astrocore.camera.CameraCapabilities
import com.astrocore.camera.CameraPreview
import com.astrocore.camera.CameraRepository
import com.astrocore.camera.CameraUiState
import com.astrocore.camera.FocusType
import com.astrocore.camera.format
import com.astrocore.ui.theme.AstroAccent
import com.astrocore.ui.theme.AstroAccentDim
import com.astrocore.ui.theme.AstroBlack
import com.astrocore.ui.theme.AstroBorder
import com.astrocore.ui.theme.AstroNavy
import com.astrocore.ui.theme.AstroSuccess
import com.astrocore.ui.theme.AstroTextPrimary
import com.astrocore.ui.theme.AstroTextSecondary
import com.astrocore.ui.theme.AstroWarning
import java.util.Locale

@Composable
fun CameraScreen(
    repository: CameraRepository,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by repository.uiState.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> repository.onPermissionResult(granted) }

    LaunchedEffect(repository) {
        if (!repository.uiState.value.permissionGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(repository, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> repository.start()
                Lifecycle.Event.ON_STOP -> repository.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // If attachment happens after ON_START, start explicitly; otherwise the observer starts us.
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            repository.start()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            repository.stop()
        }
    }

    var cameraMenuExpanded by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AstroBlack)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onBackClick,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, AstroBorder)
            ) {
                Text("←  Back", color = AstroTextPrimary, fontSize = 14.sp)
            }
            Text(
                text = "CAMERA ENGINE",
                color = AstroAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.4.sp
            )
        }

        CameraPreview(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(16.dp))
                .background(AstroBlack),
            sensorOrientationDegrees = state.selectedCamera?.sensorOrientationDegrees,
            lensFacing = state.selectedCamera?.lensFacing ?: "Unknown",
            previewSize = state.previewSize,
            onSurfaceReady = { texture, width, height ->
                repository.setPreviewSurface(texture, width, height)
            },
            onSurfaceDestroyed = repository::onPreviewSurfaceDestroyed
        )

        ConnectionStatus(state)

        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { cameraMenuExpanded = !cameraMenuExpanded },
                enabled = state.cameras.isNotEmpty() && !state.busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AstroBorder)
            ) {
                Text(
                    text = state.selectedCamera?.let {
                        "Camera ${it.cameraId}  ·  ${it.lensFacing}"
                    } ?: "No cameras found",
                    color = AstroTextPrimary,
                    fontSize = 14.sp
                )
            }
            DropdownMenu(
                expanded = cameraMenuExpanded,
                onDismissRequest = { cameraMenuExpanded = false }
            ) {
                state.cameras.forEach { camera ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Camera ${camera.cameraId}  ·  " +
                                    if (camera.canCaptureRaw) "RAW available" else "No RAW output"
                            )
                        },
                        onClick = {
                            repository.selectCamera(camera.cameraId)
                            cameraMenuExpanded = false
                        }
                    )
                }
            }
        }

        if (!state.permissionGranted) {
            Button(
                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AstroAccentDim,
                    contentColor = AstroTextPrimary
                )
            ) {
                Text("Allow camera access", fontWeight = FontWeight.SemiBold)
            }
        }

        Button(
            onClick = repository::captureRaw,
            enabled = state.canCapture,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AstroAccentDim,
                contentColor = AstroTextPrimary,
                disabledContainerColor = AstroNavy,
                disabledContentColor = AstroTextSecondary
            )
        ) {
            Text(
                text = when {
                    state.connection == CameraConnectionState.CAPTURING -> "Capturing RAW…"
                    state.selectedCamera?.canCaptureRaw == true -> "Capture RAW / DNG"
                    else -> "RAW capture unavailable"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (state.connection == CameraConnectionState.CAPTURING) {
            OutlinedButton(
                onClick = repository::cancelCapture,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AstroBorder)
            ) {
                Text("Cancel capture", color = AstroWarning, fontSize = 14.sp)
            }
        }

        if (state.selectedCamera?.canCaptureRaw == false) {
            Text(
                text = if (state.selectedCamera?.supportsRaw == true) {
                    "RAW capability is exposed, but no reported RAW output size matches the " +
                        "sensor metadata. Capture is disabled rather than risking an invalid DNG."
                } else {
                    "This camera does not expose REQUEST_AVAILABLE_CAPABILITIES_RAW. " +
                        "JPEG output is not relabeled as DNG."
                },
                color = AstroWarning,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }

        CameraInformationSection(state.selectedCamera)
        CaptureInformationSection(state)

        Text(
            text = "Runtime capabilities are read from Camera2. Physical RAW, preview orientation, " +
                "and DNG output still require validation on the Samsung Galaxy S21 Exynos.",
            color = AstroTextSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun ConnectionStatus(state: CameraUiState) {
    val statusColor = when (state.connection) {
        CameraConnectionState.PREVIEW_ACTIVE -> AstroSuccess
        CameraConnectionState.CAPTURING -> AstroAccent
        CameraConnectionState.ERROR,
        CameraConnectionState.PERMISSION_REQUIRED -> AstroWarning
        else -> AstroTextSecondary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(statusColor, CircleShape)
        )
        Text(
            text = state.message,
            color = statusColor,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
private fun CameraInformationSection(camera: CameraCapabilities?) {
    InfoSection("CAMERA INFORMATION") {
        if (camera == null) {
            InfoRow("Status", "No camera selected")
        } else {
            val focus = camera.focusCapabilities
            InfoRow("Camera ID", camera.cameraId)
            InfoRow("Lens / hardware", "${camera.lensFacing}  ·  ${camera.hardwareLevel}")
            InfoRow(
                "Sensor orientation",
                camera.sensorOrientationDegrees?.let { "$it°" } ?: "Not reported"
            )
            InfoRow("Active array", camera.activeArraySize?.toString() ?: "Not reported")
            InfoRow(
                "Pre-correction array",
                camera.preCorrectionActiveArraySize?.toString() ?: "Not reported"
            )
            InfoRow("Pixel array", camera.pixelArraySize?.toString() ?: "Not reported")
            InfoRow(
                "RAW_SENSOR",
                if (camera.supportsRaw) "Capability exposed" else "Not exposed by this camera"
            )
            InfoRow(
                "RAW output",
                if (camera.canCaptureRaw) "Available" else "Unavailable or incomplete metadata"
            )
            InfoRow(
                "ISO range",
                camera.isoRange?.format("ISO", decimals = 0) ?: "Not reported"
            )
            InfoRow(
                "Exposure time",
                camera.exposureTimeRange?.format("s", decimals = 3) ?: "Not reported"
            )
            InfoRow(
                "Focus type",
                when (focus.type) {
                    FocusType.AUTOFOCUS -> "Autofocus"
                    FocusType.MANUAL_FOCUS -> "Application-controlled focus"
                    FocusType.FIXED_FOCUS -> "Fixed focus"
                    FocusType.UNKNOWN -> "Not determined from reported values"
                }
            )
            InfoRow(
                "AF modes",
                focus.availableAfModes?.joinToString { it.name } ?: "Not reported"
            )
            InfoRow(
                "Minimum focus distance",
                focus.minimumFocusDistance?.let { "${formatFloat(it)} diopters" } ?: "Not reported"
            )
            InfoRow(
                "Hyperfocal distance",
                focus.hyperfocalDistance?.let { "${formatFloat(it)} m" } ?: "Not reported"
            )
            InfoRow(
                "Focus distance calibration",
                focus.focusDistanceCalibration.name.replace('_', ' ')
            )
            InfoRow(
                "Focal lengths",
                if (camera.focalLengthsMm.isEmpty()) {
                    "Not reported"
                } else {
                    camera.focalLengthsMm.joinToString { "${formatFloat(it)} mm" }
                }
            )
            InfoRow(
                "Physical cameras",
                if (camera.physicalCameraIds.isEmpty()) {
                    "Not reported"
                } else {
                    camera.physicalCameraIds.joinToString()
                }
            )
            InfoRow(
                "Capabilities",
                if (camera.capabilities.isEmpty()) "Not reported" else camera.capabilities.joinToString()
            )
        }
    }
}

@Composable
private fun CaptureInformationSection(state: CameraUiState) {
    val capture = state.capture
    InfoSection("CAPTURE INFORMATION") {
        InfoRow("Status", capture.status)
        InfoRow("Filename", capture.fileName ?: "Not captured")
        InfoRow("Format", capture.format)
        InfoRow("Timestamp", capture.capturedAt ?: "Not captured")
        InfoRow("ISO", capture.metadata?.iso?.toString() ?: "Not reported")
        InfoRow("Exposure", capture.metadata?.exposureTimeText() ?: "Not reported")
        capture.filePath?.let { InfoRow("Saved location", it) }
        capture.error?.let { InfoRow("Error", it, error = true) }
    }
}

@Composable
private fun InfoSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = AstroNavy,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AstroBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                color = AstroTextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp
            )
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, error: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = AstroTextSecondary, fontSize = 11.sp)
        Text(
            text = value,
            color = if (error) AstroWarning else AstroTextPrimary,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
    }
}

private fun formatFloat(value: Float): String = String.format(Locale.US, "%.2f", value)
