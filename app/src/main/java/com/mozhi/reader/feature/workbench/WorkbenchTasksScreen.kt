package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.CharacterPortraitLibrary
import com.mozhi.reader.ai.novel.WorkbenchCandidate
import com.mozhi.reader.ai.novel.WorkbenchCounts
import com.mozhi.reader.ai.novel.activeWorkbenchBatches
import com.mozhi.reader.core.database.dao.WorkbenchTaskCount
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.feature.illustration.ImageGenerationTaskSummary
import com.mozhi.reader.feature.illustration.ImageGenerationTaskDetails
import com.mozhi.reader.feature.listen.PlayGeneratedPreview
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import java.io.File

@Composable
fun WorkbenchTasksScreen(
    viewModel: NovelWorkbenchViewModel, onBack: () -> Unit,
    onOpenChapter: (Int) -> Unit = {}, onOpenLibrary: (String) -> Unit = {}
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val counts by viewModel.taskCounts.collectAsStateWithLifecycle()
    val allTasks by viewModel.allTasks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val paused by viewModel.paused.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val range by viewModel.chapterRange.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == selected }
    val activeCounts = remember(counts) { WorkbenchCounts.fromBatches(activeWorkbenchBatches(counts).values.flatten()) }
    val doneCount = remember(counts) { counts.filter { it.status in setOf("DONE", "DISMISSED") }.sumOf { it.count } }
    val snackbar = remember { SnackbarHostState() }
    var section by remember(selected) { mutableIntStateOf(0) }
    var clearingHistory by remember { mutableStateOf(false) }
    var unknownTask by remember { mutableStateOf<NovelWorkbenchTaskEntity?>(null) }
    var taskDetails by remember(selected) { mutableStateOf<String?>(null) }
    LaunchedEffect(selected, taskDetails) { viewModel.retainTaskDetails(taskDetails) }
    DisposableEffect(viewModel) { onDispose { viewModel.retainTaskDetails(null) } }
    val imageTasks = remember(allTasks, counts) {
        val batches = activeWorkbenchBatches(counts).keys
        workbenchImageTasks(allTasks, batches)
    }
    fun selectSection(next: Int) {
        if (next == 3 && section != 3) viewModel.loadHistory()
        if (section == 3 && next != 3) viewModel.hideHistory()
        section = next
    }
    WorkbenchSnackbarEffect(viewModel, snackbar)

    Box(Modifier.fillMaxSize()) {
        MoReadSecondaryPage(
            title = stringResource(R.string.wb_tasks), onBack = onBack, subtitle = book?.title,
            modifier = Modifier.testTag("workbench-tasks-page")
        ) {
            item { Text(stringResource(R.string.wb_range_badge, range.first + 1, range.second + 1), style = MaterialTheme.typography.bodySmall) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatusMetricCell(R.string.wb_running_count, activeCounts.running, "running", section == 0, { selectSection(0) }, Modifier.weight(1f))
                        StatusMetricCell(R.string.wb_review_count, activeCounts.review, "review", section == 1, { selectSection(1) }, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatusMetricCell(R.string.wb_failed_count, activeCounts.failed, "failed", section == 2, { selectSection(2) }, Modifier.weight(1f))
                        StatusMetricCell(R.string.wb_done_count, doneCount, "done", section == 3, { selectSection(3) }, Modifier.weight(1f))
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImageGenerationTaskSummary(imageTasks, onDetails = { taskDetails = it })
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SummaryChip(stringResource(R.string.wb_waiting_count, activeCounts.waiting))
                        Text(stringResource(if (paused) R.string.wb_queue_paused else R.string.wb_queue_ready),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (paused) viewModel.resume() else viewModel.pause() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text(stringResource(if (paused) R.string.wb_resume else R.string.wb_pause))
                        }
                        OutlinedButton(onClick = { viewModel.retry() }, enabled = !busy && state.tasks.any { it.status == "FAILED" }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.wb_retry_all))
                        }
                    }
                }
            }
            val titles = listOf(R.string.wb_current_tasks, R.string.wb_review_tasks, R.string.wb_problem_tasks, R.string.wb_task_history)
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(titles[section]), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (section == 3) TextButton(onClick = { clearingHistory = true }, enabled = history.isNotEmpty()) {
                        Text(stringResource(R.string.wb_clear_history))
                    }
                }
            }
            val visible = when (section) {
                0 -> state.tasks.filter { it.status in setOf("RUNNING", "PENDING", "PAUSED") }
                1 -> state.tasks.filter { it.status == "REVIEW" }
                2 -> state.tasks.filter { it.status in setOf("FAILED", "UNKNOWN", "BLOCKED") }
                else -> history
            }
            if (visible.isEmpty()) item { WorkbenchSectionCard { Text(stringResource(R.string.wb_no_tasks)) } }
            items(visible, key = { it.id }) { task ->
                if (task.chapterIndex !in range.first..range.second) Text(stringResource(R.string.wb_outside_range), style = MaterialTheme.typography.labelMedium)
                TaskWorkbenchRow(
                    task, {
                        if (task.kind == "MARK") onOpenChapter(task.chapterIndex) else viewModel.adopt(task.id)
                    }, { viewModel.discard(task.id) },
                    { if (task.status == "UNKNOWN") unknownTask = task else viewModel.retry(task.id) },
                    { if (task.kind == "MARK") onOpenChapter(task.chapterIndex) else viewModel.editTask(task) },
                    onSource = {
                        if (task.kind.startsWith("SPRITE")) onOpenLibrary(task.assetKey)
                        else onOpenChapter(task.chapterIndex)
                    }, onDetails = { taskDetails = task.id }
                )
            }
            if (section == 3 && history.size >= 30) item {
                OutlinedButton(onClick = { viewModel.loadHistory() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.wb_load_more))
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 16.dp, end = 16.dp))
    }
    taskDetails?.let { id ->
        ImageGenerationTaskDetails(workbenchImageTasks(allTasks, activeWorkbenchBatches(counts).keys, id), id,
            onDismiss = { taskDetails = null }, onRetry = { selected ->
                allTasks.firstOrNull { it.id == selected }?.let { task ->
                    if (task.status == "UNKNOWN") unknownTask = task else viewModel.retry(task.id)
                }
            }, onRegenerate = { selected ->
                allTasks.firstOrNull { it.id == selected }?.let { viewModel.editTask(it); taskDetails = null }
            })
    }
    WorkbenchGenerationPanel(viewModel)
    unknownTask?.let { task -> UnknownTaskDialog(onDismiss = { unknownTask = null }, onRetry = {
        viewModel.retry(task.id); unknownTask = null
    }) }
    if (clearingHistory) AlertDialog(
        onDismissRequest = { clearingHistory = false },
        title = { Text(stringResource(R.string.wb_clear_history)) },
        text = { Text(stringResource(R.string.wb_clear_history_hint)) },
        confirmButton = { TextButton(onClick = { viewModel.clearHistory(); clearingHistory = false }) { Text(stringResource(R.string.wb_clear_history)) } },
        dismissButton = { TextButton(onClick = { clearingHistory = false }) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
private fun StatusMetricCell(
    label: Int, count: Int, tag: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick, modifier = modifier.testTag("workbench-status-$tag"), shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Text(stringResource(label, count), Modifier.padding(horizontal = 18.dp, vertical = 24.dp),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
