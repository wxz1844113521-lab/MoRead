package com.mozhi.reader.feature.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.PersonaEntity
import com.mozhi.reader.ui.components.PersonaAvatarImage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 伴读悬浮球：收起时是贴边完整可见的小圆点（图标，不露半字）；点击后展开为完整头像，
 * 始终留在屏幕内并贴边收拢，减少遮挡正文末字。4s 无交互或翻页自动收回。
 * 拖拽自由移动，松手 spring 吸到最近的屏幕边缘；位置经 [rememberSaveable] 持久化。
 */
@Composable
fun DraggableCompanionOrb(
    persona: PersonaEntity?,
    palette: ReaderPalette,
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSignal: Int = 0
) {
    if (!visible) return
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val orbSizePx = with(density) { COMPANION_ORB_SIZE.toPx() }
        val topLimitPx = with(density) { TOP_LIMIT.toPx() }
        val bottomLimitPx = with(density) { BOTTOM_LIMIT.toPx() }
        val maxXPx = (constraints.maxWidth - orbSizePx).coerceAtLeast(0f)
        val maxYPx = (constraints.maxHeight - orbSizePx - bottomLimitPx).coerceAtLeast(topLimitPx)

        var savedX by rememberSaveable { mutableStateOf(-1f) }
        var savedY by rememberSaveable { mutableStateOf(-1f) }
        val offsetX = remember { Animatable(if (savedX >= 0f) savedX else maxXPx) }
        val offsetY = remember {
            Animatable((if (savedY >= 0f) savedY else maxYPx - orbSizePx * 1.6f).coerceIn(topLimitPx, maxYPx))
        }
        var dragging by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf(false) }
        var expandToken by remember { mutableStateOf(0) }
        val orbState = remember { CompanionOrbInteractionState() }
        val currentOnClick by rememberUpdatedState(onClick)
        val scope = rememberCoroutineScope()

        fun syncOrbState() {
            dragging = orbState.dragging
            expanded = orbState.expanded
            expandToken = orbState.expandToken
        }

        fun handleOrbTap() {
            if (orbState.onTap() == CompanionOrbTapResult.OPEN_ASSISTANT) {
                currentOnClick()
            } else {
                syncOrbState()
            }
        }

        LaunchedEffect(maxXPx, maxYPx) {
            offsetX.snapTo(offsetX.value.coerceIn(0f, maxXPx))
            offsetY.snapTo(offsetY.value.coerceIn(topLimitPx, maxYPx))
        }

        // 翻页等外部交互 → 立即缩回。
        LaunchedEffect(interactionSignal) {
            if (interactionSignal > 0) {
                orbState.collapse()
                syncOrbState()
            }
        }

        // 弹出后一段时间无交互自动缩回。
        LaunchedEffect(expanded, expandToken) {
            if (expanded) {
                delay(AUTO_COLLAPSE_MS)
                orbState.collapse()
                syncOrbState()
            }
        }

        val onLeftEdge = offsetX.value + orbSizePx / 2 < constraints.maxWidth / 2f
        val visualSize by animateDpAsState(
            targetValue = companionOrbVisualSize(expanded = expanded, dragging = dragging),
            animationSpec = tween(durationMillis = 180),
            label = "orb-size"
        )
        val edgeGap by animateDpAsState(
            targetValue = companionOrbEdgeGap(expanded = expanded, dragging = dragging),
            animationSpec = tween(durationMillis = 180),
            label = "orb-edge-gap"
        )
        val visualAlignment = when {
            dragging -> Alignment.Center
            onLeftEdge -> Alignment.CenterStart
            else -> Alignment.CenterEnd
        }
        val startPadding = if (!dragging && onLeftEdge) edgeGap else 0.dp
        val endPadding = if (!dragging && !onLeftEdge) edgeGap else 0.dp

        val currentHandleTap by rememberUpdatedState(::handleOrbTap)
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        offsetX.value.roundToInt(),
                        offsetY.value.roundToInt()
                    )
                }
                .size(COMPANION_ORB_SIZE)
                .testTag("companion-orb")
                .semantics {
                    role = Role.Button
                    onClick {
                        currentHandleTap()
                        true
                    }
                }
                .pointerInput(maxXPx, maxYPx) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var movedPastSlop = false
                        var activePointer = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == activePointer } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val delta = change.position - startPos
                            if (!movedPastSlop && delta.getDistance() > slop) {
                                movedPastSlop = true
                                orbState.onDragStart()
                                syncOrbState()
                            }
                            if (movedPastSlop) {
                                val step = change.positionChange()
                                change.consume()
                                scope.launch {
                                    offsetX.snapTo((offsetX.value + step.x).coerceIn(0f, maxXPx))
                                    offsetY.snapTo((offsetY.value + step.y).coerceIn(topLimitPx, maxYPx))
                                }
                            }
                        }
                        if (movedPastSlop) {
                            scope.launch {
                                val targetX = if (offsetX.value + orbSizePx / 2 < constraints.maxWidth / 2f) 0f else maxXPx
                                offsetX.animateTo(targetX, spring(dampingRatio = 0.78f))
                                savedX = offsetX.value
                                savedY = offsetY.value
                                orbState.onDragEnd()
                                syncOrbState()
                            }
                        } else {
                            currentHandleTap()
                        }
                    }
                },
            contentAlignment = visualAlignment
        ) {
            Box(
                modifier = Modifier
                    .padding(start = startPadding, end = endPadding)
                    .size(visualSize)
                    .clip(CircleShape)
                    .testTag(
                        when {
                            dragging -> "companion-orb-dragging"
                            expanded -> "companion-orb-expanded"
                            else -> "companion-orb-collapsed"
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (expanded || dragging) {
                    PersonaAvatarImage(
                        name = persona?.name ?: "伴",
                        avatarPath = persona?.avatarPath,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape,
                        color = companionOrbCollapsedColor(palette),
                        contentColor = palette.onBackground,
                        border = BorderStroke(1.dp, palette.glassBorder),
                        shadowElevation = 2.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = stringResource(R.string.nav_companion),
                                tint = companionOrbCollapsedTint(palette),
                                modifier = Modifier.size(COMPANION_ORB_ICON_SIZE)
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun companionOrbCollapsedColor(palette: ReaderPalette) =
    palette.glassStrong.copy(alpha = 0.88f)

internal fun companionOrbCollapsedTint(palette: ReaderPalette) =
    palette.onBackground.copy(alpha = 0.72f)

internal val COMPANION_ORB_ICON_SIZE = 15.dp

internal fun companionOrbVisualSize(expanded: Boolean, dragging: Boolean): Dp =
    if (expanded || dragging) 42.dp else 30.dp

internal fun companionOrbEdgeGap(expanded: Boolean, dragging: Boolean): Dp = when {
    dragging -> 0.dp
    expanded -> 2.dp
    else -> 6.dp
}

internal val COMPANION_ORB_SIZE = 46.dp
private val TOP_LIMIT = 72.dp
private val BOTTOM_LIMIT = 48.dp
private const val AUTO_COLLAPSE_MS = 4_000L
