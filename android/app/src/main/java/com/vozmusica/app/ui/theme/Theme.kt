package com.vozmusica.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioObsidian = Color(0xFF0B0D12)
val StudioSurface = Color(0xFF131722)
val StudioCard = Color(0xFF191E2D)
val StudioBorder = Color(0xFF283047)
val StudioViolet = Color(0xFF7C5CFC)
val StudioVioletLight = Color(0xFFA792FF)
val StudioAmber = Color(0xFFF5A623)
val StudioEmerald = Color(0xFF22C55E)
val StudioRed = Color(0xFFEF4444)
val StudioTextPrimary = Color(0xFFF3F5FA)
val StudioTextSecondary = Color(0xFF9AA3B8)

private val VozMusicaColorScheme = darkColorScheme(
    primary = StudioViolet,
    onPrimary = Color.White,
    secondary = StudioAmber,
    onSecondary = Color(0xFF1A1200),
    background = StudioObsidian,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioCard,
    onSurfaceVariant = StudioTextSecondary,
    error = StudioRed,
    outline = StudioBorder
)

@Composable
fun VozMusicaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VozMusicaColorScheme,
        content = content
    )
}
