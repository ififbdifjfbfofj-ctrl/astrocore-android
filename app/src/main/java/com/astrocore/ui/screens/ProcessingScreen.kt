package com.astrocore.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxWidthFraction
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astrocore.processing.ProcessingRepository
import com.astrocore.processing.ProcessingSettings
import com.astrocore.processing.ProcessingStatus
import com.astrocore.processing.StackMode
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
fun ProcessingScreen(
    repository: ProcessingRepository,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by repository.uiState.collectAsState()
    var settings by remember { mutableStateOf(ProcessingSettings()) }
    var stackMenuExpanded by remember { mutableStateOf(false) }
    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> repository.importFiles(uris) }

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
                text = "PROCESSING ENGINE",
                color = AstroAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.4.sp
            )
        }

        Text(
            text = "Align and stack captured or imported RAW frames. Source DNGs are read-only; " +
                "processing uses bounded tiles and temporary disk caches.",
            color = AstroTextSecondary,
            fontSize = 13.sp,
            lineHeight = 20.sp
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { documentPicker.launch(arrayOf("*/*")) },
                enabled = !state.running,
                modifier = Modifier.weight(1f).height(46.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AstroAccentDim,
                    contentColor = AstroTextPrimary
                )
            ) {
                Text("Choose DNGs", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = repository::refreshFiles,
                enabled = !state.running,
                modifier = Modifier.height(46.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AstroBorder)
            ) {
                Text("Refresh", color = AstroTextPrimary, fontSize = 14.sp)
            }
        }

        Surface(
            color = AstroNavy,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AstroBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "SOURCE FRAMES  ·  ${state.availableFiles.size}",
                        color = AstroTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp
                    )
                    Text(
                        text = "${state.selectedPaths.size} selected",
                        color = AstroAccent,
                        fontSize = 12.sp
                    )
                }
                if (state.availableFiles.isEmpty()) {
                    Text(
                        text = "No DNG/TIFF files found. Capture RAW frames or choose files above.",
                        color = AstroTextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                } else {
                    state.availableFiles.take(40).forEach { file ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = file.path in state.selectedPaths,
                                onCheckedChange = { repository.toggleFile(file.path) },
                                enabled = !state.running
                            )
                            Column(modifier = Modifier.padding(start = 4.dp)) {
                                Text(
                                    text = file.name,
                                    color = AstroTextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${file.sizeBytes / 1024} KB  ·  ${file.path}",
                                    color = AstroTextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                    if (state.availableFiles.size > 40) {
                        Text(
                            text = "Showing 40 of ${state.availableFiles.size} files",
                            color = AstroTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = repository::selectAll,
                        enabled = !state.running && state.availableFiles.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AstroBorder)
                    ) {
                        Text("Select all", color = AstroTextPrimary, fontSize  = 12.sp)
                    }
                    OutlinedButton(
                        onClick = repository::clearSelection,
                        enabled = !state.running,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AstroBorder)
                    ) {
                        Text("Clear", color = AstroTextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        Surface(
            color = AstroNavy,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AstroBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "PROCESSING SETTINGS",
                    color = AstroTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp
                )
                Box {
                    OutlinedButton(
                        onClick = { stackMenuExpanded = !stackMenuExpanded },
                        enabled = !state.running,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AstroBorder)
                    ) {
                        Text(
                            text = "Stack: ${settings.stackMode.name.replace('_', ' ')}",
                            color = AstroTextPrimary,
                            fontSize = 14.sp
                        )
                    }
                    DropdownMenu(
                        expanded = stackMenuExpanded,
                        onDismissRequest = { stackMenuExpanded = false }
                    ) {
                        StackMode.values().forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.name.replace('_', ' ')) },
                                onClick = {
                                    settings = settings.copy(stackMode = mode)
                                    stackMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                SettingSlider(
                    label = "Denoise strength",
                    value = settings.denoiseStrength,
                    range = 0.0f..1.0f,
                    enabled = !state.running,
                    onValueChange = { settings = settings.copy(denoiseStrength = it) }
                )
                SettingSlider(
                    label = "Sigma clipping",
                    value = settings.sigma,
                    range = 0.5f..6.0f,
                    enabled = !state.running,
                    onValueChange = { settings = settings.copy(sigma = it) }
                )
                SettingSlider(
                    label = "Exposure",
                    value = settings.exposure,
                    range = 0.1f..4.0f,
                    enabled = !state.running,
                    onValueChange = { settings = settings.copy(exposure = it) }
                )
                SettingSlider(
                    label = "Gamma",
                    value = settings.gamma,
                    range = 0.5f..2.5f,
                    enabled = !state.running,
                    onValueChange = { settings = settings.copy(gamma = it) }
                )
            }
        }

        Button(
            onClick = { repository.startProcessing(settings) },
            enabled = !state.running && state.selectedPaths.size >= 2,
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
                text = if (state.running) "Processing…" else "Align, stack & export",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (state.running) {
            OutlinedButton(
                onClick = repository::cancel,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AstroWarning)
            ) {
                Text("Cancel processing", color = AstroWarning, fontSize = 14.sp)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = state.message,
                    color = when (state.status) {
                        ProcessingStatus.FAILED -> AstroWarning
                        ProcessingStatus.SUCCEEDED -> AstroSuccess
                        else -> AstroTextPrimary
                    },
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(state.progress * 100).toInt()}%",
                    color = AstroAccent,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(AstroBorder, RoundedCornerShape(4.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidthFraction(state.progress.coerceIn(0.0f, 1.0f))
                        .fillMaxHeight()
                        .background(AstroAccent, RoundedCornerShape(4.dp))
                )
            }
            state.error?.let {
                Text(
                    text = it,
                    color = AstroWarning,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }

        state.result?.let { result ->
            Surface(
                color = AstroNavy,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AstroBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text(
                        text = "RESULT  ·  ${result.width}×${result.height}  ·  ${result.frameCount} frames",
                        color = AstroSuccess,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoLine("PNG", result.pngPath)
                    result.jpegPath?.let { InfoLine("JPEG (bounded)", it) }
                    InfoLine("Report", result.reportPath)
                    Text(
                        text = "Elapsed ${result.elapsedMillis} ms. Settings and source metadata are recorded in the report.",
                        color = AstroTextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                    result.alignments.forEach { alignment ->
                        Text(
                            text = "${alignment.frameName}: ${alignment.inlierCount}/${alignment.starCount} inliers, " +
                                "residual ${String.format(Locale.US, "%.2f", alignment.residualPixels)} px, " +
                                "translation (${String.format(Locale.US, "%.1f", alignment.translationX)}, " +
                                String.format(Locale.US, "%.1f", alignment.translationY) + "), " +
                                "rotation ${String.format(Locale.US, "%.2f", alignment.rotationDegrees)}°",
                            color = AstroTextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }

        Text(
            text = "Decoder support is intentionally explicit: 16-bit single-sample CFA DNGs with " +
                "uncompressed, PackBits, or Deflate strips. Unsupported compression, tiled images, " +
                "predictors, and failed star alignment produce an error rather than an identity result.",
            color = AstroTextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "$label  ·  ${String.format(Locale.US, "%.2f", value)}",
            color = AstroTextPrimary,
            fontSize = 12.sp
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = AstroTextSecondary, fontSize = 11.sp)
        Text(value, color = AstroTextPrimary, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
