package com.mozhi.reader.feature.reader
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

/** Selection hooks for [readerPageTouch]; a null hook set disables long-press selection. */
interface SelectionGestureHooks {
    val isActive: Boolean

    /** Returns true when the long press landed on text and selection took the gesture over. */
    fun begin(position: Offset): Boolean

    /**
     * Returns true when a DOWN within [radiusPx] of a selection handle grabbed it; the gesture
     * then feeds [drag]/[end] instead of the page-turn driver.
     */
    fun grabHandle(position: Offset, radiusPx: Float): Boolean
    fun drag(position: Offset)
    fun end()
    fun clear()
}

/**
 * Feeds raw pointer events to the driver, Legado-style: every gesture inside the reader is owned
 * here. Taps fall through to [onTap] with the down position; `fromAbort` mirrors Legado's
 * `isAbortAnim` — a tap that interrupted a settle suppresses only the center action, side-zone
 * turns still fire so rapid tapping never drops a page.
 *
 * Long-press semantics also follow Legado's `ReadView`: 600ms without crossing the page slop
 * enters selection (the drag then extends it); once a selection is showing, a DOWN on either
 * handle drags that edge, while a DOWN anywhere else clears it and that gesture's tap actions
 * are swallowed (`pressOnTextSelected`).
 */
fun Modifier.readerPageTouch(
    enabled: Boolean,
    driver: PageTurnDriver,
    selection: SelectionGestureHooks? = null,
    onImageLongPress: ((Offset) -> Boolean)? = null,
    onBookmarkPull: ((Float) -> Unit)? = null,
    onAddBookmark: (() -> Unit)? = null,
    preserveSelectionOnTap: Boolean = false,
    onTap: (position: Offset, fromAbort: Boolean) -> Unit
): Modifier = pointerInput(enabled, driver, selection, onAddBookmark != null, preserveSelectionOnTap) {
    if (!enabled) return@pointerInput
    val slop = viewConfiguration.touchSlop
    val handleGrabRadius = 24.dp.toPx()
    val bookmarkDistance = 144.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        driver.setViewport(size.width.toFloat(), size.height.toFloat())
        val hadSelection = selection?.isActive == true && !preserveSelectionOnTap
        var selecting = false
        if (hadSelection) {
            selecting = selection?.grabHandle(down.position, handleGrabRadius) == true
            if (!selecting) selection?.clear()
        }
        driver.pixelsPerDp = density
        driver.onDown(down.position.x, down.position.y, down.uptimeMillis)
        val resumedCurl = driver.mode == PageTurnDriver.Mode.MODERN_CURL && driver.isRunning
        var bookmarkGesture = if (!hadSelection && !resumedCurl && onAddBookmark != null) {
            PullBookmarkGesture(slop, bookmarkDistance, minimumDurationMs = BOOKMARK_PULL_MIN_DURATION_MS)
        } else null
        val pointerId = down.id
        var upPosition = down.position
        var longPressFired = false
        var slopCrossed = resumedCurl
        var lastUptime = down.uptimeMillis
        var released = false
        try {
            while (true) {
                val holdRemaining = bookmarkGesture?.remainingHoldMs ?: 0L
                val event = if (holdRemaining > 0L) {
                    withTimeoutOrNull(holdRemaining) { awaitPointerEvent() }
                } else if ((selection != null || onImageLongPress != null) && !preserveSelectionOnTap &&
                    !longPressFired && !slopCrossed && !hadSelection) {
                    val remaining = LONG_PRESS_TIMEOUT_MS - (lastUptime - down.uptimeMillis)
                    withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() }
                } else {
                    awaitPointerEvent()
                }
                if (event == null) {
                    if (holdRemaining > 0L) {
                        // A deliberate pull may pause at the end. Arm without lift-off jitter.
                        lastUptime += holdRemaining
                        bookmarkGesture?.move(upPosition.x - down.position.x, upPosition.y - down.position.y,
                            lastUptime - down.uptimeMillis)
                        onBookmarkPull?.invoke(bookmarkGesture?.progress ?: 0f)
                        continue
                    }
                    longPressFired = true
                    bookmarkGesture = null
                    if (onImageLongPress?.invoke(upPosition) == true) {
                        driver.cancelActiveTurn()
                        // Consume the rest of this hold: it must never become a page turn.
                        while (true) {
                            val tail = awaitPointerEvent()
                            tail.changes.forEach { it.consume() }
                            if (tail.changes.none { it.pressed }) break
                        }
                        return@awaitEachGesture
                    }
                    selecting = selection?.begin(upPosition) == true
                    continue
                }
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                // Multi-touch and a parent/overlay taking ownership cancel; neither is a release.
                if (change.isConsumed || event.changes.any { it.id != pointerId && it.pressed }) break
                upPosition = change.position
                lastUptime = change.uptimeMillis
                // Do not feed lift-off jitter into the page-turn or bookmark commit decision.
                if (!change.pressed) {
                    released = true
                    if (bookmarkGesture?.ownsGesture == true) change.consume()
                    break
                }
                if (change.positionChanged()) {
                    if (selecting) {
                        selection?.drag(change.position)
                        change.consume()
                        continue
                    }
                    val deltaX = change.position.x - down.position.x
                    val deltaY = change.position.y - down.position.y
                    if (deltaX * deltaX + deltaY * deltaY > slop * slop) slopCrossed = true
                    bookmarkGesture?.move(deltaX, deltaY, lastUptime - down.uptimeMillis)
                    if (bookmarkGesture?.ownsGesture == true) {
                        onBookmarkPull?.invoke(bookmarkGesture.progress)
                    } else {
                        driver.onMove(change.position.x, change.position.y, slop, change.uptimeMillis)
                    }
                    change.consume()
                }
            }
            if (!released) return@awaitEachGesture
            if (selecting) {
                selection?.end()
                driver.onUp(lastUptime)
                return@awaitEachGesture
            }
            if (bookmarkGesture?.ownsGesture == true) {
                driver.cancelActiveTurn()
                if (bookmarkGesture.shouldAddOnRelease()) onAddBookmark?.invoke()
                return@awaitEachGesture
            }
            val suppressTap = hadSelection || longPressFired
            when (driver.onUp(lastUptime)) {
                PageTurnDriver.UpResult.TAP -> if (!suppressTap) onTap(upPosition, false)
                PageTurnDriver.UpResult.ABORT_TAP -> if (!suppressTap) onTap(upPosition, true)
                else -> Unit
            }
        } finally {
            onBookmarkPull?.invoke(0f)
            if (!released) {
                driver.cancelActiveTurn()
                if (selecting) selection?.end()
            }
        }
    }
}

private const val LONG_PRESS_TIMEOUT_MS = 600L
private const val BOOKMARK_PULL_MIN_DURATION_MS = 220L
