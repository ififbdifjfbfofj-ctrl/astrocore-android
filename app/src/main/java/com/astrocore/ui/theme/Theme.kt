package com.astrocore.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AstroColorScheme = darkColorScheme(
    primary = AstroAccent,
    onPrimary = AstroBlack,
    secondary = AstroAccentDim,
    onSecondary = AstroTextPrimary,
    background = AstroBlack,
    onBackground = AstroTextPrimary,
    surface = AstroNavy,
    onSurface = AstroTextPrimary,
    surfaceVariant = AstroNavyElevated,
    onSurfaceVariant = AstroTextSecondary,
    outline = AstroBorder,
    error = AstroWarning,
    onError = AstroBlack,
    scrim = Color(0xCC05070C)
)

@Composable
fun AstroCoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AstroColorScheme,
        content = content
    )
}
