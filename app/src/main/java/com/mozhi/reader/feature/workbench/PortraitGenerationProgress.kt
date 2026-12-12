package com.mozhi.reader.feature.workbench

import androidx.compose.runtime.*
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.feature.illustration.ImageGenerationTaskSummary
import com.mozhi.reader.feature.illustration.ImageGenerationTaskDetails

internal fun portraitProgressTasks(tasks: List<NovelWorkbenchTaskEntity>, characterKey: String): List<NovelWorkbenchTaskEntity> {
    val portraits = tasks.filter { it.kind.startsWith("SPRITE") && it.assetKey == characterKey && it.status != "DISMISSED" }
    val latest = portraits.maxByOrNull { it.createdAt } ?: return emptyList()
    // Keep all unresolved batches visible; completed history must not hide a running task.
    return portraits.filter { it.status !in setOf("DONE", "REVIEW") || it.id == latest.id ||
        (latest.batchId.isNotBlank() && it.batchId == latest.batchId) }.sortedBy { it.createdAt }
}

@Composable
internal fun PortraitGenerationProgress(tasks: List<NovelWorkbenchTaskEntity>, characterKey: String, viewModel: NovelWorkbenchViewModel) {
    val portraits = remember(tasks, characterKey) { portraitProgressTasks(tasks, characterKey) }
    val progress = remember(portraits) { portraits.map { it.imageGenerationTask() } }
    var detailId by remember(characterKey) { mutableStateOf<String?>(null) }
    var unknown by remember(characterKey) { mutableStateOf<NovelWorkbenchTaskEntity?>(null) }
    ImageGenerationTaskSummary(progress, onDetails = { detailId = it })
    detailId?.let { id ->
        ImageGenerationTaskDetails(progress, id, onDismiss = { detailId = null }, onRetry = { taskId ->
            portraits.firstOrNull { it.id == taskId }?.let { task ->
                if (task.status == "UNKNOWN") unknown = task else viewModel.retry(taskId)
            }
        }, onRegenerate = { taskId ->
            portraits.firstOrNull { it.id == taskId }?.let { viewModel.editTask(it) }
            detailId = null
        })
    }
    unknown?.let { task -> UnknownTaskDialog(onDismiss = { unknown = null }) {
        viewModel.retry(task.id); unknown = null
    } }
}
