package com.mozhi.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.isResumable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.feature.illustrationautomation.localizedAutomationError
import com.mozhi.reader.feature.reader.render.ReaderPageStyle
import com.mozhi.reader.ui.components.MoReadBottomSheet
import kotlinx.coroutines.delay

internal enum class ReaderArtStripCurrentKind { PLANNING, DRAWING, REVIEW, FAILED, INCOMPLETE, REDRAWING }

internal data class ReaderArtStripCurrent(
    val kind: ReaderArtStripCurrentKind,
    val chapterIndex: Int = 0,
    val generated: Int = 0,
    val expected: Int = 0,
    val canRetry: Boolean = false
)

internal data class ReaderArtStripQueue(val nextChapterIndex: Int, val remainingChapters: Int)

internal data class ReaderArtStripModel(
    val current: ReaderArtStripCurrent?,
    val queue: ReaderArtStripQueue?
)

/** 顶部双态细条纯计算：无活跃任务、当前章无失败且无原地重画时返回 null（完全不渲染）。 */
internal fun buildReaderArtStripModel(
    tasks: List<IllustrationAutomationTask>,
    currentChapterIndex: Int,
    inPlaceRedrawing: Boolean,
    liveProgress: ChapterIllustrationLiveProgress? = null
): ReaderArtStripModel? {
    val currentTask = tasks.filter { it.chapterIndex == currentChapterIndex }.maxByOrNull { it.updatedAt }
    val current = when {
        inPlaceRedrawing -> ReaderArtStripCurrent(ReaderArtStripCurrentKind.REDRAWING, currentChapterIndex)
        liveProgress != null && (liveProgress.stage == ChapterLiveStage.DRAWING || liveProgress.stage == ChapterLiveStage.ADOPTING) ->
            ReaderArtStripCurrent(
                ReaderArtStripCurrentKind.DRAWING, currentChapterIndex,
                maxOf(liveProgress.completedImages, currentTask?.generatedImages ?: 0),
                maxOf(liveProgress.totalImages, currentTask?.expectedImages ?: 0)
            )
        liveProgress != null ->
            ReaderArtStripCurrent(ReaderArtStripCurrentKind.PLANNING, currentChapterIndex)
        currentTask == null -> null
        currentTask.status == IllustrationAutomationTask.Status.FAILED ->
            ReaderArtStripCurrent(ReaderArtStripCurrentKind.FAILED, currentChapterIndex, canRetry = true)
        currentTask.status == IllustrationAutomationTask.Status.PAUSED ||
            currentTask.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT ->
            ReaderArtStripCurrent(ReaderArtStripCurrentKind.INCOMPLETE, currentChapterIndex, canRetry = true)
        currentTask.status == IllustrationAutomationTask.Status.PLANNED &&
            currentTask.mode == com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode.SMART_ASSISTED ->
            ReaderArtStripCurrent(
                ReaderArtStripCurrentKind.REVIEW, currentChapterIndex,
                currentTask.generatedImages, currentTask.expectedImages
            )
        currentTask.status.isResumable() -> if (currentTask.expectedImages > 0) {
            ReaderArtStripCurrent(
                ReaderArtStripCurrentKind.DRAWING, currentChapterIndex,
                currentTask.generatedImages, currentTask.expectedImages
            )
        } else {
            ReaderArtStripCurrent(ReaderArtStripCurrentKind.PLANNING, currentChapterIndex)
        }
        else -> null
    }
    val otherActive = tasks.filter { it.status.isResumable() && it.chapterIndex != currentChapterIndex }
        .sortedBy { it.chapterIndex }
    val queue = otherActive.firstOrNull()?.let { first ->
        ReaderArtStripQueue(first.chapterIndex, otherActive.map { it.chapterIndex }.distinct().size)
    }
    return if (current == null && queue == null) null else ReaderArtStripModel(current, queue)
}

/** 纤细状态条固定高度；整个浮层只能落在页眉带内，不能越过正文起点。 */
internal val READER_ART_STRIP_HEIGHT = 18.dp
internal val READER_ART_STRIP_MAX_WIDTH = 190.dp

/** 页眉文字随系统字号缩放；细条同步上移，始终在页眉底边之前留出 2dp。 */
internal fun readerArtStripTopPadding(topSafePx: Float, density: Density): Dp {
    val safe = with(density) { topSafePx.toDp() }
    val tipPx = with(density) { ReaderPageStyle.TIP_SP.sp.toPx() }
    val headerExtent = with(density) {
        (ReaderPageStyle.HEADER_PADDING_DP.dp + tipPx.toDp() * 1.6f)
    }
    val offset = (headerExtent - READER_ART_STRIP_HEIGHT - 2.dp).coerceIn(0.dp, 8.dp)
    return safe + offset
}

@Composable
internal fun ReaderIllustrationStatusStripHost(
    tasks: List<IllustrationAutomationTask>,
    currentChapterIndex: Int,
    visible: Boolean,
    palette: ReaderPalette,
    inPlaceRedrawing: Boolean,
    onRetryChapter: (Int) -> Unit,
    onCancelTask: (String) -> Unit,
    onStopAll: () -> Unit,
    chapterTitles: Map<Int, String> = emptyMap(),
    bookId: Long = 0L,
    liveProgress: ChapterIllustrationLiveProgress? = null,
    nowMsOverride: Long? = null,
    inPlaceRedrawingCount: Int = if (inPlaceRedrawing) 1 else 0,
    onReviewChapter: ((Int) -> Unit)? = null
) {
    val liveMap by IllustrationLiveProgressStore.state.collectAsStateWithLifecycle()
    val effectiveLive = liveProgress ?: if (bookId > 0L) liveMap[bookId to currentChapterIndex] else null
    val model = buildReaderArtStripModel(tasks, currentChapterIndex, inPlaceRedrawing, effectiveLive)
    if (!visible || model == null) return
    var showQueue by remember { mutableStateOf(false) }
    var liveNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val isLiveActive = model.current?.kind == ReaderArtStripCurrentKind.PLANNING ||
        model.current?.kind == ReaderArtStripCurrentKind.DRAWING ||
        model.current?.kind == ReaderArtStripCurrentKind.REDRAWING
    LaunchedEffect(visible, isLiveActive, effectiveLive != null, nowMsOverride) {
        if (!visible || !isLiveActive || effectiveLive == null || nowMsOverride != null) return@LaunchedEffect
        while (true) {
            liveNowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val effectiveNow = nowMsOverride ?: liveNowMs
    // 沉浸阅读会隐藏状态栏，statusBarsPadding() 因此归零并撞进挖孔；固定取状态栏与切口的安全值。
    val safeInsets = readerSafeInsets()
    val topPadding = readerArtStripTopPadding(safeInsets.topPx, LocalDensity.current)
    Box(
        Modifier.fillMaxWidth()
            .padding(top = topPadding, start = 16.dp, end = 16.dp, bottom = 2.dp)
            .testTag("reader-illustration-status-strip-host"),
        contentAlignment = Alignment.TopEnd
    ) {
        Surface(
            onClick = { showQueue = true },
            shape = RoundedCornerShape(999.dp),
            color = palette.glassStrong,
            contentColor = palette.onBackground,
            border = BorderStroke(1.dp, palette.glassBorder),
            shadowElevation = 1.dp,
            modifier = Modifier
                .widthIn(max = READER_ART_STRIP_MAX_WIDTH)
                .heightIn(max = READER_ART_STRIP_HEIGHT)
                .testTag("reader-illustration-status-strip")
        ) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val dotColor = when (model.current?.kind) {
                    ReaderArtStripCurrentKind.FAILED,
                    ReaderArtStripCurrentKind.INCOMPLETE -> MaterialTheme.colorScheme.error
                    else -> palette.accent
                }
                if (model.current?.kind == ReaderArtStripCurrentKind.REDRAWING ||
                    model.current?.kind == ReaderArtStripCurrentKind.PLANNING ||
                    model.current?.kind == ReaderArtStripCurrentKind.DRAWING
                ) {
                    ReaderBreathingDot(
                        color = dotColor,
                        modifier = Modifier.size(5.dp).testTag("reader-illustration-status-dot")
                    )
                } else {
                    Box(
                        Modifier.size(5.dp).clip(CircleShape).background(dotColor)
                            .testTag("reader-illustration-status-dot")
                    )
                }
                model.current?.let { current ->
                    Text(
                        currentStripLabel(current, effectiveLive, effectiveNow),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("reader-illustration-status-current")
                    )
                    if (current.canRetry) {
                        Surface(
                            onClick = { onRetryChapter(current.chapterIndex) },
                            shape = RoundedCornerShape(999.dp),
                            color = palette.accentContainer,
                            contentColor = palette.accent,
                            modifier = Modifier.testTag("reader-illustration-status-retry-inline")
                        ) {
                            Text(
                                stringResource(R.string.v132_reader_strip_retry_inline),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }
                }
                if (model.current != null && model.queue != null) {
                    Text("·", style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = palette.muted)
                }
                model.queue?.let { queue ->
                    Text(
                        stringResource(R.string.v139_reader_strip_remaining, queue.remainingChapters),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        color = palette.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("reader-illustration-status-queue")
                    )
                }
            }
        }
    }
    if (showQueue) {
        ReaderIllustrationQueueSheet(
            tasks = tasks,
            inPlaceRedrawingCount = inPlaceRedrawingCount,
            palette = palette,
            chapterTitles = chapterTitles,
            onDismiss = { showQueue = false },
            onRetryChapter = { chapter -> showQueue = false; onRetryChapter(chapter) },
            onReviewChapter = onReviewChapter?.let { cb -> { ch -> showQueue = false; cb(ch) } },
            onCancelTask = onCancelTask,
            onStopAll = { showQueue = false; onStopAll() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderIllustrationQueueSheet(
    tasks: List<IllustrationAutomationTask>,
    inPlaceRedrawingCount: Int,
    palette: ReaderPalette,
    chapterTitles: Map<Int, String>,
    onDismiss: () -> Unit,
    onRetryChapter: (Int) -> Unit,
    onReviewChapter: ((Int) -> Unit)? = null,
    onCancelTask: (String) -> Unit,
    onStopAll: () -> Unit
) {
    val shown = tasks.filter {
        it.status.isResumable() ||
            it.status == IllustrationAutomationTask.Status.FAILED ||
            it.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT
    }.sortedBy { it.chapterIndex }
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .testTag("reader-illustration-status-sheet"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.reader_illustration_strip_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
            )
            if (inPlaceRedrawingCount > 0) {
                Text(
                    stringResource(R.string.v141_inline_redraw_queue_title, inPlaceRedrawingCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.accent,
                    modifier = Modifier.testTag("reader-illustration-status-inline-redraw")
                )
            }
            shown.forEach { task ->
                val capsule = taskStatusCapsule(task)
                val chapterName = chapterTitles[task.chapterIndex]?.trim()?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.reader_illustration_strip_chapter, task.chapterIndex + 1)
                val progressSubtitle = taskProgressSubtitle(task)
                val friendlyError = localizedAutomationError(task.error)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            chapterName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("reader-illustration-status-title-${task.chapterIndex}")
                        )
                        if (progressSubtitle.isNotBlank()) {
                            Text(
                                progressSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.onBackground.copy(alpha = .65f),
                                modifier = Modifier.testTag("reader-illustration-status-subtitle-${task.chapterIndex}")
                            )
                        }
                        if (friendlyError.isNotBlank()) {
                            Text(
                                friendlyError,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("reader-illustration-status-error-${task.chapterIndex}")
                            )
                        }
                    }
                    TaskStatusCapsuleLabel(
                        capsule = capsule,
                        palette = palette,
                        modifier = Modifier.testTag("reader-illustration-status-capsule-${task.chapterIndex}")
                    )
                    if (task.status == IllustrationAutomationTask.Status.PLANNED && onReviewChapter != null) {
                        TextButton(
                            onClick = { onReviewChapter(task.chapterIndex) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("reader-illustration-status-review-${task.chapterIndex}")
                        ) { Text(stringResource(R.string.v146_queue_go_review)) }
                    }
                    if (task.status == IllustrationAutomationTask.Status.FAILED ||
                        task.status == IllustrationAutomationTask.Status.PAUSED ||
                        task.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT
                    ) {
                        TextButton(
                            onClick = { onRetryChapter(task.chapterIndex) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("reader-illustration-status-retry-${task.chapterIndex}")
                        ) { Text(stringResource(R.string.reader_illustration_strip_retry)) }
                    }
                    if (task.status.isResumable() ||
                        task.status == IllustrationAutomationTask.Status.FAILED ||
                        task.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT
                    ) {
                        TextButton(
                            onClick = { onCancelTask(task.id) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("reader-illustration-status-cancel-${task.chapterIndex}")
                        ) { Text(stringResource(R.string.reader_illustration_strip_cancel)) }
                    }
                }
            }
            TextButton(
                onClick = onStopAll,
                modifier = Modifier.fillMaxWidth().testTag("reader-illustration-status-stop-all")
            ) {
                Text(
                    stringResource(
                        if (inPlaceRedrawingCount > 0) R.string.v141_inline_redraw_cancel_all
                        else R.string.reader_illustration_strip_stop_all
                    )
                )
            }
        }
    }
}

@Composable
private fun currentStripLabel(
    current: ReaderArtStripCurrent,
    live: ChapterIllustrationLiveProgress? = null,
    nowMs: Long = System.currentTimeMillis()
): String = when (current.kind) {
    ReaderArtStripCurrentKind.PLANNING -> when {
        live == null -> stringResource(R.string.v139_reader_strip_planning_short)
        live.nsfwRouted -> stringResource(R.string.v1398_strip_planning_nsfw, live.elapsedSeconds(nowMs))
        live.floorTotal > 1 -> stringResource(
            R.string.v1398_strip_planning_floor, live.floorCurrent, live.floorTotal, live.elapsedSeconds(nowMs)
        )
        else -> stringResource(R.string.v1398_strip_planning_elapsed, live.elapsedSeconds(nowMs))
    }
    ReaderArtStripCurrentKind.DRAWING -> {
        val completed = maxOf(live?.completedImages ?: 0, current.generated)
        val total = maxOf(live?.totalImages ?: 0, current.expected)
        when {
            live != null && total > 0 && live.inFlightImages > 0 ->
                stringResource(R.string.v1398_strip_drawing_live, completed, total, live.inFlightImages)
            total > 0 ->
                stringResource(R.string.v139_reader_strip_drawing_short, completed, total)
            else -> stringResource(R.string.v139_reader_strip_drawing_indeterminate)
        }
    }
    ReaderArtStripCurrentKind.REVIEW -> stringResource(R.string.v146_reader_strip_review_short)
    ReaderArtStripCurrentKind.FAILED -> stringResource(R.string.v139_reader_strip_failed_short)
    ReaderArtStripCurrentKind.INCOMPLETE -> stringResource(R.string.v139_reader_strip_incomplete_short)
    ReaderArtStripCurrentKind.REDRAWING -> stringResource(R.string.v139_reader_strip_redrawing_short)
}

@Composable
private fun taskProgressSubtitle(task: IllustrationAutomationTask): String = when {
    task.expectedImages > 0 || task.generatedImages > 0 -> stringResource(R.string.v139_queue_progress_detail, task.generatedImages, task.expectedImages)
    task.status == IllustrationAutomationTask.Status.QUEUED -> stringResource(R.string.v139_queue_sub_waiting_schedule)
    task.status == IllustrationAutomationTask.Status.ANALYZING -> stringResource(R.string.v139_queue_sub_analyzing)
    task.status == IllustrationAutomationTask.Status.PLANNED -> stringResource(R.string.v139_queue_sub_planned)
    task.status == IllustrationAutomationTask.Status.WAITING_FOR_READER -> stringResource(R.string.v139_queue_sub_waiting_reader)
    else -> ""
}

internal data class TaskStatusCapsule(@StringRes val labelRes: Int, val isError: Boolean = false, val isQueued: Boolean = false)

internal fun taskStatusCapsule(task: IllustrationAutomationTask): TaskStatusCapsule = when (task.status) {
    IllustrationAutomationTask.Status.QUEUED -> TaskStatusCapsule(R.string.reader_illustration_strip_status_queued, isQueued = true)
    IllustrationAutomationTask.Status.ANALYZING -> TaskStatusCapsule(R.string.reader_illustration_strip_status_analyzing)
    IllustrationAutomationTask.Status.PLANNED -> TaskStatusCapsule(R.string.reader_illustration_strip_status_planned)
    IllustrationAutomationTask.Status.GENERATING -> TaskStatusCapsule(R.string.reader_illustration_strip_capsule_drawing)
    IllustrationAutomationTask.Status.WAITING_FOR_READER -> TaskStatusCapsule(R.string.reader_illustration_strip_status_waiting, isQueued = true)
    IllustrationAutomationTask.Status.PAUSED -> TaskStatusCapsule(R.string.reader_illustration_strip_status_paused, isQueued = true)
    IllustrationAutomationTask.Status.UNKNOWN_RESULT -> TaskStatusCapsule(R.string.reader_illustration_strip_status_unknown, isError = true)
    IllustrationAutomationTask.Status.FAILED -> TaskStatusCapsule(R.string.reader_illustration_strip_status_failed, isError = true)
    IllustrationAutomationTask.Status.CANCELLED -> TaskStatusCapsule(R.string.reader_illustration_strip_status_cancelled, isQueued = true)
    IllustrationAutomationTask.Status.COMPLETED -> TaskStatusCapsule(R.string.reader_illustration_strip_status_planned)
}

@Composable
private fun TaskStatusCapsuleLabel(capsule: TaskStatusCapsule, palette: ReaderPalette, modifier: Modifier = Modifier) {
    val background = when {
        capsule.isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
        capsule.isQueued -> palette.onBackground.copy(alpha = 0.07f)
        else -> palette.accentContainer
    }
    val foreground = when {
        capsule.isError -> MaterialTheme.colorScheme.error
        capsule.isQueued -> palette.onBackground.copy(alpha = 0.65f)
        else -> palette.accent
    }
    Surface(shape = RoundedCornerShape(999.dp), color = background, contentColor = foreground, modifier = modifier) {
        Text(
            stringResource(capsule.labelRes), style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
