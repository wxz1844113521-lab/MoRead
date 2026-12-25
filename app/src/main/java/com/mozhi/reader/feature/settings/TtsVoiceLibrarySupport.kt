package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.ui.components.FrostedSurface
import com.mozhi.reader.ui.theme.MoReadTokens
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Composable
internal fun EmptyVoiceLibrary(onImportPresets: () -> Unit, onCreate: () -> Unit) {
    FrostedSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.RecordVoiceOver,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.tts_voice_empty_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.tts_voice_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImportPresets, shape = MoReadTokens.CapsuleShape) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.tts_voice_empty_import_minimax), style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(onClick = onCreate, shape = MoReadTokens.CapsuleShape) {
                    Text(stringResource(R.string.tts_voice_empty_add_manual), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun VoiceJsonDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    readOnly: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (!readOnly) text = it },
                readOnly = readOnly,
                minLines = 8,
                modifier = Modifier.fillMaxWidth().height(280.dp)
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.tts_voice_json_close)) } }
    )
}

@Serializable
private data class VoiceJsonItem(
    val voiceId: String,
    val displayName: String,
    val tags: String = "",
    val gender: String = "UNSPECIFIED",
    val providerHint: String = "",
    val extraJson: String = "",
    val pinned: Boolean = false,
    val sortOrder: Int = 0
)

internal object VoiceJson {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val serializer = ListSerializer(VoiceJsonItem.serializer())

    fun encode(voices: List<TtsVoiceEntity>): String = json.encodeToString(
        serializer,
        voices.map {
            VoiceJsonItem(
                it.voiceId,
                it.displayName,
                it.tags,
                it.gender,
                it.providerHint,
                it.extraJson,
                it.pinned,
                it.sortOrder
            )
        }
    )

    fun decode(raw: String): List<TtsVoiceEntity> = json.decodeFromString(serializer, raw).map {
        TtsVoiceEntity(
            voiceId = it.voiceId,
            displayName = it.displayName,
            tags = it.tags,
            gender = it.gender,
            providerHint = it.providerHint,
            extraJson = it.extraJson,
            pinned = it.pinned,
            sortOrder = it.sortOrder
        )
    }
}
