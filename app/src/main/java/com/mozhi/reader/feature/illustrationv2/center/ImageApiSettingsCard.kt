package com.mozhi.reader.feature.illustrationv2.center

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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.mozhi.reader.ai.media.analyzeRotationCompatibility
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.LinkedDirectorModes
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel

/**
 * Redesigned two-level paper-ink「生图接口方案」view:
 * Level 1 = clean vertical preset cards with active badge, edit button, and duplicate/delete menu.
 * Level 2 = [ImageApiSchemeEditor] cohesive single-page form + sticky bottom Test/Save bar.
 */
@Composable
internal fun ApiSettingsCard(
    state: ImageGenSettingsUiState,
    viewModel: ImageGenSettingsViewModel,
    stylePresets: List<StylePreset> = emptyList(),
    stPresets: List<StPresetDocument> = emptyList(),
    onShowMessage: ((String) -> Unit)? = null
) {
    var editingPresetId by remember { mutableStateOf<String?>(null) }
    var showProviderChooser by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ImageApiPreset?>(null) }

    val editingPreset = editingPresetId?.let { id -> state.presets.firstOrNull { it.id == id } }
    if (editingPreset != null) {
        ImageApiSchemeEditor(
            preset = editingPreset,
            state = state,
            viewModel = viewModel,
            stylePresets = stylePresets,
            stPresets = stPresets,
            onBack = { editingPresetId = null }
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("scheme-list-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.v133_image_gen_section_scheme),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            FilledTonalIconButton(
                onClick = { showProviderChooser = true },
                modifier = Modifier.testTag("center-settings-new-preset")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.v134_settings_new_scheme))
            }
        }

        if (state.presets.size >= 2) {
            MultiSchemeRotationCard(state = state, viewModel = viewModel)
        }

        if (state.presets.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.multiprovider_center_no_presets),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            state.presets.forEach { preset ->
                val isActive = preset.id == state.settings.activePresetId
                val providerLabel = stringResource(providerNameRes(preset.provider))
                val sizeLabel = preset.profile.size.ifBlank { preset.profile.aspectRatio }
                val keyCount = state.keyCountsByPresetId[preset.id] ?: 0
                val keyBadge = if (keyCount > 1) stringResource(R.string.v1398_keypool_count_badge, keyCount) else ""
                val meta = listOf(providerLabel, preset.profile.model, sizeLabel, keyBadge)
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                val linkSummary = buildLinkedSummary(preset, stylePresets, stPresets)
                var menuOpen by remember(preset.id) { mutableStateOf(false) }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = if (isActive) 1.5.dp else 1.dp,
                        color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.applyPreset(preset.id)
                            onShowMessage?.invoke(preset.name)
                        }
                        .testTag("center-preset-${preset.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isActive) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("center-preset-active-badge-${preset.id}")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.v1398_scheme_in_use),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (linkSummary.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.v1398_scheme_link_summary, linkSummary),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("center-preset-link-${preset.id}")
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                if (!isActive) viewModel.applyPreset(preset.id)
                                editingPresetId = preset.id
                            },
                            modifier = Modifier.size(38.dp).testTag("center-preset-edit-${preset.id}")
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.v1398_scheme_edit_desc), modifier = Modifier.size(18.dp))
                        }
                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.size(38.dp).testTag("center-preset-more-${preset.id}")
                            ) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.v1398_scheme_duplicate)) },
                                    onClick = { menuOpen = false; viewModel.duplicatePreset(preset.id) },
                                    modifier = Modifier.testTag("center-preset-duplicate-${preset.id}")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.v1398_scheme_delete), color = MaterialTheme.colorScheme.error) },
                                    onClick = { menuOpen = false; pendingDelete = preset },
                                    modifier = Modifier.testTag("center-preset-delete-${preset.id}")
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProviderChooser) {
        ProviderChooserDialog(
            presets = state.presets,
            onDismiss = { showProviderChooser = false },
            onPick = { chosen, suggestedName ->
                showProviderChooser = false
                viewModel.newPreset(chosen, suggestedName)
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.v1398_scheme_delete_title)) },
            text = { Text(stringResource(R.string.v1398_scheme_delete_msg, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = { pendingDelete = null; viewModel.deletePreset(target.id) },
                    modifier = Modifier.testTag("center-preset-delete-confirm")
                ) {
                    Text(stringResource(R.string.v1398_scheme_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    ModelCatalogDialog(state, viewModel)
}

@Composable
private fun buildLinkedSummary(
    preset: ImageApiPreset,
    styles: List<StylePreset>,
    stPresets: List<StPresetDocument>
): String {
    val parts = buildList {
        preset.profile.linkedStylePresetId?.let { id ->
            styles.firstOrNull { it.id == id }?.let { add(stylePresetName(it)) }
        }
        when {
            preset.profile.linkedDirectorMode == LinkedDirectorModes.BUILTIN ->
                add(stringResource(R.string.v139_recipe_mode_builtin))
            preset.profile.linkedDirectorMode == LinkedDirectorModes.ST && preset.profile.linkedStPresetId != null ->
                stPresets.firstOrNull { it.id == preset.profile.linkedStPresetId }?.let { add(it.name) }
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun MultiSchemeRotationCard(
    state: ImageGenSettingsUiState,
    viewModel: ImageGenSettingsViewModel
) {
    val dispatch = state.dispatchSettings
    val selectedIds = dispatch.presetIds
    val compat = remember(state.settings, state.presets, dispatch) {
        analyzeRotationCompatibility(state.settings, state.presets, dispatch)
    }
    val subtitle = when {
        !dispatch.enabled -> stringResource(R.string.v1398_rotation_subtitle_off)
        compat.compatibleCount >= 2 && compat.incompatibleCount > 0 ->
            stringResource(R.string.v1398_rotation_parallel_with_incompat, compat.compatibleCount, compat.incompatibleCount)
        compat.compatibleCount >= 2 && compat.sfwOnlyCount > 0 ->
            stringResource(R.string.v1398_rotation_parallel_with_sfw, compat.compatibleCount, compat.sfwOnlyCount)
        compat.compatibleCount >= 2 ->
            stringResource(R.string.v1398_rotation_parallel_active, compat.compatibleCount)
        selectedIds.size >= 2 && compat.incompatibleCount > 0 ->
            stringResource(R.string.v1398_rotation_parallel_incompat_only)
        else -> stringResource(R.string.v1398_rotation_subtitle_need_more)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (dispatch.enabled) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (dispatch.enabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth().testTag("scheme-rotation-card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.SyncAlt,
                    contentDescription = null,
                    tint = if (dispatch.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.v1398_rotation_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = dispatch.enabled,
                    onCheckedChange = { viewModel.setDispatchEnabled(it) },
                    modifier = Modifier.testTag("scheme-rotation-switch")
                )
            }
            if (dispatch.enabled) {
                Text(
                    text = stringResource(R.string.v1398_rotation_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    state.presets.forEach { preset ->
                        val checked = preset.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.toggleDispatchPreset(preset.id) }
                                .padding(vertical = 2.dp)
                                .testTag("scheme-rotation-preset-${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { viewModel.toggleDispatchPreset(preset.id) },
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (preset.profile.sfwOnly) {
                                Text(
                                    text = "SFW",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
