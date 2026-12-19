package com.mozhi.reader.feature.bookdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ui.components.safeTopInset

/**
 * Soft paper scrim over the system status bar area. Scrolled detail content passes underneath
 * and is cleanly masked before reaching the clock instead of colliding with it.
 */
@Composable
internal fun BookDetailStatusScrim(color: Color, modifier: Modifier = Modifier) {
    val scrimHeight = safeTopInset() + 4.dp
    Box(
        modifier
            .fillMaxWidth()
            .height(scrimHeight)
            .background(
                Brush.verticalGradient(
                    0f to color.copy(alpha = 0.98f),
                    0.78f to color.copy(alpha = 0.86f),
                    1f to Color.Transparent
                )
            )
    )
}