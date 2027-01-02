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

@Composable
internal fun ReaderIllustrationViewer(
    state: ReaderIllustrationViewerState,
    onDismiss: () -> Unit,
    onSwitchVersion: (imageId: String, versionId: String) -> Unit = { _, _ -> },
    onLongPressImage: ((imageId: String, versionId: String, path: String) -> Unit)? = null,
    redrawingIds: Set<String> = emptySet(),
    onCurrentSlotChanged: ((imageId: String, versionId: String) -> Unit)? = null,
    newVersionReadyTick: Long = 0L,
    onDeleteVersion: ((imageId: String, versionId: String, path: String) -> Unit)? = null,
    adoptedVersionIds: Map<String, String> = emptyMap(),
    initialCompareOpen: Boolean = false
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
            onCurrentSlotChanged = onCurrentSlotChanged,
            newVersionReadyTick = newVersionReadyTick,
            onDeleteVersion = onDeleteVersion,
            adoptedVersionIds = adoptedVersionIds,
            initialCompareOpen = initialCompareOpen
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
    onCurrentSlotChanged: ((imageId: String, versionId: String) -> Unit)? = null,
    newVersionReadyTick: Long = 0L,
    onDeleteVersion: ((imageId: String, versionId: String, path: String) -> Unit)? = null,
    adoptedVersionIds: Map<String, String> = emptyMap(),
    initialCompareOpen: Boolean = false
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
        // Preview-only swipe: never silently switch the reader's adopted image version.
        index = target
        scale = 1f
        offsetX = 0f
        offsetY = 0f
    }

    val path = plan.paths[index]
    val request = remember(path) { ImageRequest.Builder(context).data(File(path)).build() }
    val export = rememberImageExportController(File(path).absolutePath)
    val currentSlot = plan.slots.getOrNull(index)
    val currentRedrawing = isViewerSlotRedrawing(currentSlot, redrawingIds)
    val compareVersions = remember(plan, currentSlot?.imageId, adoptedVersionIds) {
        ReaderIllustrationCompareLogic.extractVersionsForSlot(
            plan, currentSlot, currentSlot?.imageId?.let { adoptedVersionIds[it] }
        )
    }
    var compareState by remember {
        mutableStateOf(
            if (initialCompareOpen) ReaderIllustrationCompareLogic.initialState(compareVersions) else null
        )
    }
    var lastSeenReadyTick by remember { mutableStateOf(newVersionReadyTick) }
    var newReadyPillVisible by remember { mutableStateOf(false) }
    LaunchedEffect(newVersionReadyTick, compareVersions.size) {
        if (newVersionReadyTick > lastSeenReadyTick && compareVersions.size >= 2) {
            lastSeenReadyTick = newVersionReadyTick
            newReadyPillVisible = true
            delay(4_000L)
            newReadyPillVisible = false
        }
    }
    compareState?.let { activeCompare ->
        ReaderIllustrationCompareOverlay(
            state = activeCompare,
            onStateChange = { compareState = it },
            onExit = { compareState = null },
            onAdopt = { chosen ->
                if (!chosen.isAdoptedCurrent) currentOnSwitchVersion(chosen.imageId, chosen.versionId)
                compareState = null
            },
            onDeleteConfirmed = { target ->
                val replacement = ReaderIllustrationCompareLogic.replacementBeforeDeletingCurrent(activeCompare, target)
                onDeleteVersion?.invoke(target.imageId, target.versionId, target.path)
                val next = ReaderIllustrationCompareLogic.afterDelete(activeCompare, target.versionId)
                compareState = if (replacement != null && next != null) {
                    ReaderIllustrationCompareLogic.markAdopted(next, replacement.versionId)
                } else next
            }
        )
        return
    }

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
                                if (lastTapUpTime > 0L && now - lastTapUpTime in 1L..260L) {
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

        ViewerTopChrome(
            visible = chromeVisible,
            index = index,
            totalCount = plan.paths.size,
            compareCount = compareVersions.size,
            zoomedIn = scale > 1.05f,
            onDismiss = onDismiss,
            onOpenCompare = {
                newReadyPillVisible = false
                compareState = ReaderIllustrationCompareLogic.initialState(compareVersions)
            },
            onToggleZoom = {
                if (scale > 1.05f) {
                    scale = 1f; offsetX = 0f; offsetY = 0f
                } else {
                    scale = 2.2f
                }
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        if (currentRedrawing) {
            ViewerRedrawBadge(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp)
            )
        }

        val adoptedForSlot = currentSlot?.imageId?.let { adoptedVersionIds[it] }
        var localAdoptedByImage by remember(plan.slots) { mutableStateOf<Map<String, String>>(emptyMap()) }
        val effectiveAdoptedVersion = currentSlot?.imageId?.let { localAdoptedByImage[it] ?: adoptedForSlot }
        val isCurrentAdopted = currentSlot == null || effectiveAdoptedVersion == null || effectiveAdoptedVersion == currentSlot.versionId

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(
                visible = newReadyPillVisible && compareVersions.size >= 2,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = if (chromeVisible) Modifier else Modifier.navigationBarsPadding().padding(bottom = 28.dp)
            ) {
                ViewerNewReadyComparePill(onClick = {
                    newReadyPillVisible = false
                    compareState = ReaderIllustrationCompareLogic.initialState(compareVersions)
                })
            }

            ViewerBottomChrome(
                visible = chromeVisible,
                currentSlot = currentSlot,
                export = export,
                onStep = { delta -> goTo(index + delta) },
                isCurrentAdopted = isCurrentAdopted,
                onAdoptCurrent = currentSlot?.let { slot ->
                    {
                        localAdoptedByImage = localAdoptedByImage + (slot.imageId to slot.versionId)
                        currentOnSwitchVersion(slot.imageId, slot.versionId)
                    }
                },
                onOpenActions = currentOnLongPress?.let { handler ->
                    {
                        val activePath = plan.paths.getOrNull(index).orEmpty()
                        handler(currentSlot?.imageId.orEmpty(), currentSlot?.versionId.orEmpty(), activePath)
                    }
                }
            )
        }
    }
}
