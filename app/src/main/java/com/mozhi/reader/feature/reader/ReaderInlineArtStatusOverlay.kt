package com.mozhi.reader.feature.reader

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import kotlinx.coroutines.delay

/** Slow-breathing dot used by the in-place redraw status strip; pure visual alpha animation. */
@Composable
internal fun ReaderBreathingDot(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "reader-breathing-dot")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 760), RepeatMode.Reverse),
        label = "reader-breathing-dot-alpha"
    )
    Box(modifier = modifier.alpha(alpha).clip(CircleShape).background(color))
}

/**
 * Zero-reflow overlay pill shown after an in-place redraw successfully swaps in a new version.
 * It floats above the page without touching EmbeddedArtLayout's pagination coordinates.
 */
@Composable
internal fun ReaderInlineArtStatusOverlay(
    completedTick: Long,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    displayMillis: Long = 3_200L
) {
    var visible by remember { mutableStateOf(false) }
    var seenTick by remember { mutableStateOf(completedTick) }
    LaunchedEffect(completedTick) {
        if (completedTick > seenTick) {
            seenTick = completedTick
            visible = true
            delay(displayMillis)
            visible = false
        } else if (completedTick < seenTick) {
            seenTick = completedTick
        }
    }
    if (!visible) return
    Box(
        modifier.fillMaxWidth().statusBarsPadding().padding(top = 44.dp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = palette.glassStrong,
            contentColor = palette.onBackground,
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.28f)),
            shadowElevation = 2.dp,
            modifier = Modifier.testTag("reader-inline-art-done-pill")
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(palette.accent))
                Text(
                    stringResource(R.string.v132_reader_inline_done_switch_hint),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}