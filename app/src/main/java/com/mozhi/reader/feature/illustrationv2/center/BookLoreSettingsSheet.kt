package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
 * 纸墨风「本书视觉设定」底部抽屉：只管理 `LoreScope.BOOK && bookId == 当前书` 的条目，
 * 不混入全局或其他书的设定；全局设定集仍由「生图设置 → 全局视觉设定集」管理。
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
    onDismiss: () -> Unit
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
            onDismiss = onDismiss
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
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<LoreEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<LoreEntry?>(null) }
    var worldbookSource by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var search by rememberSaveable(bookId) { mutableStateOf("") }
    var filter by rememberSaveable(bookId) { mutableStateOf("all") }

    val worldbookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { context.readImportText(uri) } }
                .onSuccess { text -> importError = null; worldbookSource = text }
                .onFailure { importError = it.message ?: context.getString(R.string.st_import_invalid) }
        }
    }

    val bookEntries = remember(entries, bookId) {
        entries.filter { it.scope == LoreScope.BOOK && it.bookId == bookId }
            .sortedWith(compareBy({ it.order }, { it.id }))
    }
    val enabledCount = bookEntries.count { it.enabled }
    val query = search.trim()
    val visibleEntries = bookEntries.filter { entry ->
        val statusMatch = when (filter) {
            "enabled" -> entry.enabled
            "disabled" -> !entry.enabled
            else -> true
        }
        statusMatch && (
            query.isEmpty() ||
                entry.title.contains(query, ignoreCase = true) ||
                entry.content.contains(query, ignoreCase = true) ||
                entry.keys.any { it.contains(query, ignoreCase = true) }
            )
    }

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
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "all" to stringResource(R.string.v135_book_lore_filter_all),
                "enabled" to stringResource(R.string.v135_book_lore_filter_enabled),
                "disabled" to stringResource(R.string.v135_book_lore_filter_disabled)
            ).forEach { (key, label) ->
                FilterChip(
                    selected = filter == key,
                    onClick = { filter = key },
                    label = { Text(label) },
                    modifier = Modifier.testTag("book-lore-filter-$key")
                )
            }
        }
        MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
            when {
                bookEntries.isEmpty() -> {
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
                visibleEntries.isEmpty() -> {
                    MoReadBlock {
                        Text(
                            stringResource(R.string.v135_book_lore_no_results),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("book-lore-no-results")
                        )
                    }
                }
                else -> visibleEntries.forEachIndexed { index, entry ->
                    if (index > 0) MoReadRowDivider()
                    BookLoreEntryRow(
                        entry = entry,
                        busy = busy,
                        onToggle = onToggle,
                        onEdit = { editing = entry },
                        onDuplicate = { onDuplicate(entry) },
                        onDelete = { pendingDelete = entry }
                    )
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
                    onClick = {
                        pendingDelete = null
                        onDelete(entry.id)
                    },
                    modifier = Modifier.testTag("book-lore-delete-confirm")
                ) { Text(stringResource(R.string.visual_lore_delete_confirm)) }
            }
        )
    }
    worldbookSource?.let { source ->
        StWorldbookImportDialog(
            source = source,
            bookId = bookId,
            busy = busy,
            lockedScope = LoreScope.BOOK,
            onDismiss = { if (!busy) worldbookSource = null },
            onImport = { selected ->
                worldbookSource = null
                onImport(bookLoreImportEntries(selected, bookId))
            }
        )
    }
}

/** Book-lore imports always land in the current book's scope so they stay visible in this sheet. */
internal fun bookLoreImportEntries(entries: List<LoreEntry>, bookId: Long): List<LoreEntry> =
    entries.map { it.copy(scope = LoreScope.BOOK, bookId = bookId) }

@Composable
private fun BookLoreEntryRow(
    entry: LoreEntry,
    busy: Boolean,
    onToggle: (String, Boolean) -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember(entry.id) { mutableStateOf(false) }
    val title = entry.title.ifBlank { stringResource(R.string.v135_book_lore_unnamed) }
    val badge = if (entry.isConstant) {
        stringResource(R.string.v135_book_lore_constant_badge)
    } else {
        stringResource(R.string.v135_book_lore_trigger_badge, entry.keys.size)
    }
    val preview = entry.content.replace(Regex("\\s+"), " ").trim().take(60)
    MoReadRow(
        title = title,
        subtitle = if (preview.isBlank()) badge else "$badge · $preview",
        onClick = if (!busy) onEdit else null,
        trailing = {
            Switch(
                checked = entry.enabled,
                onCheckedChange = { onToggle(entry.id, it) },
                enabled = !busy,
                modifier = Modifier.testTag("book-lore-enabled-${entry.id}")
            )
            Box {
                IconButton(
                    enabled = !busy,
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp).testTag("book-lore-more-${entry.id}")
                ) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.i18n_cleanup_entry_actions),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.v135_book_lore_duplicate)) },
                        enabled = !busy,
                        onClick = { menuOpen = false; onDuplicate() },
                        modifier = Modifier.testTag("book-lore-duplicate-${entry.id}")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.v135_book_lore_delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        enabled = !busy,
                        onClick = { menuOpen = false; onDelete() },
                        modifier = Modifier.testTag("book-lore-delete-${entry.id}")
                    )
                }
            }
        },
        modifier = Modifier.testTag("book-lore-row-${entry.id}")
    )
}