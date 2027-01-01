package com.astrocore.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astrocore.ui.theme.AstroAccent
import com.astrocore.ui.theme.AstroBlack
import com.astrocore.ui.theme.AstroBorder
import com.astrocore.ui.theme.AstroNavy
import com.astrocore.ui.theme.AstroTextPrimary
import com.astrocore.ui.theme.AstroTextSecondary

@Composable
fun AboutScreen(
    engineStatus: EngineStatus,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AstroBlack)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        OutlinedButton(
            onClick = onBackClick,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, AstroBorder)
        ) {
            Text(
                text = "←  Back",
                color = AstroTextPrimary,
                fontSize = 14.sp
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ABOUT",
                color = AstroAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.6.sp
            )
            Text(
                text = "AstroCore",
                color = AstroTextPrimary,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Phase 3 bounded processing prototype  ·  version 0.1.0",
                color = AstroTextSecondary,
                fontSize = 14.sp
            )
        }

        Surface(
            color = AstroNavy,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AstroBorder)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "TECHNICAL DIRECTION",
                    color = AstroTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp
                )
                AboutLine("Target device", "Samsung Galaxy S21 Exynos (first test device)")
                AboutLine("Application", "Kotlin, Jetpack Compose, Camera2 + RAW/DNG (Phase 2)")
                AboutLine("Processing engine", "C++ via Android NDK, CMake, JNI; bounded DNG tiles")
                AboutLine(
                    "Native engine",
                    if (engineStatus is EngineStatus.Ready) engineStatus.version else "Not loaded"
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "PRINCIPLES",
                color = AstroTextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp
            )
            Text(
                text = "Camera capabilities are queried at runtime, never assumed. Original frames " +
                    "are preserved unchanged. The engine reconstructs only what was captured — " +
                    "no generative invention of astronomical detail.",
                color = AstroTextSecondary,
                fontSize = 14.sp,
                lineHeight = 22.sp
            )
            Text(
                text = "AstroCore is an independent implementation and does not reproduce " +
                    "manufacturer-proprietary camera algorithms.",
                color = AstroTextSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Phase 3 adds bounded DNG alignment, stacking, and exports. Physical-device and image-quality validation remains pending.",
            color = AstroTextSecondary,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun AboutLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = AstroTextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = AstroTextPrimary,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
    }
}
