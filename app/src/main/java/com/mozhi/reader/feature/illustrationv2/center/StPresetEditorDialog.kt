package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.ai.stpreset.StPresetQuickControlAnalyzer

/**
 * 酒馆（SillyTavern）风格的预设/提示词管理器：在本地 working 副本上编辑条目、顺序与变量覆盖，
 * 通过 [onSavePreset] 把整份预设交回调用方持久化。
 */
@Composable
fun StPresetEditorDialog(
    presets: List<StPresetDocument>,
    activePresetId: String?,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onSavePreset: (StPresetDocument) -> Unit,
    onDeletePreset: (String) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onExportPreset: (StPresetDocument) -> Unit,
    onImportPreset: () -> Unit,
    initialSelectedId: String? = null
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<StPresetDocument?>(null) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var renameTarget by remember { mutableStateOf<StPresetDocument?>(null) }
    var deleteTarget by remember { mutableStateOf<StPresetDocument?>(null) }
    var showPreview by remember { mutableStateOf(false) }
    var showManageMutex by remember { mutableStateOf(false) }
    var modeTab by remember { mutableStateOf(StEditorModeTab.QUICK) }

    LaunchedEffect(presets, activePresetId, initialSelectedId) {
        if (presets.none { it.id == selectedId }) {
            selectedId = initialSelectedId?.takeIf { id -> presets.any { it.id == id } }
                ?: activePresetId
                ?: presets.firstOrNull()?.id
            val nextDoc = presets.firstOrNull { it.id == selectedId }
            working = nextDoc
            modeTab = if (nextDoc != null && StPresetQuickControlAnalyzer.analyze(nextDoc).hasQuickControls) {
                StEditorModeTab.QUICK
            } else {
                StEditorModeTab.ENTRIES
            }
        }
    }

    fun switchTo(doc: StPresetDocument) {
        selectedId = doc.id
        working = doc
        editingIndex = null
        modeTab = if (StPresetQuickControlAnalyzer.analyze(doc).hasQuickControls) {
            StEditorModeTab.QUICK
        } else {
            StEditorModeTab.ENTRIES
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .testTag("st-editor-dialog")
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.st_editor_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("st-editor-close")) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.st_editor_close)
                        )
                    }
                }
                error?.takeIf(String::isNotBlank)?.let {
                    Text(
                        stringResource(R.string.st_editor_error_hint, it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (presets.isEmpty()) {
                    EmptyState(busy = busy, onImport = onImportPreset)
                } else {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PresetChipRow(
                            presets = presets,
                            selectedId = selectedId,
                            activePresetId = activePresetId,
                            busy = busy,
                            onSelect = ::switchTo
                        )
                        ActionRow(
                            working = working,
                            busy = busy,
                            onActivate = { working?.let { onSelectPreset(it.id) } },
                            onRename = { renameTarget = it },
                            onDelete = { deleteTarget = it },
                            onExport = { onExportPreset(it) },
                            onImport = onImportPreset
                        )
                        working?.let { doc ->
                            val summary = remember(doc) { StPresetQuickControlAnalyzer.analyze(doc) }
                            val effectiveTab = if (summary.hasQuickControls) modeTab else StEditorModeTab.ENTRIES
                            if (summary.hasQuickControls) {
                                StEditorModeSwitcher(
                                    selectedTab = effectiveTab,
                                    onSelect = { modeTab = it }
                                )
                            }
                            if (effectiveTab == StEditorModeTab.QUICK) {
                                StPresetQuickControlsTab(
                                    doc = doc,
                                    summary = summary,
                                    busy = busy,
                                    onWorkingChange = { working = it }
                                )
                            } else {
                                val newEntryLabel = stringResource(R.string.st_editor_entry_new_name)
                                EntryList(
                                    doc = doc,
                                    busy = busy,
                                    editingIndex = editingIndex,
                                    onEditIndexChange = { editingIndex = it },
                                    onWorkingChange = { working = it },
                                    onAdd = { working = addEntry(doc, newEntryLabel) },
                                    onMove = { index, down -> working = moveEntry(doc, index, down) },
                                    onRemove = { index ->
                                        working = removeEntry(doc, index)
                                        if (editingIndex == index) editingIndex = null
                                    },
                                    onManageMutexGroups = { showManageMutex = true }
                                )
                                MergeSystemUserSection(doc = doc, onWorkingChange = { working = it })
                                VariableSection(doc = doc, onWorkingChange = { working = it })
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.st_editor_cancel), style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = { showPreview = true },
                        enabled = !busy && working != null,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(38.dp).testTag("st-editor-preview")
                    ) {
                        Text(stringResource(R.string.st_editor_preview), style = MaterialTheme.typography.labelLarge)
                    }
                    Button(
                        onClick = { working?.let { onSavePreset(buildSaved(it)) } },
                        enabled = !busy && working != null && working!!.name.isNotBlank(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.height(38.dp).testTag("st-editor-save")
                    ) {
                        Text(stringResource(R.string.st_editor_save), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        RenamePresetDialog(
            target = target,
            busy = busy,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRenamePreset(target.id, newName)
                renameTarget = null
            }
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!busy) deleteTarget = null },
            title = { Text(stringResource(R.string.st_editor_delete_title)) },
            text = { Text(stringResource(R.string.st_editor_delete_message, target.name)) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        deleteTarget = null
                        onDeletePreset(target.id)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("st-editor-delete-confirm")
                ) {
                    Text(stringResource(R.string.st_editor_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.st_editor_cancel))
                }
            }
        )
    }
    if (showPreview) {
        working?.let { doc ->
            StPresetPreviewDialog(document = doc, onDismiss = { showPreview = false })
        }
    }
    if (showManageMutex) {
        working?.let { doc ->
            StPresetCustomMutexDialog(
                doc = doc,
                busy = busy,
                onDismiss = { showManageMutex = false },
                onWorkingChange = { working = it }
            )
        }
    }
}

private fun addEntry(doc: StPresetDocument, newNameLabel: String): StPresetDocument {
    val stamp = System.currentTimeMillis()
    val entry = StPresetEntry(
        identifier = "custom-$stamp",
        name = newNameLabel,
        role = "system",
        enabled = true,
        content = "",
        order = doc.entries.size
    )
    return doc.copy(entries = doc.entries + entry)
}

private fun moveEntry(doc: StPresetDocument, index: Int, down: Boolean): StPresetDocument {
    val list = doc.entries.toMutableList()
    val target = if (down) index + 1 else index - 1
    if (target !in list.indices) return doc
    val tmp = list[index]
    list[index] = list[target]
    list[target] = tmp
    return doc.copy(entries = list)
}

private fun removeEntry(doc: StPresetDocument, index: Int): StPresetDocument {
    val list = doc.entries.toMutableList()
    if (index in list.indices) list.removeAt(index)
    return doc.copy(entries = list)
}

private fun buildSaved(doc: StPresetDocument): StPresetDocument {
    val entries = doc.entries.mapIndexed { i, entry -> entry.copy(order = i) }
    val overrides = doc.variableOverrides
        .mapValues { it.value.trim() }
        .filterValues { it.isNotEmpty() }
    return doc.copy(name = doc.name.trim(), entries = entries, variableOverrides = overrides)
}
