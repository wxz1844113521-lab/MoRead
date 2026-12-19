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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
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
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.ui.components.MoReadBottomSheet

internal enum class ReaderArtStripCurrentKind { PLANNING, DRAWING, FAILED, INCOMPLETE, REDRAWING }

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
    inPlaceRedrawing: Boolean
): ReaderArtStripModel? {
    val currentTask = tasks.filter { it.chapterIndex == currentChapterIndex }.maxByOrNull { it.updatedAt }
    val current = when {
        inPlaceRedrawing -> ReaderArtStripCurrent(ReaderArtStripCurrentKind.REDRAWING, currentChapterIndex)
        currentTask == null -> null
        currentTask.status == IllustrationAutomationTask.Status.FAILED ->
            ReaderArtStripCurrent(ReaderArtStripCurrentKind.FAILED, currentChapterIndex, canRetry = true)
        currentTask.status == IllustrationAutomationTask.Status.PAUSED ||
            currentTask.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT ->
            ReaderArtStripCurrent(ReaderArtStripCurrentKind.INCOMPLETE, currentChapterIndex, canRetry = true)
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

/** 顶部状态条距屏幕顶端的安全留白（px -> dp 并额外让出 4dp）。 */
internal fun readerArtStripTopPadding(topSafePx: Float, density: Density): Dp =
    with(density) { topSafePx.toDp() } + 4.dp

@Composable
internal fun ReaderIllustrationStatusStripHost(
    tasks: List<IllustrationAutomationTask>,
    currentChapterIndex: Int,
    visible: Boolean,
    palette: ReaderPalette,
    inPlaceRedrawing: Boolean,
    onRetryChapter: (Int) -> Unit,
    onCancelTask: (String) -> Unit,
    onStopAll: () -> Unit
) {
    val model = buildReaderArtStripModel(tasks, currentChapterIndex, inPlaceRedrawing)
    if (!visible || model == null) return
    var showQueue by remember { mutableStateOf(false) }
    // 沉浸阅读会隐藏状态栏，statusBarsPadding() 因此归零并撞进挖孔；固定取状态栏与切口的安全值。
    val safeInsets = readerSafeInsets()
    val topPadding = readerArtStripTopPadding(safeInsets.topPx, LocalDensity.current)
    val compact = model.current?.kind == ReaderArtStripCurrentKind.FAILED ||
        model.current?.kind == ReaderArtStripCurrentKind.INCOMPLETE
    Box(
        Modifier.fillMaxWidth()
            .padding(top = topPadding, start = 16.dp, end = 16.dp, bottom = 4.dp)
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
            modifier = Modifier.testTag("reader-illustration-status-strip")
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val dotColor = when (model.current?.kind) {
                    ReaderArtStripCurrentKind.FAILED,
                    ReaderArtStripCurrentKind.INCOMPLETE -> MaterialTheme.colorScheme.error
                    else -> palette.accent
                }
                if (model.current?.kind == ReaderArtStripCurrentKind.REDRAWING) {
                    ReaderBreathingDot(
                        color = dotColor,
                        modifier = Modifier.size(7.dp).testTag("reader-illustration-status-dot")
                    )
                } else {
                    Box(
                        Modifier.size(6.dp).clip(CircleShape).background(dotColor)
                            .testTag("reader-illustration-status-dot")
                    )
                }
                model.current?.let { current ->
                    Text(
                        if (compact) stringResource(R.string.v134_reader_strip_incomplete_short)
                        else currentStripLabel(current),
                        style = MaterialTheme.typography.labelSmall,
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
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (model.current != null && model.queue != null && !compact) {
                    Text("·", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                }
                model.queue?.let { queue ->
                    Text(
                        if (compact) stringResource(R.string.v134_reader_strip_queue_compact, queue.remainingChapters)
                        else stringResource(
                            R.string.reader_illustration_strip_queue,
                            queue.nextChapterIndex + 1,
                            queue.remainingChapters
                        ),
                        style = MaterialTheme.typography.labelSmall,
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
            palette = palette,
            onDismiss = { showQueue = false },
            onRetryChapter = { chapter ->
                showQueue = false
                onRetryChapter(chapter)
            },
            onCancelTask = onCancelTask,
            onStopAll = {
                showQueue = false
                onStopAll()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderIllustrationQueueSheet(
    tasks: List<IllustrationAutomationTask>,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onRetryChapter: (Int) -> Unit,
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
            shown.forEach { task ->
                val capsule = taskStatusCapsule(task)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.reader_illustration_strip_chapter, task.chapterIndex + 1),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            taskStatusLabel(task),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onBackground.copy(alpha = .65f)
                        )
                        if (task.error.isNotBlank()) {
                            Text(
                                task.error,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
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
                    if (task.status.isResumable() || task.status == IllustrationAutomationTask.Status.FAILED) {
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
            ) { Text(stringResource(R.string.reader_illustration_strip_stop_all)) }
        }
    }
}

@Composable
private fun currentStripLabel(current: ReaderArtStripCurrent): String = when (current.kind) {
    ReaderArtStripCurrentKind.PLANNING -> stringResource(R.string.reader_illustration_strip_planning)
    ReaderArtStripCurrentKind.DRAWING -> if (current.expected > 0) {
        stringResource(R.string.reader_illustration_strip_drawing, current.generated, current.expected)
    } else {
        stringResource(R.string.reader_illustration_strip_drawing_indeterminate)
    }
    ReaderArtStripCurrentKind.FAILED -> stringResource(R.string.reader_illustration_strip_failed)
    ReaderArtStripCurrentKind.INCOMPLETE -> stringResource(R.string.reader_illustration_strip_incomplete)
    ReaderArtStripCurrentKind.REDRAWING -> stringResource(R.string.v132_reader_strip_redrawing_keep_old)
}

@Composable
private fun taskStatusLabel(task: IllustrationAutomationTask): String = when (task.status) {
    IllustrationAutomationTask.Status.QUEUED -> stringResource(R.string.reader_illustration_strip_status_queued)
    IllustrationAutomationTask.Status.ANALYZING -> stringResource(R.string.reader_illustration_strip_status_analyzing)
    IllustrationAutomationTask.Status.PLANNED -> stringResource(R.string.reader_illustration_strip_status_planned)
    IllustrationAutomationTask.Status.GENERATING ->
        stringResource(R.string.reader_illustration_strip_status_generating, task.generatedImages, task.expectedImages)
    IllustrationAutomationTask.Status.WAITING_FOR_READER -> stringResource(R.string.reader_illustration_strip_status_waiting)
    IllustrationAutomationTask.Status.PAUSED -> stringResource(R.string.reader_illustration_strip_status_paused)
    IllustrationAutomationTask.Status.UNKNOWN_RESULT -> stringResource(R.string.reader_illustration_strip_status_unknown)
    IllustrationAutomationTask.Status.FAILED -> stringResource(R.string.reader_illustration_strip_status_failed)
    IllustrationAutomationTask.Status.CANCELLED -> stringResource(R.string.reader_illustration_strip_status_cancelled)
    IllustrationAutomationTask.Status.COMPLETED -> stringResource(R.string.reader_illustration_strip_status_planned)
}

private data class TaskStatusCapsule(
    @StringRes val labelRes: Int,
    val isError: Boolean = false,
    val isQueued: Boolean = false
)

private fun taskStatusCapsule(task: IllustrationAutomationTask): TaskStatusCapsule = when (task.status) {
    IllustrationAutomationTask.Status.QUEUED ->
        TaskStatusCapsule(R.string.reader_illustration_strip_status_queued, isQueued = true)
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT ->
        TaskStatusCapsule(R.string.reader_illustration_strip_status_failed, isError = true)
    else -> TaskStatusCapsule(R.string.reader_illustration_strip_capsule_drawing)
}

@Composable
private fun TaskStatusCapsuleLabel(
    capsule: TaskStatusCapsule,
    palette: ReaderPalette,
    modifier: Modifier = Modifier
) {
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
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = background,
        contentColor = foreground,
        modifier = modifier
    ) {
        Text(
            stringResource(capsule.labelRes),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}