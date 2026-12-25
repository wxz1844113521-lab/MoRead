package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal enum class VnTapZoneAction {
    PREVIOUS,
    ADVANCE
}

/** Standard VN tap zone mapping: left ~28% goes back, center & right advance/reveal. */
internal fun vnTapZoneAction(x: Float, width: Float): VnTapZoneAction {
    if (width <= 0f) return VnTapZoneAction.ADVANCE
    return if (x < width * 0.28f) VnTapZoneAction.PREVIOUS else VnTapZoneAction.ADVANCE
}

/**
 * Visual novel stage gesture handler:
 * - Quick tap left ~28% -> previous line; center/right -> reveal typewriter or next line.
 * - Long press -> open unobstructed fullscreen artwork viewer (never conflicts with tap!).
 * - Swipe right -> previous; swipe up -> reveal top tools; swipe down -> hide dialogue.
 */
@Composable
internal fun Modifier.vnStageGestures(
    onPrevious: () -> Unit,
    onAdvance: () -> Unit,
    onLongPressArtwork: () -> Unit,
    onSwipeUp: () -> Unit,
    onSwipeDown: () -> Unit
): Modifier {
    val currentPrevious by rememberUpdatedState(onPrevious)
    val currentAdvance by rememberUpdatedState(onAdvance)
    val currentLongPress by rememberUpdatedState(onLongPressArtwork)
    val currentSwipeUp by rememberUpdatedState(onSwipeUp)
    val currentSwipeDown by rememberUpdatedState(onSwipeDown)
    return pointerInput(Unit) {
        val swipeBack = 60.dp.toPx()
        val swipeUp = 60.dp.toPx()
        val swipeDown = 100.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.isConsumed) return@awaitEachGesture
            val start = down.position
            var moved = false
            var consumed = false
            var released: Offset? = null
            val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || event.changes.count { it.pressed } > 1) consumed = true
                    if ((change.position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!change.pressed) {
                        released = change.position
                        break
                    }
                }
            } == null
            if (timedOut && !moved && !consumed) {
                currentLongPress()
                while (awaitPointerEvent().changes.any { it.pressed }) { /* wait for release */ }
                return@awaitEachGesture
            }
            while (released == null) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || event.changes.count { it.pressed } > 1) consumed = true
                if ((change.position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                if (!change.pressed) released = change.position
            }
            val end = released ?: return@awaitEachGesture
            if (consumed) return@awaitEachGesture
            val dx = end.x - start.x
            val dy = end.y - start.y
            when {
                dx > swipeBack && abs(dx) > abs(dy) -> currentPrevious()
                dy < -swipeUp && abs(dy) > abs(dx) -> currentSwipeUp()
                dy > swipeDown && abs(dy) > abs(dx) -> currentSwipeDown()
                !moved -> when (vnTapZoneAction(end.x, size.width.toFloat())) {
                    VnTapZoneAction.PREVIOUS -> currentPrevious()
                    VnTapZoneAction.ADVANCE -> currentAdvance()
                }
            }
        }
    }
}
