package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.ai.lorebook.isEffectivelyEnabled
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 纸墨风「本书视觉设定」底部抽屉：按世界书分组管理 `LoreScope.BOOK && bookId == 当前书` 的条目，
 * 支持整本导入、整本开关与蓝/绿灯快捷切换；未归属世界书的散条收在独立设定中。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookLoreSettingsSheet(
    bookId: Long,
    entries: List<LoreEntry>,
    busy: Boolean,
    error: String?,
    onSave: (LoreEntry) -> Unit,
    onDelete: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDuplicate: (LoreEntry) -> Unit,
    onImport: (List<LoreEntry>) -> Unit,
    onDismiss: () -> Unit,
    worldbooks: List<LoreWorldbook> = emptyList(),
    onToggleConstant: (String, Boolean) -> Unit = { _, _ -> },
    onCreateWorldbook: (String) -> Unit = {},
    onImportWorldbook: ((WorldbookImportPayload) -> Unit)? = null,
    onToggleWorldbook: (String, Boolean) -> Unit = { _, _ -> },
    onToggleWorldbookEntries: (String, Boolean) -> Unit = { _, _ -> },
    onRenameWorldbook: (String, String) -> Unit = { _, _ -> },
    onDeleteWorldbook: (String) -> Unit = {}
) {
    MoReadBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        BookLoreSettingsContent(
            bookId = bookId,
            entries = entries,
            busy = busy,
            error = error,
            onSave = onSave,
            onDelete = onDelete,
            onToggle = onToggle,
            onDuplicate = onDuplicate,
            onImport = onImport,
            onDismiss = onDismiss,
            worldbooks = worldbooks,
            onToggleConstant = onToggleConstant,
            onCreateWorldbook = onCreateWorldbook,
            onImportWorldbook = onImportWorldbook,
            onToggleWorldbook = onToggleWorldbook,
            onToggleWorldbookEntries = onToggleWorldbookEntries,
            onRenameWorldbook = onRenameWorldbook,
            onDeleteWorldbook = onDeleteWorldbook
        )
    }
}

@Composable
internal fun BookLoreSettingsContent(
    bookId: Long,
    entries: List<LoreEntry>,
    busy: Boolean,
    error: String?,
    onSave: (LoreEntry) -> Unit,
    onDelete: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDuplicate: (LoreEntry) -> Unit,
    onImport: (List<LoreEntry>) -> Unit,
    onDismiss: () -> Unit,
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
    var search by rememberSaveable(bookId) { mutableStateOf("") }
    var filter by rememberSaveable(bookId) { mutableStateOf("all") }
    var expandedOverrides by remember(bookId) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    val worldbookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val text = context.readImportText(uri)
                    val fileName = context.readImportDisplayName(uri, "")
                    text to fileName
                }
            }
                .onSuccess { pair -> importError = null; pendingWorldbookImport = pair }
                .onFailure { importError = it.message ?: context.getString(R.string.st_import_invalid) }
        }
    }

    val bookWorldbooks = remember(worldbooks, bookId) {
        worldbooks.filter { it.scope == LoreScope.BOOK && it.bookId == bookId }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))
    }
    val worldbookMap = remember(bookWorldbooks) { bookWorldbooks.associateBy { it.id } }
    val bookEntries = remember(entries, bookId) {
        entries.filter { it.scope == LoreScope.BOOK && it.bookId == bookId }
            .sortedWith(compareBy({ it.order }, { it.id }))
    }
    val enabledCount = bookEntries.count { it.isEffectivelyEnabled(worldbookMap) }
    val entriesByWorldbook = remember(bookEntries, worldbookMap) {
        bookEntries.filter { it.worldbookId != null && it.worldbookId in worldbookMap }
            .groupBy { it.worldbookId!! }
    }
    val standaloneEntries = remember(bookEntries, worldbookMap) {
        bookEntries.filter { it.worldbookId == null || it.worldbookId !in worldbookMap }
    }

    val query = search.trim()
    val hasActiveFilter = query.isNotEmpty() || filter != "all"
    val visibleWorldbooks = bookWorldbooks.mapNotNull { wb ->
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
    val totalEmpty = bookWorldbooks.isEmpty() && bookEntries.isEmpty()
    val noResults = !totalEmpty && visibleWorldbooks.isEmpty() && visibleStandalone.isEmpty()

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
            .testTag("book-lore-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.v135_book_lore_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    stringResource(R.string.v135_book_lore_summary, enabledCount, bookEntries.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("book-lore-summary")
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("book-lore-close")) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.iv2_center_close))
            }
        }
        error?.takeIf(String::isNotBlank)?.let { CenterBanner(it, error = true) }
        importError?.let { CenterBanner(it, error = true) }
        MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
            MoReadRow(
                icon = Icons.Outlined.Add,
                title = stringResource(R.string.v135_book_lore_add),
                onClick = if (!busy) ({ editing = newLoreEntry(bookId) }) else null,
                modifier = Modifier.testTag("book-lore-add")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.CreateNewFolder,
                title = stringResource(R.string.worldbook_create_action),
                onClick = if (!busy) ({ creatingWorldbook = true }) else null,
                modifier = Modifier.testTag("book-worldbook-create")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.UploadFile,
                title = stringResource(R.string.v135_book_lore_import),
                onClick = if (!busy) ({
                    importError = null
                    worldbookPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                }) else null,
                modifier = Modifier.testTag("book-lore-import")
            )
        }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = {
                Text(
                    stringResource(R.string.v135_book_lore_search_hint),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            modifier = Modifier.fillMaxWidth().testTag("book-lore-search")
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
                    modifier = Modifier.testTag("book-lore-filter-$key")
                )
            }
        }
        when {
            totalEmpty -> MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
                MoReadBlock {
                    Text(
                        stringResource(R.string.v135_book_lore_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("book-lore-empty")
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = { editing = newLoreEntry(bookId) },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier.testTag("book-lore-empty-add")
                    ) { Text(stringResource(R.string.v135_book_lore_add)) }
                }
            }
            noResults -> MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
                MoReadBlock {
                    Text(
                        stringResource(R.string.v135_book_lore_no_results),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("book-lore-no-results")
                    )
                }
            }
            else -> {
                visibleWorldbooks.forEach { (wb, allGroupEntries, visibleGroupEntries) ->
                    val isExpanded = if (hasActiveFilter) true else (expandedOverrides[wb.id] ?: (bookWorldbooks.size == 1))
                    WorldbookGroupSection(
                        worldbook = wb,
                        allGroupEntries = allGroupEntries,
                        visibleEntries = visibleGroupEntries,
                        expanded = isExpanded,
                        busy = busy,
                        tagPrefix = "book",
                        onToggleExpand = { expandedOverrides = expandedOverrides + (wb.id to !isExpanded) },
                        onToggleWorldbook = { onToggleWorldbook(wb.id, it) },
                        onAddEntry = { editing = newLoreEntry(bookId).copy(worldbookId = wb.id) },
                        onToggleAllEntries = { onToggleWorldbookEntries(wb.id, it) },
                        onRename = { renamingWorldbook = wb },
                        onDelete = { pendingDeleteWorldbook = wb },
                        entryRow = { entry, groupEnabled ->
                            BookLoreEntryRow(
                                entry = entry,
                                groupEnabled = groupEnabled,
                                busy = busy,
                                onToggle = onToggle,
                                onToggleConstant = { onToggleConstant(entry.id, !entry.isConstant) },
                                onEdit = { editing = entry },
                                onDuplicate = { onDuplicate(entry) },
                                onDelete = { pendingDelete = entry }
                            )
                        }
                    )
                }
                if (visibleStandalone.isNotEmpty()) {
                    MoReadSection(
                        title = if (bookWorldbooks.isNotEmpty()) {
                            stringResource(R.string.worldbook_standalone_title)
                        } else null,
                        tone = SemanticSlot.KNOWLEDGE
                    ) {
                        visibleStandalone.forEachIndexed { index, entry ->
                            if (index > 0) MoReadRowDivider()
                            BookLoreEntryRow(
                                entry = entry,
                                groupEnabled = true,
                                busy = busy,
                                onToggle = onToggle,
                                onToggleConstant = { onToggleConstant(entry.id, !entry.isConstant) },
                                onEdit = { editing = entry },
                                onDuplicate = { onDuplicate(entry) },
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
            entry = entry.copy(scope = LoreScope.BOOK, bookId = bookId),
            isNew = bookEntries.none { it.id == entry.id },
            currentBookId = bookId,
            busy = busy,
            error = null,
            worldbooks = bookWorldbooks,
            onDismiss = { if (!busy) editing = null },
            onSave = { updated ->
                editing = null
                onSave(updated.copy(scope = LoreScope.BOOK, bookId = bookId))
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
                        entry.title.ifBlank { stringResource(R.string.v135_book_lore_unnamed) }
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
                    modifier = Modifier.testTag("book-lore-delete-confirm")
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
        StWorldbookImportDialog(
            source = source,
            bookId = bookId,
            busy = busy,
            lockedScope = LoreScope.BOOK,
            defaultWorldbookName = fileName,
            onDismiss = { if (!busy) pendingWorldbookImport = null },
            onImport = { imported ->
                pendingWorldbookImport = null
                onImport(bookLoreImportEntries(imported, bookId))
            },
            onImportWorldbook = onImportWorldbook?.let { callback ->
                { payload ->
                    pendingWorldbookImport = null
                    callback(payload.copy(scope = LoreScope.BOOK, bookId = bookId, entries = bookLoreImportEntries(payload.entries, bookId)))
                }
            }
        )
    }
}

/** Book-lore imports always land in the current book's scope so they stay visible in this sheet. */
internal fun bookLoreImportEntries(entries: List<LoreEntry>, bookId: Long): List<LoreEntry> =
    entries.map { it.copy(scope = LoreScope.BOOK, bookId = bookId) }
