package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.ChapterCharacterChange
import com.mozhi.reader.ai.novel.chapterCharacterProposals
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.ui.components.MoReadSecondaryPage

@Composable
fun WorkbenchChapterDetailScreen(
    chapterIndex: Int, viewModel: NovelWorkbenchViewModel, onBack: () -> Unit,
    onOpenTasks: () -> Unit, onOpenLibrary: (String) -> Unit, onPreview: (Long, Int) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val books by viewModel.books.collectAsStateWithLifecycle()
    val chapter = state.chapterFor(chapterIndex)
    val mark = state.marks.firstOrNull { it.chapterIndex == chapterIndex && it.status == "DONE" }
    val result = remember(mark) { mark?.let { NovelMarksCodec.decode(it.marksJson) } }
    val tasks = state.tasks.filter { it.chapterIndex == chapterIndex }
    val pendingMarkReview = tasks.any { it.kind == "MARK" && it.status == "REVIEW" }
    val uses = state.uses.filter { it.current && it.chapterIndex == chapterIndex }.sortedBy { it.charOffset }
    val images = uses.mapNotNull { use -> state.imageFor(use.illustrationId) }.distinctBy { it.id }
    val imagePaths = remember(images) { images.map { it.imagePath } }
    val paragraphs by produceState<List<NovelChapterParagraph>>(emptyList(), selected, chapterIndex, mark?.sourceRevision) {
        value = try { selected?.let { viewModel.chapterParagraphs(it, chapterIndex) }.orEmpty() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
    }
    var confirm by remember(selected, chapterIndex) { mutableStateOf(false) }
    var editing by remember(selected, chapterIndex) { mutableStateOf<ChapterStageMarkEntity?>(null) }
    var editingTask by remember(selected, chapterIndex) { mutableStateOf<NovelWorkbenchTaskEntity?>(null) }
    var reviewingTask by remember(selected, chapterIndex) { mutableStateOf<NovelWorkbenchTaskEntity?>(null) }
    var deleting by remember { mutableStateOf<IllustrationEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    WorkbenchSnackbarEffect(viewModel, snackbar)
    Box(Modifier.fillMaxSize()) {
        MoReadSecondaryPage(title = chapter?.title ?: stringResource(R.string.wb_open_chapter), onBack = onBack,
            subtitle = stringResource(R.string.wb_open_chapter), modifier = Modifier.testTag("workbench-chapter-detail")) {
            item {
                WorkbenchSectionCard {
                    Text(stringResource(if (mark == null) R.string.wb_not_organized else R.string.wb_confirmed), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.wb_chapter_counts, images.size, tasks.count { it.status == "REVIEW" }))
                    Button(onClick = { confirm = true }, enabled = chapter != null && !busy && !pendingMarkReview && tasks.none { it.kind == "MARK" && it.status in setOf("PENDING", "PAUSED", "RUNNING", "UNKNOWN") },
                        modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (mark == null) R.string.wb_organize_chapter else R.string.wb_reorganize_chapter)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { selected?.let { onPreview(it, chapterIndex) } }, enabled = chapter != null) { Text(stringResource(R.string.wb_preview)) }
                        OutlinedButton(onClick = { viewModel.art(chapterIndex, chapterIndex) }, enabled = result != null && !busy) { Text(stringResource(R.string.wb_create_chapter_art)) }
                    }
                    if (pendingMarkReview) Button(onClick = { reviewingTask = tasks.first { it.kind == "MARK" && it.status == "REVIEW" } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.wb_flow_preview))
                    }
                }
            }
            if (tasks.isNotEmpty()) {
                item { Text(stringResource(R.string.wb_chapter_waiting), style = MaterialTheme.typography.titleMedium) }
                items(tasks, key = { "task-${it.id}" }) { task ->
                    ChapterTaskBlock(task, viewModel, onEdit = { editingTask = task }, onAdopt = {
                        if (task.kind == "MARK") reviewingTask = task else viewModel.adopt(task.id)
                    })
                }
            }
            item {
                WorkbenchSectionCard {
                    Text(stringResource(R.string.wb_chapter_results), style = MaterialTheme.typography.titleMedium)
                    if (result == null) Text(stringResource(R.string.wb_no_chapter_results)) else {
                        Text(stringResource(R.string.wb_dialogue_count, result.lines.size))
                        Text(stringResource(R.string.wb_people_count, result.cast.size) + " · " + stringResource(R.string.wb_places_count, result.places.size))
                        OutlinedButton(onClick = { editing = mark }) { Text(stringResource(R.string.wb_edit_result)) }
                    }
                }
            }
            if (result != null) {
                item { Text(stringResource(R.string.wb_chapter_cast), style = MaterialTheme.typography.titleMedium) }
                items(result.cast, key = { "cast-${it.name}" }) { person ->
                    val match = com.mozhi.reader.ai.novel.matchWorkbenchCharacter(state.characters, person.name, person.aliases)
                    WorkbenchSectionCard {
                        Text(person.name, style = MaterialTheme.typography.titleSmall)
                        if (person.about.isNotBlank()) Text(person.about)
                        if (match != null) TextButton(onClick = { onOpenLibrary(match.characterKey) }) { Text(stringResource(R.string.wb_open_library)) }
                    }
                }
                item { WorkbenchSectionCard {
                    Text(stringResource(R.string.wb_chapter_scenes), style = MaterialTheme.typography.titleMedium)
                    result.places.forEach { place -> Text(stringResource(R.string.wb_paragraph, place.paragraphNo) + " · " + listOf(place.place, place.time).filter(String::isNotBlank).joinToString(" · ")) }
                    if (result.places.isEmpty()) Text(stringResource(R.string.wb_no_entries))
                    result.cg?.let { Text(stringResource(R.string.wb_chapter_cg), style = MaterialTheme.typography.titleSmall); Text(it.description) }
                } }
            }
            item { Text(stringResource(R.string.wb_chapter_art), style = MaterialTheme.typography.titleMedium) }
            if (images.isEmpty()) item { WorkbenchSectionCard { Text(stringResource(R.string.wb_no_art)) } }
            items(images, key = { "image-${it.id}" }) { image ->
                val title = workbenchImageName(image, state)
                WorkbenchImageCard(image.imagePath, title, null, null, null, galleryPaths = imagePaths, extraContent = {
                    SavedImageActions(image, title, viewModel)
                    TextButton(onClick = { deleting = image }) { Text(stringResource(R.string.wb_delete_image)) }
                })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
    WorkbenchGenerationPanel(viewModel)
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(if (mark == null) R.string.wb_organize_chapter else R.string.wb_reorganize_chapter)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(chapter?.title.orEmpty()); Text(stringResource(R.string.wb_organize_confirm))
            val book = books.firstOrNull { it.id == selected }
            if (book != null && (chapterIndex > book.maxReachedChapterIndex || chapterIndex == book.maxReachedChapterIndex && book.maxReachedCharOffset < (chapter?.charCount ?: 0))) Text(stringResource(R.string.wb_organize_read_warning))
        } },
        confirmButton = { TextButton(onClick = { confirm = false; viewModel.organizeChapter(chapterIndex, mark != null) }) { Text(stringResource(R.string.wb_organize_chapter)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } })
    reviewingTask?.let { selectedTask ->
        val task = tasks.firstOrNull { it.id == selectedTask.id } ?: selectedTask
        NovelMarksCodec.decode(task.candidateJson)?.let { candidate ->
            ChapterCandidatePreview(task, candidate, state.characters, previous = result, paragraphs = paragraphs,
                onEdit = { editingTask = task },
                hasPortrait = { key -> state.portraitLibrary(key).current != null }, busy = busy,
                onDismiss = { reviewingTask = null }, onConfirm = { changes ->
                    viewModel.reviewAndAdopt(task, changes) { reviewingTask = null }
                }, onOpenLibrary = { key -> reviewingTask = null; onOpenLibrary(key) })
        }
    }
    editing?.let { expected -> NovelMarksCodec.decode(expected.marksJson)?.let { original ->
        ChapterResultEditor(original, busy, paragraphs, onDismiss = { editing = null }) { updated -> viewModel.saveChapterResult(expected, updated) { editing = null } }
    } }
    editingTask?.let { expected -> NovelMarksCodec.decode(expected.candidateJson)?.let { original ->
        ChapterResultEditor(original, busy, paragraphs, onDismiss = { editingTask = null }) { updated -> viewModel.saveChapterCandidate(expected, updated) { editingTask = null } }
    } }
    deleting?.let { image -> DeleteImageDialog(image, state, { deleting = null }) { viewModel.deleteImage(image); deleting = null } }

}

@Composable
private fun ChapterTaskBlock(task: NovelWorkbenchTaskEntity, viewModel: NovelWorkbenchViewModel, onEdit: () -> Unit, onAdopt: () -> Unit) {
    var unknown by remember { mutableStateOf(false) }
    TaskWorkbenchRow(task, onAdopt, { viewModel.discard(task.id) }, {
        if (task.status == "UNKNOWN") unknown = true else viewModel.retry(task.id)
    }, onEdit = { if (task.kind == "MARK") onEdit() else viewModel.editTask(task) })
    if (unknown) UnknownTaskDialog(onDismiss = { unknown = false }) { viewModel.retry(task.id); unknown = false }
}
