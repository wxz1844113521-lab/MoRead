package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import com.mozhi.reader.ai.director.DirectorPreset

/**
 * 单图 / 选段导演分组：沿用第四轮的单选列表 + `⋮` 菜单样式，只补充分组说明。
 */
@Composable
internal fun DirectorPresetCard(
    directorName: String,
    presets: List<DirectorPreset>,
    activePresetId: String?,
    followModelType: Boolean,
    busy: Boolean,
    onFollowModel: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onEditPreset: (DirectorPreset) -> Unit,
    onDuplicatePreset: (DirectorPreset) -> Unit,
    onDeletePreset: (DirectorPreset) -> Unit,
    onHideBuiltInPreset: ((DirectorPreset) -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                stringResource(R.string.dual_director_single_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.dual_director_single_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(
                    R.string.director_preset_current,
                    directorName.ifBlank { stringResource(R.string.director_preset_none) }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("director-preset-current")
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.director_preset_follow), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Switch(
                checked = followModelType,
                onCheckedChange = onFollowModel,
                enabled = !busy,
                modifier = Modifier.testTag("director-follow")
            )
        }
        presets.forEach { preset ->
            val selected = !followModelType && activePresetId == preset.id
            var presetMenu by remember(preset.id) { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().testTag("director-preset-${preset.id}")
                    .clickable(enabled = !busy) { onSelectPreset(preset.id) }
                    .padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onSelectPreset(preset.id) },
                    enabled = !busy,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    preset.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                Box {
                    IconButton(
                        enabled = !busy,
                        onClick = { presetMenu = true },
                        modifier = Modifier.size(36.dp).testTag("director-preset-more-${preset.id}")
                    ) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.i18n_cleanup_preset_actions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.i18n_cleanup_edit_preset)) },
                            onClick = { presetMenu = false; onEditPreset(preset) },
                            modifier = Modifier.testTag("director-preset-edit-${preset.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.i18n_cleanup_duplicate_as_preset)) },
                            onClick = { presetMenu = false; onDuplicatePreset(preset) },
                            modifier = Modifier.testTag("director-preset-duplicate-${preset.id}")
                        )
                        val canHideBuiltIn = preset.builtIn && onHideBuiltInPreset != null && presets.size > 1
                        val menuLabel = when {
                            canHideBuiltIn -> R.string.v1398_director_hide_builtin
                            preset.builtIn && presets.size <= 1 -> R.string.v1398_director_keep_at_least_one
                            preset.builtIn -> R.string.i18n_cleanup_builtin_preset_cannot_delete
                            else -> R.string.i18n_cleanup_delete_preset
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(menuLabel),
                                    color = if (preset.builtIn && !canHideBuiltIn) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.error
                                )
                            },
                            enabled = !preset.builtIn || canHideBuiltIn,
                            onClick = {
                                presetMenu = false
                                if (canHideBuiltIn) onHideBuiltInPreset?.invoke(preset)
                                else onDeletePreset(preset)
                            },
                            modifier = Modifier.testTag("director-preset-delete-${preset.id}")
                        )
                    }
                }
            }
        }
    }
}