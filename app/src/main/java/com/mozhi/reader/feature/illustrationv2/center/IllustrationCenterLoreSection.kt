package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.imports.StPresetImportResult
import com.mozhi.reader.ai.imports.StPresetImportRouter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.illustrationv2.host.importWorldbook
import com.mozhi.reader.feature.settings.resolveAuditCapabilitiesSafely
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
    var pendingImport by remember { mutableStateOf<PendingPresetImport?>(null) }
    var pendingStImport by remember { mutableStateOf<StPresetDocument?>(null) }
    var pendingDelete by remember { mutableStateOf<LoreEntry?>(null) }
    var savingLore by remember { mutableStateOf(false) }
    var savingPreset by remember { mutableStateOf(false) }
    var loreSaveError by remember { mutableStateOf<String?>(null) }
    var presetSaveError by remember { mutableStateOf<String?>(null) }
    var presetImportWarnings by remember { mutableStateOf<String?>(null) }
    var worldbookSource by remember { mutableStateOf<String?>(null) }
    var worldbookFileName by remember { mutableStateOf("") }
    var isWorldbookImport by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var pendingDeletePreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var loreSearch by rememberSaveable { mutableStateOf("") }
    var loreFilter by rememberSaveable { mutableStateOf("all") }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val worldbookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.readImportText(uri) to context.readImportDisplayName(uri, "")
                }
            }
                .onSuccess { (text, name) -> worldbookSource = text; worldbookFileName = name; importError = null }
                .onFailure {
                    importError = it.message ?: context.getString(R.string.st_import_invalid)
                }
        }
    }
    val presetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val raw = context.readImportText(uri).orEmpty()
                    val fallback = context.readImportDisplayName(uri, context.getString(R.string.dual_director_import_action))
                    raw to fallback
                }
            }.onSuccess { (raw, fallback) ->
                importError = null
                runCatching { StPresetImportRouter.suggestImportPreview(raw, fallback) }
                    .onSuccess { pendingImport = PendingPresetImport(raw, fallback, it) }
                    .onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
            }.onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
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
    val activeStName = loreState.stDirectorPresets
        .firstOrNull { it.id == loreState.activeStDirectorId }?.name
    val directorSummary = stringResource(
        R.string.dual_director_summary_single,
        loreState.directorName.ifBlank { stringResource(R.string.director_preset_none) },
        stringResource(
            if (loreState.followModelType) R.string.dual_director_follow_model
            else R.string.dual_director_manual_select
        )
    )
    val stSummary = stringResource(
        R.string.dual_director_summary_st,
        activeStName ?: stringResource(R.string.dual_director_st_none)
    )
    val presetSummary = "$directorSummary · $stSummary"
    val activeScheme = state.chapter?.schemes?.firstOrNull { it.id == state.schemeId }
        ?: state.chapter?.schemes?.firstOrNull()
    val auditCapabilities by produceState<ImageCapabilities?>(initialValue = null, activeScheme?.id) {
        val schemeId = activeScheme?.id
        value = resolveAuditCapabilitiesSafely {
            if (schemeId.isNullOrBlank()) viewModel.runtime.clients.imageGeneration().client.capabilities
            else viewModel.runtime.clients.imageGeneration(schemeId).client.capabilities
        }
    }
    val presetDefaults = activeScheme?.let { scheme ->
        StylePresetSchemeDefaults(
            model = scheme.model,
            sampler = scheme.sampler,
            steps = scheme.steps,
            scale = scheme.scale,
            size = scheme.dimensions
        )
    }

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
            StylePresetSection(
                bookId = center.bookId,
                store = viewModel.runtime.stylePresets,
                enabled = !state.busy,
                currentDefaults = presetDefaults,
                capabilities = auditCapabilities,
                onStyleChanged = viewModel::reload
            )
        }
        item {
            DirectorPresetFoldSection(
                title = stringResource(R.string.dual_director_section_title),
                summary = presetSummary,
                initiallyExpanded = false,
                testTag = "center-lore-rules-section"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                stringResource(R.string.dual_director_import_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                stringResource(R.string.dual_director_import_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = {
                                importError = null
                                presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                            },
                            enabled = !state.busy,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("st-unified-preset-import")
                        ) { Text(stringResource(R.string.dual_director_import_action), style = MaterialTheme.typography.labelMedium) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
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
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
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
                        onRenamePreset = viewModel::renameStDirectorPreset,
                        onDisable = { viewModel.selectStDirectorPreset(null) }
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
                        Text(stringResource(R.string.i18n_cleanup_import), style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = {
                        loreSaveError = null
                        editingLore = newLoreEntry(center.bookId)
                    }, enabled = !state.busy, contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("center-lore-add")) {
                        Text(stringResource(R.string.i18n_cleanup_add_item), style = MaterialTheme.typography.labelMedium)
                    }
                }
                OutlinedTextField(
                    value = loreSearch,
                    onValueChange = { loreSearch = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    placeholder = { Text(stringResource(R.string.i18n_cleanup_lore_search_hint), style = MaterialTheme.typography.bodyMedium) },
                    modifier = Modifier.fillMaxWidth().testTag("center-lore-search")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("all" to stringResource(R.string.i18n_cleanup_all), "enabled" to stringResource(R.string.i18n_cleanup_enabled), "disabled" to stringResource(R.string.i18n_cleanup_disabled)).forEach { (key, label) ->
                        FilterChip(selected = loreFilter == key, onClick = { loreFilter = key },
                            label = { Text(label) }, modifier = Modifier.testTag("center-lore-filter-$key"))
                    }
                }
            }
        }
        if (visibleBookEntries.isEmpty() && visibleGlobalEntries.isEmpty()) {
            item {
                Text(
                    if (entries.isEmpty()) stringResource(R.string.visual_lore_empty) else stringResource(R.string.i18n_cleanup_lore_no_filter_results),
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

    pendingImport?.let { draft ->
        PresetImportConfirmDialog(
            suggestion = draft.suggestion,
            busy = state.busy,
            onDismiss = { if (!state.busy) pendingImport = null },
            onConfirm = { chosenKind ->
                pendingImport = null
                importError = null
                runCatching { StPresetImportRouter.parseAs(draft.rawText, chosenKind, draft.fallbackName) }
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
                    .onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
            }
        )
    }

    LoreSectionDialogs(
        bookId = center.bookId,
        entries = entries,
        busy = state.busy,
        editingLore = editingLore,
        loreSaveError = loreSaveError,
        editingPreset = editingPreset,
        presetSaveError = presetSaveError,
        presetImportWarnings = presetImportWarnings,
        pendingStImport = pendingStImport,
        worldbookSource = worldbookSource,
        worldbookFileName = worldbookFileName,
        pendingDeletePreset = pendingDeletePreset,
        pendingDelete = pendingDelete,
        onDismissDeletePreset = { if (!state.busy) pendingDeletePreset = null },
        onConfirmDeletePreset = { preset ->
            pendingDeletePreset = null
            viewModel.deleteDirectorPreset(preset.id)
        },
        onDismissEditingLore = { if (!state.busy) editingLore = null },
        onSaveLore = {
            loreSaveError = null
            savingLore = true
            viewModel.saveLore(it)
        },
        onDismissEditingPreset = {
            if (!state.busy) {
                editingPreset = null
                importingPreset = false
            }
        },
        onSavePreset = {
            presetSaveError = null
            savingPreset = true
            if (importingPreset) viewModel.importDirectorPreset(it) else viewModel.saveDirectorPreset(it)
        },
        onDismissStImport = { if (!state.busy) pendingStImport = null },
        onConfirmStImport = { document ->
            pendingStImport = null
            viewModel.importStDirectorPreset(document)
        },
        onDismissWorldbook = { if (!state.busy) worldbookSource = null },
        onImportWorldbook = { selected ->
            isWorldbookImport = true
            savingLore = true
            viewModel.importLore(selected)
        },
        onImportWorldbookPayload = { p ->
            isWorldbookImport = true; savingLore = true
            viewModel.importWorldbook(p.name, p.scope, p.bookId, p.entries, p.description, p.enabled)
        },
        onDismissDeleteLore = { if (!state.busy) pendingDelete = null },
        onConfirmDeleteLore = { entry ->
            pendingDelete = null
            viewModel.deleteLore(entry.id)
        }
    )
}