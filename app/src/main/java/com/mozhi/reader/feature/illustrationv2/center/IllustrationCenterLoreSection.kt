package com.mozhi.reader.feature.illustrationv2.center

import android.net.Uri

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.imports.StPresetImportResult
import com.mozhi.reader.ai.imports.StPresetImportRouter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun IllustrationCenterLoreSection(
    center: IllustrationCenterState,
    state: com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState,
    viewModel: NovelAiIllustrationViewModel
) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.iv2_center_need_book),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }
    val loreState = state.lore
    val entries = loreState.entries
    val effectivePresetId = if (loreState.followModelType) null else
        loreState.activeDirectorId ?: loreState.directorPresets
            .firstOrNull { it.name == loreState.directorName }?.id
    var editingLore by remember { mutableStateOf<LoreEntry?>(null) }
    var editingPreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var importingPreset by remember { mutableStateOf(false) }
    var pendingStImport by remember { mutableStateOf<StPresetDocument?>(null) }
    var pendingDelete by remember { mutableStateOf<LoreEntry?>(null) }
    var savingLore by remember { mutableStateOf(false) }
    var savingPreset by remember { mutableStateOf(false) }
    var loreSaveError by remember { mutableStateOf<String?>(null) }
    var presetSaveError by remember { mutableStateOf<String?>(null) }
    var presetImportWarnings by remember { mutableStateOf<String?>(null) }
    var worldbookSource by remember { mutableStateOf<String?>(null) }
    var isWorldbookImport by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var pendingDeletePreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var loreSearch by rememberSaveable { mutableStateOf("") }
    var loreFilter by rememberSaveable { mutableStateOf("all") }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val worldbookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { context.readImportText(uri) } }
                .onSuccess { text -> worldbookSource = text; importError = null }
                .onFailure {
                    importError = it.message ?: context.getString(R.string.st_import_invalid)
                }
        }
    }
    val presetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { context.readImportText(uri) } }
                .onSuccess { text ->
                    importError = null
                    runCatching { StPresetImportRouter.parse(text.orEmpty()) }
                        .onSuccess { result ->
                            presetSaveError = null
                            when (result) {
                                is StPresetImportResult.MultiImageTemplate -> {
                                    presetImportWarnings = null
                                    pendingStImport = result.document
                                }
                                is StPresetImportResult.LightweightDirector -> {
                                    val routeNotice = context.getString(R.string.st_import_route_lightweight_title) + "\n" +
                                        context.getString(R.string.st_import_route_lightweight_desc)
                                    val warningText = result.preview.warnings.takeIf { it.isNotEmpty() }?.joinToString("\n")
                                    presetImportWarnings = listOfNotNull(routeNotice, warningText).joinToString("\n")
                                    importingPreset = true
                                    editingPreset = result.preview.preset
                                }
                            }
                        }
                        .onFailure {
                            importError = it.message ?: context.getString(R.string.st_import_preset_error)
                        }
                }
                .onFailure {
                    importError = it.message ?: context.getString(R.string.st_import_preset_error)
                }
        }
    }

    LaunchedEffect(state.busy, savingLore) {
        if (savingLore && !state.busy) {
            if (state.error == null) {
                editingLore = null
                if (isWorldbookImport) worldbookSource = null
            } else loreSaveError = state.error
            savingLore = false
            isWorldbookImport = false
        }
    }
    LaunchedEffect(state.busy, savingPreset) {
        if (savingPreset && !state.busy) {
            if (state.error == null) {
                editingPreset = null
                importingPreset = false
            } else presetSaveError = state.error
            savingPreset = false
        }
    }

    val globalEntries = entries.filter { it.scope == LoreScope.GLOBAL }
        .sortedWith(compareBy({ it.order }, { it.id }))
    val bookEntries = entries.filter { it.scope == LoreScope.BOOK && it.bookId == center.bookId }
        .sortedWith(compareBy({ it.order }, { it.id }))
    val validationWarnings = remember(entries) { LoreMatcher.validate(entries) }
    fun matches(entry: LoreEntry): Boolean {
        if (loreFilter == "enabled" && !entry.enabled) return false
        if (loreFilter == "disabled" && entry.enabled) return false
        val query = loreSearch.trim()
        if (query.isEmpty()) return true
        return entry.title.contains(query, ignoreCase = true) ||
            entry.content.contains(query, ignoreCase = true) ||
            entry.keys.any { it.contains(query, ignoreCase = true) }
    }
    val visibleBookEntries = bookEntries.filter(::matches)
    val visibleGlobalEntries = globalEntries.filter(::matches)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                stringResource(R.string.visual_lore_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        state.error?.takeIf(String::isNotBlank)?.let { error ->
            item { CenterBanner(error, error = true) }
        }
        loreState.warning?.let { warning ->
            item { CenterBanner(warning, error = true) }
        }
        importError?.let { error -> item { CenterBanner(error, error = true) } }
        if (validationWarnings.isNotEmpty()) {
            item { CenterBanner(validationWarnings.joinToString("\n"), error = true) }
        }
        item {
            FoldSection(
                title = "提示词与导演预设",
                summary = (if (loreState.followModelType) "跟随模型" else "手动选择") +
                    " · 当前：${loreState.directorName.ifBlank { stringResource(R.string.director_preset_none) }}",
                initiallyExpanded = false,
                testTag = "center-lore-rules-section"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("导入预设", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("自动识别 ST 多图或轻量导演预设", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(
                            onClick = {
                                importError = null
                                presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                            },
                            enabled = !state.busy,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("st-unified-preset-import")
                        ) { Text("选择文件", style = MaterialTheme.typography.labelMedium) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    IllustrationCenterRulePanel(center, entries, loreState.directorName)
                    DirectorPresetCard(
                        directorName = loreState.directorName,
                        presets = loreState.directorPresets,
                        activePresetId = effectivePresetId,
                        followModelType = loreState.followModelType,
                        busy = state.busy,
                        onFollowModel = viewModel::setDirectorFollowModel,
                        onSelectPreset = viewModel::selectDirectorPreset,
                        onEditPreset = {
                            presetSaveError = null
                            presetImportWarnings = null
                            importingPreset = false
                            editingPreset = it
                        },
                        onDuplicatePreset = { preset ->
                            presetSaveError = null
                            viewModel.duplicateDirectorPreset(preset)
                        },
                        onDeletePreset = { pendingDeletePreset = it }
                    )
                    StDirectorPresetSection(
                        presets = loreState.stDirectorPresets,
                        activeId = loreState.activeStDirectorId,
                        busy = state.busy,
                        error = state.error,
                        onImport = {
                            importError = null
                            presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                        },
                        onSelect = { id -> viewModel.selectStDirectorPreset(id) },
                        onRun = { viewModel.runStDirectorChapter() },
                        onSavePreset = viewModel::saveStDirectorPreset,
                        onDeletePreset = viewModel::deleteStDirectorPreset,
                        onRenamePreset = viewModel::renameStDirectorPreset
                    )
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.visual_lore_title) + " · ${bookEntries.size + globalEntries.size}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        importError = null
                        worldbookPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                    }, enabled = !state.busy, contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("center-lore-import")) {
                        Text("导入", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = {
                        loreSaveError = null
                        editingLore = newLoreEntry(center.bookId)
                    }, enabled = !state.busy, contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("center-lore-add")) {
                        Text("＋ 添加", style = MaterialTheme.typography.labelMedium)
                    }
                }
                OutlinedTextField(
                    value = loreSearch,
                    onValueChange = { loreSearch = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    placeholder = { Text("搜索标题、触发词或正文", style = MaterialTheme.typography.bodyMedium) },
                    modifier = Modifier.fillMaxWidth().testTag("center-lore-search")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("all" to "全部", "enabled" to "已启用", "disabled" to "已停用").forEach { (key, label) ->
                        FilterChip(selected = loreFilter == key, onClick = { loreFilter = key },
                            label = { Text(label) }, modifier = Modifier.testTag("center-lore-filter-$key"))
                    }
                }
            }
        }
        if (visibleBookEntries.isEmpty() && visibleGlobalEntries.isEmpty()) {
            item {
                Text(
                    if (entries.isEmpty()) stringResource(R.string.visual_lore_empty) else "没有匹配的条目，试试调整搜索或筛选。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (visibleBookEntries.isNotEmpty()) {
            item { LoreGroupHeader(stringResource(R.string.visual_lore_group_book, visibleBookEntries.size)) }
            itemsIndexed(visibleBookEntries, key = { _, it -> "book-lore-${it.id}" }) { index, entry ->
                LoreEntryCard(
                    entry = entry,
                    busy = state.busy,
                    canMoveUp = index > 0,
                    canMoveDown = index < visibleBookEntries.lastIndex,
                    onMoveUp = {
                        val list = visibleBookEntries.toMutableList()
                        val swapped = list.toMutableList().also { it[index] = list[index - 1]; it[index - 1] = list[index] }
                        viewModel.reorderLore(swapped)
                    },
                    onMoveDown = {
                        val list = visibleBookEntries.toMutableList()
                        val swapped = list.toMutableList().also { it[index] = list[index + 1]; it[index + 1] = list[index] }
                        viewModel.reorderLore(swapped)
                    },
                    onDuplicate = { viewModel.duplicateLore(entry, entry.order + 1) },
                    onEnabled = { viewModel.setLoreEnabled(entry.id, it) },
                    onEdit = {
                        loreSaveError = null
                        editingLore = entry
                    },
                    onDelete = { pendingDelete = entry }
                )
            }
        }
        if (visibleGlobalEntries.isNotEmpty()) {
            item { LoreGroupHeader(stringResource(R.string.visual_lore_group_global, visibleGlobalEntries.size)) }
            itemsIndexed(visibleGlobalEntries, key = { _, it -> "global-lore-${it.id}" }) { index, entry ->
                LoreEntryCard(
                    entry = entry,
                    busy = state.busy,
                    canMoveUp = index > 0,
                    canMoveDown = index < visibleGlobalEntries.lastIndex,
                    onMoveUp = {
                        val list = visibleGlobalEntries.toMutableList()
                        val swapped = list.toMutableList().also { it[index] = list[index - 1]; it[index - 1] = list[index] }
                        viewModel.reorderLore(swapped)
                    },
                    onMoveDown = {
                        val list = visibleGlobalEntries.toMutableList()
                        val swapped = list.toMutableList().also { it[index] = list[index + 1]; it[index + 1] = list[index] }
                        viewModel.reorderLore(swapped)
                    },
                    onDuplicate = { viewModel.duplicateLore(entry, entry.order + 1) },
                    onEnabled = { viewModel.setLoreEnabled(entry.id, it) },
                    onEdit = {
                        loreSaveError = null
                        editingLore = entry
                    },
                    onDelete = { pendingDelete = entry }
                )
            }
        }
    }
    pendingDeletePreset?.let { preset ->
        AlertDialog(
            onDismissRequest = { if (!state.busy) pendingDeletePreset = null },
            title = { Text("删除导演预设「${preset.name}」？") },
            text = { Text("删除后无法恢复；若它是当前预设，将改为跟随模型自动选择。") },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = {
                    pendingDeletePreset = null
                    viewModel.deleteDirectorPreset(preset.id)
                }, modifier = Modifier.testTag("director-preset-delete-confirm")) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !state.busy, onClick = { pendingDeletePreset = null }) { Text("取消") }
            }
        )
    }

    editingLore?.let { entry ->
        LoreEntryDialog(
            entry = entry,
            isNew = entries.none { it.id == entry.id },
            currentBookId = center.bookId,
            busy = state.busy,
            error = loreSaveError,
            onDismiss = { if (!state.busy) editingLore = null },
            onSave = {
                loreSaveError = null
                savingLore = true
                viewModel.saveLore(it)
            }
        )
    }
    editingPreset?.let { preset ->
        DirectorPresetDialog(
            preset = preset,
            busy = state.busy,
            error = presetSaveError,
            notice = presetImportWarnings,
            onDismiss = {
                if (!state.busy) {
                    editingPreset = null
                    importingPreset = false
                }
            },
            onSave = {
                presetSaveError = null
                savingPreset = true
                if (importingPreset) viewModel.importDirectorPreset(it) else viewModel.saveDirectorPreset(it)
            }
        )
    }
    pendingStImport?.let { document ->
        StPresetImportReviewDialog(
            document = document,
            busy = state.busy,
            error = null,
            onDismiss = { if (!state.busy) pendingStImport = null },
            onConfirm = {
                pendingStImport = null
                viewModel.importStDirectorPreset(document)
            }
        )
    }
    worldbookSource?.let { source ->
        StWorldbookImportDialog(
            source = source,
            bookId = center.bookId,
            busy = state.busy,
            onDismiss = { if (!state.busy) worldbookSource = null },
            onImport = { selected ->
                isWorldbookImport = true
                savingLore = true
                viewModel.importLore(selected)
            }
        )
    }
    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { if (!state.busy) pendingDelete = null },
            title = { Text(stringResource(R.string.visual_lore_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.visual_lore_delete_message,
                        entry.title.ifBlank { stringResource(R.string.visual_lore_unnamed) }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !state.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        pendingDelete = null
                        viewModel.deleteLore(entry.id)
                    },
                    modifier = Modifier.testTag("lore-delete-confirm")
                ) {
                    Text(stringResource(R.string.visual_lore_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(enabled = !state.busy, onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

private fun newLoreEntry(bookId: Long) = LoreEntry(
    id = UUID.randomUUID().toString(),
    scope = LoreScope.BOOK,
    bookId = bookId,
    order = 100,
    content = ""
)

private fun android.content.Context.readImportText(uri: Uri): String {
    val input = contentResolver.openInputStream(uri) ?: error("无法打开所选文件")
    val output = ByteArrayOutputStream()
    input.use { stream ->
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            total += count
            require(total <= 8 * 1024 * 1024) { "导入文件超过 8 MB 上限" }
            output.write(buffer, 0, count)
        }
    }
    val bytes = output.toByteArray()
    val text = String(bytes, Charsets.UTF_8)
    return text
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectorPresetCard(
    directorName: String,
    presets: List<DirectorPreset>,
    activePresetId: String?,
    followModelType: Boolean,
    busy: Boolean,
    onFollowModel: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onEditPreset: (DirectorPreset) -> Unit,
    onDuplicatePreset: (DirectorPreset) -> Unit,
    onDeletePreset: (DirectorPreset) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                stringResource(R.string.director_preset_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(
                    R.string.director_preset_current,
                    directorName.ifBlank { stringResource(R.string.director_preset_none) }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.director_preset_follow), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Switch(
                checked = followModelType,
                onCheckedChange = onFollowModel,
                enabled = !busy,
                modifier = Modifier.testTag("director-follow")
            )
        }
        presets.forEach { preset ->
            val selected = !followModelType && activePresetId == preset.id
            var presetMenu by remember(preset.id) { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().testTag("director-preset-${preset.id}")
                    .clickable(enabled = !busy) { onSelectPreset(preset.id) }
                    .padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onSelectPreset(preset.id) },
                    enabled = !busy,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    preset.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                Box {
                    IconButton(
                        enabled = !busy,
                        onClick = { presetMenu = true },
                        modifier = Modifier.size(36.dp).testTag("director-preset-more-${preset.id}")
                    ) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "预设操作",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("编辑预设") },
                            onClick = { presetMenu = false; onEditPreset(preset) },
                            modifier = Modifier.testTag("director-preset-edit-${preset.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("复制为新预设") },
                            onClick = { presetMenu = false; onDuplicatePreset(preset) },
                            modifier = Modifier.testTag("director-preset-duplicate-${preset.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(if (preset.builtIn) "内置预设不可删除" else "删除预设", color = if (preset.builtIn)
                                MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error) },
                            enabled = !preset.builtIn,
                            onClick = { presetMenu = false; onDeletePreset(preset) },
                            modifier = Modifier.testTag("director-preset-delete-${preset.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoreGroupHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun LoreEntryCard(
    entry: LoreEntry,
    busy: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    var rowMenu by remember(entry.id) { mutableStateOf(false) }
    val title = entry.title.ifBlank { stringResource(R.string.visual_lore_unnamed) }
    val badges = buildList {
        add(stringResource(if (entry.isConstant) R.string.visual_lore_constant_badge
        else R.string.visual_lore_triggered_badge))
        add(loreScopeLabel(entry.scope))
        if (entry.useRegex) add(stringResource(R.string.visual_lore_regex_badge))
        add("顺序 ${entry.order}")
    }.joinToString(" · ")
    val contentPreview = entry.content.replace(Regex("(?m)^#{1,6}\\s*"), "")
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("lore-card-${entry.id}")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(badges, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary)
                }
                Switch(
                    checked = entry.enabled,
                    onCheckedChange = onEnabled,
                    enabled = !busy,
                    modifier = Modifier.testTag("lore-enabled-${entry.id}")
                )
            }
            if (entry.keys.isNotEmpty()) {
                Text(
                    stringResource(R.string.visual_lore_keys, entry.keys.joinToString(" · ")),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (contentPreview.isNotBlank()) {
                Text(
                    contentPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (expanded) {
                if (entry.secondaryKeys.isNotEmpty()) {
                    Text(
                        stringResource(R.string.visual_lore_secondary_keys, entry.secondaryKeys.joinToString(" · ")),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        stringResource(R.string.visual_lore_logic_label, loreLogicLabel(entry.selectiveLogic)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (entry.macroWarnings.isNotEmpty()) {
                    Text(
                        stringResource(R.string.visual_lore_macro_warnings, entry.macroWarnings.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    stringResource(R.string.visual_lore_source, loreSourceLabel(entry.source)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    enabled = !busy,
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.testTag("lore-expand-${entry.id}")
                ) { Text(if (expanded) "收起 ▴" else "展开 ▾", style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = !busy,
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("lore-edit-${entry.id}")
                ) { Text(stringResource(R.string.visual_lore_edit), style = MaterialTheme.typography.labelMedium) }
                Box {
                    IconButton(
                        enabled = !busy,
                        onClick = { rowMenu = true },
                        modifier = Modifier.size(36.dp).testTag("lore-more-${entry.id}")
                    ) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "条目操作",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("上移") },
                            enabled = !busy && canMoveUp,
                            onClick = { rowMenu = false; onMoveUp() },
                            modifier = Modifier.testTag("lore-up-${entry.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("下移") },
                            enabled = !busy && canMoveDown,
                            onClick = { rowMenu = false; onMoveDown() },
                            modifier = Modifier.testTag("lore-down-${entry.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("复制") },
                            enabled = !busy,
                            onClick = { rowMenu = false; onDuplicate() },
                            modifier = Modifier.testTag("lore-duplicate-${entry.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.visual_lore_delete), color = MaterialTheme.colorScheme.error) },
                            enabled = !busy,
                            onClick = { rowMenu = false; onDelete() },
                            modifier = Modifier.testTag("lore-delete-${entry.id}")
                        )
                    }
                }
            }
        }
    }
}
