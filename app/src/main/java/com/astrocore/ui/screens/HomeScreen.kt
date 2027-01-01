package com.astrocore.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astrocore.ui.theme.AstroAccent
import com.astrocore.ui.theme.AstroAccentDim
import com.astrocore.ui.theme.AstroBlack
import com.astrocore.ui.theme.AstroBorder
import com.astrocore.ui.theme.AstroNavy
import com.astrocore.ui.theme.AstroSuccess
import com.astrocore.ui.theme.AstroTextPrimary
import com.astrocore.ui.theme.AstroTextSecondary
import com.astrocore.ui.theme.AstroWarning

sealed interface EngineStatus {
    data class Ready(val version: String) : EngineStatus
    data class Failed(val reason: String) : EngineStatus
}

@Composable
fun HomeScreen(
    engineStatus: EngineStatus,
    onCameraClick: () -> Unit,
    onAboutClick: () -> Unit,
    onProcessingClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AstroBlack)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "PHASE 3  ·  RAW PROCESSING PROTOTYPE",
                color = AstroAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.6.sp
            )
            Text(
                text = "AstroCore",
                color = AstroTextPrimary,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
            Text(
                text = "Computational astrophotography for Android. A minimal foundation for " +
                    "capturing and stacking night-sky frames to reveal stars and the Milky Way.",
                color = AstroTextSecondary,
                fontSize = 15.sp,
                lineHeight = 23.sp
            )
        }

        Surface(
            color = AstroNavy,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AstroBorder)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "NATIVE ENGINE STATUS",
                    color = AstroTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(
                                color = when (engineStatus) {
                                    is EngineStatus.Ready -> AstroSuccess
                                    is EngineStatus.Failed -> AstroWarning
                                },
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = when (engineStatus) {
                            is EngineStatus.Ready -> "JNI bridge active"
                            is EngineStatus.Failed -> "Native library unavailable"
                        },
                        color = AstroTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = when (engineStatus) {
                        is EngineStatus.Ready -> engineStatus.version
                        is EngineStatus.Failed -> "Load error: ${engineStatus.reason}"
                    },
                    color = when (engineStatus) {
                        is EngineStatus.Ready -> AstroAccent
                        is EngineStatus.Failed -> AstroWarning
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "DEVELOPMENT STATUS",
                color = AstroTextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp
            )
            StatusRow("Android foundation: Gradle, Kotlin, Compose", done = true)
            StatusRow("Native integration: CMake, NDK, JNI smoke test", done = true)
            StatusRow("Camera2 + RAW/DNG: device validation pending", done = false)
            StatusRow("Bounded DNG stacking + exports: implemented", done = true)
            Text(
                text = "Camera2 discovery, preview, RAW/DNG capture, and tiled processing are implemented. " +
                    "Physical camera behavior and image quality remain unverified until tested on the target device.",
                color = AstroTextSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onCameraClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AstroAccentDim,
                contentColor = AstroTextPrimary
            )
        ) {
            Text(
                text = "Open Camera",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Button(
            onClick = onProcessingClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AstroNavy,
                contentColor = AstroTextPrimary
            )
        ) {
            Text(
                text = "Process DNG Frames",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        OutlinedButton(
            onClick = onAboutClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, AstroBorder)
        ) {
            Text(
                text = "About AstroCore",
                color = AstroTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun StatusRow(label: String, done: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(
                    color = if (done) AstroSuccess else AstroBorder,
                    shape = CircleShape
                )
        )
        Text(
            text = label,
            color = if (done) AstroTextPrimary else AstroTextSecondary,
            fontSize = 14.sp
        )
    }
}
