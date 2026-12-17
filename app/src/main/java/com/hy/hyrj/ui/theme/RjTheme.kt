package com.hy.hyrj.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 与原 Flutter 主题一致的配色（seed 1E88E5 / 浅色背景 F2F3F5）。 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF1E88E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF001B3F),
    secondaryContainer = Color(0xFFD3E3FD),
    onSecondaryContainer = Color(0xFF001B3F),
    background = Color(0xFFF2F3F5),
    onBackground = Color(0xFF1A1C1E),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFE7E9ED),
    onSurfaceVariant = Color(0xFF6A6E76),
    outlineVariant = Color(0xFFE0E3E8),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FCAFF),
    onPrimary = Color(0xFF003062),
    primaryContainer = Color(0xFF00468C),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondaryContainer = Color(0xFF00468C),
    onSecondaryContainer = Color(0xFFD3E3FD),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE2E2E6),
    surface = Color(0xFF1A1F24),
    onSurface = Color(0xFFE2E2E6),
    surfaceVariant = Color(0xFF242A31),
    onSurfaceVariant = Color(0xFF8A9099),
    outlineVariant = Color(0xFF333A42),
    error = Color(0xFFFFB4AB),
)

@Composable
fun RjTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
