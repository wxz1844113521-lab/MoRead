package com.mozhi.reader.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.feature.illustrationv2.center.CenterBanner
import com.mozhi.reader.feature.illustrationv2.center.LoreEntryDialog
import com.mozhi.reader.feature.illustrationv2.center.WorldbookDeleteDialog
import com.mozhi.reader.feature.illustrationv2.center.WorldbookGroupSection
import com.mozhi.reader.feature.illustrationv2.center.WorldbookImportPayload
import com.mozhi.reader.feature.illustrationv2.center.WorldbookNameDialog
import com.mozhi.reader.feature.illustrationv2.center.matchesWorldbookFilter
import com.mozhi.reader.feature.illustrationv2.center.readImportDisplayName
import com.mozhi.reader.feature.illustrationv2.center.readImportText
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全局「视觉设定集」子页：按世界书分组管理、整本导入、蓝/绿灯快捷切换与独立设定兼容。 */
@Composable
internal fun GlobalLoreSettingsPageContent(
    entries: List<LoreEntry>,
    busy: Boolean,
    notice: String?,
    noticeIsError: Boolean,
    onSave: (LoreEntry) -> Unit,
    onDelete: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImport: (List<LoreEntry>) -> Unit,
    worldbooks: List<LoreWorldbook> = emptyList(),
    onToggleConstant: (String, Boolean) -> Unit = { _, _ -> },
    onCreateWorldbook: (String) -> Unit = {},
    onImportWorldbook: ((WorldbookImportPayload) -> Unit)? = null,
    onToggleWorldbook: (String, Boolean) -> Unit = { _, _ -> },
    onToggleWorldbookEntries: (String, Boolean) -> Unit = { _, _ -> },
    onRenameWorldbook: (String, String) -> Unit = { _, _ -> },
    onDeleteWorldbook: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<LoreEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<LoreEntry?>(null) }
    var pendingWorldbookImport by remember { mutableStateOf<Pair<String, String>?>(null) }
    var creatingWorldbook by remember { mutableStateOf(false) }
    var renamingWorldbook by remember { mutableStateOf<LoreWorldbook?>(null) }
    var pendingDeleteWorldbook by remember { mutableStateOf<LoreWorldbook?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var expandedOverrides by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    val worldbookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.readImportText(uri) to context.readImportDisplayName(uri, "")
                }
            }
                .onSuccess { pair -> importError = null; pendingWorldbookImport = pair }
                .onFailure { importError = it.message ?: context.getString(R.string.st_import_invalid) }
        }
    }

    val globalWorldbooks = remember(worldbooks) {
        worldbooks.filter { it.scope == LoreScope.GLOBAL }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))
    }
    val validWorldbookIds = remember(globalWorldbooks) { globalWorldbooks.mapTo(mutableSetOf()) { it.id } }
    val entriesByWorldbook = remember(entries, validWorldbookIds) {
        entries.filter { it.worldbookId != null && it.worldbookId in validWorldbookIds }
            .groupBy { it.worldbookId!! }
    }
    val standaloneEntries = remember(entries, validWorldbookIds) {
        entries.filter { it.worldbookId == null || it.worldbookId !in validWorldbookIds }
    }

    val query = search.trim()
    val hasActiveFilter = query.isNotEmpty() || filter != "all"
    val visibleWorldbooks = globalWorldbooks.mapNotNull { wb ->
        val groupEntries = entriesByWorldbook[wb.id].orEmpty()
        val matched = groupEntries.filter { it.matchesWorldbookFilter(query, filter, wb.name, wb.enabled) }
        val titleMatches = query.isNotEmpty() && wb.name.contains(query, ignoreCase = true)
        val keep = when {
            !hasActiveFilter -> true
            matched.isNotEmpty() -> true
            titleMatches && filter == "all" -> true
            filter == "disabled" && !wb.enabled -> true
            else -> false
        }
        if (keep) Triple(wb, groupEntries, if (titleMatches && matched.isEmpty()) groupEntries else matched) else null
    }
    val visibleStandalone = standaloneEntries.filter { it.matchesWorldbookFilter(query, filter) }
    val totalEmpty = globalWorldbooks.isEmpty() && entries.isEmpty()
    val noResults = !totalEmpty && visibleWorldbooks.isEmpty() && visibleStandalone.isEmpty()

    Column(
        modifier = Modifier.fillMaxWidth().testTag("image-gen-lore-page-content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        notice?.takeIf(String::isNotBlank)?.let { CenterBanner(it, error = noticeIsError) }
        importError?.let { CenterBanner(it, error = true) }
        MoReadSection(
            title = stringResource(R.string.v134_lore_section_title),
            icon = Icons.Outlined.MenuBook,
            tone = SemanticSlot.KNOWLEDGE,
            footer = stringResource(R.string.v134_lore_page_desc)
        ) {
            MoReadRow(
                icon = Icons.Outlined.UploadFile,
                title = stringResource(R.string.v134_lore_import),
                onClick = if (!busy) {
                    {
                        importError = null
                        worldbookPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                    }
                } else null,
                modifier = Modifier.testTag("global-lore-import")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.CreateNewFolder,
                title = stringResource(R.string.worldbook_create_action),
                onClick = if (!busy) { { creatingWorldbook = true } } else null,
                modifier = Modifier.testTag("global-worldbook-create")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.Add,
                title = stringResource(R.string.v134_lore_add),
                onClick = if (!busy) { { editing = newGlobalLoreEntry() } } else null,
                modifier = Modifier.testTag("global-lore-add")
            )
        }

        if (!totalEmpty) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                placeholder = {
                    Text(stringResource(R.string.worldbook_search_hint), style = MaterialTheme.typography.bodyMedium)
                },
                modifier = Modifier.fillMaxWidth().testTag("global-lore-search")
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "all" to stringResource(R.string.v135_book_lore_filter_all),
                    "enabled" to stringResource(R.string.v135_book_lore_filter_enabled),
                    "disabled" to stringResource(R.string.v135_book_lore_filter_disabled),
                    "constant" to stringResource(R.string.worldbook_filter_constant),
                    "triggered" to stringResource(R.string.worldbook_filter_triggered)
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label) },
                        modifier = Modifier.testTag("global-lore-filter-$key")
                    )
                }
            }
        }

        when {
            totalEmpty -> MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
                MoReadBlock {
                    Text(
                        stringResource(R.string.v134_lore_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("global-lore-empty")
                    )
                }
            }
            noResults -> MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
                MoReadBlock {
                    Text(
                        stringResource(R.string.worldbook_no_results),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("global-lore-no-results")
                    )
                }
            }
            else -> {
                visibleWorldbooks.forEach { (wb, allGroupEntries, visibleGroupEntries) ->
                    val isExpanded = if (hasActiveFilter) true else (expandedOverrides[wb.id] ?: (globalWorldbooks.size == 1))
                    WorldbookGroupSection(
                        worldbook = wb,
                        allGroupEntries = allGroupEntries,
                        visibleEntries = visibleGroupEntries,
                        expanded = isExpanded,
                        busy = busy,
                        tagPrefix = "global",
                        onToggleExpand = { expandedOverrides = expandedOverrides + (wb.id to !isExpanded) },
                        onToggleWorldbook = { onToggleWorldbook(wb.id, it) },
                        onAddEntry = { editing = newGlobalLoreEntry(worldbookId = wb.id) },
                        onToggleAllEntries = { onToggleWorldbookEntries(wb.id, it) },
                        onRename = { renamingWorldbook = wb },
                        onDelete = { pendingDeleteWorldbook = wb },
                        entryRow = { entry, groupEnabled ->
                            GlobalLoreEntryRow(
                                entry = entry,
                                groupEnabled = groupEnabled,
                                busy = busy,
                                onEdit = { editing = entry },
                                onToggle = { onToggle(entry.id, it) },
                                onToggleConstant = { onToggleConstant(entry.id, !entry.isConstant) },
                                onDelete = { pendingDelete = entry }
                            )
                        }
                    )
                }
                if (visibleStandalone.isNotEmpty()) {
                    MoReadSection(
                        title = if (globalWorldbooks.isNotEmpty()) stringResource(R.string.worldbook_standalone_title) else null,
                        tone = SemanticSlot.KNOWLEDGE
                    ) {
                        visibleStandalone.forEachIndexed { index, entry ->
                            if (index > 0) MoReadRowDivider()
                            GlobalLoreEntryRow(
                                entry = entry,
                                groupEnabled = true,
                                busy = busy,
                                onEdit = { editing = entry },
                                onToggle = { onToggle(entry.id, it) },
                                onToggleConstant = { onToggleConstant(entry.id, !entry.isConstant) },
                                onDelete = { pendingDelete = entry }
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { entry ->
        LoreEntryDialog(
            entry = entry.copy(scope = LoreScope.GLOBAL, bookId = null),
            isNew = entries.none { it.id == entry.id },
            currentBookId = 0L,
            busy = busy,
            error = null,
            worldbooks = globalWorldbooks,
            onDismiss = { if (!busy) editing = null },
            onSave = { updated ->
                editing = null
                onSave(updated.copy(scope = LoreScope.GLOBAL, bookId = null))
            }
        )
    }
    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingDelete = null },
            title = { Text(stringResource(R.string.visual_lore_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.visual_lore_delete_message,
                        entry.title.ifBlank { stringResource(R.string.v134_lore_unnamed) }
                    )
                )
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = { pendingDelete = null; onDelete(entry.id) },
                    modifier = Modifier.testTag("global-lore-delete-confirm")
                ) { Text(stringResource(R.string.visual_lore_delete_confirm)) }
            }
        )
    }
    if (creatingWorldbook) {
        WorldbookNameDialog(
            title = stringResource(R.string.worldbook_create_title),
            initialName = "",
            busy = busy,
            onDismiss = { creatingWorldbook = false },
            onConfirm = { name -> creatingWorldbook = false; onCreateWorldbook(name) }
        )
    }
    renamingWorldbook?.let { wb ->
        WorldbookNameDialog(
            title = stringResource(R.string.worldbook_rename_title),
            initialName = wb.name,
            busy = busy,
            onDismiss = { renamingWorldbook = null },
            onConfirm = { name -> renamingWorldbook = null; onRenameWorldbook(wb.id, name) }
        )
    }
    pendingDeleteWorldbook?.let { wb ->
        WorldbookDeleteDialog(
            worldbook = wb,
            entryCount = entriesByWorldbook[wb.id]?.size ?: 0,
            busy = busy,
            onDismiss = { pendingDeleteWorldbook = null },
            onConfirm = { pendingDeleteWorldbook = null; onDeleteWorldbook(wb.id) }
        )
    }
    pendingWorldbookImport?.let { (source, fileName) ->
        GlobalWorldbookImportSheet(
            source = source,
            defaultFileName = fileName,
            busy = busy,
            onDismiss = { if (!busy) pendingWorldbookImport = null },
            onImportPayload = { payload ->
                pendingWorldbookImport = null
                if (onImportWorldbook != null) onImportWorldbook(payload) else onImport(payload.entries)
            }
        )
    }
}

private fun newGlobalLoreEntry(worldbookId: String? = null): LoreEntry {
    val now = System.currentTimeMillis()
    return LoreEntry(
        id = "lore-${UUID.randomUUID()}",
        scope = LoreScope.GLOBAL,
        bookId = null,
        worldbookId = worldbookId,
        content = "",
        createdAt = now,
        updatedAt = now
    )
}
