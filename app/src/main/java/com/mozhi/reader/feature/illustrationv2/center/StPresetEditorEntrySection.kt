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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
    onRemove: (Int) -> Unit,
    onManageMutexGroups: (() -> Unit)? = null
) {
    val enabledCount = doc.entries.count { it.enabled && it.content.isNotBlank() }
    val totalChars = doc.entries.filter { it.enabled }.sumOf { it.content.length }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                stringResource(R.string.st_editor_entries_summary, enabledCount, doc.entries.size, totalChars),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onManageMutexGroups != null && doc.entries.size >= 2) {
                TextButton(
                    onClick = onManageMutexGroups,
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp).testTag("st-editor-manage-mutex")
                ) {
                    Text(
                        stringResource(R.string.st_quick_manage_mutex_action),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            FilledTonalButton(
                onClick = onAdd,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(32.dp).testTag("st-editor-add-entry")
            ) {
                Text("＋ " + stringResource(R.string.st_editor_add_entry), style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(
            stringResource(R.string.v132_st_editor_entries_estimate, totalChars, (totalChars + 1) / 2),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("st-editor-entries-estimate")
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        doc.entries.forEachIndexed { index, entry ->
            EntryRow(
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
            if (index < doc.entries.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f))
            }
        }
    }
}

/** 去掉酒馆条目里的注释符、分隔线、Markdown 标题与 XML 标签，只留可读的一句话预览。 */
internal fun cleanPreview(raw: String, limit: Int = 96): String {
    val markerOnly = Regex("^[=\\-*_~#\\s]+$")
    val leadingComment = Regex("^(?:/{1,2}\\*+|//+|\\*+/+|\\*+)\\s*")
    val inlineComment = Regex("/{1,2}\\*+|\\*+/+")
    val separatorRun = Regex("[=~_#]{3,}|-{3,}|\\*{3,}")
    val cleaned = raw.lineSequence()
        .map { it.trim() }
        .map { it.replace(Regex("^#{1,6}\\s*"), "") }
        .map { it.replace(leadingComment, "") }
        .map { it.replace(inlineComment, " ") }
        .map { it.replace(separatorRun, " ") }
        .map { it.replace(Regex("</?[a-zA-Z][^>]*>"), "") }
        .map { it.trim() }
        .filter { it.isNotEmpty() && !markerOnly.matches(it) }
        .joinToString(" ")
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (cleaned.length <= limit) cleaned else cleaned.take(limit).trimEnd() + "…"
}

@Composable
internal fun EntryRow(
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
    var menu by remember(entry.identifier, index) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth()
            .testTag("st-editor-entry-${entry.identifier.ifBlank { index.toString() }}")
            .padding(vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${index + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(20.dp)
            )
            Text(
                displayName(entry),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (entry.enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            RoleBadge(entry.role)
            Switch(
                checked = entry.enabled,
                onCheckedChange = onToggle,
                enabled = !busy,
                modifier = Modifier.testTag("st-editor-entry-toggle-$index")
            )
        }
        if (expanded) {
            Column(Modifier.padding(start = 20.dp, top = 2.dp, bottom = 6.dp)) {
                EntryEditorPanel(entry = entry, busy = busy, onApply = onApply, onCollapse = { onExpandedChange(false) })
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp)) {
                val preview = cleanPreview(entry.content)
                Text(
                    preview.ifBlank { stringResource(R.string.i18n_cleanup_empty_entry_placeholder) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (entry.content.isNotBlank()) {
                    Text(
                        stringResource(R.string.st_editor_entry_chars, entry.content.length),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Box {
                    IconButton(
                        enabled = !busy,
                        onClick = { menu = true },
                        modifier = Modifier.size(32.dp).testTag("st-editor-entry-more-$index")
                    ) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.i18n_cleanup_entry_actions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.st_editor_entry_edit)) },
                            onClick = { menu = false; onExpandedChange(true) },
                            modifier = Modifier.testTag("st-editor-entry-edit-$index")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.st_editor_entry_up)) },
                            enabled = canMoveUp,
                            onClick = { menu = false; onMoveUp() },
                            modifier = Modifier.testTag("st-editor-entry-up-$index")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.st_editor_entry_down)) },
                            enabled = canMoveDown,
                            onClick = { menu = false; onMoveDown() },
                            modifier = Modifier.testTag("st-editor-entry-down-$index")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.st_editor_entry_delete), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDelete() },
                            modifier = Modifier.testTag("st-editor-entry-delete-$index")
                        )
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
            shape = RoundedCornerShape(10.dp),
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
            shape = RoundedCornerShape(10.dp),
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
    Surface(shape = RoundedCornerShape(6.dp), color = color.copy(alpha = 0.14f)) {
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