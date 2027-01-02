package com.mozhi.reader.feature.illustrationv2.center

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.ui.theme.isDarkTheme
import com.mozhi.reader.ui.theme.sectionHairline

internal enum class GalleryViewTab { ALL, CHAPTERS, QUEUE }

internal enum class IllustrationQueueGroup { ACTIVE, REVIEW, FAILED }

private enum class QueueVisualSection(@StringRes val titleRes: Int, val tag: String) {
    DRAWING(R.string.v140_queue_section_drawing, "queue-group-drawing"),
    WAITING(R.string.v140_queue_section_waiting, "queue-group-waiting"),
    REVIEW(R.string.v146_queue_section_review, "queue-group-review"),
    FAILED(R.string.v140_queue_section_failed, "queue-group-failed")
}

private val QUEUE_STATUSES = setOf(
    IllustrationAutomationTask.Status.ANALYZING,
    IllustrationAutomationTask.Status.GENERATING,
    IllustrationAutomationTask.Status.QUEUED,
    IllustrationAutomationTask.Status.PLANNED,
    IllustrationAutomationTask.Status.WAITING_FOR_READER,
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT
)

internal fun queueGroup(status: IllustrationAutomationTask.Status): IllustrationQueueGroup = when (status) {
    IllustrationAutomationTask.Status.PLANNED -> IllustrationQueueGroup.REVIEW
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT -> IllustrationQueueGroup.FAILED
    else -> IllustrationQueueGroup.ACTIVE
}

private fun queueVisualSection(status: IllustrationAutomationTask.Status): QueueVisualSection = when (status) {
    IllustrationAutomationTask.Status.GENERATING,
    IllustrationAutomationTask.Status.ANALYZING -> QueueVisualSection.DRAWING
    IllustrationAutomationTask.Status.QUEUED,
    IllustrationAutomationTask.Status.WAITING_FOR_READER -> QueueVisualSection.WAITING
    IllustrationAutomationTask.Status.PLANNED -> QueueVisualSection.REVIEW
    else -> QueueVisualSection.FAILED
}

internal fun queueTasks(tasks: List<IllustrationAutomationTask>): List<IllustrationAutomationTask> =
    tasks.asSequence()
        .filter { it.status in QUEUE_STATUSES && it.id.isNotBlank() }
        .sortedByDescending { it.updatedAt }
        .distinctBy { it.id }
        .sortedWith(compareBy({ queueGroup(it.status).ordinal }, { it.chapterIndex }, { -it.updatedAt }))
        .toList()

internal fun queueBadgeCount(tasks: List<IllustrationAutomationTask>): Int =
    queueTasks(tasks).size

internal fun queueActiveCount(tasks: List<IllustrationAutomationTask>): Int =
    queueTasks(tasks).count { queueGroup(it.status) == IllustrationQueueGroup.ACTIVE }

internal fun queueFailedCount(tasks: List<IllustrationAutomationTask>): Int =
    queueTasks(tasks).count { queueGroup(it.status) == IllustrationQueueGroup.FAILED }

@StringRes
internal fun queueStatusLabelRes(status: IllustrationAutomationTask.Status): Int = when (status) {
    IllustrationAutomationTask.Status.GENERATING -> R.string.v132_queue_status_drawing
    IllustrationAutomationTask.Status.ANALYZING -> R.string.v132_queue_status_planning
    IllustrationAutomationTask.Status.QUEUED,
    IllustrationAutomationTask.Status.WAITING_FOR_READER -> R.string.v132_queue_status_queued
    IllustrationAutomationTask.Status.PLANNED -> R.string.v146_queue_status_review
    else -> R.string.v132_queue_status_failed
}

/** Paper-ink segmented switcher: All / By Chapter / Queue (with active+failed badge). */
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
    val trackColor = if (isDarkTheme()) {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(trackColor)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        tabs.forEach { (tab, labelRes, tag) ->
            val active = tab == selected
            Surface(
                onClick = { onSelect(tab) },
                shape = RoundedCornerShape(9.dp),
                color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                border = if (active) BorderStroke(0.6.dp, sectionHairline()) else null,
                modifier = Modifier.weight(1f).testTag(tag)
            ) {
                Row(
                    Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (tab == GalleryViewTab.QUEUE && queueBadge > 0) {
                        Spacer(Modifier.width(4.dp))
                        PaperInkTinyBadge(
                            label = "$queueBadge",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.testTag("gallery-tab-queue-badge")
                        )
                    }
                }
            }
        }
    }
}

/** Chapter album view: keeps 2-column gallery cards grouped by ascending chapter index. */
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
    modifier: Modifier = Modifier,
    activeAnchorPaths: Set<String> = emptySet()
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
                    isAnchor = item.imagePath.isNotBlank() &&
                        CharacterAnchorStore.normalizePath(item.imagePath) in activeAnchorPaths,
                    onClick = { onCardClick(item) },
                    onSelectChange = { onSelectChange(item) },
                    onToggleFavorite = { onToggleFavorite(item) }
                )
            }
        }
    }
}

/** Queue tab wired to [IllustrationCenterViewModel]. */
@Composable
internal fun IllustrationCenterQueueTab(
    center: IllustrationCenterState,
    viewModel: IllustrationCenterViewModel,
    modifier: Modifier = Modifier,
    onReviewChapter: ((Int) -> Unit)? = null
) {
    IllustrationCenterQueueContent(
        tasks = center.automationTasks,
        chapterTitles = center.chapterTitles,
        onRetryAll = viewModel::retryAllFailedAutomationTasks,
        onStopAll = viewModel::stopAllAutomationTasks,
        onRetryChapter = viewModel::retryAutomationChapter,
        onCancelTask = viewModel::cancelAutomationTask,
        onReviewChapter = onReviewChapter,
        modifier = modifier
    )
}

/**
 * Clean paper-ink queue view with a compact summary bar and grouped sections:
 * Drawing / Waiting / Ready to review / Failed & Retry.
 */
@Composable
internal fun IllustrationCenterQueueContent(
    tasks: List<IllustrationAutomationTask>,
    chapterTitles: Map<Int, String>,
    onRetryAll: () -> Unit,
    onStopAll: () -> Unit,
    onRetryChapter: (Int) -> Unit,
    onCancelTask: (String) -> Unit,
    modifier: Modifier = Modifier,
    onReviewChapter: ((Int) -> Unit)? = null
) {
    val visibleTasks = remember(tasks) { queueTasks(tasks) }
    val activeCount = remember(visibleTasks) { queueActiveCount(visibleTasks) }
    val failedCount = remember(visibleTasks) { queueFailedCount(visibleTasks) }
    val bySection = remember(visibleTasks) {
        visibleTasks.groupBy { queueVisualSection(it.status) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("queue-list"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                PaperInkGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 28.dp)
                            .testTag("queue-empty"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.v132_queue_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            stringResource(R.string.v140_queue_empty_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        QueueVisualSection.entries.forEach { section ->
            val grouped = bySection[section].orEmpty()
            if (grouped.isNotEmpty()) {
                item(key = "queue-section-header-${section.name}") {
                    PaperInkSectionHeader(
                        title = stringResource(section.titleRes),
                        trailing = stringResource(R.string.v140_queue_section_count, grouped.size),
                        modifier = Modifier.testTag(section.tag)
                    )
                }
                item(key = "queue-section-card-${section.name}") {
                    PaperInkGroupCard {
                        grouped.forEachIndexed { index, task ->
                            QueueTaskRow(
                                task = task,
                                chapterTitles = chapterTitles,
                                onRetry = { onRetryChapter(task.chapterIndex) },
                                onCancel = { onCancelTask(task.id) },
                                onReview = onReviewChapter?.let { cb -> { cb(task.chapterIndex) } }
                            )
                            if (index < grouped.lastIndex) {
                                PaperInkRowDivider(startIndent = 14.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
