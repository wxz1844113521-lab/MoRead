package com.mozhi.reader.feature.reader.stage

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 浮层内部的 Material 控件也使用演出色板，避免应用明暗主题与舞台不同。 */
@Composable
internal fun StageSurfaceTheme(palette: StagePalette, content: @Composable () -> Unit) {
    val surface = palette.slip.copy(alpha = 1f)
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
        background = surface, onBackground = palette.ink,
        surface = surface, onSurface = palette.ink,
        surfaceVariant = surface, onSurfaceVariant = palette.inkSoft,
        surfaceContainer = surface, surfaceContainerHigh = surface,
        surfaceContainerLow = surface, surfaceContainerHighest = surface,
        surfaceContainerLowest = surface, surfaceDim = surface, surfaceBright = surface,
        primary = palette.accent, onPrimary = if (palette.isDark) Color.Black else Color.White,
        secondary = palette.inkSoft, onSecondary = surface,
        outline = palette.inkSoft, outlineVariant = palette.inkFaint,
        error = if (palette.isDark) Color(0xFFFFB4A9) else Color(0xFF9F3326)
    ), content = content)
}
