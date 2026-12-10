package com.mozhi.reader.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot

@Composable
internal fun ImagePresetSection(
    activeName: String,
    presetCount: Int,
    onOpen: () -> Unit,
    onCreate: () -> Unit
) {
    MoReadSection(
        title = stringResource(R.string.image_api_section_presets),
        icon = Icons.Outlined.Bookmarks,
        tone = SemanticSlot.KNOWLEDGE
    ) {
        MoReadBlock {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onOpen, modifier = Modifier.testTag("image-preset-picker-open")) {
                    Text(stringResource(R.string.image_preset_picker_title), fontWeight = FontWeight.Medium)
                    Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                TextButton(onClick = onCreate) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.image_preset_create))
                }
            }
            if (presetCount == 0) {
                Text(
                    stringResource(R.string.image_preset_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    stringResource(R.string.image_preset_picker_active_summary, activeName, presetCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("image-preset-active-summary")
                )
            }
        }
    }
}

@Composable
internal fun ImagePresetListDialog(
    presets: List<ImageApiPreset>,
    activePresetId: String?,
    providerLabel: @Composable (ImageApiProvider) -> String,
    onActivate: (ImageApiPreset) -> Unit,
    onEdit: (ImageApiPreset) -> Unit,
    onRename: (ImageApiPreset) -> Unit,
    onDelete: (ImageApiPreset) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.image_preset_picker_title)) },
        text = {
            if (presets.isEmpty()) {
                Text(stringResource(R.string.image_preset_picker_empty))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        .testTag("image-preset-picker-list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(presets, key = ImageApiPreset::id) { preset ->
                        val active = preset.id == activePresetId
                        var menuExpanded by remember(preset.id) { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(start = 12.dp, top = 8.dp, end = 6.dp, bottom = 8.dp)
                                .testTag("image-preset-picker-row-${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                Modifier.weight(1f).padding(end = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(preset.name, style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${providerLabel(preset.provider)} · ${preset.profile.model.ifBlank { stringResource(R.string.image_dispatch_default_model) }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (active) {
                                Text(
                                    stringResource(R.string.image_preset_active),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                            } else {
                                TextButton(
                                    onClick = { onActivate(preset) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("image-preset-activate-${preset.id}")
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.image_preset_activate), maxLines = 1)
                                }
                            }
                            TextButton(
                                onClick = { onEdit(preset) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("image-preset-edit-${preset.id}")
                            ) {
                                Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.image_preset_edit), maxLines = 1)
                            }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(36.dp).testTag("image-preset-picker-menu-${preset.id}")
                                ) {
                                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.image_preset_actions, preset.name))
                                }
                                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.image_preset_rename)) },
                                        onClick = { menuExpanded = false; onRename(preset) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.image_preset_delete)) },
                                        onClick = { menuExpanded = false; onDelete(preset) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("image-preset-picker-close")) {
                Text(stringResource(R.string.image_preset_picker_close))
            }
        },
        modifier = Modifier.testTag("image-preset-picker-dialog")
    )
}
