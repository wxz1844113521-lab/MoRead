package com.mozhi.reader.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot

/** Two-segment switcher inside the global director & ST template settings subpage. */
enum class DirectorSettingsTab { SINGLE, MULTI_ST }

/** Compact paper-ink segmented pill for switching between Single-shot Director and Multi-shot ST. */
@Composable
fun DirectorSegmentedSwitcher(
    selectedTab: DirectorSettingsTab,
    onSelect: (DirectorSettingsTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("director-segmented-switcher")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            SegmentedTabPill(
                label = stringResource(R.string.v144_director_tab_single),
                isSelected = selectedTab == DirectorSettingsTab.SINGLE,
                tag = "director-tab-single",
                onClick = { onSelect(DirectorSettingsTab.SINGLE) },
                modifier = Modifier.weight(1f)
            )
            SegmentedTabPill(
                label = stringResource(R.string.v144_director_tab_st),
                isSelected = selectedTab == DirectorSettingsTab.MULTI_ST,
                tag = "director-tab-st",
                onClick = { onSelect(DirectorSettingsTab.MULTI_ST) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SegmentedTabPill(
    label: String,
    isSelected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        } else null,
        tonalElevation = if (isSelected) 1.dp else 0.dp,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .semantics { selected = isSelected }
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Flat paper-ink radio list for ST multi-image templates: matches the Single-shot Director tab
 * directly instead of nesting behind a secondary manager card.
 */
@Composable
internal fun GlobalStPresetFlatSection(
    presets: List<StPresetDocument>,
    activeId: String?,
    busy: Boolean,
    onSelect: (String?) -> Unit,
    onEditEntries: (StPresetDocument) -> Unit,
    onRename: (StPresetDocument) -> Unit,
    onExport: (StPresetDocument) -> Unit,
    onDelete: (StPresetDocument) -> Unit,
    onQuickSwitchSnapshot: ((StPresetDocument) -> Unit)? = null
) {
    val canEdit = !busy
    MoReadSection(
        tone = SemanticSlot.KNOWLEDGE,
        footer = stringResource(R.string.dual_director_st_desc),
        modifier = Modifier.testTag("global-director-st-section")
    ) {
        // Fallback row: disable ST template and use built-in chapter planning.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("global-st-disable-row")
                .clickable(enabled = canEdit) { onSelect(null) }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = activeId == null,
                enabled = canEdit,
                onClick = { onSelect(null) },
                modifier = Modifier.size(34.dp)
            )
            Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                Text(
                    text = stringResource(R.string.v144_st_disable_row_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (activeId == null) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.v144_st_disable_row_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (presets.isEmpty()) {
            MoReadRowDivider()
            MoReadBlock {
                Text(
                    text = stringResource(R.string.v144_st_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("global-st-empty-hint")
                )
            }
        } else {
            presets.forEach { doc ->
                key(doc.id) {
                    MoReadRowDivider()
                    GlobalStPresetRow(
                        document = doc,
                        selected = doc.id == activeId,
                        canEdit = canEdit,
                        onSelect = { onSelect(doc.id) },
                        onEditEntries = { onEditEntries(doc) },
                        onQuickSwitchSnapshot = onQuickSwitchSnapshot?.let { switch -> { switch(doc) } },
                        onRename = { onRename(doc) },
                        onExport = { onExport(doc) },
                        onDelete = { onDelete(doc) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GlobalStPresetRow(
    document: StPresetDocument,
    selected: Boolean,
    canEdit: Boolean,
    onSelect: () -> Unit,
    onEditEntries: () -> Unit,
    onQuickSwitchSnapshot: (() -> Unit)?,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember(document.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("global-st-row-${document.id}")
            .clickable(enabled = canEdit, onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            enabled = canEdit,
            onClick = onSelect,
            modifier = Modifier.size(34.dp)
        )
        Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (selected) {
                    Text(
                        text = stringResource(R.string.v144_st_selected_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp).testTag("global-st-selected-${document.id}")
                    )
                }
            }
            Text(
                text = stringResource(R.string.v144_st_entries_enabled, document.enabledEntries.size, document.entries.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp).testTag("global-st-count-${document.id}")
            )
        }
        Box {
            IconButton(
                enabled = canEdit,
                onClick = { menuOpen = true },
                modifier = Modifier.size(36.dp).testTag("global-st-more-${document.id}")
            ) {
                Icon(
                    Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.i18n_cleanup_preset_actions),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.v144_st_action_edit_entries)) },
                    onClick = { menuOpen = false; onEditEntries() },
                    modifier = Modifier.testTag("global-st-edit-${document.id}")
                )
                if (document.snapshots.isNotEmpty() && onQuickSwitchSnapshot != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.st_quick_menu_switch_snapshot)) },
                        onClick = { menuOpen = false; onQuickSwitchSnapshot() },
                        modifier = Modifier.testTag("global-st-switch-snapshot-${document.id}")
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.v144_st_action_rename)) },
                    onClick = { menuOpen = false; onRename() },
                    modifier = Modifier.testTag("global-st-rename-${document.id}")
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.v144_st_action_export)) },
                    onClick = { menuOpen = false; onExport() },
                    modifier = Modifier.testTag("global-st-export-${document.id}")
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.v144_st_action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    onClick = { menuOpen = false; onDelete() },
                    modifier = Modifier.testTag("global-st-delete-${document.id}")
                )
            }
        }
    }
}

@Composable
internal fun GlobalStRenameDialog(
    target: StPresetDocument,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(target.id) { mutableStateOf(target.name) }
    val trimmed = text.trim()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.v144_st_rename_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                enabled = !busy,
                singleLine = true,
                label = { Text(stringResource(R.string.v144_st_rename_label)) },
                modifier = Modifier.fillMaxWidth().testTag("global-st-rename-input")
            )
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) },
                modifier = Modifier.testTag("global-st-rename-confirm")
            ) {
                Text(stringResource(R.string.v144_st_rename_confirm))
            }
        }
    )
}

@Composable
internal fun GlobalStDeleteDialog(
    target: StPresetDocument,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.v144_st_delete_title)) },
        text = { Text(stringResource(R.string.v144_st_delete_message, target.name)) },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = onConfirm,
                modifier = Modifier.testTag("global-st-delete-confirm")
            ) {
                Text(
                    stringResource(R.string.v144_st_action_delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    )
}
