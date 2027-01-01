package com.mozhi.reader.feature.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.speech.DialogueCompanionMode
import com.mozhi.reader.core.speech.DialogueCompanionSettings
import com.mozhi.reader.feature.reader.engine.ReaderContentController
import com.mozhi.reader.feature.reader.engine.TextPage
import com.mozhi.reader.feature.reader.engine.frameToPhysical
import com.mozhi.reader.feature.reader.engine.isVertical
import com.mozhi.reader.feature.reader.engine.selectionRects
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Lightweight UI bridge passed to paged/scroll panes to stay minimal and zero-conflict. */
internal class DialogueCompanionUiBinding(
    val snapshot: DialogueCompanionSnapshot,
    val chapterUnits: Map<Int, List<CompanionDialogueUnit>>,
    val onEnsureChapter: (Int) -> Unit,
    val onPageEntered: (String, List<CompanionDialogueUnit>) -> Unit,
    val onScrollEvaluated: (List<CompanionVisibleDialogue>, Float, Boolean) -> Unit,
    val onUnitTapped: (CompanionDialogueUnit, List<CompanionDialogueUnit>) -> Unit,
    val onPreviewScrollLine: (Float) -> Unit,
    val onPersistScrollLine: (Float) -> Unit
) {
    fun unitsForChapter(chapterIndex: Int): List<CompanionDialogueUnit> =
        chapterUnits[chapterIndex].orEmpty()
}

@Composable
internal fun rememberReaderDialogueCompanionBinding(
    bookId: Long,
    chapterIndex: Int,
    pageMode: PageMode,
    contentRevision: Int,
    controller: ReaderContentController,
    active: Boolean,
    externalSpeechActive: Boolean = false,
    onBeforeTapPlay: () -> Unit = {},
    onCompanionSpeechChanged: (Boolean) -> Unit = {},
    viewModel: DialogueCompanionViewModel = hiltViewModel()
): DialogueCompanionUiBinding {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val chapterUnits by viewModel.chapterUnits.collectAsStateWithLifecycle()
    val latestController by rememberUpdatedState(controller)
    val latestSettings by rememberUpdatedState(settings)
    val latestOnBeforeTapPlay by rememberUpdatedState(onBeforeTapPlay)
    val latestOnSpeechChanged by rememberUpdatedState(onCompanionSpeechChanged)

    LaunchedEffect(bookId) { viewModel.bindBook(bookId) }
    LaunchedEffect(settings.mode, pageMode, settings.scrollLineFraction) {
        viewModel.syncState(settings.mode, pageMode, settings.scrollLineFraction)
    }
    LaunchedEffect(bookId, chapterIndex, contentRevision, settings.mode) {
        if (settings.mode != DialogueCompanionMode.OFF) {
            latestController.chapterBody(chapterIndex)?.let { body ->
                viewModel.ensureChapterUnits(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    body = body,
                    source = latestController.chapterSource(chapterIndex)
                )
            }
        }
    }
    LaunchedEffect(active) { viewModel.setActive(active) }
    LaunchedEffect(externalSpeechActive) { if (externalSpeechActive) viewModel.cancelAll() }
    LaunchedEffect(snapshot.playing, snapshot.synthesizing) {
        latestOnSpeechChanged(snapshot.playing || snapshot.synthesizing)
    }
    DisposableEffect(viewModel) {
        viewModel.setOnBeforeTapPlay { latestOnBeforeTapPlay() }
        onDispose {
            latestOnSpeechChanged(false)
            viewModel.cancelAll()
        }
    }

    return remember(snapshot, chapterUnits, bookId, viewModel) {
        DialogueCompanionUiBinding(
            snapshot = snapshot,
            chapterUnits = chapterUnits,
            onEnsureChapter = { ch ->
                if (latestSettings.mode != DialogueCompanionMode.OFF) {
                    latestController.chapterBody(ch)?.let { body ->
                        viewModel.ensureChapterUnits(
                            bookId = bookId,
                            chapterIndex = ch,
                            body = body,
                            source = latestController.chapterSource(ch)
                        )
                    }
                }
            },
            onPageEntered = viewModel::onPageEntered,
            onScrollEvaluated = viewModel::onScrollEvaluated,
            onUnitTapped = viewModel::onUnitTapped,
            onPreviewScrollLine = viewModel::previewScrollLine,
            onPersistScrollLine = viewModel::persistScrollLine
        )
    }
}

/** Draws whisper-soft dotted paper-ink underlines beneath playable dialogue spans. */
internal fun DrawScope.drawPageDialogueUnderlines(
    page: TextPage,
    origin: Offset,
    units: List<CompanionDialogueUnit>,
    activeUnitId: String?,
    palette: ReaderPalette,
    clipTop: Float? = null,
    clipBottom: Float? = null
) {
    if (units.isEmpty() || page.charLength <= 0) return
    val pageStart = page.chapterPosition
    val pageEnd = pageStart + page.charLength
    val dotPx = 2.2.dp.toPx()
    val gapPx = 3.2.dp.toPx()
    val idleEffect = PathEffect.dashPathEffect(floatArrayOf(dotPx, gapPx), 0f)
    val idleStroke = 1.dp.toPx()
    val activeStroke = 1.6.dp.toPx()
    val idleColor = palette.onBackground.copy(alpha = 0.24f)
    val activeColor = palette.accent.copy(alpha = 0.72f)
    val activeWash = palette.accent.copy(alpha = 0.08f)
    val vertical = page.isVertical

    val drawBody: DrawScope.() -> Unit = {
        units.forEach { unit ->
            if (unit.endOffset <= pageStart || unit.startOffset >= pageEnd) return@forEach
            val isActive = unit.id == activeUnitId
            val color = if (isActive) activeColor else idleColor
            val stroke = if (isActive) activeStroke else idleStroke
            unit.spanRanges.forEach { range ->
                val rects = page.selectionRects(range)
                rects.forEach { raw ->
                    val rect = page.frameToPhysical(raw)
                    val left = origin.x + rect.left
                    val top = origin.y + rect.top
                    val right = origin.x + rect.right
                    val bottom = origin.y + rect.bottom
                    if (isActive) {
                        drawRoundRect(
                            color = activeWash,
                            topLeft = Offset(left, top),
                            size = Size((right - left).coerceAtLeast(0f), (bottom - top).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                    if (vertical) {
                        val lineX = (left - 1.dp.toPx()).coerceAtLeast(0f)
                        drawLine(color, Offset(lineX, top), Offset(lineX, bottom), stroke, StrokeCap.Round, idleEffect)
                    } else {
                        val lineY = bottom - 0.5.dp.toPx()
                        drawLine(color, Offset(left, lineY), Offset(right, lineY), stroke, StrokeCap.Round, idleEffect)
                    }
                }
            }
        }
    }
    if (clipTop != null && clipBottom != null) {
        clipRect(left = 0f, top = clipTop, right = size.width, bottom = clipBottom) { drawBody() }
    } else {
        drawBody()
    }
}

/** Collects dialogue units that intersect [page] in reading order. */
internal fun DialogueCompanionUiBinding.unitsIntersectingPage(
    chapterIndex: Int,
    page: TextPage
): List<CompanionDialogueUnit> {
    if (page.charLength <= 0) return emptyList()
    val start = page.chapterPosition
    val end = start + page.charLength
    return unitsForChapter(chapterIndex).filter { it.endOffset > start && it.startOffset < end }
}

/** Minimal horizontal reading line shown ONLY in SCROLL + AUTO_FOLLOW mode. */
@Composable
internal fun DialogueReadingLineOverlay(
    fraction: Float,
    palette: ReaderPalette,
    onPreview: (Float) -> Unit,
    onPersist: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var containerHeight by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var recentlyAdjusted by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(fraction) }
    val handleCd = stringResource(R.string.dt_companion_reading_line_handle_cd)
    val latestOnPersist by rememberUpdatedState(onPersist)

    LaunchedEffect(fraction, dragging) {
        if (!dragging) dragFraction = fraction
    }
    LaunchedEffect(recentlyAdjusted, dragging) {
        if (!dragging && recentlyAdjusted) {
            delay(1_800L)
            recentlyAdjusted = false
        }
    }
    val lineAlpha by animateFloatAsState(
        targetValue = if (dragging || recentlyAdjusted) 0.44f else 0.14f,
        animationSpec = tween(durationMillis = 280),
        label = "readingLineAlpha"
    )
    val tickAlpha by animateFloatAsState(
        targetValue = if (dragging || recentlyAdjusted) 0.78f else 0.36f,
        animationSpec = tween(durationMillis = 280),
        label = "readingLineTickAlpha"
    )
    val displayFraction = DialogueCompanionSettings.normalizeScrollLineFraction(
        if (dragging) dragFraction else fraction
    )
    val handleHalfHeightPx = with(density) { 22.dp.roundToPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerHeight = it.height }
    ) {
        val lineY = containerHeight * displayFraction
        Canvas(modifier = Modifier.fillMaxSize()) {
            val y = (size.height * displayFraction).coerceIn(0f, size.height)
            val tickLen = 12.dp.toPx()
            val stroke = 1.dp.toPx()
            val ink = palette.onBackground
            drawLine(ink.copy(alpha = lineAlpha), Offset(0f, y), Offset(size.width, y), stroke)
            drawLine(ink.copy(alpha = tickAlpha), Offset(0f, y), Offset(tickLen, y), stroke * 1.8f, StrokeCap.Round)
            drawLine(ink.copy(alpha = tickAlpha), Offset(size.width - tickLen, y), Offset(size.width, y), stroke * 1.8f, StrokeCap.Round)
        }
        if (containerHeight > 0) {
            val offsetY = (lineY.roundToInt() - handleHalfHeightPx).coerceIn(0, (containerHeight - handleHalfHeightPx * 2).coerceAtLeast(0))
            val dragModifier = Modifier
                .width(30.dp)
                .height(44.dp)
                .semantics { contentDescription = handleCd }
                .pointerInput(containerHeight) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragging = true
                            recentlyAdjusted = true
                        },
                        onDragCancel = {
                            dragging = false
                            dragFraction = fraction
                        },
                        onDragEnd = {
                            dragging = false
                            latestOnPersist(dragFraction)
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val next = DialogueCompanionSettings.normalizeScrollLineFraction(
                                dragFraction + dragAmount / containerHeight.coerceAtLeast(1)
                            )
                            dragFraction = next
                        }
                    )
                }
            Box(Modifier.align(Alignment.TopStart).offset { IntOffset(0, offsetY) }.then(dragModifier))
            Box(Modifier.align(Alignment.TopEnd).offset { IntOffset(0, offsetY) }.then(dragModifier))
        }
    }
}

/** Single-line reader settings entry reusing [MoReadWheelSettingRow] and [MoReadWheelPickerSheet]. */
@Composable
internal fun ReaderDialogueCompanionSettingRow(
    palette: ReaderPalette,
    pageMode: PageMode,
    viewModel: DialogueCompanionViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showPicker by remember { mutableStateOf(false) }
    val isScroll = pageMode == PageMode.SCROLL
    val autoLabel = stringResource(
        if (isScroll) R.string.dt_companion_mode_auto_scroll else R.string.dt_companion_mode_auto_paged
    )
    val valueText = when (settings.mode) {
        DialogueCompanionMode.OFF -> stringResource(R.string.dt_companion_mode_off)
        DialogueCompanionMode.TAP_DOTTED -> stringResource(R.string.dt_companion_mode_tap_dotted)
        DialogueCompanionMode.AUTO_FOLLOW -> autoLabel
    }
    MoReadWheelSettingRow(
        title = stringResource(R.string.dt_companion_title),
        valueText = valueText,
        subtitle = if (settings.mode == DialogueCompanionMode.AUTO_FOLLOW) {
            stringResource(
                if (isScroll) R.string.dt_companion_mode_auto_subtitle_scroll
                else R.string.dt_companion_mode_auto_subtitle_paged
            )
        } else null,
        onClick = { showPicker = true },
        inkColor = palette.onBackground,
        mutedColor = palette.muted,
        borderColor = palette.glassBorder,
        containerColor = palette.glass
    )
    if (showPicker) {
        val options = listOf(
            MoReadWheelOption(
                DialogueCompanionMode.OFF.ordinal,
                stringResource(R.string.dt_companion_mode_off),
                stringResource(R.string.dt_companion_mode_off_desc)
            ),
            MoReadWheelOption(
                DialogueCompanionMode.TAP_DOTTED.ordinal,
                stringResource(R.string.dt_companion_mode_tap_dotted),
                stringResource(R.string.dt_companion_mode_tap_dotted_desc)
            ),
            MoReadWheelOption(
                DialogueCompanionMode.AUTO_FOLLOW.ordinal,
                autoLabel,
                stringResource(
                    if (isScroll) R.string.dt_companion_mode_auto_scroll_desc
                    else R.string.dt_companion_mode_auto_paged_desc
                )
            )
        )
        MoReadWheelPickerSheet(
            title = stringResource(R.string.dt_companion_picker_title),
            hint = stringResource(R.string.dt_companion_picker_hint),
            options = options,
            selectedValue = settings.mode.ordinal,
            onDismiss = { showPicker = false },
            onConfirm = { picked ->
                DialogueCompanionMode.entries.getOrNull(picked)?.let(viewModel::setMode)
                showPicker = false
            },
            containerColor = palette.glassStrong,
            contentColor = palette.onBackground,
            mutedColor = palette.muted,
            accentColor = palette.accent
        )
    }
}
