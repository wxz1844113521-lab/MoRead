package com.mozhi.reader.feature.illustrationv2.center

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.feature.illustrationautomation.localizedAutomationError

internal enum class GalleryViewTab { ALL, CHAPTERS, QUEUE }

internal enum class IllustrationQueueGroup { ACTIVE, FAILED }

private val QUEUE_STATUSES = setOf(
    IllustrationAutomationTask.Status.ANALYZING,
    IllustrationAutomationTask.Status.GENERATING,
    IllustrationAutomationTask.Status.QUEUED,
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT
)

internal fun queueGroup(status: IllustrationAutomationTask.Status): IllustrationQueueGroup = when (status) {
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT -> IllustrationQueueGroup.FAILED
    else -> IllustrationQueueGroup.ACTIVE
}

internal fun queueTasks(tasks: List<IllustrationAutomationTask>): List<IllustrationAutomationTask> =
    tasks.filter { it.status in QUEUE_STATUSES }
        .sortedWith(compareBy({ queueGroup(it.status).ordinal }, { it.chapterIndex }, { -it.updatedAt }))

internal fun queueBadgeCount(tasks: List<IllustrationAutomationTask>): Int =
    tasks.count { it.status in QUEUE_STATUSES }

internal fun queueActiveCount(tasks: List<IllustrationAutomationTask>): Int =
    tasks.count { it.status in QUEUE_STATUSES && queueGroup(it.status) == IllustrationQueueGroup.ACTIVE }

internal fun queueFailedCount(tasks: List<IllustrationAutomationTask>): Int =
    tasks.count { it.status in QUEUE_STATUSES && queueGroup(it.status) == IllustrationQueueGroup.FAILED }

@StringRes
internal fun queueStatusLabelRes(status: IllustrationAutomationTask.Status): Int = when (status) {
    IllustrationAutomationTask.Status.GENERATING -> R.string.v132_queue_status_drawing
    IllustrationAutomationTask.Status.ANALYZING -> R.string.v132_queue_status_planning
    IllustrationAutomationTask.Status.QUEUED -> R.string.v132_queue_status_queued
    else -> R.string.v132_queue_status_failed
}

/** 纸墨三段切换胶囊：全部图片 / 按章相册 / 生图队列（带进行中与失败数量徽标）。 */
@Composable
internal fun GallerySegmentedTabs(
    selected: GalleryViewTab,
    queueBadge: Int,
    onSelect: (GalleryViewTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf(
        Triple(GalleryViewTab.ALL, R.string.v132_gallery_tab_all, "gallery-tab-all"),
        Triple(GalleryViewTab.CHAPTERS, R.string.v132_gallery_tab_chapters, "gallery-tab-chapters"),
        Triple(GalleryViewTab.QUEUE, R.string.v132_gallery_tab_queue, "gallery-tab-queue")
    )
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = modifier
    ) {
        Row(Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            tabs.forEach { (tab, labelRes, tag) ->
                val active = tab == selected
                Surface(
                    onClick = { onSelect(tab) },
                    shape = RoundedCornerShape(11.dp),
                    color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                    border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)) else null,
                    shadowElevation = if (active) 1.dp else 0.dp,
                    modifier = Modifier.weight(1f).testTag(tag)
                ) {
                    Row(
                        Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tab == GalleryViewTab.QUEUE && queueBadge > 0) {
                            Spacer(Modifier.width(4.dp))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.testTag("gallery-tab-queue-badge")
                            ) {
                                Text(
                                    "$queueBadge",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 按章相册：沿用双列画廊卡片，按章节升序分组并插入章节标题。 */
@Composable
internal fun GalleryChapterAlbum(
    items: List<IllustrationEntity>,
    chapterTitles: Map<Int, String>,
    busyId: Long?,
    manageMode: Boolean,
    selectedIds: Set<Long>,
    onCardClick: (IllustrationEntity) -> Unit,
    onSelectChange: (IllustrationEntity) -> Unit,
    onToggleFavorite: (IllustrationEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val groups = remember(items) {
        items.groupBy { it.chapterIndex ?: -1 }.toList().sortedBy { it.first }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
    ) {
        groups.forEach { (chapterIndex, group) ->
            item(key = "album-header-$chapterIndex", span = { GridItemSpan(maxLineSpan) }) {
                val label = if (chapterIndex >= 0) {
                    chapterTitleLabel(chapterTitles[chapterIndex])
                        ?: stringResource(R.string.i18n_cleanup_chapter_number, chapterIndex + 1)
                } else {
                    stringResource(R.string.iv2_center_no_book)
                }
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp).testTag("gallery-album-header-$chapterIndex")
                )
            }
            items(group, key = { "album-${it.id}" }) { item ->
                GalleryCard(
                    item = item,
                    busy = busyId == item.id,
                    chapterTitles = chapterTitles,
                    selectable = manageMode,
                    selected = item.id in selectedIds,
                    onClick = { onCardClick(item) },
                    onSelectChange = { onSelectChange(item) },
                    onToggleFavorite = { onToggleFavorite(item) }
                )
            }
        }
    }
}

/** 生图队列子视图：汇总条 + 按状态分组、章节排序的任务卡片。 */
@Composable
internal fun IllustrationCenterQueueTab(
    center: IllustrationCenterState,
    viewModel: IllustrationCenterViewModel,
    modifier: Modifier = Modifier
) {
    IllustrationCenterQueueContent(
        tasks = center.automationTasks,
        chapterTitles = center.chapterTitles,
        onRetryAll = viewModel::retryAllFailedAutomationTasks,
        onStopAll = viewModel::stopAllAutomationTasks,
        onRetryChapter = viewModel::retryAutomationChapter,
        onCancelTask = viewModel::cancelAutomationTask,
        modifier = modifier
    )
}

@Composable
internal fun IllustrationCenterQueueContent(
    tasks: List<IllustrationAutomationTask>,
    chapterTitles: Map<Int, String>,
    onRetryAll: () -> Unit,
    onStopAll: () -> Unit,
    onRetryChapter: (Int) -> Unit,
    onCancelTask: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleTasks = remember(tasks) { queueTasks(tasks) }
    val activeCount = remember(visibleTasks) { queueActiveCount(visibleTasks) }
    val failedCount = remember(visibleTasks) { queueFailedCount(visibleTasks) }
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("queue-list"),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "queue-summary") {
            QueueSummaryBar(
                activeCount = activeCount,
                failedCount = failedCount,
                canStopAll = visibleTasks.isNotEmpty(),
                onRetryAll = onRetryAll,
                onStopAll = onStopAll
            )
        }
        if (visibleTasks.isEmpty()) {
            item(key = "queue-empty") {
                Text(
                    stringResource(R.string.v132_queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).testTag("queue-empty")
                )
            }
        }
        IllustrationQueueGroup.entries.forEach { group ->
            val grouped = visibleTasks.filter { queueGroup(it.status) == group }
            if (grouped.isNotEmpty()) {
                item(key = "queue-group-${group.name}") {
                    Text(
                        stringResource(if (group == IllustrationQueueGroup.ACTIVE) R.string.v132_queue_group_active
                        else R.string.v132_queue_group_failed),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp).testTag("queue-group-${group.name.lowercase()}")
                    )
                }
                items(grouped, key = { "queue-task-${it.id}" }) { task ->
                    QueueTaskCard(
                        task = task,
                        chapterTitles = chapterTitles,
                        onRetry = { onRetryChapter(task.chapterIndex) },
                        onCancel = { onCancelTask(task.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueSummaryBar(
    activeCount: Int,
    failedCount: Int,
    canStopAll: Boolean,
    onRetryAll: () -> Unit,
    onStopAll: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth().testTag("queue-summary-bar")
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                ) {
                    Text(
                        stringResource(R.string.v132_queue_active_count, activeCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("queue-active-count")
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (failedCount > 0) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        stringResource(R.string.v132_queue_failed_count, failedCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (failedCount > 0) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("queue-failed-count")
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRetryAll,
                    enabled = failedCount > 0,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(34.dp).testTag("queue-retry-all")
                ) {
                    Text(stringResource(R.string.v132_queue_retry_all), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                TextButton(
                    onClick = onStopAll,
                    enabled = canStopAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp).testTag("queue-stop-all")
                ) {
                    Text(stringResource(R.string.v132_queue_stop_all), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun QueueTaskCard(
    task: IllustrationAutomationTask,
    chapterTitles: Map<Int, String>,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val isFailed = queueGroup(task.status) == IllustrationQueueGroup.FAILED
    val title = chapterTitles[task.chapterIndex]?.trim().orEmpty()
    val chapterLabel = title.ifBlank { stringResource(R.string.v132_queue_chapter, task.chapterIndex + 1) }
    val friendlyError = localizedAutomationError(task.error)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth().testTag("queue-task-${task.id}")
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        chapterLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).testTag("queue-task-title-${task.id}")
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isFailed) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.testTag("queue-task-status-${task.id}")
                    ) {
                        Text(
                            stringResource(queueStatusLabelRes(task.status)),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isFailed) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                if (task.expectedImages > 0 || task.generatedImages > 0) {
                    Text(
                        stringResource(R.string.v132_queue_progress, task.generatedImages, task.expectedImages),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("queue-task-progress-${task.id}")
                    )
                }
                if (isFailed && friendlyError.isNotBlank()) {
                    Text(
                        friendlyError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("queue-task-error-${task.id}")
                    )
                }
            }
            if (isFailed) {
                TextButton(
                    onClick = onRetry,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp).testTag("queue-task-retry-${task.id}")
                ) {
                    Text(stringResource(R.string.v132_queue_retry), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            if (task.status.isResumable() ||
                task.status == IllustrationAutomationTask.Status.FAILED ||
                task.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT
            ) {
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp).testTag("queue-task-cancel-${task.id}")
                ) {
                    Text(
                        stringResource(R.string.v132_queue_cancel),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1
                    )
                }
            }
        }
    }
}