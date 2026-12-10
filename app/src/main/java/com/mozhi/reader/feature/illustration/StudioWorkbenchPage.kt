package com.mozhi.reader.feature.illustration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.visibleLook
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.ui.components.ImageDocumentContract
import com.mozhi.reader.ui.components.ImageDocumentRequest
import com.mozhi.reader.ui.components.ImageExportActions
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadDropdownMenu
import com.mozhi.reader.ui.components.MoReadMenuItem
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.components.MoReadTextField
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 生图工作台：作品、提示词、画风、人物、队列共用一个入口。
 * 作品页只做资料管理（搜索、筛选、收藏、详情、批量导出、清理和删除），不复制任何生成逻辑；
 * 点开一张作品先看详情，详情里的「调整后重绘」再回到原有生成面板。
 */
internal fun LazyListScope.workbenchPage(state: StudioState, actions: StudioActions) {
    state.workbenchDetail?.let { detail ->
        item("workbench-detail") { WorkbenchDetail(detail, state, actions) }
        return
    }
    if (state.workbenchTab != WorkbenchTab.WORKS) {
        item("workbench-tabs") {
            // 仅在非默认作品画廊子页（人物/画风/队列等）保留顶部切换条，日常打开插图时保持画廊纯粹。
            val tabs = listOf(WorkbenchTab.WORKS, WorkbenchTab.PEOPLE, WorkbenchTab.STYLES, WorkbenchTab.QUEUE)
            val labels = tabs.map { tab ->
                stringResource(when (tab) {
                    WorkbenchTab.WORKS -> R.string.image_studio_workbench_works
                    WorkbenchTab.PEOPLE -> R.string.image_studio_workbench_people
                    WorkbenchTab.STYLES -> R.string.image_studio_workbench_styles
                    WorkbenchTab.QUEUE -> R.string.image_studio_workbench_queue
                    else -> R.string.image_studio_workbench_works
                })
            }
            Row(
                modifier = Modifier.fillMaxWidth().testTag("workbench-tabs"),
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = tab == state.workbenchTab
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else fieldContainerColor()
                            )
                            .then(
                                if (selected) Modifier.border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = .36f),
                                    CircleShape
                                ) else Modifier
                            )
                            .clickable { actions.workbenchTab(tab) }
                            .padding(vertical = MoReadSpacing.s)
                            .testTag("workbench-tab-${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            labels[index],
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
    when (state.workbenchTab) {
        WorkbenchTab.WORKS -> worksPage(state, actions)
        WorkbenchTab.PROMPTS -> promptPage(state, actions)
        WorkbenchTab.MATERIALS -> materialsPage(state, actions)
        WorkbenchTab.STYLES -> stylePage(state, actions)
        WorkbenchTab.PEOPLE -> peoplePage(state, actions)
        WorkbenchTab.LEXICON -> lexiconPage(state, actions)
        WorkbenchTab.QUEUE -> queuePage(state, actions)
        WorkbenchTab.PRESETS -> presetPage(state, actions)
        WorkbenchTab.INSIGHTS -> insightsPage(state, actions)
        WorkbenchTab.STORAGE -> storagePage(state, actions)
    }
}

private fun LazyListScope.worksPage(state: StudioState, actions: StudioActions) {
    if (state.gallery.isEmpty()) {
        item("workbench-empty") {
            MoReadSection {
                Text(stringResource(R.string.image_studio_empty_gallery),
                    Modifier.padding(MoReadSpacing.l), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    val visible = StudioWorkbench.filterAndSort(state.gallery, state.galleryQuery,
        state.galleryFilter, state.gallerySort, state.galleryChapterFilter, state.galleryBackendFilter)
    val counts = StudioWorkbench.counts(state.gallery)
    item("workbench-overview") { WorkbenchOverview(state, actions) }
    state.workbenchNotice?.let { notice ->
        item("workbench-notice") {
            val shape = moReadMetrics().cardShape
            Row(Modifier.fillMaxWidth().clip(shape).background(fieldContainerColor())
                .padding(start = MoReadSpacing.l, end = MoReadSpacing.s, top = MoReadSpacing.s,
                    bottom = MoReadSpacing.s),
                verticalAlignment = Alignment.CenterVertically) {
                Text(notice.asString(),
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = actions.clearWorkbenchNotice,
                    modifier = Modifier.testTag("workbench-notice-clear")) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        }
    }
    item("workbench-controls") { WorkbenchControls(state, actions, counts, visible) }
    if (visible.isEmpty()) {
        item("workbench-no-match") {
            MoReadSection {
                Text(stringResource(R.string.image_studio_workbench_empty_filter),
                    Modifier.padding(MoReadSpacing.l), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    items(visible.chunked(2), key = { row -> "workbench-row-${row.first().id}" }) { row ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            row.forEach { result ->
                WorkbenchTile(result, state, actions, Modifier.weight(1f))
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkbenchOverview(state: StudioState, actions: StudioActions) {
    val readyLooks = state.people.count { person ->
        visibleLook(state.looks, person.identity, state.progress)?.referenceIds?.isNotEmpty() == true
    }
    val queueDone = state.queue.count { it.status == "done" }
    val storage = remember(state.gallery) { storageBytes(state.gallery) }
    val formats = remember(state.gallery) { StudioWorkbench.storageByFormat(state.gallery) }
    val unfavorited = remember(state.gallery) { StudioWorkbench.cleanupTargets(state.gallery, true) }
    val unfavoritedBytes = remember(state.gallery) { storageBytes(unfavorited) }
    var cleanupMode by remember { mutableStateOf<Boolean?>(null) }
    val cleanupEnabled = !state.busy && !state.queueRunning
    MoReadSection(title = stringResource(R.string.image_studio_workbench_overview)) {
        Column(Modifier.padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.m),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                Stat(stringResource(R.string.image_studio_workbench_stat_works), state.gallery.size.toString(), Modifier.weight(1f))
                Stat(stringResource(R.string.image_studio_workbench_stat_favorites),
                    state.gallery.count { it.favorite }.toString(), Modifier.weight(1f))
                Stat(stringResource(R.string.image_studio_workbench_stat_prompts),
                    state.promptLibrary.size.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                Stat(stringResource(R.string.image_studio_workbench_stat_looks), "$readyLooks/${state.people.size}", Modifier.weight(1f))
                Stat(stringResource(R.string.image_studio_workbench_stat_queue), "$queueDone/${state.queue.size}", Modifier.weight(1f))
                Stat(stringResource(R.string.image_studio_workbench_stat_storage),
                    StudioWorkbench.formatBytes(storage), Modifier.weight(1f))
            }
            if (formats.isNotEmpty()) {
                Hint(stringResource(R.string.image_studio_workbench_formats) + " · " +
                    formats.joinToString(" · ") { (format, count) -> "$format $count" })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadButton(
                    stringResource(R.string.image_studio_workbench_cleanup_unfavorited,
                        unfavorited.size),
                    { cleanupMode = true },
                    Modifier.testTag("workbench-cleanup-unfavorited"),
                    style = MoReadButtonStyle.Outlined,
                    icon = Icons.Outlined.DeleteSweep,
                    enabled = cleanupEnabled && unfavorited.isNotEmpty()
                )
                MoReadButton(
                    stringResource(R.string.image_studio_workbench_cleanup_all, state.gallery.size),
                    { cleanupMode = false },
                    Modifier.testTag("workbench-cleanup-all"),
                    style = MoReadButtonStyle.Outlined,
                    icon = Icons.Outlined.Delete,
                    enabled = cleanupEnabled,
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error)
                )
            }
            Hint(stringResource(R.string.image_studio_workbench_cleanup_hint))
        }
    }
    cleanupMode?.let { unfavoritedOnly ->
        val targets = if (unfavoritedOnly) unfavorited else state.gallery
        val bytes = if (unfavoritedOnly) unfavoritedBytes else storage
        AlertDialog(
            onDismissRequest = { cleanupMode = null },
            title = {
                Text(stringResource(if (unfavoritedOnly)
                    R.string.image_studio_workbench_cleanup_unfavorited_title
                else R.string.image_studio_workbench_cleanup_all_title))
            },
            text = {
                Text(stringResource(if (unfavoritedOnly)
                    R.string.image_studio_workbench_cleanup_unfavorited_hint
                else R.string.image_studio_workbench_cleanup_all_hint,
                    targets.size, StudioWorkbench.formatBytes(bytes)))
            },
            confirmButton = {
                TextButton(
                    onClick = { cleanupMode = null; actions.cleanupIllustrations(unfavoritedOnly) },
                    modifier = Modifier.testTag("workbench-cleanup-confirm")
                ) {
                    Text(stringResource(R.string.image_studio_workbench_cleanup_confirm),
                        color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { cleanupMode = null }) {
                    Text(stringResource(R.string.image_studio_cancel))
                }
            }
        )
    }
}

private fun storageBytes(items: List<IllustrationEntity>): Long = items.sumOf { item ->
    runCatching { File(item.imagePath).length() }.getOrDefault(0L)
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkbenchControls(state: StudioState, actions: StudioActions,
    counts: Map<WorkbenchFilter, Int>, visible: List<IllustrationEntity>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<List<IllustrationEntity>?>(null) }
    var pendingOriginals by remember { mutableStateOf<List<IllustrationEntity>?>(null) }
    var exportingOriginals by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var confirmingDelete by remember { mutableStateOf(false) }
    val selected = state.gallery.filter { it.id in state.selectedIllustrations }
    val document = rememberLauncherForActivityResult(ImageDocumentContract()) { uri ->
        val items = pendingExport
        pendingExport = null
        if (uri != null && items != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Cannot open export destination")
                    output.use { stream ->
                        stream.write(StudioWorkbench.metadataJson(items).toByteArray(Charsets.UTF_8))
                    }
                }
                exportMessage = context.getString(R.string.image_studio_workbench_export_done, items.size)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                exportMessage = context.getString(R.string.image_studio_workbench_export_failed)
            }
        }
    }
    val originalsFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val items = pendingOriginals
        pendingOriginals = null
        if (tree != null && items != null) scope.launch {
            exportingOriginals = true
            exportMessage = context.getString(R.string.image_studio_workbench_exporting, items.size)
            try {
                val (exported, failed) = exportOriginalImages(context, tree, items)
                exportMessage = when {
                    failed == 0 -> context.getString(
                        R.string.image_studio_workbench_export_originals_done, exported)
                    exported == 0 -> context.getString(
                        R.string.image_studio_workbench_export_originals_failed)
                    else -> context.getString(
                        R.string.image_studio_workbench_export_originals_partial, exported, failed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                exportMessage = context.getString(
                    R.string.image_studio_workbench_export_originals_failed)
            } finally {
                exportingOriginals = false
            }
        }
    }
    val chapters = state.gallery.mapNotNull { it.chapterIndex }.distinct().sorted()
    val backends = StudioWorkbench.backends(state.gallery)
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        MoReadTextField(state.galleryQuery, actions.galleryQuery,
            Modifier.testTag("workbench-search"), leadingIcon = Icons.Outlined.Search,
            placeholder = stringResource(R.string.image_studio_workbench_search))
        val filters = WorkbenchFilter.entries.toList()
        val filterLabels = filters.map { filter ->
            stringResource(when (filter) {
                WorkbenchFilter.ALL -> R.string.image_studio_workbench_filter_all
                WorkbenchFilter.FAVORITE -> R.string.image_studio_workbench_filter_favorite
                WorkbenchFilter.UNFAVORITE -> R.string.image_studio_workbench_filter_unfavorite
            }) + " " + counts.getValue(filter)
        }
        MoReadSegmented(filters, state.galleryFilter, actions.galleryFilter,
            Modifier.testTag("workbench-filter")) { filter -> filterLabels[filters.indexOf(filter)] }
        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            FilterDropdown(
                label = state.galleryChapterFilter?.let { stringResource(R.string.image_studio_chapter, it + 1) }
                    ?: stringResource(R.string.image_studio_workbench_all_chapters),
                icon = Icons.Outlined.FilterList,
                modifier = Modifier.weight(1f),
                tag = "workbench-chapter-filter"
            ) { dismiss ->
                MoReadMenuItem(stringResource(R.string.image_studio_workbench_all_chapters),
                    { dismiss(); actions.galleryChapter(null) },
                    selected = state.galleryChapterFilter == null)
                chapters.forEach { chapter ->
                    MoReadMenuItem(stringResource(R.string.image_studio_chapter, chapter + 1),
                        { dismiss(); actions.galleryChapter(chapter) },
                        selected = state.galleryChapterFilter == chapter)
                }
            }
            FilterDropdown(label = stringResource(when (state.gallerySort) {
                WorkbenchSort.NEWEST -> R.string.image_studio_workbench_sort_newest
                WorkbenchSort.OLDEST -> R.string.image_studio_workbench_sort_oldest
                WorkbenchSort.CHAPTER -> R.string.image_studio_workbench_sort_chapter
            }), icon = Icons.AutoMirrored.Outlined.Sort, modifier = Modifier.weight(1f),
                tag = "workbench-sort-filter") { dismiss ->
                WorkbenchSort.entries.forEach { sort ->
                    MoReadMenuItem(stringResource(when (sort) {
                        WorkbenchSort.NEWEST -> R.string.image_studio_workbench_sort_newest
                        WorkbenchSort.OLDEST -> R.string.image_studio_workbench_sort_oldest
                        WorkbenchSort.CHAPTER -> R.string.image_studio_workbench_sort_chapter
                    }), { dismiss(); actions.gallerySort(sort) }, selected = state.gallerySort == sort)
                }
            }
        }
        if (backends.size > 1) {
            FilterDropdown(
                label = state.galleryBackendFilter
                    ?: stringResource(R.string.image_studio_workbench_all_backends),
                icon = Icons.Outlined.Dns,
                modifier = Modifier.fillMaxWidth(),
                tag = "workbench-backend-filter"
            ) { dismiss ->
                MoReadMenuItem(stringResource(R.string.image_studio_workbench_all_backends),
                    { dismiss(); actions.galleryBackend(null) },
                    selected = state.galleryBackendFilter == null)
                backends.forEach { backend ->
                    MoReadMenuItem(backend, { dismiss(); actions.galleryBackend(backend) },
                        selected = state.galleryBackendFilter == backend)
                }
            }
        }
        if (!state.batchMode) {
            MoReadButton(stringResource(R.string.image_studio_workbench_batch), actions.toggleBatch,
                Modifier.testTag("workbench-batch"), style = MoReadButtonStyle.Outlined,
                icon = Icons.Outlined.Checklist)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.image_studio_workbench_selected, selected.size),
                        Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = actions.toggleBatch) {
                        Text(stringResource(R.string.image_studio_workbench_exit_batch))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    MoReadButton(stringResource(R.string.image_studio_workbench_select_all),
                        actions.selectAllIllustrations, style = MoReadButtonStyle.Outlined,
                        icon = Icons.Outlined.SelectAll)
                    MoReadButton(stringResource(R.string.image_studio_workbench_clear),
                        actions.clearIllustrationSelection, style = MoReadButtonStyle.Outlined,
                        enabled = selected.isNotEmpty())
                    MoReadButton(stringResource(R.string.image_studio_workbench_export_json), {
                        if (selected.isNotEmpty()) {
                            exportMessage = null
                            pendingExport = selected
                            document.launch(ImageDocumentRequest(
                                "moread-illustrations-${System.currentTimeMillis()}.json", "application/json"))
                        }
                    }, style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Download,
                        enabled = selected.isNotEmpty() && pendingExport == null)
                    MoReadButton(stringResource(R.string.image_studio_workbench_export_originals), {
                        if (selected.isNotEmpty() && !exportingOriginals) {
                            exportMessage = null
                            pendingOriginals = selected
                            originalsFolder.launch(null)
                        }
                    }, style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Download,
                        enabled = selected.isNotEmpty() && !exportingOriginals &&
                            pendingOriginals == null && pendingExport == null)
                    MoReadButton(stringResource(R.string.image_studio_workbench_delete_selected), {
                        if (selected.isNotEmpty()) confirmingDelete = true
                    }, style = MoReadButtonStyle.Outlined, icon = Icons.Outlined.Delete,
                        enabled = selected.isNotEmpty(), colors = androidx.compose.material3.ButtonDefaults
                            .outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error))
                }
            }
        }
        exportMessage?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    if (confirmingDelete) AlertDialog(onDismissRequest = { confirmingDelete = false },
        title = { Text(stringResource(R.string.image_studio_workbench_delete_title)) },
        text = { Text(stringResource(R.string.image_studio_workbench_delete_hint, selected.size)) },
        confirmButton = {
            TextButton(onClick = { confirmingDelete = false; actions.deleteIllustrations() }) {
                Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { confirmingDelete = false }) {
                Text(stringResource(R.string.image_studio_close))
            }
        })
}

private suspend fun exportOriginalImages(
    context: Context,
    tree: Uri,
    items: List<IllustrationEntity>
): Pair<Int, Int> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val parent = DocumentsContract.buildDocumentUriUsingTree(
        tree, DocumentsContract.getTreeDocumentId(tree))
    val prefix = "moread-${System.currentTimeMillis()}"
    var exported = 0
    var failed = 0
    items.forEachIndexed { index, item ->
        val source = File(item.imagePath)
        if (!source.isFile) {
            failed++
            return@forEachIndexed
        }
        val mime = originalImageMime(item)
        val extension = when (mime) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/png" -> "png"
            else -> source.extension.lowercase().ifBlank { "img" }
        }
        val destination = runCatching {
            DocumentsContract.createDocument(
                resolver, parent, mime, "$prefix-${index + 1}.$extension")
        }.getOrNull()
        val copied = destination != null && runCatching {
            resolver.openOutputStream(destination)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: error("Cannot open export destination")
        }.isSuccess
        if (copied) exported++ else failed++
    }
    exported to failed
}

private fun originalImageMime(item: IllustrationEntity): String {
    val declared = item.mediaType?.substringBefore(';')?.trim()?.lowercase()
    if (declared?.startsWith("image/") == true) return declared
    return when (File(item.imagePath).extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/png"
    }
}

@Composable
private fun FilterDropdown(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier, tag: String? = null,
    content: @Composable (dismiss: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        MoReadButton(label, { expanded = true },
            Modifier.fillMaxWidth().let { if (tag == null) it else it.testTag(tag) },
            style = MoReadButtonStyle.Outlined, icon = icon)
        MoReadDropdownMenu(expanded, { expanded = false }) {
            content { expanded = false }
        }
    }
}

/**
 * 作品详情：回答「这张图是什么、从哪来、用了谁、能不能复用」。
 * 只展示已保存的资料，不发起任何网络请求；「调整后重绘」才进入原有生成面板。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkbenchDetail(result: IllustrationEntity, state: StudioState,
    actions: StudioActions) {
    val recipe = remember(result.recipeJson) { ImageRecipeCodec.decode(result.recipeJson) }
    val file = remember(result.imagePath) { File(result.imagePath) }
    val exists = remember(result.imagePath) { file.isFile }
    val bytes = remember(result.imagePath) { runCatching { file.length() }.getOrDefault(0L) }
    val clipboard = LocalClipboardManager.current
    var copied by remember(result.id) { mutableStateOf(false) }
    var expandedSource by remember(result.id) { mutableStateOf(false) }
    var showTechnical by remember(result.id) { mutableStateOf(false) }
    var deleting by remember(result.id) { mutableStateOf(false) }
    val unknown = stringResource(R.string.image_studio_workbench_detail_unknown)
    val readyLabel = stringResource(R.string.image_studio_workbench_detail_look_ready)
    val textLabel = stringResource(R.string.image_studio_workbench_detail_look_text)
    val cast = remember(recipe, state.looks, result.chapterIndex, state.progress,
        readyLabel, textLabel) {
        recipe?.cast?.map { look ->
            val current = visibleLook(state.looks, look.characterKey,
                result.chapterIndex ?: state.progress)
            val ready = current?.referenceIds?.isNotEmpty() == true
            "${look.name} · ${if (ready) readyLabel else textLabel}"
        }.orEmpty()
    }
    val created = remember(result.createdAt) {
        if (result.createdAt <= 0) null else DateFormat.getDateTimeInstance(
            DateFormat.MEDIUM, DateFormat.SHORT).format(Date(result.createdAt))
    }
    val negative = recipe?.style?.negative.orEmpty()
    val prompt = result.prompt.ifBlank { recipe?.promptOverride.orEmpty() }
    val copy: (String) -> Unit = { text ->
        clipboard.setText(AnnotatedString(text))
        copied = true
    }
    Column(Modifier.testTag("workbench-detail"),
        verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.image_studio_workbench_detail_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Hint(stringResource(R.string.image_studio_workbench_detail_subtitle))
            }
            TextButton(onClick = actions.closeDetail,
                modifier = Modifier.testTag("workbench-detail-close")) {
                Text(stringResource(R.string.image_studio_workbench_detail_back))
            }
        }
        MoReadSection {
            Column {
                Box(Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp)
                    .background(fieldContainerColor()), contentAlignment = Alignment.Center) {
                    if (exists) {
                        AsyncImage(file, stringResource(R.string.image_studio_workbench_detail_image),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                                .testTag("workbench-detail-image"))
                    } else {
                        Text(stringResource(R.string.image_studio_workbench_detail_missing),
                            Modifier.padding(MoReadSpacing.l),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(MoReadSpacing.m),
                    horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    MoReadButton(
                        stringResource(if (result.favorite)
                            R.string.image_studio_workbench_unfavorite
                        else R.string.image_studio_workbench_favorite),
                        { actions.favoriteIllustration(result) },
                        Modifier.weight(1f),
                        style = MoReadButtonStyle.Outlined,
                        icon = if (result.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder
                    )
                    ImageExportActions(
                        path = result.imagePath.takeIf { exists },
                        modifier = Modifier.weight(1f),
                        menuTrigger = { enabled, _, open ->
                            MoReadButton(
                                stringResource(R.string.image_studio_workbench_export_image),
                                open,
                                Modifier.fillMaxWidth(),
                                style = MoReadButtonStyle.Outlined,
                                icon = Icons.Outlined.Download,
                                enabled = enabled
                            )
                        }
                    )
                }
            }
        }
        MoReadSection(title = stringResource(R.string.image_studio_workbench_detail_source)) {
            Column(Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                if (result.sourceText.isBlank()) {
                    Hint(stringResource(R.string.image_studio_workbench_detail_source_empty))
                } else {
                    SelectionContainer {
                        Text(result.sourceText, style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expandedSource) Int.MAX_VALUE else 8,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                        if (result.sourceText.length > 180) {
                            TextButton(onClick = { expandedSource = !expandedSource },
                                modifier = Modifier.testTag("workbench-detail-source-toggle")) {
                                Text(stringResource(if (expandedSource)
                                    R.string.image_studio_workbench_detail_show_less
                                else R.string.image_studio_workbench_detail_show_more))
                            }
                        }
                        TextButton(onClick = { copy(result.sourceText) }) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                            Text(stringResource(R.string.image_studio_workbench_copy_source),
                                Modifier.padding(start = MoReadSpacing.xs))
                        }
                    }
                }
            }
        }
        MoReadSection(title = stringResource(R.string.image_studio_workbench_detail_prompt)) {
            Column(Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                if (prompt.isBlank()) {
                    Hint(stringResource(R.string.image_studio_workbench_detail_prompt_empty))
                } else {
                    SelectionContainer {
                        Text(prompt, style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = { copy(prompt) },
                        modifier = Modifier.testTag("workbench-detail-copy-prompt")) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                        Text(stringResource(R.string.image_studio_workbench_copy_prompt),
                            Modifier.padding(start = MoReadSpacing.xs))
                    }
                }
                TextButton(onClick = { copy(StudioWorkbench.metadataJson(listOf(result))) },
                    modifier = Modifier.testTag("workbench-detail-copy-json")) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                    Text(stringResource(R.string.image_studio_workbench_copy_json),
                        Modifier.padding(start = MoReadSpacing.xs))
                }
                if (copied) {
                    Text(stringResource(R.string.image_studio_workbench_copied),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        MoReadSection(title = stringResource(R.string.image_studio_workbench_detail_negative)) {
            Column(Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                if (negative.isBlank()) {
                    Hint(stringResource(R.string.image_studio_workbench_detail_negative_empty))
                } else {
                    SelectionContainer {
                        Text(negative, style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = { copy(negative) }) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                        Text(stringResource(R.string.image_studio_workbench_copy_negative),
                            Modifier.padding(start = MoReadSpacing.xs))
                    }
                }
            }
        }
        MoReadSection(title = stringResource(R.string.image_studio_workbench_detail_metadata)) {
            Column(Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                DetailRow(stringResource(R.string.image_studio_workbench_detail_chapter),
                    result.chapterIndex?.let {
                        stringResource(R.string.image_studio_chapter, it + 1)
                    } ?: unknown)
                DetailRow(stringResource(R.string.image_studio_workbench_detail_offset),
                    result.charOffset?.let { start ->
                        stringResource(R.string.image_studio_workbench_detail_offset_value,
                            start, start + result.sourceText.length)
                    } ?: stringResource(R.string.image_studio_workbench_detail_no_offset))
                DetailRow(stringResource(R.string.image_studio_workbench_detail_people),
                    cast.joinToString(" · ").ifBlank {
                        stringResource(R.string.image_studio_workbench_detail_no_people)
                    })
                DetailRow(stringResource(R.string.image_studio_workbench_detail_backend),
                    recipe?.backend?.ifBlank { null } ?: unknown)
                DetailRow(stringResource(R.string.image_studio_workbench_detail_style),
                    recipe?.style?.let { styleName(it.presetId) } ?: unknown)
                DetailRow(stringResource(R.string.image_studio_workbench_detail_size),
                    if (result.pixelWidth > 0 && result.pixelHeight > 0) {
                        "${result.pixelWidth} × ${result.pixelHeight}"
                    } else recipe?.size ?: unknown)
                DetailRow(stringResource(R.string.image_studio_workbench_detail_seed),
                    recipe?.seed?.toString() ?: unknown)
                DetailRow(stringResource(R.string.image_studio_workbench_detail_references),
                    recipe?.references?.size?.toString() ?: "0")
                DetailRow(stringResource(R.string.image_studio_workbench_detail_created),
                    created ?: unknown)
                TextButton(onClick = { showTechnical = !showTechnical },
                    modifier = Modifier.testTag("workbench-detail-technical")) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                    Text(stringResource(R.string.image_studio_workbench_detail_technical),
                        Modifier.padding(start = MoReadSpacing.xs))
                }
                if (showTechnical) {
                    DetailRow(stringResource(R.string.image_studio_workbench_detail_file),
                        if (exists) StudioWorkbench.formatBytes(bytes)
                        else stringResource(R.string.image_studio_workbench_detail_missing_short))
                    SelectionContainer {
                        Text(result.imagePath, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            MoReadButton(stringResource(R.string.image_studio_workbench_detail_adjust),
                { actions.openResult(result) },
                Modifier.testTag("workbench-detail-adjust"),
                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Edit)
            MoReadButton(stringResource(R.string.image_studio_workbench_detail_delete),
                { deleting = true },
                Modifier.testTag("workbench-detail-delete"),
                style = MoReadButtonStyle.Outlined, icon = Icons.Outlined.Delete,
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error))
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.image_studio_workbench_detail_delete_title)) },
        text = { Text(stringResource(R.string.image_studio_workbench_detail_delete_hint)) },
        confirmButton = {
            TextButton(
                onClick = { deleting = false; actions.deleteDetail(result) },
                modifier = Modifier.testTag("workbench-detail-delete-confirm")
            ) {
                Text(stringResource(R.string.image_studio_delete),
                    color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { deleting = false }) {
                Text(stringResource(R.string.image_studio_close))
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkbenchTile(result: IllustrationEntity, state: StudioState,
    actions: StudioActions, modifier: Modifier = Modifier) {
    val selected = result.id in state.selectedIllustrations
    val worksLabel = stringResource(R.string.image_studio_workbench_works)
    val shape = moReadMetrics().cardShape
    val cast = remember(result.recipeJson) {
        ImageRecipeCodec.decode(result.recipeJson)?.cast?.joinToString(" · ") { it.name }.orEmpty()
    }
    Box(modifier.fillMaxHeight().clip(shape).background(studioCardColor())
        .border(studioCardBorder(selected), shape)
        .combinedClickable(
            onClick = {
                if (state.batchMode) actions.toggleIllustration(result.id) else actions.openLightbox(result)
            },
            onLongClick = {
                actions.toggleIllustration(result.id)
            }
        ).testTag("workbench-tile-${result.id}")) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f)) {
                AsyncImage(File(result.imagePath), null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().background(fieldContainerColor()))
                result.chapterIndex?.let { chapter ->
                    Box(Modifier.align(Alignment.BottomStart).padding(MoReadSpacing.s).clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .48f))
                        .padding(horizontal = MoReadSpacing.s, vertical = 3.dp)) {
                        Text(stringResource(R.string.image_studio_chapter, chapter + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = androidx.compose.ui.graphics.Color.White, maxLines = 1)
                    }
                }
                if (state.batchMode) {
                    Box(Modifier.align(Alignment.TopStart).padding(MoReadSpacing.s).size(24.dp)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = .85f))
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .5f), CircleShape)
                        .testTag("workbench-select-${result.id}"), contentAlignment = Alignment.Center) {
                        if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(MoReadSpacing.s).size(28.dp)
                    .clip(CircleShape).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .42f)),
                    contentAlignment = Alignment.Center) {
                    IconButton(onClick = { actions.favoriteIllustration(result) },
                        modifier = Modifier.size(28.dp).testTag("workbench-favorite-${result.id}")) {
                        Icon(if (result.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            stringResource(if (result.favorite) R.string.image_studio_workbench_unfavorite
                                else R.string.image_studio_workbench_favorite),
                            Modifier.size(16.dp),
                            tint = if (result.favorite) MaterialTheme.colorScheme.primary
                                else androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
            Column(Modifier.padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)) {
                Text(result.prompt.ifBlank { result.sourceText }, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val subtitle = cast.ifBlank { result.sourceText }.ifBlank { worksLabel }
                Text(subtitle,
                    Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
