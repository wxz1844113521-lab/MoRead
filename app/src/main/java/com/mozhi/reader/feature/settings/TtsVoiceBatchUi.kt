package com.mozhi.reader.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.VoiceArchetype
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

/** Pure helper: invert selected IDs against the currently visible filtered list. */
internal fun invertVoiceSelection(visibleIds: Set<Long>, currentSelection: Set<Long>): Set<Long> =
    (currentSelection - visibleIds) + (visibleIds - currentSelection)

/** Pure helper: decide whether batch pin action should pin or unpin based on current selection. */
internal fun batchShouldPin(pinnedStates: List<Boolean>): Boolean = pinnedStates.any { !it }

/** Multi-select top bar showing selected count, Select All, Invert, and Done actions. */
@Composable
internal fun VoiceBatchTopBar(
    selectedCount: Int,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.tts_voice_selected_count, selectedCount),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onSelectAll) {
            Text(stringResource(R.string.tts_voice_select_all), maxLines = 1)
        }
        TextButton(onClick = onInvert) {
            Text(stringResource(R.string.tts_voice_invert_selection), maxLines = 1)
        }
        TextButton(onClick = onDone) {
            Text(
                stringResource(R.string.tts_voice_manage_done),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/** Floating paper-ink bottom action bar for batch categorize, pin/unpin, and delete. */
@Composable
internal fun VoiceBatchBottomBar(
    selectedCount: Int,
    willPin: Boolean,
    onCategorize: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = selectedCount > 0
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCategorize, enabled = enabled, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Label, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.tts_voice_batch_category), maxLines = 1)
            }
            TextButton(onClick = onTogglePin, enabled = enabled, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PushPin, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(
                    stringResource(if (willPin) R.string.tts_voice_batch_pin else R.string.tts_voice_batch_unpin),
                    maxLines = 1
                )
            }
            TextButton(onClick = onDelete, enabled = enabled, modifier = Modifier.weight(1f)) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = null,
                    tint = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    stringResource(R.string.tts_voice_batch_delete),
                    color = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun VoiceBatchDeleteDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.tts_voice_batch_delete_title, count)) },
        text = { Text(stringResource(R.string.tts_voice_batch_delete_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.tts_voice_batch_delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun VoiceBatchArchetypePicker(
    onDismiss: () -> Unit,
    onConfirm: (VoiceArchetype?) -> Unit
) {
    val all = VoiceArchetype.entries
    val options = buildList {
        add(MoReadWheelOption(-1, stringResource(R.string.theater_voice_archetype_unset)))
        all.forEachIndexed { idx, arch ->
            add(MoReadWheelOption(idx, voiceArchetypeLabel(arch)))
        }
    }
    MoReadWheelPickerSheet(
        title = stringResource(R.string.theater_voice_archetype_picker_title),
        options = options,
        selectedValue = 0,
        onDismiss = onDismiss,
        onConfirm = { picked ->
            onDismiss()
            onConfirm(all.getOrNull(picked))
        }
    )
}
