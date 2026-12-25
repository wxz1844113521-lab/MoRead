package com.mozhi.reader.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustration.vision.effectivePixelSize
import com.mozhi.reader.feature.illustrationv2.center.CenterBanner
import com.mozhi.reader.feature.illustrationv2.center.StylePresetEditorSheet
import com.mozhi.reader.feature.illustrationv2.center.stylePixelSizeDisplay
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import com.mozhi.reader.feature.illustrationv2.center.stylePresetPromptPreview
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot
import java.util.UUID

/** 全局「画风预设」子页：只管理跨书默认画风，本书覆盖留在本书设置里。 */
@Composable
internal fun GlobalStylePresetPageContent(
    styles: StylePresetState,
    busy: Boolean,
    notice: String?,
    noticeIsError: Boolean,
    onSelectGlobal: (String?) -> Unit,
    onSavePreset: (StylePreset) -> Unit,
    onDuplicatePreset: (StylePreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onRestoreDefaults: () -> Unit,
    capabilities: ImageCapabilities? = null,
    hasStyleRefs: Boolean = false
) {
    var editing by remember { mutableStateOf<StylePreset?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<StylePreset?>(null) }
    val activeId = styles.globalStyleId
    val active = styles.presets.firstOrNull { it.id == activeId }
    val canEdit = !busy

    Column(
        modifier = Modifier.fillMaxWidth().testTag("image-gen-style-page-content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        notice?.takeIf(String::isNotBlank)?.let { message ->
            CenterBanner(message, error = noticeIsError)
        }
        MoReadSection(
            title = stringResource(R.string.v134_style_section_title),
            icon = Icons.Outlined.Palette,
            tone = SemanticSlot.KNOWLEDGE,
            footer = stringResource(R.string.v134_style_page_desc)
        ) {
            MoReadRow(
                icon = Icons.Outlined.Add,
                title = stringResource(R.string.v134_style_new),
                onClick = if (canEdit) {
                    {
                        editingIsNew = true
                        editing = StylePreset(id = "custom-${UUID.randomUUID()}", name = "", builtIn = false)
                    }
                } else null,
                modifier = Modifier.testTag("global-style-new")
            )
            if (active == null) {
                MoReadRowDivider()
                MoReadBlock {
                    Text(
                        stringResource(R.string.v134_style_none_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("global-style-none-hint")
                    )
                }
            }
            styles.presets.forEach { preset ->
                key(preset.id) {
                    MoReadRowDivider()
                    GlobalStyleRow(
                        preset = preset,
                        selected = preset.id == activeId,
                        canEdit = canEdit,
                        onSelect = { onSelectGlobal(preset.id) },
                        onEdit = {
                            editingIsNew = false
                            editing = preset
                        },
                        onDuplicate = { onDuplicatePreset(preset) },
                        onDelete = { pendingDelete = preset }
                    )
                }
            }
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.Restore,
                title = stringResource(R.string.style_preset_restore_defaults),
                onClick = if (canEdit) onRestoreDefaults else null,
                modifier = Modifier.testTag("global-style-restore-defaults")
            )
        }
    }

    editing?.let { preset ->
        StylePresetEditorSheet(
            initial = preset,
            isNew = editingIsNew,
            busy = busy,
            failed = noticeIsError && notice != null,
            currentDefaults = null,
            capabilities = capabilities,
            hasStyleRefs = hasStyleRefs,
            onDismiss = { if (!busy) editing = null },
            onSave = { updated ->
                onSavePreset(updated)
                editing = null
            }
        )
    }
    pendingDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingDelete = null },
            title = { Text(stringResource(R.string.style_preset_delete_confirm_title)) },
            text = { Text(stringResource(R.string.style_preset_delete_confirm_message, stylePresetName(preset))) },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }, enabled = !busy) {
                    Text(stringResource(R.string.style_preset_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        pendingDelete = null
                        onDeletePreset(preset.id)
                    },
                    modifier = Modifier.testTag("global-style-delete-confirm")
                ) { Text(stringResource(R.string.style_preset_delete), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

@Composable
private fun GlobalStyleRow(
    preset: StylePreset,
    selected: Boolean,
    canEdit: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val displayName = stylePresetName(preset)
    val promptPreview = stylePresetPromptPreview(preset)
    val sizeText = stylePixelSizeDisplay(preset.effectivePixelSize())
        ?: stringResource(R.string.style_preset_size_follow)
    var menu by remember(preset.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth()
            .testTag("global-style-row-${preset.id}")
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
                    displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (selected) {
                    Text(
                        stringResource(R.string.v134_style_selected_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp).testTag("global-style-selected-${preset.id}")
                    )
                }
            }
            if (promptPreview.isNotBlank()) {
                Text(
                    promptPreview,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp).testTag("global-style-prompt-${preset.id}")
                )
            }
            Text(
                sizeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
        Box {
            IconButton(
                enabled = canEdit,
                onClick = { menu = true },
                modifier = Modifier.size(36.dp).testTag("global-style-more-${preset.id}")
            ) {
                Icon(
                    Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.style_preset_action_more),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.style_preset_action_edit)) },
                    onClick = { menu = false; onEdit() },
                    modifier = Modifier.testTag("global-style-edit-${preset.id}")
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.style_preset_action_duplicate)) },
                    onClick = { menu = false; onDuplicate() },
                    modifier = Modifier.testTag("global-style-duplicate-${preset.id}")
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.style_preset_action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    onClick = { menu = false; onDelete() },
                    modifier = Modifier.testTag("global-style-delete-${preset.id}")
                )
            }
        }
    }
}