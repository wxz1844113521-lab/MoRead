package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import kotlinx.coroutines.delay

/** Finds the latest active (resumable) background illustration task for [chapterIndex]. */
internal fun activeChapterAutomationTask(
    tasks: List<IllustrationAutomationTask>,
    chapterIndex: Int
): IllustrationAutomationTask? = tasks
    .filter { it.chapterIndex == chapterIndex && it.status.isResumable() }
    .maxByOrNull { it.updatedAt }

/**
 * Live progress banner shown inside the Studio "Create" tab whenever the current chapter
 * is being planned or drawn by the background queue, so the Create tab never looks empty/dead.
 */
@Composable
internal fun CreateTabLiveTaskBanner(
    task: IllustrationAutomationTask?,
    liveProgress: ChapterIllustrationLiveProgress?,
    onOpenQueue: () -> Unit,
    onCancelTask: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (task == null && liveProgress == null) return
    val completed = maxOf(liveProgress?.completedImages ?: 0, task?.generatedImages ?: 0)
    val total = maxOf(liveProgress?.totalImages ?: 0, task?.expectedImages ?: 0)
    val isDrawingStage = (liveProgress?.stage == ChapterLiveStage.DRAWING ||
        liveProgress?.stage == ChapterLiveStage.ADOPTING ||
        task?.status == IllustrationAutomationTask.Status.GENERATING) && total > 0
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(liveProgress != null && !isDrawingStage) {
        if (liveProgress == null || isDrawingStage) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val title = when {
        isDrawingStage ->
            stringResource(R.string.v141_create_live_drawing, completed, total)
        liveProgress != null ->
            stringResource(R.string.v141_create_live_planning_elapsed, liveProgress.elapsedSeconds(nowMs))
        task?.status == IllustrationAutomationTask.Status.QUEUED ->
            stringResource(R.string.v141_create_live_queued)
        else ->
            stringResource(R.string.v141_create_live_planning)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)),
        modifier = modifier.fillMaxWidth().testTag("studio-create-live-task-banner")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = stringResource(R.string.v141_create_live_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onOpenQueue,
                    modifier = Modifier.testTag("studio-create-live-open-queue")
                ) {
                    Text(stringResource(R.string.v141_create_live_open_queue))
                }
                if (task != null && onCancelTask != null) {
                    TextButton(
                        onClick = { onCancelTask(task.id) },
                        modifier = Modifier.testTag("studio-create-live-cancel")
                    ) {
                        Text(
                            stringResource(R.string.v141_create_live_cancel),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
