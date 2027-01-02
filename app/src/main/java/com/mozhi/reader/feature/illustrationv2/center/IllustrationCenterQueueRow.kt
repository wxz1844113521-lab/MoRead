package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.feature.illustrationautomation.localizedAutomationError

@Composable
internal fun QueueSummaryBar(
    activeCount: Int,
    failedCount: Int,
    canStopAll: Boolean,
    onRetryAll: () -> Unit,
    onStopAll: () -> Unit
) {
    PaperInkGroupCard(modifier = Modifier.testTag("queue-summary-bar")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PaperInkTinyBadge(
                label = stringResource(R.string.v132_queue_active_count, activeCount),
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.testTag("queue-active-count")
            )
            PaperInkTinyBadge(
                label = stringResource(R.string.v132_queue_failed_count, failedCount),
                containerColor = if (failedCount > 0) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (failedCount > 0) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("queue-failed-count")
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onRetryAll,
                enabled = failedCount > 0,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp).testTag("queue-retry-all")
            ) {
                Text(
                    stringResource(R.string.v140_queue_retry_once),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
            TextButton(
                onClick = onStopAll,
                enabled = canStopAll,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp).testTag("queue-stop-all")
            ) {
                Text(
                    stringResource(R.string.v140_queue_stop_now),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (canStopAll) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun QueueTaskRow(
    task: IllustrationAutomationTask,
    chapterTitles: Map<Int, String>,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onReview: (() -> Unit)? = null
) {
    val isFailed = queueGroup(task.status) == IllustrationQueueGroup.FAILED
    val isReview = queueGroup(task.status) == IllustrationQueueGroup.REVIEW
    val isDrawing = task.status == IllustrationAutomationTask.Status.GENERATING ||
        task.status == IllustrationAutomationTask.Status.ANALYZING
    val title = chapterTitles[task.chapterIndex]?.trim().orEmpty()
    val chapterLabel = title.ifBlank {
        stringResource(R.string.v132_queue_chapter, (task.chapterIndex + 1).coerceAtLeast(1))
    }
    val friendlyError = localizedAutomationError(task.error)
    val canCancel = task.status.isResumable() ||
        task.status == IllustrationAutomationTask.Status.FAILED ||
        task.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT
    // Deduplicates accidental double-taps within the same status snapshot while never locking across transitions.
    var cancelTriggered by remember(task.id, task.status) { mutableStateOf(false) }
    var retryTriggered by remember(task.id, task.status) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 11.dp)
            .testTag("queue-task-${task.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    chapterLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).testTag("queue-task-title-${task.id}")
                )
                PaperInkTinyBadge(
                    label = stringResource(queueStatusLabelRes(task.status)),
                    containerColor = when {
                        isFailed -> MaterialTheme.colorScheme.errorContainer
                        isDrawing || isReview -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = when {
                        isFailed -> MaterialTheme.colorScheme.onErrorContainer
                        isDrawing || isReview -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.testTag("queue-task-status-${task.id}")
                )
            }
            if (task.expectedImages > 0 || task.generatedImages > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (task.expectedImages > 0) {
                        val fraction = (task.generatedImages.toFloat() / task.expectedImages.toFloat())
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            color = if (isFailed) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                    Text(
                        stringResource(R.string.v132_queue_progress, task.generatedImages, task.expectedImages),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("queue-task-progress-${task.id}")
                    )
                }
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (isReview && onReview != null) {
                TextButton(
                    onClick = onReview,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp).testTag("queue-task-review-${task.id}")
                ) {
                    Text(
                        stringResource(R.string.v146_queue_go_review),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
            if (isFailed) {
                TextButton(
                    onClick = {
                        if (!retryTriggered) {
                            retryTriggered = true
                            onRetry()
                        }
                    },
                    enabled = !retryTriggered,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp).testTag("queue-task-retry-${task.id}")
                ) {
                    Text(
                        stringResource(R.string.v140_queue_retry_once),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
            if (canCancel) {
                TextButton(
                    onClick = {
                        if (!cancelTriggered) {
                            cancelTriggered = true
                            onCancel()
                        }
                    },
                    enabled = !cancelTriggered,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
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
