package com.mozhi.reader.feature.illustrationv2.center

import android.net.Uri

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.mozhi.reader.ai.imports.StPresetImporter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreScope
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
    var pendingDelete by remember { mutableStateOf<LoreEntry?>(null) }
    var savingLore by remember { mutableStateOf(false) }
    var savingPreset by remember { mutableStateOf(false) }
    var loreSaveError by remember { mutableStateOf<String?>(null) }
    var presetSaveError by remember { mutableStateOf<String?>(null) }
    var presetImportWarnings by remember { mutableStateOf<String?>(null) }
    var worldbookSource by remember { mutableStateOf<String?>(null) }
    var isWorldbookImport by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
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
                    runCatching { StPresetImporter.parse(text.orEmpty()) }
                        .onSuccess { result ->
                            presetSaveError = null
                            presetImportWarnings = result.warnings.takeIf { it.isNotEmpty() }?.joinToString("\n")
                            editingPreset = result.preset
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
            if (state.error == null) editingPreset = null else presetSaveError = state.error
            savingPreset = false
        }
    }

    val globalEntries = entries.filter { it.scope == LoreScope.GLOBAL }
        .sortedWith(compareBy({ it.order }, { it.id }))
    val bookEntries = entries.filter { it.scope == LoreScope.BOOK && it.bookId == center.bookId }
        .sortedWith(compareBy({ it.order }, { it.id }))
    val validationWarnings = remember(entries) { LoreMatcher.validate(entries) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                stringResource(R.string.visual_lore_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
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
        item {
            IllustrationCenterRulePanel(center, entries, loreState.directorName)
        }
        if (validationWarnings.isNotEmpty()) {
            item { CenterBanner(validationWarnings.joinToString("\n"), error = true) }
        }
        item {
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
                    editingPreset = it
                },
                onImportPreset = { importError = null; presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.visual_lore_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    enabled = !state.busy,
                    onClick = {
                        loreSaveError = null
                        editingLore = newLoreEntry(center.bookId)
                    },
                    modifier = Modifier.testTag("center-lore-add")
                ) {
                    Text(stringResource(R.string.visual_lore_add))
                }
                OutlinedButton(
                    enabled = !state.busy,
                    onClick = { importError = null; worldbookPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
                    modifier = Modifier.testTag("center-lore-import")
                ) { Text(stringResource(R.string.st_import_worldbook_action)) }
            }
        }
        if (globalEntries.isEmpty() && bookEntries.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.visual_lore_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (bookEntries.isNotEmpty()) {
            item { LoreGroupHeader(stringResource(R.string.visual_lore_group_book, bookEntries.size)) }
            items(bookEntries, key = { "book-lore-${it.id}" }) { entry ->
                LoreEntryCard(
                    entry = entry,
                    busy = state.busy,
                    onEnabled = { viewModel.setLoreEnabled(entry.id, it) },
                    onEdit = {
                        loreSaveError = null
                        editingLore = entry
                    },
                    onDelete = { pendingDelete = entry }
                )
            }
        }
        if (globalEntries.isNotEmpty()) {
            item { LoreGroupHeader(stringResource(R.string.visual_lore_group_global, globalEntries.size)) }
            items(globalEntries, key = { "global-lore-${it.id}" }) { entry ->
                LoreEntryCard(
                    entry = entry,
                    busy = state.busy,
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
            onDismiss = { if (!state.busy) editingPreset = null },
            onSave = {
                presetSaveError = null
                savingPreset = true
                viewModel.saveDirectorPreset(it)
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
    onImportPreset: () -> Unit
) {
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.director_preset_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.director_preset_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onImportPreset, enabled = !busy, modifier = Modifier.testTag("director-preset-import")) {
                Text(stringResource(R.string.st_import_preset_action))
            }
            Text(
                stringResource(
                    R.string.director_preset_current,
                    directorName.ifBlank { stringResource(R.string.director_preset_none) }
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.director_preset_follow), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.director_preset_follow_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = followModelType,
                    onCheckedChange = onFollowModel,
                    enabled = !busy,
                    modifier = Modifier.testTag("director-follow")
                )
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                presets.forEach { preset ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FilterChip(
                            selected = !followModelType && activePresetId == preset.id,
                            enabled = !busy,
                            onClick = { onSelectPreset(preset.id) },
                            label = { Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("director-preset-${preset.id}")
                        )
                        TextButton(
                            enabled = !busy,
                            onClick = { onEditPreset(preset) },
                            modifier = Modifier.testTag("director-preset-edit-${preset.id}")
                        ) {
                            Text(stringResource(R.string.director_preset_edit))
                        }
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
    onEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val title = entry.title.ifBlank { stringResource(R.string.visual_lore_unnamed) }
    val badges = buildList {
        add(stringResource(if (entry.isConstant) R.string.visual_lore_constant_badge
        else R.string.visual_lore_triggered_badge))
        add(loreScopeLabel(entry.scope))
        if (entry.useRegex) add(stringResource(R.string.visual_lore_regex_badge))
    }.joinToString(" · ")
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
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
            Text(
                stringResource(R.string.visual_lore_order, entry.order),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entry.keys.isNotEmpty()) {
                Text(
                    stringResource(R.string.visual_lore_keys, entry.keys.joinToString(" · ")),
                    style = MaterialTheme.typography.bodySmall
                )
            }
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
            if (entry.content.isNotBlank()) {
                Text(
                    entry.content,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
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
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !busy,
                    onClick = onEdit,
                    modifier = Modifier.testTag("lore-edit-${entry.id}")
                ) {
                    Text(stringResource(R.string.visual_lore_edit))
                }
                TextButton(
                    enabled = !busy,
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("lore-delete-${entry.id}")
                ) {
                    Text(stringResource(R.string.visual_lore_delete))
                }
            }
        }
    }
}
