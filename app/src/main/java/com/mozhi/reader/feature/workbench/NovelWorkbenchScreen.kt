package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.WorkbenchCandidate
import com.mozhi.reader.ai.novel.WorkbenchCounts
import com.mozhi.reader.ai.novel.activeWorkbenchBatches
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.feature.illustration.ImageGenerationTaskDetails
import com.mozhi.reader.feature.illustration.ImageGenerationTaskSummary
import com.mozhi.reader.feature.listen.PlayGeneratedPreview
import com.mozhi.reader.ui.components.MoReadRootPage
import java.io.File

@Composable
fun NovelWorkbenchScreen(
    contentPadding: PaddingValues,
    onOpenChapters: () -> Unit = {},
    onOpenCharacters: () -> Unit = {},
    onOpenArt: () -> Unit = {},
    onOpenTasks: () -> Unit = {},
    onPreview: (Long, Int) -> Unit,
    onOpenGlobalAssets: () -> Unit = {},
    onOpenImageApi: () -> Unit = {},
    pendingBookId: Long? = null,
    onPendingBookConsumed: () -> Unit = {},
    viewModel: NovelWorkbenchViewModel = hiltViewModel()
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val taskCounts by viewModel.taskCounts.collectAsStateWithLifecycle()
    val allTasks by viewModel.allTasks.collectAsStateWithLifecycle()
    val range by viewModel.chapterRange.collectAsStateWithLifecycle()
    val readBounded by viewModel.readBounded.collectAsStateWithLifecycle()
    var scopeEditor by remember { mutableStateOf(false) }
    var chooser by remember { mutableStateOf(false) }
    var taskDetails by remember(selectedId) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedId, taskDetails) { viewModel.retainTaskDetails(taskDetails) }
    DisposableEffect(viewModel) { onDispose { viewModel.retainTaskDetails(null) } }

    val currentBook = books.firstOrNull { it.id == selectedId }
    val activeBatches = remember(taskCounts) { activeWorkbenchBatches(taskCounts) }
    val counts = remember(activeBatches) { WorkbenchCounts.fromBatches(activeBatches.values.flatten()) }
    val imageTasks = remember(allTasks, activeBatches) {
        val batches = activeBatches.keys
        workbenchImageTasks(allTasks, batches)
    }
    val snackbar = remember { SnackbarHostState() }

    WorkbenchSnackbarEffect(viewModel, snackbar)
    PlayGeneratedPreview(viewModel.previewPath.collectAsStateWithLifecycle().value) { viewModel.previewPath.value = null }
    LaunchedEffect(pendingBookId) {
        if (pendingBookId != null && pendingBookId > 0L) {
            viewModel.selectBook(pendingBookId)
            onPendingBookConsumed()
        }
    }

    Box(Modifier.fillMaxSize()) {
        MoReadRootPage(
            title = stringResource(R.string.wb_title),
            contentPadding = contentPadding,
            listState = rememberLazyListState(),
            modifier = Modifier.testTag("novel-workbench")
        ) {
            item {
                WorkbenchProjectHeader(currentBook, range, readBounded,
                    { chooser = true }, { scopeEditor = true },
                    { currentBook?.let { onPreview(it.id, range.first) } })
            }
            if (imageTasks.isNotEmpty()) item {
                ImageGenerationTaskSummary(imageTasks, onDetails = { taskDetails = it })
            }
            if (currentBook == null) {
                item { WorkbenchEmpty(onChoose = { chooser = true }, title = stringResource(R.string.wb_select_book)) }
            } else {
                val (organizedChapters, totalChapters) = state.marks.count { it.status == "DONE" } to state.chapters.size
                val confirmedPeople = state.characters.count { it.confirmed }
                val portraitPeople = state.characterKeysWithSavedPortraits.size
                val reviewArtCount = state.tasks.count { it.kind != "MARK" && it.status == "REVIEW" }
                item {
                    WorkbenchWorkspaceGrid(
                        listOf(stringResource(R.string.wb_chapters), stringResource(R.string.wb_characters), stringResource(R.string.wb_art), stringResource(R.string.wb_tasks)),
                        listOf(stringResource(R.string.ex_chapter_summary, organizedChapters, totalChapters),
                            stringResource(R.string.ex_character_summary, state.characters.size, portraitPeople),
                            stringResource(R.string.ex_art_summary, state.images.size, reviewArtCount),
                            stringResource(R.string.ex_task_summary, counts.running, counts.review, counts.failed)),
                        listOf(onOpenChapters, onOpenCharacters, onOpenArt, onOpenTasks))
                }
            }
            item {
                Text(
                    text = stringResource(R.string.wb_global_section_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                )
            }
            item {
                WorkbenchHubCard(
                    title = stringResource(R.string.wb_global_assets_title),
                    subtitle = stringResource(R.string.wb_global_assets_desc),
                    icon = Icons.Outlined.CollectionsBookmark,
                    testTag = "workbench-hub-global-assets",
                    onClick = onOpenGlobalAssets
                )
            }
            item {
                WorkbenchHubCard(
                    title = stringResource(R.string.wb_global_api_title),
                    subtitle = stringResource(R.string.wb_global_api_desc),
                    icon = Icons.Outlined.Tune,
                    testTag = "workbench-hub-image-api",
                    onClick = onOpenImageApi
                )
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp, start = 16.dp, end = 16.dp))
    }

    WorkbenchGenerationPanel(viewModel, onSubmitted = onOpenTasks)
    taskDetails?.let { id ->
        ImageGenerationTaskDetails(workbenchImageTasks(allTasks, activeBatches.keys, id), id, onDismiss = { taskDetails = null },
            onRegenerate = { selected -> allTasks.firstOrNull { it.id == selected }?.let {
                viewModel.editTask(it); taskDetails = null
            } })
    }
    if (scopeEditor) ChapterRangeDialog(state.chapters, range, readBounded,
        { scopeEditor = false }, { start, end, bounded -> viewModel.updateRange(start, end, bounded); scopeEditor = false })
    if (chooser) {
        BookChooserDialog(
            books = books,
            onDismiss = { chooser = false },
            onSelect = { viewModel.selectBook(it.id); chooser = false }
        )
    }
}

@Composable
internal fun WorkbenchSnackbarEffect(viewModel: NovelWorkbenchViewModel, snackbar: SnackbarHostState) {
    val error by viewModel.error.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val plan by viewModel.generationPlan.collectAsStateWithLifecycle()
    LaunchedEffect(error, notice, plan.isEmpty()) {
        val message = error ?: notice
        if (!message.isNullOrBlank() && plan.isEmpty()) {
            snackbar.showSnackbar(message)
            if (viewModel.error.value == message) viewModel.error.value = null
            if (viewModel.notice.value == message) viewModel.notice.value = null
        }
    }
}

@Composable
private fun BookChooserDialog(
    books: List<BookEntity>,
    onDismiss: () -> Unit,
    onSelect: (BookEntity) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_select_book)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (books.isEmpty()) Text(stringResource(R.string.wb_select_book))
                else books.forEach { book ->
                    TextButton(onClick = { onSelect(book) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(book.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(book.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } }
    )
}

@Composable
private fun WorkbenchHubCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badge: String? = null,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(23.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(23.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (!badge.isNullOrBlank()) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(
                                badge,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun WorkbenchSectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(23.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp), content = content)
    }
}

@Composable
internal fun SectionHeading(title: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(9.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SummaryChip(label: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Text(
            label,
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun WorkbenchEmpty(onChoose: () -> Unit, title: String) {
    WorkbenchSectionCard {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.wb_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = onChoose) { Text(stringResource(R.string.wb_select_book)) }
    }
}

@Composable
internal fun WorkbenchImageCard(
    path: String,
    title: String,
    channel: String?,
    onAdopt: (() -> Unit)?,
    onDiscard: (() -> Unit)?,
    galleryPaths: List<String> = listOf(path),
    onEdit: (() -> Unit)? = null,
    badge: String? = null,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    var showViewer by remember(path) { mutableStateOf(false) }
    val ratio by produceState(1f, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth.toFloat() / bounds.outHeight else 1f
        }
    }
    if (showViewer) WorkbenchImageViewer(galleryPaths, galleryPaths.indexOf(path).coerceAtLeast(0)) { showViewer = false }
    WorkbenchSectionCard {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val previewHeight = (maxWidth / ratio.coerceIn(0.15f, 6f)).coerceAtMost(420.dp)
            Box(
                Modifier.fillMaxWidth()
                    .height(previewHeight)
                    .testTag("workbench-image-preview")
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { showViewer = true }
            ) {
                Checkerboard(Modifier.matchParentSize())
                AsyncImage(
                    model = File(path),
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                )
            }
        }
        if (!badge.isNullOrBlank()) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    badge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        channel?.takeIf(String::isNotBlank)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        onEdit?.let { TextButton(onClick = it) { Text(stringResource(R.string.wb_edit_regenerate)) } }
        if (onAdopt != null && onDiscard != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdopt, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_adopt)) }
                OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_discard)) }
            }
        }
        extraContent?.invoke(this)
    }
}

@Composable
internal fun DeleteImageDialog(
    image: IllustrationEntity,
    state: WorkbenchBookState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val affected = state.uses.filter { it.illustrationId == image.id && it.current }.joinToString("\n") {
        val chapter = it.chapterIndex?.let { index -> state.chapters.firstOrNull { c -> c.chapterIndex == index }?.title ?: (index + 1).toString() }
        "${chapter ?: it.characterKey} · ${it.purpose}"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_delete_image)) },
        text = { Text(if (affected.isBlank()) stringResource(R.string.wb_delete_image_hint) else stringResource(R.string.wb_delete_used_hint, affected)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.wb_delete_image)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
internal fun UnknownTaskDialog(onDismiss: () -> Unit, onRetry: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_unknown)) },
        text = { Text(stringResource(R.string.wb_unknown_hint)) },
        confirmButton = { TextButton(onClick = onRetry) { Text(stringResource(R.string.wb_retry)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.wb_discard)) } }
    )
}

@Composable
internal fun workbenchKindName(kind: String): String = stringResource(when (kind) {
    "MARK" -> R.string.wb_kind_mark
    "SPRITE" -> R.string.wb_kind_sprite
    "SPRITE_OUTFIT" -> R.string.wb_kind_outfit
    "BACKGROUND" -> R.string.wb_kind_background
    "CG" -> R.string.wb_kind_cg
    else -> R.string.wb_kind_inline
})

@Composable
internal fun workbenchStatusLabel(status: String): String = when (status) {
    "DONE", "DISMISSED" -> stringResource(R.string.wb_done_count, 1)
    "REVIEW" -> stringResource(R.string.wb_review_count, 1)
    "FAILED" -> stringResource(R.string.wb_failed_count, 1)
    "RUNNING" -> stringResource(R.string.wb_running_count, 1)
    "PAUSED" -> stringResource(R.string.wb_queue_paused)
    "UNKNOWN" -> stringResource(R.string.wb_unknown)
    "BLOCKED" -> stringResource(R.string.wb_config_changed)
    else -> stringResource(R.string.wb_waiting_count, 1)
}
