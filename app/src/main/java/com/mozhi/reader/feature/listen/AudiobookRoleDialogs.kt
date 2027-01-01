package com.mozhi.reader.feature.listen

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.VoiceChoice
import com.mozhi.reader.ui.components.VoiceChoiceDialog
import com.mozhi.reader.ui.theme.MoReadTokens
import java.io.File

@Composable
internal fun RoleEditDialog(
    role: AudiobookRoleEntity,
    voices: List<TtsVoiceEntity>,
    systemVoices: List<SystemTtsVoiceInfo>,
    isWorking: Boolean,
    statusMessage: String?,
    voiceSuggestion: AudiobookRoleEntity?,
    onRefresh: () -> Unit,
    onAssignVoice: (AudiobookRoleEntity) -> Unit,
    onSuggestionConsumed: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (AudiobookRoleEntity) -> Unit
) {
    var name by remember(role.id) { mutableStateOf(role.name) }
    var aliases by remember(role.id) { mutableStateOf(role.aliases) }
    var gender by remember(role.id) { mutableStateOf(role.gender) }
    var engine by remember(role.id) { mutableStateOf(role.engine) }
    var voiceId by remember(role.id) { mutableStateOf(role.voiceId) }
    var voiceMenu by remember { mutableStateOf(false) }
    LaunchedEffect(voiceSuggestion?.id, voiceSuggestion?.engine, voiceSuggestion?.voiceId) {
        val suggestion = voiceSuggestion ?: return@LaunchedEffect
        if (suggestion.id == role.id) {
            engine = suggestion.engine
            voiceId = suggestion.voiceId
            onSuggestionConsumed()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.theater_role_edit_title), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text(stringResource(R.string.theater_role_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    aliases,
                    { aliases = it },
                    label = { Text(stringResource(R.string.theater_role_aliases)) },
                    supportingText = { Text(stringResource(R.string.theater_role_aliases_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
                AudiobookHint(stringResource(R.string.theater_role_gender))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "MALE" to stringResource(R.string.theater_role_gender_male),
                        "FEMALE" to stringResource(R.string.theater_role_gender_female),
                        "UNSPECIFIED" to stringResource(R.string.theater_role_gender_unset)
                    )
                        .forEach { (value, label) ->
                            FilterChip(
                                selected = gender == value,
                                onClick = { gender = value },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                }
                AudiobookHint(stringResource(R.string.theater_role_engine))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = engine == AudiobookEngine.SYSTEM.name,
                        onClick = { if (engine != AudiobookEngine.SYSTEM.name) voiceId = ""; engine = AudiobookEngine.SYSTEM.name },
                        label = { Text(stringResource(R.string.theater_role_engine_system), style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = engine == AudiobookEngine.AI.name,
                        onClick = { if (engine != AudiobookEngine.AI.name) voiceId = ""; engine = AudiobookEngine.AI.name },
                        label = { Text(stringResource(R.string.theater_role_engine_ai), style = MaterialTheme.typography.labelMedium) }
                    )
                }
                MoReadRow(
                    title = stringResource(R.string.theater_role_voice),
                    subtitle = if (engine == AudiobookEngine.SYSTEM.name)
                        systemVoices.firstOrNull { it.id == voiceId }?.name ?: SystemTtsVoiceInfo.decode(voiceId)?.second
                            ?: stringResource(R.string.theater_role_voice_follow_local)
                    else voices.firstOrNull { it.voiceId == voiceId }?.displayName ?: voiceId.ifBlank {
                        stringResource(R.string.theater_role_voice_default)
                    },
                    onClick = { voiceMenu = true }
                )
                OutlinedButton(
                    onClick = {
                        onAssignVoice(
                            role.copy(
                                name = name.trim().ifBlank { role.name },
                                aliases = aliases.trim(),
                                gender = gender,
                                engine = engine,
                                voiceId = voiceId
                            )
                        )
                    },
                    enabled = !isWorking,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MoReadTokens.CapsuleShape
                ) {
                    AudiobookSmallIcon(Icons.Outlined.AutoAwesome, null)
                    Spacer(Modifier.size(6.dp))
                    Text(
                        stringResource(
                            if (isWorking) R.string.theater_role_ai_pick_working
                            else R.string.theater_role_ai_pick
                        )
                    )
                }
                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (engine == AudiobookEngine.SYSTEM.name) Button(onClick = onRefresh) {
                    Text(stringResource(R.string.theater_role_refresh_local))
                }
                if (voiceMenu) VoiceChoiceDialog(
                    title = stringResource(R.string.theater_role_choose_voice_title),
                    choices = listOf(VoiceChoice("", stringResource(R.string.theater_role_voice_default))) +
                        if (engine == AudiobookEngine.SYSTEM.name)
                            systemVoices.map { VoiceChoice(it.id, it.name, it.description) }
                        else voices.map { VoiceChoice(it.voiceId, it.displayName, it.tags) }.distinctBy { it.id },
                    selectedId = voiceId,
                    onSelect = { voiceId = it; voiceMenu = false },
                    onDismiss = { voiceMenu = false }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    role.copy(
                        name = name.trim().ifBlank { role.name },
                        aliases = aliases.trim(),
                        gender = gender,
                        engine = engine,
                        voiceId = voiceId
                    )
                )
            }) { Text(stringResource(R.string.theater_common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.theater_common_cancel)) } }
    )
}

@Composable
internal fun PlayGeneratedPreview(path: String?, onConsumed: () -> Unit) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val voiceEffects = remember { com.mozhi.reader.core.speech.VoiceAudioEffectBinder() }
    LaunchedEffect(path) {
        if (!path.isNullOrBlank() && File(path).isFile) {
            voiceEffects.release()
            player?.runCatching { stop() }
            player?.runCatching { release() }
            player = MediaPlayer.create(context, Uri.fromFile(File(path)))?.apply {
                val session = audioSessionId
                voiceEffects.attach(session)
                setOnCompletionListener { completed ->
                    voiceEffects.release(session)
                    completed.release()
                    if (player === completed) player = null
                }
                setOnErrorListener { failed, _, _ ->
                    voiceEffects.release(session)
                    failed.release()
                    if (player === failed) player = null
                    true
                }
                start()
            }
            onConsumed()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            voiceEffects.release()
            player?.runCatching { stop() }
            player?.runCatching { release() }
            player = null
        }
    }
}
