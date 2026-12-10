package com.mozhi.reader.feature.bookshelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.ShelfGroupEntity
import kotlinx.coroutines.delay
import com.mozhi.reader.ui.rememberAnimationsEnabled
import kotlin.math.abs
import kotlin.math.sign

internal class ShelfGroupMotionState internal constructor() {
    internal val contentOffset = Animatable(0f)
    internal var barVisible by mutableStateOf(false)
    internal var contentSettling = false
    private var swipeActive by mutableStateOf(false)
    private var activityId by mutableIntStateOf(0)

    internal fun onSwipeActivity(active: Boolean) {
        swipeActive = active
        barVisible = true
        activityId++
    }

    internal fun onGroupSelected() {
        swipeActive = false
        barVisible = true
        activityId++
    }

    internal fun timerKey() = swipeActive to activityId
    internal fun isSwipeActive() = swipeActive
}

@Composable
internal fun rememberShelfGroupMotion(
    groups: List<ShelfGroupEntity>,
    selectedGroupId: Long?,
    ungroupedOnly: Boolean
): ShelfGroupMotionState {
    val motion = remember { ShelfGroupMotionState() }
    val animationsEnabled = rememberAnimationsEnabled()
    val selectedIndex = remember(groups, selectedGroupId, ungroupedOnly) {
        shelfGroupSelectionIndex(shelfGroupSelections(groups), selectedGroupId, ungroupedOnly).coerceAtLeast(0)
    }
    val offsetPx = with(LocalDensity.current) { 28.dp.toPx() }
    var previousIndex by remember { mutableIntStateOf(selectedIndex) }
    val timerKey = motion.timerKey()
    LaunchedEffect(timerKey) {
        if (motion.barVisible && !motion.isSwipeActive()) {
            delay(1_400)
            motion.barVisible = false
        }
    }
    LaunchedEffect(selectedIndex, animationsEnabled) {
        val direction = (selectedIndex - previousIndex).sign
        previousIndex = selectedIndex
        if (direction != 0 && animationsEnabled) {
            if (!motion.contentSettling) {
                motion.contentOffset.snapTo(direction * offsetPx)
            } else if (motion.contentOffset.value.sign != direction.toFloat()) {
                // A reversal retargets from the current frame rather than teleporting to the other side.
                motion.contentOffset.animateTo(direction * offsetPx, tween(100))
            }
            motion.contentSettling = true
            motion.contentOffset.animateTo(
                0f,
                spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow)
            )
            motion.contentSettling = false
        } else {
            motion.contentOffset.snapTo(0f)
            motion.contentSettling = false
        }
    }
    return motion
}

/** Only book entries move; the group picker and the rest of the shelf header remain anchored. */
internal fun Modifier.shelfGroupContentMotion(motion: ShelfGroupMotionState?): Modifier =
    if (motion == null) this else graphicsLayer {
        translationX = motion.contentOffset.value
        alpha = 1f - (abs(motion.contentOffset.value) / (28.dp.toPx() * 4f)).coerceIn(0f, 0.2f)
    }
