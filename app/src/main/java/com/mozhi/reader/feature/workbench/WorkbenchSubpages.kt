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
import com.mozhi.reader.feature.listen.PlayGeneratedPreview
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import java.io.File

@Composable
fun WorkbenchChaptersScreen(
    viewModel: NovelWorkbenchViewModel,
    onBack: () -> Unit,
    onOpenTasks: () -> Unit,
    onPreview: (Long, Int) -> Unit
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val range by viewModel.chapterRange.collectAsStateWithLifecycle()
    val bounded by viewModel.readBounded.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == selected }
    var showRange by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    WorkbenchSnackbarEffect(viewModel, snackbar)

    Box(Modifier.fillMaxSize()) {
        MoReadSecondaryPage(
            title = stringResource(R.string.wb_chapters), onBack = onBack,
            subtitle = book?.title, modifier = Modifier.testTag("workbench-chapters-page")
        ) {
            item {
                WorkbenchSectionCard {
                    SectionHeading(stringResource(R.string.wb_select_range), Icons.Outlined.Tune)
                    Text(stringResource(R.string.wb_range_badge, range.first + 1, range.second + 1))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showRange = true }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.wb_select_range))
                        }
                        FilledTonalButton(onClick = { book?.let { onPreview(it.id, range.first) } }, enabled = book != null) {
                            Icon(Icons.Outlined.Visibility, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.wb_preview))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.plan(range.first, range.second, bounded, withArt = false, onDone = onOpenTasks) },
                            modifier = Modifier.weight(1f), enabled = book != null
                        ) { Text(stringResource(R.string.wb_only_mark)) }
                        Button(
                            onClick = { viewModel.plan(range.first, range.second, bounded, withArt = true, onDone = onOpenTasks) },
                            modifier = Modifier.weight(1f), enabled = book != null
                        ) { Text(stringResource(R.string.wb_mark_and_art)) }
                    }
                    OutlinedButton(
                        onClick = { viewModel.art(range.first, range.second) },
                        modifier = Modifier.fillMaxWidth(), enabled = book != null
                    ) { Text(stringResource(R.string.wb_plan_art)) }
                }
            }
            if (state.chapters.isEmpty()) {
                item { WorkbenchEmpty(onChoose = {}, title = stringResource(R.string.wb_no_tasks)) }
            } else {
                val chapterTasks = state.tasks.filter { it.kind == "MARK" }.associateBy { it.chapterIndex }
                state.chapters.filter { it.chapterIndex in range.first..range.second }.forEach { chapter ->
                    item(key = "chapter-${chapter.id}") {
                        val task = chapterTasks[chapter.chapterIndex]
                        val adopted = state.marks.firstOrNull { it.chapterIndex == chapter.chapterIndex && it.status == "DONE" }
                        ChapterWorkbenchRow(
                            title = chapter.title,
                            status = task?.let { stringResource(R.string.wb_task_status, workbenchKindName(it.kind), it.status) }
                                ?: adopted?.let { stringResource(R.string.wb_confirmed) }
                                ?: stringResource(R.string.wb_waiting_count, 0),
                            task = task,
                            onAdopt = { task?.let { viewModel.adopt(it.id) } },
                            onDiscard = { task?.let { viewModel.discard(it.id) } },
                            onRetry = { task?.let { viewModel.retry(it.id) } },
                            onPreview = { book?.let { onPreview(it.id, chapter.chapterIndex) } }
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 16.dp, end = 16.dp))
    }
    WorkbenchGenerationPanel(viewModel, onSubmitted = onOpenTasks)
    if (showRange) {
        ChapterRangeDialog(
            chapters = state.chapters, range = range, bounded = bounded,
            onDismiss = { showRange = false },
            onSave = { start, end, readBounded ->
                viewModel.updateRange(start, end, readBounded)
                showRange = false
            }
        )
    }
}

@Composable
fun WorkbenchCharactersScreen(
    viewModel: NovelWorkbenchViewModel,
    onBack: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenLibrary: (String) -> Unit
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voices by viewModel.voiceOptions.collectAsStateWithLifecycle()
    val suggestions by viewModel.voiceSuggestions.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == selected }
    var editing by remember { mutableStateOf<NovelWorkbenchCharacterEntity?>(null) }
    var editGenerate by remember { mutableStateOf(false) }
    var voiceTarget by remember { mutableStateOf<NovelWorkbenchCharacterEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    WorkbenchSnackbarEffect(viewModel, snackbar)
    PlayGeneratedPreview(viewModel.previewPath.collectAsStateWithLifecycle().value) { viewModel.previewPath.value = null }

    Box(Modifier.fillMaxSize()) {
        MoReadSecondaryPage(
            title = stringResource(R.string.wb_characters), onBack = onBack, subtitle = book?.title,
            modifier = Modifier.testTag("workbench-characters-page")
        ) {
            if (state.characters.isEmpty()) {
                item { WorkbenchEmpty(onChoose = {}, title = stringResource(R.string.wb_no_characters)) }
            }
            items(state.characters, key = { it.characterKey }) { person ->
                val library = state.portraitLibrary(person.characterKey)
                val role = state.roles.firstOrNull { it.id == person.roleId }
                CharacterWorkbenchCard(
                    person = person, library = library, voice = role?.voiceId,
                    onEdit = { editGenerate = false; editing = person },
                    onGenerate = {
                        if (person.appearance.isBlank() || !person.confirmed) {
                            editGenerate = true
                            editing = person
                        } else viewModel.art(person.sinceChapter, person.sinceChapter, person.characterKey)
                    },
                    onLibrary = { onOpenLibrary(person.characterKey) },
                    onVoice = { voiceTarget = person },
                    onSuggestVoice = { viewModel.suggestVoice(person) },
                    voiceSuggestion = suggestions[person.characterKey]?.voiceId,
                    onAcceptVoiceSuggestion = { viewModel.acceptVoiceSuggestion(person) }
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 16.dp, end = 16.dp))
    }
    WorkbenchGenerationPanel(viewModel, onSubmitted = onOpenTasks)
    editing?.let { person ->
        CharacterEditDialog(
            person = person, generateAfterSave = editGenerate,
            onDismiss = { editing = null },
            onSave = { updated, generate ->
                viewModel.saveCharacter(updated, generate)
                editing = null
            }
        )
    }
    voiceTarget?.let { person ->
        VoicePickerDialog(
            person = person, voices = voices,
            onDismiss = { voiceTarget = null },
            onSelect = { viewModel.bindVoice(person, it); voiceTarget = null },
            onPreview = { viewModel.previewVoice(person, it) }
        )
    }
}

@Composable
fun WorkbenchCharacterLibraryScreen(
    characterKey: String,
    viewModel: NovelWorkbenchViewModel,
    onBack: () -> Unit,
    onOpenTasks: () -> Unit
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == selected }
    val person = state.characters.firstOrNull { it.characterKey == characterKey }
    val library = remember(state, characterKey) { state.portraitLibrary(characterKey) }
    val allPaths = remember(library) {
        (library.saved.map { it.image.imagePath } + library.pending.map { it.second.imagePath }).distinct()
    }
    var editing by remember { mutableStateOf(false) }
    var editGenerate by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<IllustrationEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    WorkbenchSnackbarEffect(viewModel, snackbar)

    Box(Modifier.fillMaxSize()) {
        MoReadSecondaryPage(
            title = stringResource(R.string.wb_character_library_title, person?.name ?: characterKey),
            onBack = onBack, subtitle = book?.title, modifier = Modifier.testTag("workbench-character-library-page")
        ) {
            if (person == null) {
                item { WorkbenchEmpty(onChoose = {}, title = stringResource(R.string.wb_character_missing)) }
            } else {
                item {
                    WorkbenchSectionCard {
                        SectionHeading(stringResource(R.string.wb_current_portrait), Icons.Outlined.Portrait)
                        val current = library.current
                        if (current == null) {
                            Text(stringResource(R.string.wb_portrait_empty), style = MaterialTheme.typography.titleMedium)
                        } else {
                            WorkbenchImageCard(
                                path = current.imagePath, title = person.name,
                                channel = stringResource(R.string.wb_stage_default_use), onAdopt = null, onDiscard = null,
                                galleryPaths = allPaths
                            )
                        }
                        Text(stringResource(R.string.wb_lock_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { editGenerate = false; editing = true }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.wb_edit_character))
                            }
                            Button(
                                onClick = { if (!person.confirmed || person.appearance.isBlank()) {
                                        editGenerate = true; editing = true
                                    }
                                    else viewModel.art(person.sinceChapter, person.sinceChapter, person.characterKey) },
                                modifier = Modifier.weight(1f)
                            ) { Text(stringResource(if (person.appearance.isBlank()) R.string.wb_add_appearance else R.string.wb_generate_new_portrait)) }
                        }
                    }
                }
                if (library.pending.isNotEmpty()) {
                    item { SectionHeading(stringResource(R.string.wb_review_tasks), Icons.Outlined.RateReview) }
                    items(library.pending, key = { it.first.id }) { (task, candidate) ->
                        WorkbenchImageCard(
                            path = candidate.imagePath, title = task.label, channel = task.channelName,
                            onAdopt = { viewModel.adopt(task.id) }, onDiscard = { viewModel.discard(task.id) },
                            galleryPaths = allPaths
                        )
                    }
                }
                item { SectionHeading(stringResource(R.string.wb_saved_portraits), Icons.Outlined.Collections) }
                if (library.saved.isEmpty()) {
                    item { WorkbenchSectionCard { Text(stringResource(R.string.wb_portrait_library_empty)) } }
                } else {
                    items(library.saved.chunked(2), key = { "portrait-row-${it.first().image.id}" }) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { entry ->
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        var viewer by remember(entry.image.id) { mutableStateOf(false) }
                                        if (viewer) WorkbenchImageViewer(allPaths, allPaths.indexOf(entry.image.imagePath).coerceAtLeast(0)) { viewer = false }
                                        Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(12.dp))
                                            .testTag("workbench-portrait-${entry.image.id}").clickable { viewer = true }) {
                                            Checkerboard(Modifier.matchParentSize())
                                            AsyncImage(File(entry.image.imagePath), person.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                        }
                                        Text(workbenchKindName(entry.purpose), style = MaterialTheme.typography.labelMedium)
                                        Button(
                                            onClick = { viewModel.switchCharacterPortrait(characterKey, entry.image.id) {
                                                android.widget.Toast.makeText(context, R.string.wb_portrait_switched, android.widget.Toast.LENGTH_SHORT).show()
                                            } }, enabled = !entry.isCurrent, modifier = Modifier.fillMaxWidth()
                                        ) { Text(stringResource(if (entry.isCurrent) R.string.wb_portrait_active_badge else R.string.wb_set_current_portrait)) }
                                        TextButton(onClick = { viewModel.editRegenerate(entry.image.id) }, modifier = Modifier.fillMaxWidth()) {
                                            Text(stringResource(R.string.wb_edit_regenerate))
                                        }
                                        TextButton(onClick = { deleting = entry.image }, modifier = Modifier.fillMaxWidth()) {
                                            Text(stringResource(R.string.wb_delete_image))
                                        }
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 16.dp, end = 16.dp))
    }
    WorkbenchGenerationPanel(viewModel, onSubmitted = onOpenTasks)
    if (editing) person?.let { target ->
        CharacterEditDialog(target, generateAfterSave = editGenerate, onDismiss = { editing = false }) { updated, generate ->
            viewModel.saveCharacter(updated, generate)
            editing = false
        }
    }
    deleting?.let { image ->
        DeleteImageDialog(image, state, onDismiss = { deleting = null }, onConfirm = {
            viewModel.deleteImage(image); deleting = null
        })
    }
}

@Composable
fun WorkbenchArtScreen(
    viewModel: NovelWorkbenchViewModel,
    onBack: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenLibrary: (String) -> Unit,
    onPreview: (Long, Int) -> Unit
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == selected }
    var tab by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<IllustrationEntity?>(null) }
    var linkImage by remember { mutableStateOf<IllustrationEntity?>(null) }
    val range by viewModel.chapterRange.collectAsStateWithLifecycle()
    val expandedChapters = remember(selected) { mutableStateListOf<Int>() }
    val allPaths = remember(state.images) { state.images.map { it.imagePath }.distinct() }
    val snackbar = remember { SnackbarHostState() }
    WorkbenchSnackbarEffect(viewModel, snackbar)

    Box(Modifier.fillMaxSize()) {
        MoReadSecondaryPage(
            title = stringResource(R.string.wb_art), onBack = onBack, subtitle = book?.title,
            modifier = Modifier.testTag("workbench-art-page")
        ) {
            item {
                WorkbenchSectionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(R.string.wb_chapter_art, R.string.wb_character_art, R.string.wb_unlinked_art).forEachIndexed { index, label ->
                            FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(stringResource(label)) })
                        }
                    }
                }
            }
            when (tab) {
                0 -> {
                    val chapterUses = state.uses.filter { it.current && it.chapterIndex in range.first..range.second }
                        .groupBy { it.chapterIndex!! }
                    val reviews = state.tasks.filter { it.status == "REVIEW" && it.kind != "MARK" &&
                        !it.kind.startsWith("SPRITE") && it.chapterIndex in range.first..range.second }.groupBy { it.chapterIndex }
                    val byChapter = state.chapters.associateBy { it.chapterIndex }
                    val chapterIndices = (chapterUses.keys + reviews.keys).sorted()
                    item { Text(stringResource(R.string.wb_range_badge, range.first + 1, range.second + 1), style = MaterialTheme.typography.bodySmall) }
                    if (chapterIndices.isEmpty()) item { WorkbenchSectionCard { Text(stringResource(R.string.wb_no_art)) } }
                    chapterIndices.forEach { chapterIndex ->
                        val uses = chapterUses[chapterIndex].orEmpty().sortedBy { it.charOffset }
                        val pending = reviews[chapterIndex].orEmpty()
                        item(key = "art-chapter-$chapterIndex") {
                            WorkbenchSectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable {
                                        if (chapterIndex in expandedChapters) expandedChapters.remove(chapterIndex) else expandedChapters.add(chapterIndex)
                                    }) {
                                        Text(byChapter[chapterIndex]?.title ?: stringResource(R.string.wb_start_chapter, chapterIndex + 1),
                                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text(stringResource(R.string.wb_image_count, uses.size, pending.size), style = MaterialTheme.typography.bodySmall)
                                    }
                                    IconButton(onClick = { book?.let { onPreview(it.id, chapterIndex) } }) {
                                        Icon(Icons.Outlined.Visibility, stringResource(R.string.wb_preview))
                                    }
                                    IconButton(onClick = {
                                        if (chapterIndex in expandedChapters) expandedChapters.remove(chapterIndex) else expandedChapters.add(chapterIndex)
                                    }) { Icon(if (chapterIndex in expandedChapters) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        stringResource(R.string.wb_chapter_art)) }
                                }
                                if (chapterIndex in expandedChapters) TextButton(onClick = { viewModel.art(chapterIndex, chapterIndex) }) {
                                    Text(stringResource(R.string.wb_create_chapter_art))
                                }
                            }
                        }
                        if (chapterIndex in expandedChapters) {
                            items(uses, key = { "use-${it.useKey}-${it.illustrationId}" }) { use ->
                                state.images.firstOrNull { it.id == use.illustrationId }?.let { image ->
                                    WorkbenchImageCard(
                                        path = image.imagePath, title = image.prompt, channel = workbenchKindName(use.purpose),
                                        onAdopt = null, onDiscard = null, galleryPaths = allPaths, onEdit = { viewModel.editRegenerate(image.id) },
                                        extraContent = {
                                            TextButton(onClick = { viewModel.unlink(use) }) { Text(stringResource(R.string.wb_unlink)) }
                                            OutlinedButton(onClick = { deleting = image }, modifier = Modifier.fillMaxWidth()) {
                                                Text(stringResource(R.string.wb_delete_image))
                                            }
                                        }
                                    )
                                }
                            }
                            items(pending, key = { "chapter-review-${it.id}" }) { task ->
                                TaskWorkbenchRow(task, { viewModel.adopt(task.id) }, { viewModel.discard(task.id) }, { viewModel.retry(task.id) })
                            }
                        }
                    }
                }
                1 -> {
                    val characterKeys = state.characters.filter { state.portraitLibrary(it.characterKey).totalCount > 0 }.map { it.characterKey }
                    if (characterKeys.isEmpty()) item { WorkbenchSectionCard { Text(stringResource(R.string.wb_no_art)) } }
                    characterKeys.forEach { key ->
                        val person = state.characters.firstOrNull { it.characterKey == key }
                        val library = state.portraitLibrary(key)
                        item(key = "art-character-$key") {
                            WorkbenchSectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(person?.name ?: key, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text(stringResource(R.string.wb_character_library, library.totalCount), style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = { onOpenLibrary(key) }) { Text(stringResource(R.string.wb_open_library)) }
                                }
                            }
                        }
                        items(library.saved, key = { "character-image-${key}-${it.image.id}" }) { entry ->
                            WorkbenchImageCard(
                                path = entry.image.imagePath, title = person?.name ?: key,
                                channel = stringResource(if (entry.isCurrent) R.string.wb_portrait_active_badge else R.string.wb_saved_portraits),
                                onAdopt = null, onDiscard = null, galleryPaths = library.saved.map { it.image.imagePath },
                                badge = if (entry.isCurrent) stringResource(R.string.wb_portrait_active_badge) else null,
                                extraContent = {
                                    if (!entry.isCurrent) TextButton(onClick = { viewModel.switchCharacterPortrait(key, entry.image.id) }) {
                                        Text(stringResource(R.string.wb_set_current_portrait))
                                    }
                                }
                            )
                        }
                    }
                }
                else -> {
                    val linkedIds = (state.uses.map { it.illustrationId } + state.stageAssets.map { it.illustrationId }).toSet()
                    val unlinked = state.images.filter { it.id !in linkedIds }
                    if (unlinked.isEmpty()) item { WorkbenchSectionCard { Text(stringResource(R.string.wb_no_art)) } }
                    items(unlinked, key = { "unlinked-${it.id}" }) { image ->
                        WorkbenchImageCard(
                            path = image.imagePath, title = image.prompt,
                            channel = stringResource(R.string.wb_unlinked_art), onAdopt = null, onDiscard = null,
                            galleryPaths = allPaths, onEdit = { viewModel.editRegenerate(image.id) },
                            extraContent = {
                                Button(onClick = { linkImage = image }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.wb_link_chapter))
                                }
                                OutlinedButton(onClick = { deleting = image }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.wb_delete_image))
                                }
                            }
                        )
                    }
                }
            }
            val reviewTasks = state.tasks.filter { it.status == "REVIEW" && it.kind != "MARK" }
            if (tab != 0 && reviewTasks.isNotEmpty()) {
                item { SectionHeading(stringResource(R.string.wb_review_tasks), Icons.Outlined.RateReview) }
                items(reviewTasks, key = { "art-review-${it.id}" }) { task ->
                    WorkbenchCandidate.decode(task.candidateJson)?.let { candidate ->
                        WorkbenchImageCard(
                            candidate.imagePath, task.label, task.channelName,
                            onAdopt = { viewModel.adopt(task.id) }, onDiscard = { viewModel.discard(task.id) },
                            galleryPaths = allPaths + candidate.imagePath
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 16.dp, end = 16.dp))
    }
    WorkbenchGenerationPanel(viewModel, onSubmitted = onOpenTasks)
    deleting?.let { image -> DeleteImageDialog(image, state, onDismiss = { deleting = null }) {
        viewModel.deleteImage(image); deleting = null
    } }
    linkImage?.let { image ->
        ChapterLinkDialog(
            chapters = state.chapters, onDismiss = { linkImage = null },
            onSelect = { chapter -> viewModel.linkImage(image.id, chapter); linkImage = null }
        )
    }
}

@Composable
fun WorkbenchTasksScreen(viewModel: NovelWorkbenchViewModel, onBack: () -> Unit) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val selected by viewModel.selectedBook.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val counts by viewModel.taskCounts.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val paused by viewModel.paused.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == selected }
    val activeCounts = remember(counts) { WorkbenchCounts.fromBatches(activeWorkbenchBatches(counts).values.flatten()) }
    val doneCount = remember(counts) { counts.filter { it.status in setOf("DONE", "DISMISSED") }.sumOf { it.count } }
    val snackbar = remember { SnackbarHostState() }
    var section by remember(selected) { mutableIntStateOf(0) }
    var clearingHistory by remember { mutableStateOf(false) }
    var unknownTask by remember { mutableStateOf<NovelWorkbenchTaskEntity?>(null) }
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
                WorkbenchSectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SummaryChip(stringResource(R.string.wb_waiting_count, activeCounts.waiting))
                        Text(stringResource(if (paused) R.string.wb_queue_paused else R.string.wb_queue_ready),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    if (activeCounts.total > 0) LinearProgressIndicator(
                        progress = { activeCounts.fraction }, modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (paused) viewModel.resume() else viewModel.pause() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text(stringResource(if (paused) R.string.wb_resume else R.string.wb_pause))
                        }
                        OutlinedButton(onClick = { viewModel.retry() }, enabled = !busy && state.tasks.any { it.status == "FAILED" }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.wb_retry_all))
                        }
                    }
                    Text(stringResource(R.string.wb_pause_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                TaskWorkbenchRow(
                    task, { viewModel.adopt(task.id) }, { viewModel.discard(task.id) },
                    { if (task.status == "UNKNOWN") unknownTask = task else viewModel.retry(task.id) },
                    { viewModel.editTask(task) }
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
private fun CharacterWorkbenchCard(
    person: NovelWorkbenchCharacterEntity,
    library: CharacterPortraitLibrary,
    voice: String?,
    voiceSuggestion: String?,
    onEdit: () -> Unit,
    onGenerate: () -> Unit,
    onLibrary: () -> Unit,
    onVoice: () -> Unit,
    onSuggestVoice: () -> Unit,
    onAcceptVoiceSuggestion: () -> Unit
) {
    WorkbenchSectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(108.dp).height(150.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Checkerboard(Modifier.fillMaxSize())
                val path = library.current?.imagePath
                if (path != null) AsyncImage(File(path), person.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Icon(Icons.Outlined.Person, stringResource(R.string.wb_portrait_empty), modifier = Modifier.size(40.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(person.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(if (person.confirmed) R.string.wb_confirmed else R.string.wb_unconfirmed),
                    color = if (person.confirmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.labelMedium)
                Text(stringResource(R.string.wb_character_library, library.totalCount), style = MaterialTheme.typography.bodySmall)
                if (!voice.isNullOrBlank()) Text(voice, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!voiceSuggestion.isNullOrBlank()) TextButton(onClick = onAcceptVoiceSuggestion) { Text(stringResource(R.string.wb_confirm_voice)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) {
                Text(stringResource(if (person.appearance.isBlank()) R.string.wb_add_appearance else R.string.wb_edit_character))
            }
            Button(onClick = onGenerate, modifier = Modifier.weight(1f), enabled = person.appearance.isNotBlank()) {
                Text(stringResource(if (!person.confirmed) R.string.wb_confirm_generate else R.string.wb_generate_portrait))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onLibrary, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_open_library)) }
            TextButton(onClick = onVoice) { Text(stringResource(R.string.wb_bind_voice)) }
            TextButton(onClick = onSuggestVoice, enabled = !person.voiceLocked) { Text(stringResource(R.string.wb_suggest_voice)) }
        }
    }
}

@Composable
private fun ChapterRangeDialog(
    chapters: List<ChapterEntity>, range: Pair<Int, Int>, bounded: Boolean,
    onDismiss: () -> Unit, onSave: (Int, Int, Boolean) -> Unit
) {
    val first = chapters.firstOrNull()?.chapterIndex ?: 0
    val last = chapters.lastOrNull()?.chapterIndex ?: first
    var start by remember(range, first, last) { mutableFloatStateOf(range.first.coerceIn(first, last).toFloat()) }
    var end by remember(range, first, last) { mutableFloatStateOf(range.second.coerceIn(first, last).toFloat()) }
    var readBounded by remember(bounded) { mutableStateOf(bounded) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_select_range)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.wb_start_chapter, start.toInt() + 1))
                if (last > first) Slider(start, { start = it.coerceAtMost(end) }, valueRange = first.toFloat()..last.toFloat())
                Text(stringResource(R.string.wb_end_chapter, end.toInt() + 1))
                if (last > first) Slider(end, { end = it.coerceAtLeast(start) }, valueRange = first.toFloat()..last.toFloat())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(readBounded, { readBounded = it })
                    Text(stringResource(if (readBounded) R.string.wb_read_scope else R.string.wb_whole_book))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(start.toInt(), end.toInt().coerceAtLeast(start.toInt()), readBounded) }) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
private fun CharacterEditDialog(
    person: NovelWorkbenchCharacterEntity,
    generateAfterSave: Boolean,
    onDismiss: () -> Unit,
    onSave: (NovelWorkbenchCharacterEntity, Boolean) -> Unit
) {
    var name by remember(person.characterKey) { mutableStateOf(person.name) }
    var aliases by remember(person.characterKey) { mutableStateOf(person.aliases) }
    var description by remember(person.characterKey) { mutableStateOf(person.description) }
    var appearance by remember(person.characterKey) { mutableStateOf(person.appearance) }
    var appearanceLocked by remember(person.characterKey) { mutableStateOf(person.appearanceLocked) }
    var voiceLocked by remember(person.characterKey) { mutableStateOf(person.voiceLocked) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(0.94f).fillMaxHeight(0.92f), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.wb_edit_character), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.wb_character_name)) }, singleLine = true)
                    OutlinedTextField(aliases, { aliases = it }, label = { Text(stringResource(R.string.persona_aliases)) }, singleLine = true)
                    OutlinedTextField(description, { description = it }, label = { Text(stringResource(R.string.persona_description)) }, minLines = 2)
                    OutlinedTextField(appearance, { appearance = it }, label = { Text(stringResource(R.string.wb_appearance)) }, minLines = 3)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(appearanceLocked, { appearanceLocked = it })
                        Column {
                            Text(stringResource(R.string.wb_appearance_lock))
                            Text(stringResource(R.string.wb_lock_hint), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(voiceLocked, { voiceLocked = it })
                        Text(stringResource(R.string.wb_voice_lock))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = {
                        onSave(person.copy(name = name.trim(), aliases = aliases, description = description,
                            appearance = appearance, appearanceLocked = appearanceLocked, voiceLocked = voiceLocked,
                            updatedAt = System.currentTimeMillis()), generateAfterSave && appearance.isNotBlank())
                    }, enabled = name.isNotBlank()) {
                        Text(stringResource(if (generateAfterSave && appearance.isNotBlank()) R.string.wb_confirm_generate else R.string.wb_save_character))
                    }
                }
            }
        }
    }
}

@Composable
private fun VoicePickerDialog(
    person: NovelWorkbenchCharacterEntity,
    voices: List<TtsVoiceEntity>,
    onDismiss: () -> Unit,
    onSelect: (TtsVoiceEntity) -> Unit,
    onPreview: (TtsVoiceEntity) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_task_status, stringResource(R.string.wb_bind_voice), person.name)) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
                voices.forEach { voice ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(voice.displayName, fontWeight = FontWeight.SemiBold)
                            Text(voice.tags, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { onPreview(voice) }) { Text(stringResource(R.string.wb_preview_voice)) }
                        TextButton(onClick = { onSelect(voice) }, enabled = !person.voiceLocked) { Text(stringResource(R.string.wb_bind_voice)) }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } }
    )
}

@Composable
private fun ChapterLinkDialog(chapters: List<ChapterEntity>, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_link_chapter)) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
                chapters.forEach { chapter -> TextButton(onClick = { onSelect(chapter.chapterIndex) }, modifier = Modifier.fillMaxWidth()) {
                    Text(chapter.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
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
