package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot

internal fun LoreEntry.matchesWorldbookFilter(
    query: String,
    filter: String,
    worldbookName: String = "",
    worldbookEnabled: Boolean = true
): Boolean {
    val statusMatch = when (filter) {
        "enabled" -> enabled && worldbookEnabled
        "disabled" -> !enabled || !worldbookEnabled
        "constant" -> isConstant
        "triggered" -> !isConstant
        else -> true
    }
    if (!statusMatch) return false
    if (query.isEmpty()) return true
    return title.contains(query, ignoreCase = true) ||
        content.contains(query, ignoreCase = true) ||
        keys.any { it.contains(query, ignoreCase = true) } ||
        secondaryKeys.any { it.contains(query, ignoreCase = true) } ||
        worldbookName.contains(query, ignoreCase = true)
}

/** SillyTavern-style blue (constant) / green (keyword-triggered) quick-toggle pill. */
@Composable
internal fun WorldbookLightBadge(
    isConstant: Boolean,
    dimmed: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (isConstant) WorldbookBlueLightColor else WorldbookGreenLightColor
    val label = stringResource(if (isConstant) R.string.worldbook_light_blue else R.string.worldbook_light_green)
    val toggleCd = stringResource(R.string.worldbook_light_toggle_cd)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = if (dimmed) 0.08f else 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = if (dimmed) 0.22f else 0.42f)),
        modifier = modifier
            .alpha(if (dimmed) 0.65f else 1f)
            .semantics { contentDescription = toggleCd }
            .clickable(enabled = !busy, onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(Modifier.size(7.dp).background(accent, CircleShape))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun WorldbookGroupSection(
    worldbook: LoreWorldbook,
    allGroupEntries: List<LoreEntry>,
    visibleEntries: List<LoreEntry>,
    expanded: Boolean,
    busy: Boolean,
    tagPrefix: String,
    onToggleExpand: () -> Unit,
    onToggleWorldbook: (Boolean) -> Unit,
    onAddEntry: () -> Unit,
    onToggleAllEntries: (Boolean) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    entryRow: @Composable (entry: LoreEntry, groupEnabled: Boolean) -> Unit
) {
    var menuOpen by remember(worldbook.id) { mutableStateOf(false) }
    val enabledCount = allGroupEntries.count { it.enabled }
    val constantCount = allGroupEntries.count { it.isConstant }
    val triggeredCount = allGroupEntries.size - constantCount
    val summary = if (worldbook.enabled) {
        stringResource(
            R.string.worldbook_group_summary,
            enabledCount,
            allGroupEntries.size,
            constantCount,
            triggeredCount
        )
    } else {
        stringResource(R.string.worldbook_group_disabled_summary, allGroupEntries.size)
    }

    MoReadSection(tone = SemanticSlot.KNOWLEDGE) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
                .testTag("$tagPrefix-worldbook-header-${worldbook.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = stringResource(R.string.worldbook_expand_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .alpha(if (worldbook.enabled) 1f else 0.65f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = worldbook.name.ifBlank { stringResource(R.string.worldbook_unnamed) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = worldbook.enabled,
                onCheckedChange = onToggleWorldbook,
                enabled = !busy,
                modifier = Modifier.testTag("$tagPrefix-worldbook-enabled-${worldbook.id}")
            )
            Box {
                IconButton(
                    enabled = !busy,
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp).testTag("$tagPrefix-worldbook-more-${worldbook.id}")
                ) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.worldbook_more_actions),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.worldbook_add_entry)) },
                        enabled = !busy,
                        onClick = { menuOpen = false; onAddEntry() },
                        modifier = Modifier.testTag("$tagPrefix-worldbook-add-${worldbook.id}")
                    )
                    if (allGroupEntries.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.worldbook_enable_all_entries)) },
                            enabled = !busy,
                            onClick = { menuOpen = false; onToggleAllEntries(true) },
                            modifier = Modifier.testTag("$tagPrefix-worldbook-enable-all-${worldbook.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.worldbook_disable_all_entries)) },
                            enabled = !busy,
                            onClick = { menuOpen = false; onToggleAllEntries(false) },
                            modifier = Modifier.testTag("$tagPrefix-worldbook-disable-all-${worldbook.id}")
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.worldbook_rename)) },
                        enabled = !busy,
                        onClick = { menuOpen = false; onRename() },
                        modifier = Modifier.testTag("$tagPrefix-worldbook-rename-${worldbook.id}")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.worldbook_delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        enabled = !busy,
                        onClick = { menuOpen = false; onDelete() },
                        modifier = Modifier.testTag("$tagPrefix-worldbook-delete-${worldbook.id}")
                    )
                }
            }
        }
        if (expanded) {
            if (visibleEntries.isEmpty()) {
                MoReadRowDivider()
                MoReadBlock {
                    Text(
                        text = stringResource(R.string.worldbook_empty_group),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = onAddEntry,
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            stringResource(R.string.worldbook_add_entry),
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            } else {
                visibleEntries.forEach { entry ->
                    MoReadRowDivider()
                    entryRow(entry, worldbook.enabled)
                }
            }
        }
    }
}

@Composable
internal fun WorldbookNameDialog(
    title: String,
    initialName: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val valid = name.trim().isNotEmpty()
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(0.9f),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.worldbook_name_label)) },
                    modifier = Modifier.fillMaxWidth().testTag("worldbook-name-input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    TextButton(enabled = !busy, onClick = onDismiss) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    TextButton(
                        enabled = !busy && valid,
                        onClick = { onConfirm(name.trim()) },
                        modifier = Modifier.testTag("worldbook-name-confirm")
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorldbookDeleteDialog(
    worldbook: LoreWorldbook,
    entryCount: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.worldbook_delete_title)) },
        text = {
            Text(
                stringResource(
                    R.string.worldbook_delete_message,
                    worldbook.name.ifBlank { stringResource(R.string.worldbook_unnamed) },
                    entryCount
                )
            )
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = onConfirm,
                modifier = Modifier.testTag("worldbook-delete-confirm")
            ) {
                Text(stringResource(R.string.visual_lore_delete_confirm))
            }
        }
    )
}
