package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.mozhi.reader.ai.stpreset.StPresetEntry

@Composable
internal fun EntryList(
    doc: StPresetDocument,
    busy: Boolean,
    editingIndex: Int?,
    onEditIndexChange: (Int?) -> Unit,
    onWorkingChange: (StPresetDocument) -> Unit,
    onAdd: () -> Unit,
    onMove: (Int, Boolean) -> Unit,
    onRemove: (Int) -> Unit
) {
    val enabledCount = doc.entries.count { it.enabled && it.content.isNotBlank() }
    val totalChars = doc.entries.filter { it.enabled }.sumOf { it.content.length }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.st_editor_entries_summary, enabledCount, doc.entries.size, totalChars),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onAdd,
                enabled = !busy,
                modifier = Modifier.testTag("st-editor-add-entry")
            ) {
                Text(stringResource(R.string.st_editor_add_entry))
            }
        }
        doc.entries.forEachIndexed { index, entry ->
            EntryCard(
                entry = entry,
                index = index,
                canMoveUp = index > 0,
                canMoveDown = index < doc.entries.lastIndex,
                busy = busy,
                expanded = editingIndex == index,
                onExpandedChange = { onEditIndexChange(if (it) index else null) },
                onToggle = { enabled ->
                    val list = doc.entries.toMutableList()
                    list[index] = entry.copy(enabled = enabled)
                    onWorkingChange(doc.copy(entries = list))
                },
                onMoveUp = { onMove(index, false) },
                onMoveDown = { onMove(index, true) },
                onDelete = { onRemove(index) },
                onApply = { updated ->
                    val list = doc.entries.toMutableList()
                    if (index in list.indices) list[index] = updated
                    onWorkingChange(doc.copy(entries = list))
                    onEditIndexChange(null)
                }
            )
        }
    }
}

@Composable
internal fun EntryCard(
    entry: StPresetEntry,
    index: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    busy: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onApply: (StPresetEntry) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("st-editor-entry-${entry.identifier.ifBlank { index.toString() }}")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                RoleBadge(entry.role)
                Column(Modifier.weight(1f)) {
                    Text(
                        displayName(entry),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        entry.identifier,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = entry.enabled,
                    onCheckedChange = onToggle,
                    enabled = !busy,
                    modifier = Modifier.testTag("st-editor-entry-toggle-$index")
                )
            }
            if (expanded) {
                EntryEditorPanel(entry = entry, busy = busy, onApply = onApply, onCollapse = { onExpandedChange(false) })
            } else {
                Text(
                    entry.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.st_editor_entry_chars, entry.content.length),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onMoveUp,
                        enabled = !busy && canMoveUp,
                        modifier = Modifier.testTag("st-editor-entry-up-$index")
                    ) {
                        Text(stringResource(R.string.st_editor_entry_up))
                    }
                    TextButton(
                        onClick = onMoveDown,
                        enabled = !busy && canMoveDown,
                        modifier = Modifier.testTag("st-editor-entry-down-$index")
                    ) {
                        Text(stringResource(R.string.st_editor_entry_down))
                    }
                    TextButton(onClick = { onExpandedChange(true) }, enabled = !busy) {
                        Text(stringResource(R.string.st_editor_entry_edit))
                    }
                    TextButton(
                        onClick = onDelete,
                        enabled = !busy,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.testTag("st-editor-entry-delete-$index")
                    ) {
                        Text(stringResource(R.string.st_editor_entry_delete))
                    }
                }
            }
        }
    }
}

@Composable
internal fun EntryEditorPanel(
    entry: StPresetEntry,
    busy: Boolean,
    onApply: (StPresetEntry) -> Unit,
    onCollapse: () -> Unit
) {
    var name by remember(entry.identifier) { mutableStateOf(entry.name) }
    var content by remember(entry.identifier) { mutableStateOf(entry.content) }
    var role by remember(entry.identifier) { mutableStateOf(entry.role) }
    var enabled by remember(entry.identifier) { mutableStateOf(entry.enabled) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(R.string.st_editor_entry_name)) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("system", "user", "assistant").forEach { option ->
                FilterChip(
                    selected = roleKey(role) == option,
                    enabled = !busy,
                    onClick = { role = option },
                    label = { Text(stringResource(roleLabel(option))) }
                )
            }
        }
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            enabled = !busy,
            minLines = 4,
            label = { Text(stringResource(R.string.st_editor_entry_content)) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = enabled,
                onCheckedChange = { enabled = it },
                enabled = !busy
            )
            Text(stringResource(R.string.st_editor_entry_enabled), style = MaterialTheme.typography.bodyMedium)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCollapse) {
                Text(stringResource(R.string.st_editor_entry_collapse))
            }
            TextButton(
                enabled = !busy,
                onClick = {
                    onApply(
                        entry.copy(
                            name = name.trim(),
                            content = content,
                            role = roleKey(role),
                            enabled = enabled
                        )
                    )
                }
            ) {
                Text(stringResource(R.string.st_editor_done))
            }
        }
    }
}

@Composable
internal fun RoleBadge(role: String) {
    val scheme = MaterialTheme.colorScheme
    val color = when (roleKey(role)) {
        "user" -> scheme.primary
        "assistant" -> scheme.tertiary
        else -> scheme.secondary
    }
    Surface(shape = RoundedCornerShape(6.dp), color = color.copy(alpha = 0.18f)) {
        Text(
            stringResource(roleLabel(role)),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

internal fun displayName(entry: StPresetEntry): String = entry.name.ifBlank { entry.identifier }

internal fun roleKey(role: String): String = role.trim().lowercase()

internal fun roleLabel(role: String): Int = when (roleKey(role)) {
    "user" -> R.string.st_editor_role_user
    "assistant" -> R.string.st_editor_role_assistant
    else -> R.string.st_editor_role_system
}
