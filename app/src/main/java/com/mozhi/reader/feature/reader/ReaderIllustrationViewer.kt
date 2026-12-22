package com.mozhi.reader.feature.reader

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.rememberImageExportController
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun ReaderIllustrationViewer(
    state: ReaderIllustrationViewerState,
    onDismiss: () -> Unit,
    onSwitchVersion: (imageId: String, versionId: String) -> Unit = { _, _ -> },
    onLongPressImage: ((imageId: String, versionId: String, path: String) -> Unit)? = null,
    redrawingIds: Set<String> = emptySet(),
    onCurrentSlotChanged: ((imageId: String, versionId: String) -> Unit)? = null
) {
    val plan = resolveReaderIllustrationViewer(state)
    if (plan.paths.isEmpty()) return
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (previousStatus != null) controller?.isAppearanceLightStatusBars = previousStatus
            if (previousNav != null) controller?.isAppearanceLightNavigationBars = previousNav
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        ReaderIllustrationViewerContent(
            plan = plan,
            onDismiss = onDismiss,
            onSwitchVersion = onSwitchVersion,
            onLongPressImage = onLongPressImage,
            redrawingIds = redrawingIds,
            onCurrentSlotChanged = onCurrentSlotChanged
        )
    }
}

@Composable
internal fun ReaderIllustrationViewerContent(
    plan: ReaderIllustrationViewerPlan,
    onDismiss: () -> Unit = {},
    onSwitchVersion: (imageId: String, versionId: String) -> Unit = { _, _ -> },
    initialChromeVisible: Boolean = true,
    onLongPressImage: ((imageId: String, versionId: String, path: String) -> Unit)? = null,
    redrawingIds: Set<String> = emptySet(),
    onCurrentSlotChanged: ((imageId: String, versionId: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val currentOnLongPress by rememberUpdatedState(onLongPressImage)
    val currentOnSwitchVersion by rememberUpdatedState(onSwitchVersion)
    val currentOnSlotChanged by rememberUpdatedState(onCurrentSlotChanged)
    val latestSlots by rememberUpdatedState(plan.slots)
    val latestPaths by rememberUpdatedState(plan.paths)

    var index by remember(plan.paths, plan.initialIndex) { mutableIntStateOf(plan.initialIndex) }
    var scale by remember(index) { mutableFloatStateOf(1f) }
    var offsetX by remember(index) { mutableFloatStateOf(0f) }
    var offsetY by remember(index) { mutableFloatStateOf(0f) }
    var chromeVisible by remember { mutableStateOf(initialChromeVisible) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val gestureScope = rememberCoroutineScope()
    var pendingSingleTapJob by remember(index) { mutableStateOf<Job?>(null) }
    var lastTapUpTime by remember(index) { mutableStateOf(0L) }

    LaunchedEffect(index, plan.slots) {
        plan.slots.getOrNull(index)?.let { slot ->
            currentOnSlotChanged?.invoke(slot.imageId, slot.versionId)
        }
    }

    fun goTo(target: Int) {
        if (target !in plan.paths.indices || target == index) return
        val from = plan.slots.getOrNull(index)
        val to = plan.slots.getOrNull(target)
        index = target
        scale = 1f
        offsetX = 0f
        offsetY = 0f
        if (from != null && to != null && from.imageId == to.imageId && from.versionId != to.versionId) {
            currentOnSwitchVersion(from.imageId, to.versionId)
        }
    }

    val path = plan.paths[index]
    val request = remember(path) { ImageRequest.Builder(context).data(File(path)).build() }
    val export = rememberImageExportController(File(path).absolutePath)
    val currentSlot = plan.slots.getOrNull(index)
    val currentRedrawing = isViewerSlotRedrawing(currentSlot, redrawingIds)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("reader-illustration-viewer")
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.VolumeDown -> { goTo(index - 1); true }
                    Key.DirectionRight, Key.VolumeUp -> { goTo(index + 1); true }
                    else -> false
                }
            }
    ) {
        // Full-bleed interactive image canvas (single unified gesture state machine)
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { canvasSize = it }
                .pointerInput(index, plan.paths) {
                    val touchSlop = viewConfiguration.touchSlop
                    val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startUptime = down.uptimeMillis
                        var lastUptime = startUptime
                        var totalDragX = 0f
                        var totalDragY = 0f
                        var maxPointers = 1
                        var movedPastSlop = false
                        var consumedPinch = false
                        var longPressTriggered = false
                        while (true) {
                            val canLongPress = !movedPastSlop && !consumedPinch && maxPointers == 1 &&
                                currentOnLongPress != null && !longPressTriggered
                            val event = if (canLongPress) {
                                val remaining = longPressTimeoutMs - (lastUptime - startUptime)
                                if (remaining <= 0L) null else withTimeoutOrNull(remaining) { awaitPointerEvent() }
                            } else {
                                awaitPointerEvent()
                            }
                            if (event == null) {
                                longPressTriggered = true
                                pendingSingleTapJob?.cancel()
                                pendingSingleTapJob = null
                                lastTapUpTime = 0L
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val activeSlot = latestSlots.getOrNull(index)
                                val activePath = latestPaths.getOrNull(index).orEmpty()
                                currentOnLongPress?.invoke(
                                    activeSlot?.imageId.orEmpty(),
                                    activeSlot?.versionId.orEmpty(),
                                    activePath
                                )
                                do {
                                    val followUp = awaitPointerEvent()
                                    followUp.changes.forEach { it.consume() }
                                } while (followUp.changes.any { it.pressed })
                                break
                            }
                            lastUptime = event.changes.maxOfOrNull { it.uptimeMillis } ?: lastUptime
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size > maxPointers) maxPointers = pressed.size
                            if (pressed.size >= 2) {
                                consumedPinch = true
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val nextScale = (scale * zoomChange).coerceIn(1f, 6f)
                                scale = nextScale
                                if (nextScale > 1.05f) {
                                    val maxX = canvasSize.width * (nextScale - 1f) / 2f
                                    val maxY = canvasSize.height * (nextScale - 1f) / 2f
                                    offsetX = (offsetX + panChange.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + panChange.y).coerceIn(-maxY, maxY)
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                                event.changes.forEach { it.consume() }
                            } else {
                                val pan = event.calculatePan()
                                totalDragX += pan.x
                                totalDragY += pan.y
                                if (abs(totalDragX) > touchSlop || abs(totalDragY) > touchSlop) {
                                    movedPastSlop = true
                                }
                                if (scale > 1.05f && movedPastSlop) {
                                    val maxX = canvasSize.width * (scale - 1f) / 2f
                                    val maxY = canvasSize.height * (scale - 1f) / 2f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                    event.changes.forEach { it.consume() }
                                } else if (scale <= 1.05f && abs(totalDragX) > touchSlop && abs(totalDragX) >= abs(totalDragY)) {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                        if (!longPressTriggered && !consumedPinch && maxPointers == 1) {
                            if (movedPastSlop && scale <= 1.05f) {
                                if (totalDragX <= -80f) goTo(index + 1)
                                else if (totalDragX >= 80f) goTo(index - 1)
                            } else if (!movedPastSlop && (lastUptime - startUptime) < 300L) {
                                val now = lastUptime
                                if (now - lastTapUpTime in 1L..260L) {
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = null
                                    lastTapUpTime = 0L
                                    if (scale > 1.05f) {
                                        scale = 1f; offsetX = 0f; offsetY = 0f
                                    } else {
                                        scale = 2.5f
                                    }
                                } else {
                                    lastTapUpTime = now
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = gestureScope.launch {
                                        delay(260L)
                                        chromeVisible = !chromeVisible
                                    }
                                }
                            }
                        }
                        down.consume()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = request,
                contentDescription = stringResource(R.string.reader_illustration_viewer_image),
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

        // Top gradient translucent floating chrome
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.58f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.42f),
                    modifier = Modifier.align(Alignment.CenterStart).size(40.dp).testTag("reader-viewer-back")
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_close), tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.42f),
                    modifier = Modifier.align(Alignment.Center).testTag("reader-viewer-counter")
                ) {
                    Text(
                        text = "${index + 1} / ${plan.paths.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.42f),
                    modifier = Modifier.align(Alignment.CenterEnd).size(40.dp).testTag("reader-viewer-zoom")
                ) {
                    IconButton(onClick = {
                        if (scale > 1.05f) {
                            scale = 1f; offsetX = 0f; offsetY = 0f
                        } else {
                            scale = 2.2f
                        }
                    }) {
                        Icon(
                            if (scale > 1.05f) Icons.Outlined.ZoomOut else Icons.Outlined.ZoomIn,
                            stringResource(R.string.v1394_viewer_zoom_reset),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (currentRedrawing) {
            ViewerRedrawBadge(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp)
            )
        }

        // Bottom gradient frosted floating action pill (+ optional version switcher above)
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (currentSlot != null && currentSlot.versionCount >= 2) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.48f),
                        modifier = Modifier.testTag("reader-illustration-viewer-version-bar")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ViewerMiniStep("‹", currentSlot.versionIndex > 0, "reader-illustration-viewer-version-prev") {
                                goTo(index - 1)
                            }
                            Text(
                                stringResource(R.string.reader_art_version_bar, currentSlot.versionIndex + 1, currentSlot.versionCount),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 8.dp).testTag("reader-illustration-viewer-version-label")
                            )
                            ViewerMiniStep("›", currentSlot.versionIndex < currentSlot.versionCount - 1, "reader-illustration-viewer-version-next") {
                                goTo(index + 1)
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF1C1C1E).copy(alpha = 0.72f),
                    modifier = Modifier.testTag("reader-viewer-action-pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (Build.VERSION.SDK_INT >= 29) {
                            ViewerPillAction(
                                icon = Icons.Outlined.PhotoLibrary,
                                label = stringResource(R.string.v1394_viewer_save),
                                enabled = export.enabled,
                                onClick = export.saveGallery
                            )
                        } else {
                            ViewerPillAction(
                                icon = Icons.Outlined.SaveAlt,
                                label = stringResource(R.string.v1394_viewer_save),
                                enabled = export.enabled,
                                onClick = export.saveDocument
                            )
                        }
                        ViewerPillAction(
                            icon = Icons.Outlined.FolderOpen,
                            label = stringResource(R.string.v1394_viewer_export),
                            enabled = export.enabled,
                            onClick = export.saveDocument
                        )
                        ViewerPillAction(
                            icon = Icons.Outlined.Share,
                            label = stringResource(R.string.v1394_viewer_share),
                            enabled = export.enabled,
                            onClick = export.shareImage
                        )
                    }
                }
            }
        }
    }
}
