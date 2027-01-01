package com.mozhi.reader.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.feature.listen.TheaterAmbientSheet
import com.mozhi.reader.feature.listen.TheaterControlViewModel
import com.mozhi.reader.feature.listen.TheaterVoiceEnhancementSheet
import com.mozhi.reader.feature.listen.theaterAmbientSummary
import com.mozhi.reader.feature.listen.voiceEnhancementSummary
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.VoiceChoice
import com.mozhi.reader.ui.components.VoiceChoiceDialog
import com.mozhi.reader.ui.components.rememberCommittedDrafts
import com.mozhi.reader.ui.components.rememberCommittedTextFieldState
import com.mozhi.reader.ui.theme.SemanticSlot
import com.mozhi.reader.ui.theme.sectionDivider
import java.util.Locale

/**
 * Minimalist paper-ink Speech & Reading settings page:
 * 1) Dual-state engine toggle (System TTS / AI TTS) — intentionally NO 3-tier policy.
 * 2) Single clean connection summary row opening a secondary bottom sheet for form fields.
 * 3) Unified single-line Voice & Theater preferences with wheel pickers and inline preview.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsSettingsScreen(
    onBack: () -> Unit,
    onOpenSpeechCache: () -> Unit = {},
    onOpenVoiceLibrary: () -> Unit = {},
    viewModel: TtsSettingsViewModel = hiltViewModel(),
    voiceCountViewModel: TtsVoiceCountViewModel = hiltViewModel(),
    theaterViewModel: TheaterControlViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val voiceCount by voiceCountViewModel.voiceCount.collectAsStateWithLifecycle()
    val theaterSettings by theaterViewModel.settings.collectAsStateWithLifecycle()
    val activeAmbientScene by theaterViewModel.activeAmbientScene.collectAsStateWithLifecycle()
    val ambientStatus by theaterViewModel.ambientStatus.collectAsStateWithLifecycle()
    val settings = state.settings
    val drafts = rememberCommittedDrafts()

    var apiKeyInput by remember { mutableStateOf("") }
    var showCloudSheet by remember { mutableStateOf(false) }
    var showSystemSheet by remember { mutableStateOf(false) }
    var showSystemVoices by remember { mutableStateOf(false) }
    var showAmbientSheet by remember { mutableStateOf(false) }
    var showVoiceToneSheet by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var activeWheel by remember { mutableStateOf<TtsWheelKind?>(null) }

    val systemLanguageTagDraft = rememberCommittedTextFieldState(
        drafts, "systemLanguageTag", settings.systemLanguageTag, trim = true, onCommit = viewModel::setSystemLanguage
    )
    val aiBaseUrlDraft = rememberCommittedTextFieldState(
        drafts, "aiBaseUrl", settings.aiBaseUrl, trim = true, onCommit = viewModel::setAiBaseUrl
    )
    val aiGroupIdDraft = rememberCommittedTextFieldState(
        drafts, "aiGroupId", settings.aiGroupId, trim = true, onCommit = viewModel::setAiGroupId
    )
    val aiModelDraft = rememberCommittedTextFieldState(
        drafts, "aiModel", settings.aiModel, trim = true, onCommit = viewModel::setAiModel
    )
    val aiVoiceIdDraft = rememberCommittedTextFieldState(
        drafts, "aiVoiceId", settings.aiVoiceId, trim = true, onCommit = viewModel::setAiVoice
    )
    val saveGate = rememberDraftSaveGate(drafts, viewModel::flushPendingWrites, viewModel::discardFailedWrites)
    fun commitKey() {
        if (apiKeyInput.isNotBlank()) {
            viewModel.saveApiKey(apiKeyInput)
            apiKeyInput = ""
        }
    }
    fun afterDrafts(action: () -> Unit) { commitKey(); saveGate.run(action = action) }
    fun leaveAfterDrafts(action: () -> Unit) { commitKey(); saveGate.run(navigation = true, action = action) }

    BackHandler { leaveAfterDrafts(onBack) }
    DraftSaveDialogs(saveGate)

    TtsSettingsContent(
        state = state,
        voiceCount = voiceCount,
        theaterSettings = theaterSettings,
        ambientSummary = theaterAmbientSummary(theaterSettings, activeAmbientScene),
        onBack = { leaveAfterDrafts(onBack) },
        onEngineModeChange = { mode -> afterDrafts { viewModel.setEngineMode(mode) } },
        onOpenConnection = {
            if (settings.engineMode == TtsEngineMode.AI) showCloudSheet = true
            else showSystemSheet = true
        },
        onOpenVoicePicker = {
            if (settings.engineMode == TtsEngineMode.SYSTEM) showSystemVoices = true
            else leaveAfterDrafts(onOpenVoiceLibrary)
        },
        onPreview = { afterDrafts(viewModel::preview) },
        onOpenVoiceLibrary = { leaveAfterDrafts(onOpenVoiceLibrary) },
        onToggleNarrationStyle = {
            val next = if (theaterSettings.narrationStyle == NarrationStyle.NATURAL) NarrationStyle.THEATER
            else NarrationStyle.NATURAL
            theaterViewModel.setNarrationStyle(next)
        },
        onOpenAmbient = { showAmbientSheet = true },
        onOpenVoiceTone = { showVoiceToneSheet = true },
        onOpenWheel = { activeWheel = it },
        onOpenSpeechCache = { leaveAfterDrafts(onOpenSpeechCache) },
        onResetTuning = { showResetConfirm = true }
    )

    if (showCloudSheet) {
        TtsCloudConnectionSheet(
            settings = settings,
            hasApiKey = state.hasApiKey,
            apiKeyInput = apiKeyInput,
            onApiKeyInputChange = { apiKeyInput = it },
            onSaveApiKey = { afterDrafts {} },
            drafts = drafts,
            aiBaseUrlDraft = aiBaseUrlDraft,
            aiGroupIdDraft = aiGroupIdDraft,
            aiModelDraft = aiModelDraft,
            aiVoiceIdDraft = aiVoiceIdDraft,
            onSelectProvider = { provider -> afterDrafts { viewModel.setAiProvider(provider) } },
            onSelectGeminiVoice = { voice -> afterDrafts { viewModel.setAiVoice(voice) } },
            onDismiss = { afterDrafts { showCloudSheet = false } }
        )
    }

    if (showSystemSheet) {
        TtsSystemEngineSheet(
            state = state,
            systemLanguageTagDraft = systemLanguageTagDraft,
            onSelectEngine = viewModel::setSystemEngine,
            onRefreshVoices = viewModel::refreshSystemVoices,
            onDismiss = { afterDrafts { showSystemSheet = false } }
        )
    }

    if (showSystemVoices) {
        val defaultLabel = stringResource(R.string.tts_redesign_voice_system_default)
        VoiceChoiceDialog(
            title = stringResource(R.string.tts_redesign_default_voice),
            choices = listOf(VoiceChoice("", defaultLabel)) + state.systemVoices.map {
                VoiceChoice(it.name, it.name, it.description)
            },
            selectedId = settings.systemVoiceName,
            onSelect = { viewModel.setSystemVoice(it); showSystemVoices = false },
            onDismiss = { showSystemVoices = false }
        )
    }

    if (showVoiceToneSheet) {
        TheaterVoiceEnhancementSheet(
            settings = theaterSettings,
            onDismiss = { showVoiceToneSheet = false },
            onSelectProfile = theaterViewModel::setVoiceProfile,
            onToggleLoudnessLeveling = theaterViewModel::setVoiceLoudnessLeveling,
            onSaveTagBlocklist = theaterViewModel::setTtsTagBlocklist
        )
    }

    if (showAmbientSheet) {
        TheaterAmbientSheet(
            settings = theaterSettings,
            statusMessage = ambientStatus,
            onDismiss = { showAmbientSheet = false },
            onSelectScene = theaterViewModel::setAmbientScene,
            onSelectVolumePercent = theaterViewModel::setAmbientVolumePercent,
            onToggleAutoSwitch = theaterViewModel::setAmbientAutoSwitch,
            onImportLocalAudio = { uri ->
                theaterViewModel.importLocalAmbient(
                    uri = uri,
                    successFormat = { name -> context.getString(R.string.theater_ambient_import_local_done, name) },
                    failureFormat = { err -> context.getString(R.string.theater_ambient_import_local_failed, err) }
                )
            }
        )
    }

    activeWheel?.let { kind ->
        TtsTuningWheelDialog(
            kind = kind,
            isSystem = settings.engineMode == TtsEngineMode.SYSTEM,
            speed = if (settings.engineMode == TtsEngineMode.SYSTEM) settings.systemRate else settings.aiSpeed,
            speedRange = if (settings.engineMode == TtsEngineMode.SYSTEM) 0.5f..2.5f else settings.aiSpeedRange,
            volume = settings.aiVolume,
            pitchFloat = settings.systemPitch,
            pitchInt = settings.aiPitch,
            onDismiss = { activeWheel = null },
            onSelectSpeed = { value ->
                if (settings.engineMode == TtsEngineMode.SYSTEM) viewModel.setSystemRate(value)
                else viewModel.setAiSpeed(value)
            },
            onSelectVolume = viewModel::setAiVolume,
            onSelectPitchFloat = viewModel::setSystemPitch,
            onSelectPitchInt = viewModel::setAiPitch
        )
    }

    val tuningRestored = stringResource(R.string.tts_tuning_restored)
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.tts_reset_tuning_confirm_title)) },
            text = { Text(stringResource(R.string.tts_reset_tuning_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        afterDrafts { viewModel.restoreDefaultTuning(tuningRestored) }
                    }
                ) { Text(stringResource(R.string.tts_reset_tuning_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

/** Pure stateless body used directly by light/dark Robolectric UI previews. */
@Composable
internal fun TtsSettingsContent(
    state: TtsSettingsUiState,
    voiceCount: Int,
    theaterSettings: TheaterSettings,
    ambientSummary: String,
    onBack: () -> Unit,
    onEngineModeChange: (TtsEngineMode) -> Unit,
    onOpenConnection: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onPreview: () -> Unit,
    onOpenVoiceLibrary: () -> Unit,
    onToggleNarrationStyle: () -> Unit,
    onOpenAmbient: () -> Unit,
    onOpenWheel: (TtsWheelKind) -> Unit,
    onOpenSpeechCache: () -> Unit,
    onResetTuning: () -> Unit,
    onOpenVoiceTone: (() -> Unit)? = null
) {
    val settings = state.settings
    val isSystem = settings.engineMode == TtsEngineMode.SYSTEM
    val speedVal = if (isSystem) settings.systemRate else settings.aiSpeed
    val speedText = stringResource(R.string.tts_redesign_wheel_speed_value, String.format(Locale.ROOT, "%.1f", speedVal))
    val volumeText = stringResource(R.string.tts_redesign_wheel_volume_value, (settings.aiVolume * 100).toInt())
    val pitchText = if (isSystem) {
        stringResource(R.string.tts_redesign_wheel_speed_value, String.format(Locale.ROOT, "%.1f", settings.systemPitch))
    } else {
        stringResource(
            R.string.tts_redesign_wheel_pitch_value,
            if (settings.aiPitch > 0) "+${settings.aiPitch}" else settings.aiPitch.toString()
        )
    }

    MoReadBackdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.reader_menu_back))
                }
                Text(
                    text = stringResource(R.string.tts_redesign_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = sectionDivider())

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Compact dual-state engine toggle
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = isSystem,
                        onClick = { onEngineModeChange(TtsEngineMode.SYSTEM) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) { Text(stringResource(R.string.tts_redesign_engine_system)) }
                    SegmentedButton(
                        selected = !isSystem,
                        onClick = { onEngineModeChange(TtsEngineMode.AI) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) { Text(stringResource(R.string.tts_redesign_engine_ai)) }
                }

                // 2. Single clean connection summary row opening secondary bottom sheet
                MoReadSection {
                    if (isSystem) {
                        val defaultLabel = stringResource(R.string.tts_redesign_system_default_engine)
                        val engineName = state.systemEngines
                            .firstOrNull { it.packageName == settings.systemEnginePackage }
                            ?.label ?: settings.systemEnginePackage.ifBlank { defaultLabel }
                        MoReadRow(
                            title = stringResource(R.string.tts_redesign_system_engine),
                            subtitle = listOf(engineName, settings.systemLanguageTag)
                                .filter(String::isNotBlank)
                                .joinToString(" · "),
                            icon = Icons.Outlined.RecordVoiceOver,
                            onClick = onOpenConnection
                        )
                    } else {
                        val statusBadge = stringResource(
                            when {
                                !settings.aiApiConfigured -> R.string.tts_redesign_cloud_unconfigured
                                !state.hasApiKey -> R.string.tts_redesign_cloud_missing_key
                                else -> R.string.tts_redesign_cloud_configured
                            }
                        )
                        val summary = listOf(
                            ttsProviderLabel(settings.aiProvider),
                            settings.aiModel.ifBlank { "-" }
                        ).joinToString(" · ")
                        MoReadRow(
                            title = stringResource(R.string.tts_redesign_cloud_connection),
                            subtitle = summary,
                            icon = Icons.Outlined.Cloud,
                            trailing = {
                                Text(
                                    text = statusBadge,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (settings.aiApiConfigured && state.hasApiKey)
                                        MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            },
                            onClick = onOpenConnection
                        )
                    }
                }

                // 3. Unified paper-ink Voice & Theater preferences
                MoReadSection(
                    title = stringResource(R.string.tts_redesign_preferences_section),
                    icon = Icons.Outlined.Tune,
                    tone = SemanticSlot.READING
                ) {
                    val voiceName = if (isSystem) {
                        settings.systemVoiceName.ifBlank { stringResource(R.string.tts_redesign_voice_system_default) }
                    } else {
                        settings.aiVoiceId.ifBlank { stringResource(R.string.tts_redesign_voice_system_default) }
                    }
                    MoReadRow(
                        title = stringResource(R.string.tts_redesign_default_voice),
                        subtitle = voiceName,
                        icon = Icons.Outlined.RecordVoiceOver,
                        trailing = {
                            IconButton(onClick = onPreview, enabled = !state.isPreviewing) {
                                Icon(
                                    Icons.Outlined.PlayArrow,
                                    contentDescription = stringResource(R.string.tts_redesign_voice_preview_cd),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = onOpenVoicePicker
                    )
                    MoReadRowDivider(inset = 52.dp)
                    MoReadRow(
                        title = stringResource(R.string.tts_redesign_voice_library),
                        icon = Icons.Outlined.LibraryMusic,
                        trailing = {
                            Text(
                                text = stringResource(R.string.tts_redesign_voice_library_count, voiceCount),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        },
                        onClick = onOpenVoiceLibrary
                    )
                    MoReadRowDivider(inset = 52.dp)
                    MoReadRow(
                        title = stringResource(R.string.theater_narration_style_label),
                        icon = Icons.Outlined.TheaterComedy,
                        trailing = {
                            Text(
                                text = stringResource(
                                    if (theaterSettings.narrationStyle == NarrationStyle.THEATER)
                                        R.string.theater_narration_style_theater
                                    else R.string.theater_narration_style_natural
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        },
                        onClick = onToggleNarrationStyle
                    )
                    if (onOpenVoiceTone != null) {
                        MoReadRowDivider(inset = 52.dp)
                        MoReadRow(
                            title = stringResource(R.string.dt_voice_row_label),
                            icon = Icons.Outlined.Tune,
                            trailing = {
                                Text(
                                    text = voiceEnhancementSummary(theaterSettings),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            },
                            onClick = onOpenVoiceTone
                        )
                    }
                    MoReadRowDivider(inset = 52.dp)
                    MoReadRow(
                        title = stringResource(R.string.theater_ambient_row_label),
                        icon = Icons.Outlined.GraphicEq,
                        trailing = {
                            Text(
                                text = ambientSummary,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        },
                        onClick = onOpenAmbient
                    )
                    if (isSystem || settings.aiSupportsSpeed) {
                        MoReadRowDivider(inset = 52.dp)
                        MoReadRow(
                            title = stringResource(R.string.tts_redesign_speed),
                            icon = Icons.Outlined.Speed,
                            trailing = {
                                Text(speedText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            onClick = { onOpenWheel(TtsWheelKind.SPEED) }
                        )
                    }
                    if (!isSystem && settings.aiSupportsVolume) {
                        MoReadRowDivider(inset = 52.dp)
                        MoReadRow(
                            title = stringResource(R.string.tts_redesign_volume),
                            icon = Icons.Outlined.VolumeUp,
                            trailing = {
                                Text(volumeText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            onClick = { onOpenWheel(TtsWheelKind.VOLUME) }
                        )
                    }
                    if (isSystem || settings.aiSupportsPitch) {
                        MoReadRowDivider(inset = 52.dp)
                        MoReadRow(
                            title = stringResource(R.string.tts_redesign_pitch),
                            icon = Icons.Outlined.Tune,
                            trailing = {
                                Text(pitchText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            onClick = { onOpenWheel(TtsWheelKind.PITCH) }
                        )
                    }
                    MoReadRowDivider(inset = 52.dp)
                    MoReadRow(
                        title = stringResource(R.string.tts_redesign_cache),
                        subtitle = stringResource(R.string.tts_redesign_cache_desc),
                        icon = Icons.Outlined.DeleteSweep,
                        onClick = onOpenSpeechCache
                    )
                }

                // 4. Compact action row
                MoReadBlock {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = onPreview,
                            enabled = !state.isPreviewing,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(
                                    if (state.isPreviewing) R.string.tts_redesign_previewing
                                    else R.string.tts_redesign_preview
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = onResetTuning,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.tts_reset_tuning),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                    state.message?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
