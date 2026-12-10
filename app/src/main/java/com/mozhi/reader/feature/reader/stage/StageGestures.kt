package com.mozhi.reader.feature.reader.stage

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

/** 演出内容层的手势；按钮消费的触摸不翻拍，长按快进在松手或取消时结束。 */
@Composable
internal fun Modifier.stageGestures(
    onAdvance: () -> Unit,
    onPrevious: () -> Unit,
    onSwipeUp: () -> Unit,
    onExit: () -> Unit,
    onSkipping: (Boolean) -> Unit
): Modifier {
    val currentAdvance by rememberUpdatedState(onAdvance)
    val currentPrevious by rememberUpdatedState(onPrevious)
    val currentSwipeUp by rememberUpdatedState(onSwipeUp)
    val currentExit by rememberUpdatedState(onExit)
    val currentSkipping by rememberUpdatedState(onSkipping)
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
                    if (!change.pressed) { released = change.position; break }
                }
            } == null
            if (timedOut && !moved && !consumed) {
                currentSkipping(true)
                try {
                    while (awaitPointerEvent().changes.any { it.pressed }) { /* 等待松手。 */ }
                } finally {
                    currentSkipping(false)
                }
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
                dy > swipeDown && abs(dy) > abs(dx) -> currentExit()
                !moved -> currentAdvance()
            }
        }
    }
}
