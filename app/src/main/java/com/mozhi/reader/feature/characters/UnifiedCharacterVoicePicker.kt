package com.mozhi.reader.feature.characters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.io.File

/** Bottom sheet for picking a character's AI or local system voice with inline preview. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedVoicePickerSheet(
    currentEngine: String,
    currentVoiceId: String,
    aiVoices: List<TtsVoiceEntity>,
    systemVoices: List<SystemTtsVoiceInfo>,
    onPreview: (engine: String, voiceId: String) -> Unit,
    onSelect: (engine: String, voiceId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var engine by remember(currentEngine) { mutableStateOf(currentEngine) }
    var query by remember { mutableStateOf("") }
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("unified-voice-picker-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.sw_detail_voice_pick_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onSelect(engine, ""); onDismiss() }) {
                    Text(stringResource(R.string.sw_detail_voice_clear))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = engine == AudiobookEngine.AI.name,
                    onClick = { engine = AudiobookEngine.AI.name },
                    label = { Text(stringResource(R.string.sw_detail_voice_engine_ai)) }
                )
                FilterChip(
                    selected = engine == AudiobookEngine.SYSTEM.name,
                    onClick = { engine = AudiobookEngine.SYSTEM.name },
                    label = { Text(stringResource(R.string.sw_detail_voice_engine_system)) }
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                placeholder = { Text(stringResource(R.string.sw_detail_voice_search)) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            val rows = remember(engine, query, aiVoices, systemVoices) {
                val q = query.trim().lowercase()
                if (engine == AudiobookEngine.AI.name) {
                    aiVoices.distinctBy { it.voiceId }.map {
                        Triple(it.voiceId, it.displayName, it.tags)
                    }
                } else {
                    systemVoices.map { Triple(it.id, it.name, it.description) }
                }.filter { (id, name, desc) ->
                    q.isEmpty() || name.lowercase().contains(q) || desc.lowercase().contains(q) || id.lowercase().contains(q)
                }
            }
            if (rows.isEmpty()) {
                Text(
                    stringResource(R.string.sw_detail_voice_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(rows, key = { it.first }) { (id, label, desc) ->
                        val selected = engine == currentEngine && id == currentVoiceId
                        Surface(
                            onClick = { onSelect(engine, id); onDismiss() },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (desc.isNotBlank()) {
                                        Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                IconButton(onClick = { onPreview(engine, id) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.VolumeUp, stringResource(R.string.sw_char_preview_voice), Modifier.size(18.dp))
                                }
                                if (selected) {
                                    Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.sw_detail_voice_saved_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(4.dp))
        }
    }
}

/** Gallery picker dialog for attaching an existing book illustration as a character reference. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReferenceGalleryPickerDialog(
    gallery: List<IllustrationEntity>,
    selectedTokens: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sw_detail_ref_from_gallery)) },
        text = {
            if (gallery.isEmpty()) {
                Text(stringResource(R.string.sw_detail_ref_gallery_empty), style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            gallery.filter { it.imagePath.isNotBlank() && File(it.imagePath).isFile }.take(36).forEach { art ->
                                val token = art.id.toString()
                                val selected = token in selectedTokens
                                Surface(
                                    onClick = { onPick(token); onDismiss() },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        if (selected) 2.dp else 1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                    )
                                ) {
                                    AsyncImage(
                                        model = File(art.imagePath),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sw_action_close)) }
        }
    )
}

@Composable
fun ReferenceFullPreviewDialog(imagePath: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = File(imagePath),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                Icon(Icons.Outlined.Close, stringResource(R.string.sw_action_close), tint = Color.White)
            }
        }
    }
}

@Composable
fun CharacterPackExportDialog(jsonText: String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sw_export_dialog_title)) },
        text = {
            OutlinedTextField(
                value = jsonText,
                onValueChange = {},
                readOnly = true,
                minLines = 6,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { TextButton(onClick = onCopy) { Text(stringResource(R.string.sw_action_copy)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sw_action_close)) } }
    )
}

@Composable
fun CharacterPackImportDialog(onImport: (String) -> Unit, onDismiss: () -> Unit) {
    var payload by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sw_import_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sw_import_dialog_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = payload,
                    onValueChange = { payload = it },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = payload.isNotBlank(), onClick = { onImport(payload); onDismiss() }) {
                Text(stringResource(R.string.sw_action_import))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sw_action_cancel)) } }
    )
}
