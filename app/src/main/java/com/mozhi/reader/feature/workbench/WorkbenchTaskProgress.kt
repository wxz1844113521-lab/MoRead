package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.ai.novel.WorkbenchCandidate
import com.mozhi.reader.ai.novel.generationTrace
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.feature.illustration.*

internal fun NovelWorkbenchTaskEntity.imageGenerationTask(): ImageGenerationTask {
    val snapshot = GenerationRequestSnapshot.decode(requestSnapshotJson)
    val candidate = WorkbenchCandidate.decode(candidateJson)
    return ImageGenerationTask(
        id = id, status = when (status) {
            "PENDING", "PAUSED" -> GenerationSlotStatus.Pending
            "RUNNING" -> GenerationSlotStatus.Running
            "REVIEW", "DONE", "DISMISSED" -> GenerationSlotStatus.Succeeded
            else -> GenerationSlotStatus.Failed
        }, trace = generationTrace(), prompt = candidate?.prompt ?: prompt,
        advice = snapshot?.imageEditAdvice.orEmpty(), sourceImagePath = snapshot?.inputImagePath,
        resultImagePath = candidate?.imagePath, error = error, channel = channelName,
        model = generationTrace().current?.model.orEmpty().ifBlank { snapshot?.channels?.getOrNull(snapshot.channelSlot)?.model.orEmpty() }
    )
}

/** Keep an open batch detail live even after its last candidate moves into history. */
internal fun workbenchImageTasks(
    tasks: List<NovelWorkbenchTaskEntity>, activeBatches: Set<String>, detailTaskId: String? = null
): List<ImageGenerationTask> {
    val retainedBatch = tasks.firstOrNull { it.id == detailTaskId }?.batchId
    return tasks.filter { it.kind != "MARK" && (it.batchId in activeBatches ||
        (retainedBatch != null && it.batchId == retainedBatch)) }.map { it.imageGenerationTask() }
}

@Composable
internal fun TaskWorkbenchRow(
    task: NovelWorkbenchTaskEntity,
    onAdopt: () -> Unit,
    onDiscard: () -> Unit,
    onRetry: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onSource: (() -> Unit)? = null,
    onDetails: (() -> Unit)? = null
) {
    if (task.kind == "MARK") {
        WorkbenchMarkTaskRow(task, onAdopt, onDiscard, onRetry, onEdit, onSource)
        return
    }
    var details by remember(task.id) { mutableStateOf(false) }
    val tasks = listOf(task.imageGenerationTask())
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(task.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        ImageGenerationTaskSummary(tasks, onDetails = { if (onDetails == null) details = true else onDetails() })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (task.status) {
                "REVIEW" -> {
                    Button(onClick = onAdopt) { Text(stringResource(R.string.wb_adopt)) }
                    OutlinedButton(onClick = onDiscard) { Text(stringResource(R.string.wb_discard)) }
                }
                "FAILED", "UNKNOWN" -> {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.image_task_retry_original)) }
                    onEdit?.let { TextButton(onClick = it) { Text(stringResource(R.string.image_task_regenerate_scheme)) } }
                }
                "BLOCKED" -> onEdit?.let { TextButton(onClick = it) { Text(stringResource(R.string.wb_edit_regenerate)) } }
            }
            onSource?.let { TextButton(onClick = it) { Text(stringResource(R.string.wb_open_source)) } }
        }
    }
    if (details) ImageGenerationTaskDetails(tasks, task.id, onDismiss = { details = false },
        onRetry = { onRetry() }, onRegenerate = onEdit?.let { edit -> { _ -> details = false; edit() } })
}

@Composable
private fun WorkbenchMarkTaskRow(
    task: NovelWorkbenchTaskEntity,
    onAdopt: () -> Unit,
    onDiscard: () -> Unit,
    onRetry: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onSource: (() -> Unit)? = null
) {
    val status = when (task.status) {
        "DONE", "DISMISSED" -> stringResource(R.string.wb_done_count, 1)
        "REVIEW" -> stringResource(R.string.wb_review_count, 1)
        "FAILED" -> stringResource(R.string.wb_failed_count, 1)
        "UNKNOWN" -> stringResource(R.string.wb_unknown)
        "BLOCKED" -> stringResource(R.string.wb_config_changed)
        "RUNNING" -> stringResource(R.string.wb_running_count, 1)
        else -> stringResource(R.string.wb_waiting_count, 1)
    }
    WorkbenchSectionCard {
        Text(task.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        onSource?.let { TextButton(onClick = it) { Text(stringResource(R.string.wb_open_source)) } }
        Text(
            stringResource(R.string.wb_task_status, workbenchKindName(task.kind), status),
            style = MaterialTheme.typography.labelMedium,
            color = if (task.status in setOf("FAILED", "UNKNOWN", "BLOCKED")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        )
        Text(
            task.error.ifBlank { task.channelName },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        when (task.status) {
            "REVIEW" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdopt, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_flow_preview)) }
                OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_discard)) }
            }
            "FAILED", "UNKNOWN" -> TextButton(onClick = onRetry) { Text(stringResource(R.string.wb_retry)) }
            "BLOCKED" -> onEdit?.let { TextButton(onClick = it) { Text(stringResource(R.string.wb_edit_regenerate)) } }
        }
    }
}

