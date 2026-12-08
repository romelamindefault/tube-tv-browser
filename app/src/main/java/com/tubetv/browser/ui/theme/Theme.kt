package com.tubetv.browser.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TvColors {
    val Background = Color(0xFF0A0D12)
    val Surface = Color(0xFF131822)
    val SurfaceElevated = Color(0xFF1A2230)
    val SurfaceFocused = Color(0xFF222E42)
    val BorderSubtle = Color(0xFF2B374B)
    val AccentCyan = Color(0xFF00E5FF)
    val AccentAmber = Color(0xFFFFB300)
    val AccentGreen = Color(0xFF69F0AE)
    val AccentDanger = Color(0xFFFF4D6D)
    val TextPrimary = Color(0xFFF4F7FB)
    val TextSecondary = Color(0xFF9AA8BC)
}

private val TubeTvColorScheme = darkColorScheme(
    primary = TvColors.AccentCyan,
    secondary = TvColors.AccentAmber,
    tertiary = TvColors.AccentGreen,
    background = TvColors.Background,
    surface = TvColors.Surface,
    surfaceVariant = TvColors.SurfaceElevated,
    onPrimary = Color.Black,
    onSecondary = Color.Black,
    onBackground = TvColors.TextPrimary,
    onSurface = TvColors.TextPrimary,
    onSurfaceVariant = TvColors.TextSecondary,
    error = TvColors.AccentDanger
)

@Composable
fun TubeTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TubeTvColorScheme,
        content = content
    )
}
