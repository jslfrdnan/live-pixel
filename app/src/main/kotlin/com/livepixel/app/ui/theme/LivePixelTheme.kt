package com.livepixel.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0C0B12)
val StudioSurface = Color(0xFF161423)
val StudioCard = Color(0xFF1E1B30)
val PixelCyan = Color(0xFF48E5FF)
val PixelViolet = Color(0xFF9D7CFF)
val PixelGold = Color(0xFFFFE066)
val InkMuted = Color(0xFF9E9BB2)

private val LivePixelColorScheme = darkColorScheme(
    primary = PixelCyan,
    onPrimary = Color(0xFF07131A),
    secondary = PixelViolet,
    onSecondary = Color.White,
    tertiary = PixelGold,
    background = ObsidianBg,
    onBackground = Color(0xFFF3F2FA),
    surface = StudioSurface,
    onSurface = Color(0xFFF3F2FA),
    surfaceVariant = StudioCard,
    onSurfaceVariant = InkMuted,
    outline = Color(0xFF332E4D),
)

@Composable
fun LivePixelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LivePixelColorScheme,
        content = content,
    )
}
