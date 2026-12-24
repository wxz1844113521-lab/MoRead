package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fullscreen curtain-compare overlay with synchronized pinch-to-zoom (up to 3x) & pan,
 * smooth horizontal curtain divider drag, auto-hiding corner badges during drag,
 * short-tap temporary full peek, and a 3-action bottom decision bar.
 */
@Composable
internal fun ReaderIllustrationCompareOverlay(
    state: CurtainCompareState,
    onStateChange: (CurtainCompareState) -> Unit,
    onExit: () -> Unit,
    onAdopt: (CompareVersionItem) -> Unit,
    onDeleteConfirmed: (CompareVersionItem) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var decisionBarHeightPx by remember { mutableIntStateOf(0) }
    var pickerOpen by remember { mutableStateOf(false) }
    var confirmDeleteOpen by remember { mutableStateOf(false) }

    val leftRequest = remember(state.left.path) { ImageRequest.Builder(context).data(File(state.left.path)).build() }
    val rightRequest = remember(state.right.path) { ImageRequest.Builder(context).data(File(state.right.path)).build() }

    val effectiveSplit = when (state.peekSide) {
        ComparePeekSide.LEFT -> 1f
        ComparePeekSide.RIGHT -> 0f
        null -> state.splitFraction
    }

    val leftLabel = if (state.left.isAdoptedCurrent) {
        stringResource(R.string.sw_compare_badge_current)
    } else {
        stringResource(R.string.sw_compare_badge_version, state.left.versionNumber)
    }
    val rightLabel = if (state.right.isAdoptedCurrent) {
        stringResource(R.string.sw_compare_badge_current)
    } else {
        stringResource(R.string.sw_compare_badge_new_version, state.right.versionNumber)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("reader-curtain-compare-overlay")
    ) {
        // Synchronized compare canvas
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { canvasSize = it }
                .pointerInput(state.versions, state.peekSide) {
                    val touchSlop = viewConfiguration.touchSlop
                    val dividerGrabPx = with(density) { 42.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        val startTime = down.uptimeMillis
                        var lastTime = startTime
                        var moved = false
                        var multiTouch = false
                        var draggingCurtain = false
                        val dividerPx = canvasSize.width * state.splitFraction
                        if (abs(startX - dividerPx) <= dividerGrabPx || scale <= 1.05f) {
                            draggingCurtain = true
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            lastTime = event.changes.maxOfOrNull { it.uptimeMillis } ?: lastTime
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                multiTouch = true
                                draggingCurtain = false
                                onStateChange(state.copy(draggingDivider = false, peekSide = null))
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val nextScale = (scale * zoom).coerceIn(1f, ReaderIllustrationCompareLogic.MAX_ZOOM)
                                scale = nextScale
                                if (nextScale > 1.05f) {
                                    val maxX = canvasSize.width * (nextScale - 1f) / 2f
                                    val maxY = canvasSize.height * (nextScale - 1f) / 2f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                                event.changes.forEach { it.consume() }
                            } else {
                                val pan = event.calculatePan()
                                if (abs(pan.x) > 0.5f || abs(pan.y) > 0.5f) {
                                    val dist = abs(pressed.first().position.x - startX)
                                    if (dist > touchSlop) moved = true
                                }
                                if (moved && draggingCurtain && canvasSize.width > 0) {
                                    val fraction = ReaderIllustrationCompareLogic.clampSplit(
                                        pressed.first().position.x / canvasSize.width.toFloat()
                                    )
                                    onStateChange(
                                        state.copy(
                                            splitFraction = fraction,
                                            draggingDivider = true,
                                            peekSide = null
                                        )
                                    )
                                    event.changes.forEach { it.consume() }
                                } else if (moved && scale > 1.05f) {
                                    val maxX = canvasSize.width * (scale - 1f) / 2f
                                    val maxY = canvasSize.height * (scale - 1f) / 2f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                        if (draggingCurtain && state.draggingDivider) {
                            onStateChange(state.copy(draggingDivider = false))
                        } else if (!multiTouch && !moved && (lastTime - startTime) < 280L && canvasSize.width > 0) {
                            // Short tap on one side temporarily peeks full image; tapping again restores curtain.
                            val tappedLeft = startX < canvasSize.width * state.splitFraction
                            val nextPeek = when {
                                state.peekSide != null -> null
                                tappedLeft -> ComparePeekSide.LEFT
                                else -> ComparePeekSide.RIGHT
                            }
                            onStateChange(state.copy(peekSide = nextPeek, draggingDivider = false))
                        }
                    }
                }
        ) {
            // Right image (full layer behind)
            AsyncImage(
                model = rightRequest,
                contentDescription = rightLabel,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
            )
            // Left image (clipped to [0 .. effectiveSplit * width])
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        clipRect(right = size.width * effectiveSplit) {
                            this@drawWithContent.drawContent()
                        }
                    }
            ) {
                AsyncImage(
                    model = leftRequest,
                    contentDescription = leftLabel,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            }

            // 1px translucent hairline (stops cleanly above the bottom decision bar and keeps center knob crisp)
            if (state.peekSide == null && canvasSize.width > 0) {
                val dividerX = (canvasSize.width * effectiveSplit).roundToInt()
                val knobPx = with(density) { 40.dp.roundToPx() }
                val fallbackBottomReserve = with(density) { 84.dp.roundToPx() }
                val bottomReserve = if (decisionBarHeightPx > 0) decisionBarHeightPx else fallbackBottomReserve
                val bottomLineEnd = (canvasSize.height - bottomReserve).coerceAtLeast(0)
                val centerY = canvasSize.height / 2
                val topLineBottom = (centerY - knobPx / 2).coerceAtLeast(0)
                val bottomLineTop = (centerY + knobPx / 2).coerceAtMost(bottomLineEnd)
                val bottomLineHeightPx = (bottomLineEnd - bottomLineTop).coerceAtLeast(0)
                Box(
                    Modifier
                        .offset { IntOffset(dividerX - 1, 0) }
                        .width(1.dp)
                        .height(with(density) { topLineBottom.toDp() })
                        .background(Color.White.copy(alpha = 0.78f))
                )
                if (bottomLineHeightPx > 0) {
                    Box(
                        Modifier
                            .offset { IntOffset(dividerX - 1, bottomLineTop) }
                            .width(1.dp)
                            .height(with(density) { bottomLineHeightPx.toDp() })
                            .background(Color.White.copy(alpha = 0.78f))
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xE8141416),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.72f)),
                    modifier = Modifier
                        .offset { IntOffset(dividerX - knobPx / 2, centerY - knobPx / 2) }
                        .size(40.dp)
                        .testTag("reader-curtain-knob")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.CompareArrows,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Top bar: strictly left "Exit compare" with status bar inset
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.56f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Surface(
                onClick = onExit,
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.48f),
                modifier = Modifier.align(Alignment.CenterStart).testTag("reader-compare-exit")
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.sw_compare_exit),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Corner labels auto-fade while dragging the curtain
        AnimatedVisibility(
            visible = !state.draggingDivider,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 14.dp, top = 58.dp)
        ) {
            CornerCompareBadge(leftLabel, "reader-compare-badge-left")
        }
        AnimatedVisibility(
            visible = !state.draggingDivider,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 14.dp, top = 58.dp)
        ) {
            CornerCompareBadge(rightLabel, "reader-compare-badge-right")
        }

        // Bottom 3-action decision bar (strict navigation bar inset)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { decisionBarHeightPx = it.height }
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF1C1C1E).copy(alpha = 0.82f),
                modifier = Modifier.fillMaxWidth().testTag("reader-compare-decision-bar")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = {
                            if (state.hasThreeOrMore) pickerOpen = true
                            else onStateChange(ReaderIllustrationCompareLogic.swapSides(state))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.testTag("reader-compare-left-btn")
                    ) {
                        Icon(Icons.Outlined.SwapHoriz, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(if (state.hasThreeOrMore) R.string.sw_compare_pick_version else R.string.sw_compare_swap),
                            color = Color.White.copy(alpha = 0.92f),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Button(
                        onClick = { onAdopt(state.right) },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.rightIsAlreadyCurrent) Color.White.copy(alpha = 0.22f)
                            else Color(0xFFEDE7DC),
                            contentColor = if (state.rightIsAlreadyCurrent) Color.White.copy(alpha = 0.9f)
                            else Color(0xFF1A1917)
                        ),
                        modifier = Modifier.weight(1f).testTag("reader-compare-adopt-btn")
                    ) {
                        Text(
                            stringResource(if (state.rightIsAlreadyCurrent) R.string.sw_compare_keep_current else R.string.sw_compare_adopt_new),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    val deleteTint = Color(0xFFFFB4AB)
                    TextButton(
                        onClick = { confirmDeleteOpen = true },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.testTag("reader-compare-delete-btn")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, tint = deleteTint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(
                            stringResource(R.string.sw_compare_delete_new),
                            color = deleteTint,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        CompareVersionPickerSheet(
            state = state,
            onPickLeft = { onStateChange(ReaderIllustrationCompareLogic.selectLeft(state, it)) },
            onPickRight = { onStateChange(ReaderIllustrationCompareLogic.selectRight(state, it)) },
            onDismiss = { pickerOpen = false }
        )
    }

    if (confirmDeleteOpen) {
        CompareDeleteConfirmDialog(
            label = rightLabel,
            onConfirm = {
                confirmDeleteOpen = false
                onDeleteConfirmed(state.right)
            },
            onDismiss = { confirmDeleteOpen = false }
        )
    }
}
