package com.mozhi.reader.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.imports.StMacroHandling
import com.mozhi.reader.ai.imports.StWorldbookImporter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.feature.illustrationv2.center.CenterBanner
import com.mozhi.reader.feature.illustrationv2.center.LoreEntryDialog
import com.mozhi.reader.feature.illustrationv2.center.readImportText
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全局「视觉设定集」子页：跨书常驻/触发设定，支持新增、编辑、启停与导入世界书。 */
@Composable
internal fun GlobalLoreSettingsPageContent(
    entries: List<LoreEntry>,
    busy: Boolean,
    notice: String?,
    noticeIsError: Boolean,
    onSave: (LoreEntry) -> Unit,
    onDelete: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImport: (List<LoreEntry>) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<LoreEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<LoreEntry?>(null) }
    var worldbookSource by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    val worldbookPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { context.readImportText(uri) } }
                .onSuccess { text -> importError = null; worldbookSource = text }
                .onFailure { importError = it.message ?: context.getString(R.string.st_import_invalid) }
        }
    }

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
                icon = Icons.Outlined.Add,
                title = stringResource(R.string.v134_lore_add),
                onClick = if (!busy) {
                    { editing = newGlobalLoreEntry() }
                } else null,
                modifier = Modifier.testTag("global-lore-add")
            )
            MoReadRowDivider()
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
            if (entries.isEmpty()) {
                MoReadRowDivider()
                MoReadBlock {
                    Text(
                        stringResource(R.string.v134_lore_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("global-lore-empty")
                    )
                }
            }
            entries.forEach { entry ->
                MoReadRowDivider()
                val badge = if (entry.isConstant) {
                    stringResource(R.string.v134_lore_constant_badge)
                } else {
                    stringResource(R.string.v134_lore_trigger_badge, entry.keys.size)
                }
                val preview = entry.content.replace(Regex("\\s+"), " ").trim().take(60)
                MoReadRow(
                    title = entry.title.ifBlank { stringResource(R.string.v134_lore_unnamed) },
                    subtitle = if (preview.isBlank()) badge else "$badge · $preview",
                    onClick = if (!busy) {
                        { editing = entry }
                    } else null,
                    trailing = {
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { onToggle(entry.id, it) },
                            enabled = !busy,
                            modifier = Modifier.testTag("global-lore-enabled-${entry.id}")
                        )
                        IconButton(
                            enabled = !busy,
                            onClick = { pendingDelete = entry },
                            modifier = Modifier.size(40.dp).testTag("global-lore-delete-${entry.id}")
                        ) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.visual_lore_delete_confirm),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    modifier = Modifier.testTag("global-lore-row-${entry.id}")
                )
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
                    onClick = {
                        pendingDelete = null
                        onDelete(entry.id)
                    },
                    modifier = Modifier.testTag("global-lore-delete-confirm")
                ) { Text(stringResource(R.string.visual_lore_delete_confirm)) }
            }
        )
    }
    worldbookSource?.let { source ->
        GlobalWorldbookImportSheet(
            source = source,
            busy = busy,
            onDismiss = { if (!busy) worldbookSource = null },
            onImport = { selected ->
                worldbookSource = null
                onImport(selected.map { it.copy(scope = LoreScope.GLOBAL, bookId = null) })
            }
        )
    }
}

private fun newGlobalLoreEntry(): LoreEntry {
    val now = System.currentTimeMillis()
    return LoreEntry(
        id = "lore-${UUID.randomUUID()}",
        scope = LoreScope.GLOBAL,
        bookId = null,
        content = "",
        createdAt = now,
        updatedAt = now
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlobalWorldbookImportSheet(
    source: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<LoreEntry>) -> Unit
) {
    val parsed = remember(source) {
        runCatching {
            StWorldbookImporter.parse(
                source,
                scope = LoreScope.GLOBAL,
                bookId = null,
                macroHandling = StMacroHandling.KEEP_WITH_WARNING
            )
        }
    }
    val entries = parsed.getOrNull()?.entries.orEmpty()
        .sortedWith(compareByDescending<LoreEntry> { it.isConstant }.thenBy { it.order }.thenBy { it.id })
    var selectedIds by remember(source, entries) {
        mutableStateOf(entries.filter { it.content.length <= 4_000 }.map { it.id }.toSet())
    }
    MoReadBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
                .testTag("global-lore-import-sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.st_import_worldbook_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.v134_lore_page_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            parsed.exceptionOrNull()?.let {
                Text(it.message ?: stringResource(R.string.st_import_invalid),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            parsed.getOrNull()?.warnings?.forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Text(
                stringResource(R.string.st_import_selected_count, selectedIds.size, entries.size),
                style = MaterialTheme.typography.labelMedium
            )
            entries.forEach { entry ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = entry.id in selectedIds,
                        enabled = !busy,
                        onCheckedChange = { checked ->
                            selectedIds = if (checked) selectedIds + entry.id else selectedIds - entry.id
                        }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            entry.title.ifBlank { stringResource(R.string.v134_lore_unnamed) },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            entry.content.replace(Regex("\\s+"), " ").trim().take(80),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("global-lore-import-cancel")
                ) { Text(stringResource(R.string.common_cancel)) }
                Button(
                    onClick = { onImport(entries.filter { it.id in selectedIds }) },
                    enabled = !busy && selectedIds.isNotEmpty() && parsed.isSuccess,
                    modifier = Modifier.weight(1f).testTag("global-lore-import-confirm")
                ) { Text(stringResource(R.string.i18n_cleanup_import)) }
            }
        }
    }
}