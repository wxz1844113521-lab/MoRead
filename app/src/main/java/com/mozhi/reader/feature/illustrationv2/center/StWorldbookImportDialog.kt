package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.imports.StMacroHandling
import com.mozhi.reader.ai.imports.StWorldbookImporter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope

@Composable
internal fun StWorldbookImportDialog(
    source: String,
    bookId: Long,
    busy: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<LoreEntry>) -> Unit,
    lockedScope: LoreScope? = null
) {
    var scope by remember(source, lockedScope) { mutableStateOf(lockedScope ?: LoreScope.BOOK) }
    val effectiveScope = lockedScope ?: scope
    var removeMacros by remember(source) { mutableStateOf(false) }
    val preview = remember(source, effectiveScope, removeMacros) {
        runCatching {
            StWorldbookImporter.parse(
                source,
                scope = effectiveScope,
                bookId = if (effectiveScope == LoreScope.BOOK) bookId else null,
                macroHandling = if (removeMacros) StMacroHandling.REMOVE else StMacroHandling.KEEP_WITH_WARNING
            )
        }
    }
    val entries = preview.getOrNull()?.entries.orEmpty()
        .sortedWith(compareByDescending<LoreEntry> { it.isConstant }.thenBy { it.order }.thenBy { it.id })
    var selectedIds by remember(source) {
        mutableStateOf(entries.filter { it.content.length <= 4_000 }.mapTo(mutableSetOf()) { it.id })
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.st_import_worldbook_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lockedScope == null) {
                    Text(stringResource(R.string.st_import_worldbook_scope), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(scope == LoreScope.BOOK, { scope = LoreScope.BOOK },
                            label = { Text(stringResource(R.string.visual_lore_scope_book)) },
                            modifier = Modifier.testTag("st-import-scope-book"))
                        FilterChip(scope == LoreScope.GLOBAL, { scope = LoreScope.GLOBAL },
                            label = { Text(stringResource(R.string.visual_lore_scope_global)) },
                            modifier = Modifier.testTag("st-import-scope-global"))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(removeMacros, { removeMacros = it }, enabled = !busy)
                    Text(stringResource(R.string.st_import_remove_macros), style = MaterialTheme.typography.bodySmall)
                }
                preview.exceptionOrNull()?.let {
                    Text(it.message ?: stringResource(R.string.st_import_invalid), color = MaterialTheme.colorScheme.error)
                }
                preview.getOrNull()?.warnings?.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Text(stringResource(R.string.st_import_selected_count, selectedIds.size, entries.size), style = MaterialTheme.typography.labelMedium)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(entries, key = { it.id }) { entry ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(entry.id in selectedIds, { checked ->
                                selectedIds = (if (checked) selectedIds + entry.id else selectedIds - entry.id).toMutableSet()
                            }, enabled = !busy)
                            Column(Modifier.padding(vertical = 4.dp)) {
                                Text(entry.title, style = MaterialTheme.typography.bodyMedium)
                                Text(entry.content.take(120), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && selectedIds.isNotEmpty() && preview.isSuccess,
                modifier = Modifier.testTag("st-import-confirm"),
                onClick = { onImport(entries.filter { it.id in selectedIds }.map {
                    it.copy(scope = effectiveScope, bookId = if (effectiveScope == LoreScope.BOOK) bookId else null)
                }) }
            ) { Text(stringResource(R.string.st_import_confirm)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}
