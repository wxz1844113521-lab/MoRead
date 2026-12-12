package com.mozhi.reader.feature.bookshelf

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.mozhi.reader.core.database.entity.ShelfGroupEntity
import com.mozhi.reader.ui.rememberAnimationsEnabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Dragging and settling share one offset; a new gesture resumes the current frame. */
internal class ShelfGroupMotionState internal constructor(private val scope: CoroutineScope) {
    internal var contentOffset by mutableFloatStateOf(0f)
        private set
    internal var viewportWidth by mutableFloatStateOf(1f)
    internal var barVisible by mutableStateOf(false)
        private set
    internal fun setBarVisible(visible: Boolean) { barVisible = visible }
    internal var previewSelection by mutableStateOf<ShelfGroupSelection?>(null)
        private set
    internal var pendingSelection by mutableStateOf<ShelfGroupSelection?>(null)
        private set
    internal var landedSelection: ShelfGroupSelection? = null
    internal var animationsEnabled = true
    private var commitDirection = 1f
    private var swipeActive by mutableStateOf(false)
    private var activityId by mutableIntStateOf(0)
    private var settling: Job? = null
    private var origin = ShelfGroupSelection(null, false)
    private var choices = emptyList<ShelfGroupSelection>()
    private var distance = 0f

    internal val previewDirection: Int get() = if (contentOffset < 0f) 1 else -1
    internal val previewProgress: Float get() = if (previewSelection == null) 0f else
        (abs(contentOffset) / viewportWidth.coerceAtLeast(1f)).coerceIn(0f, 1f)
    internal fun offsetFor(selection: ShelfGroupSelection): Float =
        if (pendingSelection == selection) commitDirection * viewportWidth + contentOffset else contentOffset

    internal fun onSwipeActivity(active: Boolean) {
        swipeActive = active
        barVisible = true
        activityId++
    }
    internal fun onGroupSelected() { cancel(); setBarVisible(true); onSwipeActivity(false) }
    internal fun timerKey() = swipeActive to activityId
    internal fun isSwipeActive() = swipeActive

    internal fun start(selections: List<ShelfGroupSelection>, selection: ShelfGroupSelection): Boolean {
        if (pendingSelection != null) return false // Wait for the committed filter's atomic UI snapshot.
        settling?.cancel()
        landedSelection = null
        origin = selection
        choices = selections
        distance = contentOffset
        onSwipeActivity(true)
        return true
    }
    internal fun drag(delta: Float) {
        if (!swipeActive) return
        distance += delta
        val index = choices.indexOf(origin)
        val next = index + if (distance < 0f) 1 else -1
        previewSelection = choices.getOrNull(next)
        contentOffset = if (!animationsEnabled) 0f else if (previewSelection == null)
            (distance * 0.18f).coerceIn(-viewportWidth * 0.12f, viewportWidth * 0.12f)
        else distance.coerceIn(-viewportWidth, viewportWidth)
    }
    internal fun release(velocity: Float, threshold: Float, onSelect: (Long?, Boolean) -> Unit) {
        if (!swipeActive) return
        val target = predictiveShelfGroupSelection(choices, origin, distance, velocity, threshold)
        previewSelection = target ?: previewSelection
        if (target != null) {
            commitDirection = if (distance < 0f) 1f else -1f
            pendingSelection = target
            onSelect(target.groupId, target.ungroupedOnly)
        }
        onSwipeActivity(false)
        settling = scope.launch {
            val end = if (target == null) 0f else -commitDirection * viewportWidth
            if (animationsEnabled) animate(contentOffset, end, velocity.coerceIn(-4_000f, 4_000f),
                spring(dampingRatio = 1f, stiffness = 420f)) { value, _ -> contentOffset = value }
            else contentOffset = end
            if (target == null) { previewSelection = null; contentOffset = 0f }
            else {
                pendingSelection = null
                landedSelection = null
                origin = target
                previewSelection = null
                contentOffset = 0f
            }
        }
    }
    internal fun cancel() {
        settling?.cancel()
        pendingSelection = null
        onSwipeActivity(false)
        settling = scope.launch {
            if (animationsEnabled) animate(contentOffset, 0f,
                animationSpec = spring(dampingRatio = 1f, stiffness = 420f)) { value, _ -> contentOffset = value }
            contentOffset = 0f
            previewSelection = null
        }
    }
    internal fun observeSelection(selection: ShelfGroupSelection) {
        if (pendingSelection == selection) {
            landedSelection = selection
            previewSelection = null
            origin = selection
        } else if (selection != origin && !swipeActive && pendingSelection == null) {
            landedSelection = null
            settling?.cancel()
            contentOffset = 0f
            previewSelection = null
            origin = selection
        }
    }
}

/** Projection uses release velocity, but never skips a group or commits a reversed flick. */
internal fun predictiveShelfGroupSelection(
    choices: List<ShelfGroupSelection>, origin: ShelfGroupSelection,
    distance: Float, velocity: Float, threshold: Float
): ShelfGroupSelection? {
    if (distance * velocity < 0f && abs(velocity) > threshold * 7f) return null
    if (abs(distance + velocity * 0.12f) < threshold) return null
    val index = choices.indexOf(origin)
    if (index < 0) return null
    return choices.getOrNull(index + if (distance < 0f) 1 else -1)
}

@Composable
internal fun rememberShelfGroupMotion(
    groups: List<ShelfGroupEntity>, selectedGroupId: Long?, ungroupedOnly: Boolean
): ShelfGroupMotionState {
    val scope = rememberCoroutineScope()
    val motion = remember { ShelfGroupMotionState(scope) }
    val animationsEnabled = rememberAnimationsEnabled()
    SideEffect { motion.animationsEnabled = animationsEnabled }
    val selection = ShelfGroupSelection(selectedGroupId, ungroupedOnly)
    // Reset in the same composition as the new filter and books, avoiding a blank landing frame.
    LaunchedEffect(selection) { motion.observeSelection(selection) }
    LaunchedEffect(groups, animationsEnabled) {
        if (motion.previewSelection != null && motion.previewSelection !in shelfGroupSelections(groups)) motion.cancel()
        if (!animationsEnabled && motion.isSwipeActive()) motion.cancel()
    }
    LaunchedEffect(motion.timerKey()) {
            if (motion.barVisible && !motion.isSwipeActive()) { delay(1_400); motion.hideBar() }
    }
    return motion
}

internal fun ShelfGroupMotionState.hideBar() { setBarVisible(false) }

/** Only book entries move; the group picker and the rest of the shelf header stay anchored. */
internal fun Modifier.shelfGroupContentMotion(
    motion: ShelfGroupMotionState?, selection: ShelfGroupSelection
): Modifier = if (motion == null) this else graphicsLayer { translationX = motion.offsetFor(selection) }
