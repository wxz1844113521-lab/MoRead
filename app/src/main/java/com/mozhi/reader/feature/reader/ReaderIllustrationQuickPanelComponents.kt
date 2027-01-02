package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationautomation.localizedAutomationError
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import kotlinx.coroutines.delay

/** Lightweight expandable section whose summary wraps instead of truncating. */
@Composable
internal fun QuickPanelFoldSection(
    title: String,
    summary: String,
    testTag: String,
    ink: Color,
    muted: Color,
    hairline: Color,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor,
        contentColor = ink,
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().testTag(testTag)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, color = ink)
                    if (summary.isNotBlank()) {
                        Text(summary, style = MaterialTheme.typography.labelSmall, color = muted)
                    }
                }
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.i18n_cleanup_collapse else R.string.i18n_cleanup_expand
                    ),
                    tint = muted
                )
            }
            if (expanded) {
                HorizontalDivider(color = hairline)
                Column(Modifier.fillMaxWidth().padding(12.dp), content = content)
            }
        }
    }
}

/** Primary-action segmented pill: the selected segment is solid accent with an on-accent check. */
@Composable
internal fun BatchCountPill(
    selected: Boolean,
    label: String,
    tag: String,
    accent: Color,
    onAccent: Color,
    idle: Color,
    muted: Color,
    hairline: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent else idle,
        contentColor = if (selected) onAccent else muted,
        border = if (selected) null else BorderStroke(1.dp, hairline),
        modifier = modifier.testTag(tag).semantics { this.selected = selected }
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp).testTag("$tag-check")
                )
                androidx.compose.foundation.layout.Spacer(Modifier.size(4.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

/** Secondary option chip: theme-tinted container plus an explicit check icon when selected. */
@Composable
internal fun ReaderSelectableChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (selected) {
            {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize).testTag("$tag-check")
                )
            }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        modifier = modifier.testTag(tag)
    )
}

@Composable
internal fun QuickPanelActiveTasksStrip(
    tasks: List<com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask>,
    ink: Color,
    muted: Color,
    accent: Color,
    surfaceColor: Color,
    hairline: Color,
    onCancelTask: (com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask) -> Unit,
    chapterTitles: Map<Int, String> = emptyMap(),
    bookId: Long = 0L,
    liveProgressMap: Map<Pair<Long, Int>, ChapterIllustrationLiveProgress> = emptyMap(),
    nowMsOverride: Long? = null,
    onRetryChapter: ((Int) -> Unit)? = null,
    onReviewChapter: ((Int) -> Unit)? = null,
    onOpenQueue: (() -> Unit)? = null
) {
    val statusPlanned = com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PLANNED
    val modeReview = com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode.SMART_ASSISTED
    val running = tasks.filter { task ->
        val live = liveProgressMap[(if (bookId > 0L) bookId else task.bookId) to task.chapterIndex]
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.QUEUED ||
            task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.ANALYZING ||
            task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.GENERATING ||
            (task.status == statusPlanned && live != null)
    }
    val pendingReview = tasks.filter { task ->
        val live = liveProgressMap[(if (bookId > 0L) bookId else task.bookId) to task.chapterIndex]
        task.status == statusPlanned && live == null && task.mode == modeReview
    }
    val unfinished = tasks.filter { task ->
        val live = liveProgressMap[(if (bookId > 0L) bookId else task.bookId) to task.chapterIndex]
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.FAILED ||
            task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PAUSED ||
            task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.UNKNOWN_RESULT ||
            (task.status == statusPlanned && live == null && task.mode != modeReview)
    }
    if (running.isEmpty() && pendingReview.isEmpty() && unfinished.isEmpty()) return
    var liveNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running.isNotEmpty(), liveProgressMap.isNotEmpty(), nowMsOverride) {
        if (nowMsOverride != null || running.isEmpty()) return@LaunchedEffect
        while (true) {
            liveNowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val effectiveNow = nowMsOverride ?: liveNowMs
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier.fillMaxWidth().testTag("reader-illustration-active-tasks")
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running.isNotEmpty()) {
                Text(
                    stringResource(R.string.v139_quick_tasks_running, running.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("reader-illustration-running-header")
                )
                running.take(3).forEach { task ->
                    QuickPanelRunningTaskRow(
                        task = task,
                        chapterLabel = chapterTitles[task.chapterIndex]?.trim()?.takeIf(String::isNotBlank)
                            ?: stringResource(R.string.v139_quick_task_chapter, task.chapterIndex + 1),
                        live = liveProgressMap[(if (bookId > 0L) bookId else task.bookId) to task.chapterIndex],
                        effectiveNow = effectiveNow,
                        ink = ink,
                        muted = muted,
                        accent = accent,
                        hairline = hairline,
                        onCancelTask = onCancelTask
                    )
                }
            }
            if (running.isNotEmpty() && pendingReview.isNotEmpty()) HorizontalDivider(color = hairline)
            if (pendingReview.isNotEmpty()) {
                Text(
                    stringResource(R.string.v146_quick_tasks_review, pendingReview.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("reader-illustration-review-header")
                )
                pendingReview.take(3).forEach { task ->
                    QuickPanelUnfinishedTaskRow(
                        task = task,
                        chapterLabel = chapterTitles[task.chapterIndex]?.trim()?.takeIf(String::isNotBlank)
                            ?: stringResource(R.string.v139_quick_task_chapter, task.chapterIndex + 1),
                        ink = ink,
                        muted = muted,
                        accent = accent,
                        onRetryChapter = onRetryChapter,
                        onReviewChapter = onReviewChapter,
                        onCancelTask = onCancelTask
                    )
                }
            }
            if ((running.isNotEmpty() || pendingReview.isNotEmpty()) && unfinished.isNotEmpty()) {
                HorizontalDivider(color = hairline)
            }
            if (unfinished.isNotEmpty()) {
                Text(
                    stringResource(R.string.v13911_quick_tasks_unfinished, unfinished.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("reader-illustration-unfinished-header")
                )
                unfinished.take(3).forEach { task ->
                    QuickPanelUnfinishedTaskRow(
                        task = task,
                        chapterLabel = chapterTitles[task.chapterIndex]?.trim()?.takeIf(String::isNotBlank)
                            ?: stringResource(R.string.v139_quick_task_chapter, task.chapterIndex + 1),
                        ink = ink, muted = muted, accent = accent,
                        onRetryChapter = onRetryChapter, onReviewChapter = null, onCancelTask = onCancelTask
                    )
                }
            }
            val totalVisibleTasks = running.size + pendingReview.size + unfinished.size
            if (onOpenQueue != null && (running.size > 3 || pendingReview.size > 3 || unfinished.size > 3)) {
                HorizontalDivider(color = hairline)
                androidx.compose.material3.TextButton(
                    onClick = onOpenQueue,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth().testTag("reader-illustration-open-full-queue")
                ) {
                    Text(stringResource(R.string.v146_quick_tasks_open_queue, totalVisibleTasks), style = MaterialTheme.typography.labelMedium, color = accent)
                }
            }
        }
    }
}

@Composable
private fun QuickPanelRunningTaskRow(
    task: com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask,
    chapterLabel: String,
    live: ChapterIllustrationLiveProgress?,
    effectiveNow: Long,
    ink: Color,
    muted: Color,
    accent: Color,
    hairline: Color,
    onCancelTask: (com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask) -> Unit
) {
    val elapsed = live?.elapsedSeconds(effectiveNow) ?: 0L
    val isPlanning = live?.stage == ChapterLiveStage.PLANNING ||
        live?.stage == ChapterLiveStage.PREPARING ||
        (live == null && task.expectedImages <= 0 &&
            task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.ANALYZING)
    val completed = maxOf(live?.completedImages ?: 0, task.generatedImages)
    val total = maxOf(live?.totalImages ?: 0, task.expectedImages)
    val adopted = maxOf(live?.adoptedImages ?: 0, task.adoptedImages)
    val subtitle = when {
        live?.stage == ChapterLiveStage.PREPARING ->
            stringResource(R.string.v1398_live_sub_preparing, elapsed)
        live?.stage == ChapterLiveStage.PLANNING && live.floorTotal > 1 ->
            stringResource(R.string.v1398_live_sub_planning_floor, live.floorCurrent, live.floorTotal, elapsed)
        live?.stage == ChapterLiveStage.PLANNING ->
            stringResource(R.string.v1398_live_sub_planning, elapsed)
        live != null && total > 0 ->
            stringResource(R.string.v1398_live_sub_drawing, live.inFlightImages.coerceAtLeast(1), completed, total, adopted)
        total > 0 ->
            stringResource(R.string.v1398_live_sub_drawing_simple, completed, total, adopted)
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.ANALYZING ->
            stringResource(R.string.v139_queue_sub_analyzing)
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.QUEUED ->
            stringResource(R.string.v139_queue_sub_waiting_schedule)
        else -> ""
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        chapterLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (live?.nsfwRouted == true) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = accent.copy(alpha = 0.14f),
                            modifier = Modifier.testTag("reader-illustration-task-nsfw-${task.id}")
                        ) {
                            Text(
                                stringResource(R.string.v1398_live_badge_nsfw),
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("reader-illustration-task-subtitle-${task.id}")
                    )
                }
            }
            androidx.compose.material3.TextButton(
                onClick = { onCancelTask(task) },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.testTag("reader-illustration-cancel-task-${task.id}")
            ) {
                Text(
                    stringResource(R.string.v139_quick_task_cancel),
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
            }
        }
        val isActivelyRunning = live != null ||
            task.status in setOf(
                com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.ANALYZING,
                com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.GENERATING
            ) ||
            total > 0
        if (isActivelyRunning) {
            if (isPlanning || total <= 0) {
                LinearProgressIndicator(
                    color = accent,
                    trackColor = hairline,
                    modifier = Modifier.fillMaxWidth().testTag("reader-illustration-task-progress-${task.id}")
                )
            } else {
                val fraction = (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    color = accent,
                    trackColor = hairline,
                    modifier = Modifier.fillMaxWidth().testTag("reader-illustration-task-progress-${task.id}")
                )
            }
        }
    }
}

@Composable
private fun QuickPanelUnfinishedTaskRow(
    task: com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask,
    chapterLabel: String,
    ink: Color,
    muted: Color,
    accent: Color,
    onRetryChapter: ((Int) -> Unit)?,
    onReviewChapter: ((Int) -> Unit)?,
    onCancelTask: (com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask) -> Unit
) {
    val isPendingReview = task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PLANNED &&
        task.mode == com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode.SMART_ASSISTED
    val subtitle = when {
        isPendingReview -> if (task.expectedImages > 0) stringResource(R.string.v146_quick_task_review_sub, task.expectedImages)
        else stringResource(R.string.v146_quick_task_review_empty)
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PLANNED ->
            if (task.expectedImages > 0) stringResource(R.string.v13911_quick_task_partial, task.generatedImages, task.expectedImages)
            else stringResource(R.string.v13911_quick_task_partial_empty)
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.FAILED ->
            localizedAutomationError(task.error).trim().takeIf(String::isNotBlank) ?: stringResource(R.string.v13911_quick_task_failed)
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PAUSED ->
            localizedAutomationError(task.error).trim().takeIf(String::isNotBlank) ?: stringResource(R.string.v13911_quick_task_paused)
        task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.UNKNOWN_RESULT ->
            stringResource(R.string.v13911_quick_task_unknown)
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().testTag(if (isPendingReview) "reader-illustration-review-row-${task.id}" else "reader-illustration-unfinished-row-${task.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(chapterLabel, style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle, style = MaterialTheme.typography.labelSmall,
                    color = if (task.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.FAILED) MaterialTheme.colorScheme.error else muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("reader-illustration-task-subtitle-${task.id}")
                )
            }
        }
        val primaryClick = if (isPendingReview) onReviewChapter else onRetryChapter
        if (primaryClick != null) {
            Surface(
                onClick = { primaryClick(task.chapterIndex) },
                shape = RoundedCornerShape(999.dp),
                color = accent.copy(alpha = 0.14f),
                contentColor = accent,
                modifier = Modifier.testTag(if (isPendingReview) "reader-illustration-review-task-${task.id}" else "reader-illustration-retry-task-${task.id}")
            ) {
                Text(
                    stringResource(if (isPendingReview) R.string.v146_queue_go_review else R.string.v13911_quick_task_retry),
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        androidx.compose.material3.TextButton(
            onClick = { onCancelTask(task) },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier.testTag("reader-illustration-cancel-task-${task.id}")
        ) {
            Text(
                stringResource(R.string.v13911_quick_task_clear),
                style = MaterialTheme.typography.labelSmall,
                color = muted
            )
        }
    }
}