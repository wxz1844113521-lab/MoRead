package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetQuickControlApplier
import com.mozhi.reader.ai.stpreset.StQuickVarControl

/** 手动归组弹窗：查看/删除自定义互斥组，或勾选 2 条以上词条新建自定义互斥组。 */
@Composable
internal fun StPresetCustomMutexDialog(
    doc: StPresetDocument,
    busy: Boolean,
    onDismiss: () -> Unit,
    onWorkingChange: (StPresetDocument) -> Unit
) {
    var groupName by remember(doc.id) { mutableStateOf("") }
    var selectedIds by remember(doc.id) { mutableStateOf<Set<String>>(emptySet()) }
    val trimmedName = groupName.trim()
    val canCreate = !busy && trimmedName.isNotEmpty() && selectedIds.size >= 2

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 620.dp)
                .testTag("st-custom-mutex-dialog")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.st_quick_manage_mutex_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(enabled = !busy, onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.st_editor_close)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.st_quick_manage_mutex_existing),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (doc.customMutexGroups.isEmpty()) {
                        Text(
                            text = stringResource(R.string.st_quick_manage_mutex_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        doc.customMutexGroups.forEach { group ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = group.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.st_quick_manage_mutex_group_count,
                                            group.entryIdentifiers.size
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    enabled = !busy,
                                    onClick = {
                                        onWorkingChange(
                                            StPresetQuickControlApplier.deleteCustomMutexGroup(doc, group.id)
                                        )
                                    },
                                    modifier = Modifier.size(34.dp).testTag("st-custom-mutex-delete-${group.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.st_quick_manage_mutex_delete_desc),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                    Text(
                        text = stringResource(R.string.st_quick_manage_mutex_create_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        enabled = !busy,
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        label = { Text(stringResource(R.string.st_quick_manage_mutex_name_label)) },
                        placeholder = { Text(stringResource(R.string.st_quick_manage_mutex_name_hint)) },
                        modifier = Modifier.fillMaxWidth().testTag("st-custom-mutex-name-input")
                    )
                    Text(
                        text = stringResource(R.string.st_quick_manage_mutex_pick_hint, selectedIds.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    doc.entries.forEach { entry ->
                        val checked = entry.identifier in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) {
                                    selectedIds = if (checked) selectedIds - entry.identifier
                                    else selectedIds + entry.identifier
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !busy,
                                onCheckedChange = { isChecked ->
                                    selectedIds = if (isChecked) selectedIds + entry.identifier
                                    else selectedIds - entry.identifier
                                }
                            )
                            Text(
                                text = displayName(entry),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(enabled = !busy, onClick = onDismiss) {
                        Text(stringResource(R.string.st_editor_cancel))
                    }
                    Button(
                        enabled = canCreate,
                        onClick = {
                            val ordered = doc.entries.map { it.identifier }.filter { it in selectedIds }
                            onWorkingChange(
                                StPresetQuickControlApplier.addCustomMutexGroup(doc, trimmedName, ordered)
                            )
                            groupName = ""
                            selectedIds = emptySet()
                        },
                        modifier = Modifier.testTag("st-custom-mutex-create-confirm")
                    ) {
                        Text(stringResource(R.string.st_quick_manage_mutex_create_confirm))
                    }
                }
            }
        }
    }
}

/** 存为常用搭配命名弹窗。 */
@Composable
internal fun SaveStSnapshotDialog(
    initialName: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = name.trim()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.st_quick_snapshot_save_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                enabled = !busy,
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                label = { Text(stringResource(R.string.st_quick_snapshot_save_label)) },
                placeholder = { Text(stringResource(R.string.st_quick_snapshot_save_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("st-quick-snapshot-name-input")
            )
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.st_editor_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) },
                modifier = Modifier.testTag("st-quick-snapshot-save-confirm")
            ) {
                Text(stringResource(R.string.st_quick_snapshot_save_confirm))
            }
        }
    )
}

/** 轻量单行修改短文本变量弹窗（候选值不足 2 个时使用）。 */
@Composable
internal fun EditQuickVarDialog(
    control: StQuickVarControl,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(control.key, control.currentValue) { mutableStateOf(control.currentValue) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.st_quick_var_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = control.key,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    enabled = !busy,
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    label = { Text(stringResource(R.string.st_quick_var_edit_label)) },
                    modifier = Modifier.fillMaxWidth().testTag("st-quick-var-edit-input")
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.st_editor_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = { onConfirm(text.trim()) },
                modifier = Modifier.testTag("st-quick-var-edit-confirm")
            ) {
                Text(stringResource(R.string.st_quick_var_edit_confirm))
            }
        }
    )
}
