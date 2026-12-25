package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.ui.components.CommittedDrafts
import com.mozhi.reader.ui.components.CommittedTextFieldState
import com.mozhi.reader.ui.components.GeminiVoicePicker
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.committedDraft

@Composable
internal fun ttsProviderLabel(provider: TtsApiProvider): String = when (provider) {
    TtsApiProvider.MINIMAX_CN -> "MiniMax (CN)"
    TtsApiProvider.MINIMAX_INTL -> "MiniMax (Intl)"
    TtsApiProvider.OPENAI_COMPAT -> "OpenAI Compatible"
    TtsApiProvider.GMI_CLOUD -> "GMI Cloud"
    TtsApiProvider.GEMINI -> "Gemini TTS"
    TtsApiProvider.XIAOMI_MIMO -> stringResource(R.string.tts_provider_mimo)
    TtsApiProvider.FISH_AUDIO -> stringResource(R.string.tts_provider_fish)
    TtsApiProvider.ELEVENLABS -> stringResource(R.string.tts_provider_elevenlabs)
}

/** Secondary bottom sheet holding the full cloud TTS connection form so the main page stays serene. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TtsCloudConnectionSheet(
    settings: TtsSettings,
    hasApiKey: Boolean,
    apiKeyInput: String,
    onApiKeyInputChange: (String) -> Unit,
    onSaveApiKey: () -> Unit,
    drafts: CommittedDrafts,
    aiBaseUrlDraft: CommittedTextFieldState,
    aiGroupIdDraft: CommittedTextFieldState,
    aiModelDraft: CommittedTextFieldState,
    aiVoiceIdDraft: CommittedTextFieldState,
    onSelectProvider: (TtsApiProvider) -> Unit,
    onSelectGeminiVoice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val fieldShape = RoundedCornerShape(12.dp)
    var providerExpanded by remember { mutableStateOf(false) }
    var showGeminiPicker by remember { mutableStateOf(false) }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.tts_redesign_cloud_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.tts_redesign_cloud_sheet_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ExposedDropdownMenuBox(
                expanded = providerExpanded,
                onExpandedChange = { providerExpanded = it }
            ) {
                OutlinedTextField(
                    value = ttsProviderLabel(settings.aiProvider),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.tts_redesign_provider_label)) },
                    shape = fieldShape,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerExpanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = providerExpanded,
                    onDismissRequest = { providerExpanded = false }
                ) {
                    TtsApiProvider.entries.forEach { provider ->
                        DropdownMenuItem(
                            text = { Text(ttsProviderLabel(provider)) },
                            onClick = {
                                providerExpanded = false
                                drafts.acceptExternalChanges()
                                onSelectProvider(provider)
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = aiBaseUrlDraft.value,
                onValueChange = aiBaseUrlDraft::edit,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                label = { Text(stringResource(R.string.tts_redesign_base_url_label)) },
                supportingText = {
                    val hint = when (settings.aiProvider) {
                        TtsApiProvider.XIAOMI_MIMO -> stringResource(R.string.tts_mimo_base_url_hint)
                        TtsApiProvider.FISH_AUDIO -> stringResource(R.string.tts_fish_base_url_hint)
                        TtsApiProvider.ELEVENLABS -> stringResource(R.string.tts_elevenlabs_base_url_hint)
                        else -> ""
                    }
                    if (hint.isNotEmpty()) Text(hint)
                },
                shape = fieldShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().committedDraft(aiBaseUrlDraft)
            )

            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = onApiKeyInputChange,
                label = { Text(stringResource(R.string.tts_redesign_api_key_label)) },
                shape = fieldShape,
                visualTransformation = PasswordVisualTransformation(),
                supportingText = {
                    Text(
                        stringResource(
                            if (hasApiKey) R.string.tts_redesign_api_key_saved
                            else R.string.tts_redesign_api_key_unset
                        )
                    )
                },
                singleLine = true,
                trailingIcon = {
                    TextButton(onClick = onSaveApiKey, enabled = apiKeyInput.isNotBlank()) {
                        Text(stringResource(R.string.tts_redesign_save))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (settings.aiProvider == TtsApiProvider.MINIMAX_CN || settings.aiProvider == TtsApiProvider.MINIMAX_INTL) {
                OutlinedTextField(
                    value = aiGroupIdDraft.value,
                    onValueChange = aiGroupIdDraft::edit,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    label = { Text(stringResource(R.string.tts_redesign_group_id_label)) },
                    shape = fieldShape,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().committedDraft(aiGroupIdDraft)
                )
            }

            OutlinedTextField(
                value = aiModelDraft.value,
                onValueChange = aiModelDraft::edit,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                label = { Text(stringResource(R.string.tts_redesign_model_label)) },
                supportingText = {
                    val hint = when (settings.aiProvider) {
                        TtsApiProvider.FISH_AUDIO -> stringResource(R.string.tts_fish_model_hint)
                        TtsApiProvider.XIAOMI_MIMO -> stringResource(R.string.tts_mimo_model_hint)
                        TtsApiProvider.ELEVENLABS -> stringResource(R.string.tts_elevenlabs_model_hint)
                        TtsApiProvider.GEMINI -> "gemini-3.8-flash-tts / gemini-3.8-flash-lite-tts"
                        TtsApiProvider.OPENAI_COMPAT -> "gpt-4o-mini-tts / tts-1"
                        TtsApiProvider.GMI_CLOUD -> "minimax-tts-speech-2.8-hd"
                        else -> "speech-2.8-hd / speech-2.8-turbo"
                    }
                    Text(hint)
                },
                shape = fieldShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().committedDraft(aiModelDraft)
            )

            OutlinedTextField(
                value = aiVoiceIdDraft.value,
                onValueChange = aiVoiceIdDraft::edit,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                label = {
                    Text(
                        if (settings.aiIsElevenLabs) stringResource(R.string.tts_elevenlabs_voice_label)
                        else stringResource(R.string.tts_redesign_voice_id_label)
                    )
                },
                supportingText = {
                    val hint = when {
                        settings.aiIsFish -> stringResource(R.string.tts_fish_voice_hint)
                        settings.aiIsMimo -> stringResource(R.string.tts_mimo_voice_hint)
                        settings.aiIsElevenLabs -> stringResource(R.string.tts_elevenlabs_voice_hint)
                        else -> ""
                    }
                    if (hint.isNotEmpty()) Text(hint)
                },
                shape = fieldShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().committedDraft(aiVoiceIdDraft)
            )

            if (settings.aiIsGemini) {
                MoReadSection {
                    MoReadRow(
                        title = stringResource(R.string.tts_redesign_default_voice),
                        subtitle = settings.aiVoiceId.ifBlank { "Sulafat" },
                        onClick = { showGeminiPicker = true }
                    )
                }
            }

            Button(
                onClick = { onSaveApiKey(); onDismiss() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.tts_redesign_done), fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showGeminiPicker) {
        GeminiVoicePicker(
            selected = settings.aiVoiceId,
            onSelect = { voice ->
                showGeminiPicker = false
                drafts.acceptExternalChanges()
                onSelectGeminiVoice(voice)
            },
            onDismiss = { showGeminiPicker = false }
        )
    }
}

/** Secondary bottom sheet holding System TTS engine & language settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TtsSystemEngineSheet(
    state: TtsSettingsUiState,
    systemLanguageTagDraft: CommittedTextFieldState,
    onSelectEngine: (String) -> Unit,
    onRefreshVoices: () -> Unit,
    onDismiss: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val fieldShape = RoundedCornerShape(12.dp)
    var engineExpanded by remember { mutableStateOf(false) }
    val defaultEngineLabel = stringResource(R.string.tts_redesign_system_default_engine)
    val engineLabel = state.systemEngines
        .firstOrNull { it.packageName == state.settings.systemEnginePackage }
        ?.label
        ?: state.settings.systemEnginePackage.ifBlank { defaultEngineLabel }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.tts_redesign_system_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            ExposedDropdownMenuBox(
                expanded = engineExpanded,
                onExpandedChange = { engineExpanded = it }
            ) {
                OutlinedTextField(
                    value = engineLabel,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.tts_redesign_system_engine)) },
                    shape = fieldShape,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = engineExpanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = engineExpanded,
                    onDismissRequest = { engineExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(defaultEngineLabel) },
                        onClick = { engineExpanded = false; onSelectEngine("") }
                    )
                    state.systemEngines.forEach { engine ->
                        DropdownMenuItem(
                            text = { Text(engine.label) },
                            onClick = { engineExpanded = false; onSelectEngine(engine.packageName) }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = systemLanguageTagDraft.value,
                onValueChange = systemLanguageTagDraft::edit,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                label = { Text(stringResource(R.string.tts_redesign_lang_label)) },
                supportingText = { Text(stringResource(R.string.tts_redesign_lang_hint)) },
                shape = fieldShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().committedDraft(systemLanguageTagDraft)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onRefreshVoices,
                    enabled = !state.loadingVoices,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(
                            if (state.loadingVoices) R.string.tts_redesign_refreshing_voices
                            else R.string.tts_redesign_refresh_voices
                        ),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.tts_redesign_done))
                }
            }
        }
    }
}
