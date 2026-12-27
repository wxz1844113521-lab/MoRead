package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.mozhi.reader.ai.stpreset.StPresetQuickControlApplier
import com.mozhi.reader.ai.stpreset.StQuickControlSummary
import com.mozhi.reader.ai.stpreset.StQuickMutexGroup
import com.mozhi.reader.ai.stpreset.StQuickVarControl
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.theme.SemanticSlot

internal sealed interface QuickPickerState {
    data object Snapshot : QuickPickerState
    data class Mutex(val group: StQuickMutexGroup) : QuickPickerState
    data class NumberVar(val control: StQuickVarControl) : QuickPickerState
    data class ChoiceVar(val control: StQuickVarControl) : QuickPickerState
}

@Composable
internal fun SnapshotSection(
    summary: StQuickControlSummary,
    busy: Boolean,
    onOpenPicker: () -> Unit,
    onSaveSnapshot: () -> Unit,
    onDeleteMatched: () -> Unit
) {
    var menuOpen by remember(summary.matchedSnapshotId, summary.snapshots.size) { mutableStateOf(false) }
    val currentValue = when {
        summary.matchedSnapshot != null -> summary.matchedSnapshot!!.name
        summary.snapshots.isEmpty() -> stringResource(R.string.st_quick_snapshot_empty)
        else -> stringResource(R.string.st_quick_snapshot_custom)
    }
    MoReadSection(
        title = stringResource(R.string.st_quick_snapshot_section_title),
        tone = SemanticSlot.KNOWLEDGE,
        modifier = Modifier.testTag("st-quick-snapshot-section")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("st-quick-snapshot-row")
                .clickable(enabled = !busy) {
                    if (summary.snapshots.isNotEmpty()) onOpenPicker() else onSaveSnapshot()
                }
                .defaultMinSize(minHeight = 48.dp)
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.st_quick_snapshot_row_title),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = currentValue,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            if (summary.snapshots.isNotEmpty()) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box {
                IconButton(
                    enabled = !busy,
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(34.dp).testTag("st-quick-snapshot-menu")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.st_quick_snapshot_actions_desc),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.st_quick_snapshot_save_action)) },
                        onClick = { menuOpen = false; onSaveSnapshot() },
                        modifier = Modifier.testTag("st-quick-snapshot-save")
                    )
                    if (summary.matchedSnapshotId != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.st_quick_snapshot_delete_action),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = { menuOpen = false; onDeleteMatched() },
                            modifier = Modifier.testTag("st-quick-snapshot-delete")
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuickValueRow(
    title: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 156.dp).padding(end = 4.dp)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun QuickSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
internal fun AdvancedVariableRow(
    control: StQuickVarControl,
    override: String?,
    onOverride: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var defaultExpanded by remember(control.key) { mutableStateOf(false) }
    val defaultPreview = control.defaultValue.ifBlank { stringResource(R.string.st_editor_var_unset) }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("st-quick-advanced-var-${control.key}"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = control.key,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (control.entryName.isNotBlank()) {
            Text(
                text = stringResource(R.string.st_editor_var_source, control.entryName),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = stringResource(R.string.st_editor_var_default, defaultPreview),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = if (defaultExpanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { defaultExpanded = !defaultExpanded }
                .testTag("st-quick-advanced-default-${control.key}")
        )
        OutlinedTextField(
            value = override.orEmpty(),
            onValueChange = onOverride,
            enabled = true,
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            placeholder = { Text(stringResource(R.string.st_editor_var_hint), style = MaterialTheme.typography.bodySmall) },
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp).testTag("st-editor-var-${control.key}")
        )
    }
}

@Composable
internal fun QuickPickerHost(
    picker: QuickPickerState?,
    doc: StPresetDocument,
    summary: StQuickControlSummary,
    onDismiss: () -> Unit,
    onApplyDoc: (StPresetDocument) -> Unit,
    onManualInputChoice: ((StQuickVarControl) -> Unit)? = null
) {
    when (picker) {
        null -> Unit
        QuickPickerState.Snapshot -> {
            if (summary.snapshots.isEmpty()) return
            val options = summary.snapshots.mapIndexed { idx, snap ->
                MoReadWheelOption(
                    value = idx,
                    label = snap.name,
                    subtitle = stringResource(
                        R.string.st_quick_snapshot_summary_entries,
                        snap.enabledEntryIds.size,
                        snap.variableOverrides.size
                    )
                )
            }
            val selectedIdx = summary.snapshots.indexOfFirst { it.id == summary.matchedSnapshotId }.coerceAtLeast(0)
            MoReadWheelPickerSheet(
                title = stringResource(R.string.st_quick_snapshot_picker_title),
                options = options,
                selectedValue = selectedIdx,
                hint = stringResource(R.string.st_quick_snapshot_picker_hint),
                onDismiss = onDismiss,
                onConfirm = { idx ->
                    val chosen = summary.snapshots.getOrNull(idx) ?: return@MoReadWheelPickerSheet
                    onApplyDoc(StPresetQuickControlApplier.applySnapshot(doc, chosen.id))
                }
            )
        }
        is QuickPickerState.Mutex -> {
            val group = picker.group
            val options = group.options.mapIndexed { idx, opt ->
                MoReadWheelOption(
                    value = idx,
                    label = opt.label,
                    subtitle = stringResource(R.string.st_quick_mutex_option_slots, opt.entryIdentifiers.size)
                )
            }
            val selectedIdx = group.options.indexOfFirst { it.id == group.selectedOptionId }.coerceAtLeast(0)
            MoReadWheelPickerSheet(
                title = group.label,
                options = options,
                selectedValue = selectedIdx,
                hint = stringResource(R.string.st_quick_mutex_picker_hint),
                onDismiss = onDismiss,
                onConfirm = { idx ->
                    val chosen = group.options.getOrNull(idx) ?: return@MoReadWheelPickerSheet
                    onApplyDoc(StPresetQuickControlApplier.selectMutexOption(doc, group.id, chosen.id))
                }
            )
        }
        is QuickPickerState.NumberVar -> {
            val control = picker.control
            val range = control.suggestedRange ?: 0..12
            val current = control.numberValue ?: range.first
            val options = range.map { n -> MoReadWheelOption(value = n, label = n.toString()) }
            MoReadWheelPickerSheet(
                title = control.key,
                options = options,
                selectedValue = current.coerceIn(range.first, range.last),
                hint = stringResource(
                    R.string.st_quick_var_number_picker_hint,
                    control.defaultValue.ifBlank { current.toString() }
                ),
                onDismiss = onDismiss,
                onConfirm = { chosen ->
                    onApplyDoc(StPresetQuickControlApplier.setVariableValue(doc, control.key, chosen.toString()))
                }
            )
        }
        is QuickPickerState.ChoiceVar -> {
            val control = picker.control
            val options = control.choiceOptions.mapIndexed { idx, label -> MoReadWheelOption(value = idx, label = label) }
            val selectedIdx = control.choiceOptions.indexOfFirst { it == control.currentValue }.coerceAtLeast(0)
            MoReadWheelPickerSheet(
                title = control.key,
                options = options,
                selectedValue = selectedIdx,
                hint = stringResource(R.string.st_quick_var_choice_picker_hint),
                secondaryActionLabel = onManualInputChoice?.let { stringResource(R.string.st_quick_var_manual_input) },
                onSecondaryAction = onManualInputChoice?.let { openManual ->
                    {
                        onDismiss()
                        openManual(control)
                    }
                },
                onDismiss = onDismiss,
                onConfirm = { idx ->
                    val chosen = control.choiceOptions.getOrNull(idx) ?: return@MoReadWheelPickerSheet
                    onApplyDoc(StPresetQuickControlApplier.setVariableValue(doc, control.key, chosen))
                }
            )
        }
    }
}
