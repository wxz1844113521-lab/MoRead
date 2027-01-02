package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import com.mozhi.reader.ai.stpreset.StSetVarDefault
import com.mozhi.reader.feature.illustrationv2.FoldSection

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
    val listState = rememberLazyListState()
    val selectedIndex = presets.indexOfFirst { it.id == selectedId }
    LaunchedEffect(selectedIndex, presets.size) {
        if (selectedIndex >= 0) listState.animateScrollToItem(selectedIndex)
    }
    LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(presets, key = { it.id }) { doc ->
            FilterChip(
                selected = doc.id == selectedId,
                enabled = !busy,
                onClick = { onSelect(doc) },
                label = {
                    Text(
                        if (doc.id == activePresetId) "● " + doc.name else doc.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.widthIn(max = 190.dp).testTag("st-editor-preset-${doc.id}")
            )
        }
    }
}

@Composable
internal fun ActionRow(
    working: StPresetDocument?,
    isActive: Boolean = false,
    busy: Boolean,
    onActivate: () -> Unit,
    onRename: (StPresetDocument) -> Unit,
    onDelete: (StPresetDocument) -> Unit,
    onExport: (StPresetDocument) -> Unit,
    onImport: () -> Unit
) {
    var menu by remember(working?.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onImport,
            enabled = !busy,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.testTag("st-editor-import")
        ) { Text(stringResource(R.string.i18n_cleanup_import), style = MaterialTheme.typography.labelMedium) }
        Spacer(Modifier.weight(1f))
        FilledTonalButton(
            onClick = onActivate,
            enabled = !busy && working != null && !isActive,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.height(34.dp).testTag("st-editor-activate")
        ) {
            Text(
                stringResource(if (isActive) R.string.v142_st_editor_active_badge else R.string.st_editor_activate),
                style = MaterialTheme.typography.labelMedium
            )
        }
        Box {
            IconButton(
                onClick = { menu = true },
                enabled = !busy && working != null,
                modifier = Modifier.size(34.dp).testTag("st-editor-more")
            ) {
                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.i18n_cleanup_preset_actions),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.st_editor_export)) },
                    onClick = { menu = false; working?.let(onExport) },
                    modifier = Modifier.testTag("st-editor-export")
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.st_editor_rename)) },
                    onClick = { menu = false; working?.let(onRename) },
                    modifier = Modifier.testTag("st-editor-rename")
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.st_editor_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; working?.let(onDelete) },
                    modifier = Modifier.testTag("st-editor-delete")
                )
            }
        }
    }
}

@Composable
internal fun MergeSystemUserSection(
    doc: StPresetDocument,
    onWorkingChange: (StPresetDocument) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.v132_st_editor_merge_system_user),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                stringResource(R.string.v132_st_editor_merge_system_user_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = doc.mergeSystemUser,
            onCheckedChange = { onWorkingChange(doc.copy(mergeSystemUser = it)) },
            modifier = Modifier.testTag("st-editor-merge-system-user")
        )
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
    FoldSection(
        title = stringResource(R.string.st_editor_vars_title),
        summary = if (vars.isEmpty()) stringResource(R.string.st_editor_vars_empty) else stringResource(R.string.i18n_cleanup_variables_count, vars.size),
        bordered = false,
        testTag = "st-editor-vars-section"
    ) {
        if (vars.isEmpty()) {
            Text(
                stringResource(R.string.st_editor_vars_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
}

@Composable
internal fun VariableRow(
    def: StSetVarDefault,
    override: String?,
    onOverride: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(def.key, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            Text(
                stringResource(R.string.st_editor_var_source, def.entryName),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
        Text(
            stringResource(R.string.st_editor_var_default, def.value.ifBlank { stringResource(R.string.st_editor_var_unset) }),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = override.orEmpty(),
            onValueChange = onOverride,
            enabled = true,
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            placeholder = { Text(stringResource(R.string.st_editor_var_hint), style = MaterialTheme.typography.bodySmall) },
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp).testTag("st-editor-var-${def.key}")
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