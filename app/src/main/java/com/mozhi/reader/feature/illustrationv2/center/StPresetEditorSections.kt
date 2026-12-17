package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import com.mozhi.reader.ai.stpreset.StSetVarDefault

@Composable
internal fun EmptyState(busy: Boolean, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            stringResource(R.string.st_editor_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            stringResource(R.string.st_editor_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = onImport,
            enabled = !busy,
            modifier = Modifier.testTag("st-editor-import")
        ) {
            Text(stringResource(R.string.st_editor_import))
        }
    }
}

@Composable
internal fun PresetChipRow(
    presets: List<StPresetDocument>,
    selectedId: String?,
    activePresetId: String?,
    busy: Boolean,
    onSelect: (StPresetDocument) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(presets, key = { it.id }) { doc ->
            val enabledCount = doc.entries.count { it.enabled && it.content.isNotBlank() }
            FilterChip(
                selected = doc.id == selectedId,
                enabled = !busy,
                onClick = { onSelect(doc) },
                label = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.st_editor_preset_count, enabledCount, doc.entries.size),
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (doc.id == activePresetId) {
                            Text(
                                stringResource(R.string.st_editor_active_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("st-editor-preset-${doc.id}")
            )
        }
    }
}

@Composable
internal fun ActionRow(
    working: StPresetDocument?,
    busy: Boolean,
    onActivate: () -> Unit,
    onRename: (StPresetDocument) -> Unit,
    onDelete: (StPresetDocument) -> Unit,
    onExport: (StPresetDocument) -> Unit,
    onImport: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.testTag("st-editor-import")) {
            Text(stringResource(R.string.st_editor_import))
        }
        OutlinedButton(
            onClick = { working?.let(onExport) },
            enabled = !busy && working != null,
            modifier = Modifier.testTag("st-editor-export")
        ) {
            Text(stringResource(R.string.st_editor_export))
        }
        OutlinedButton(onClick = onActivate, enabled = !busy && working != null) {
            Text(stringResource(R.string.st_editor_activate))
        }
        TextButton(onClick = { working?.let(onRename) }, enabled = !busy && working != null) {
            Text(stringResource(R.string.st_editor_rename))
        }
        TextButton(
            onClick = { working?.let(onDelete) },
            enabled = !busy && working != null,
            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            )
        ) {
            Text(stringResource(R.string.st_editor_delete))
        }
    }
}

@Composable
internal fun VariableSection(
    doc: StPresetDocument,
    onWorkingChange: (StPresetDocument) -> Unit
) {
    val vars = remember(doc.entries, doc.variableOverrides) {
        StPresetTemplateEngine.collectSetVars(doc)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.st_editor_vars_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (vars.isEmpty()) {
            Text(
                stringResource(R.string.st_editor_vars_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            vars.forEach { def ->
                VariableRow(
                    def = def,
                    override = doc.variableOverrides[def.key],
                    onOverride = { value ->
                        val map = doc.variableOverrides.toMutableMap()
                        if (value.isBlank()) map.remove(def.key) else map[def.key] = value.trim()
                        onWorkingChange(doc.copy(variableOverrides = map))
                    }
                )
            }
        }
    }
}

@Composable
internal fun VariableRow(
    def: StSetVarDefault,
    override: String?,
    onOverride: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(def.key, style = MaterialTheme.typography.labelMedium)
        Text(
            stringResource(R.string.st_editor_var_default, def.value.ifBlank { stringResource(R.string.st_editor_var_unset) }),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.st_editor_var_source, def.entryName),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.tertiary
        )
        OutlinedTextField(
            value = override.orEmpty(),
            onValueChange = onOverride,
            enabled = true,
            singleLine = true,
            label = { Text(stringResource(R.string.st_editor_var_hint)) },
            modifier = Modifier.fillMaxWidth().testTag("st-editor-var-${def.key}")
        )
    }
}

@Composable
internal fun RenamePresetDialog(
    target: StPresetDocument,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(target.id) { mutableStateOf(target.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.st_editor_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                enabled = !busy,
                singleLine = true,
                label = { Text(stringResource(R.string.st_editor_rename_field)) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = !busy && name.isNotBlank(),
                onClick = { onConfirm(name.trim()) }
            ) {
                Text(stringResource(R.string.st_editor_rename_confirm))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.st_editor_cancel))
            }
        }
    )
}
