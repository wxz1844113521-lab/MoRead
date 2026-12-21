package com.mozhi.reader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.speech.TtsSynthesisGranularity
import com.mozhi.reader.ui.theme.SemanticSlot
import kotlin.math.roundToInt

data class TtsTuningActions(
    val onEngineModeChange: (TtsEngineMode) -> Unit,
    val onAiVoiceChange: (String) -> Unit,
    val onSystemRateChange: (Float) -> Unit,
    val onSystemPitchChange: (Float) -> Unit,
    val onAiSpeedChange: (Float) -> Unit,
    val onAiVolumeChange: (Float) -> Unit,
    val onAiPitchChange: (Int) -> Unit,
    val onAllowAudioMixingChange: (Boolean) -> Unit,
    val onTrimSilenceChange: (Boolean) -> Unit,
    val onGranularityChange: (TtsSynthesisGranularity) -> Unit,
    val onMaxCharsChange: (Int) -> Unit,
    val onConcurrencyChange: (Int) -> Unit,
    val onRetryCountChange: (Int) -> Unit,
    val onPrefetchCountChange: (Int) -> Unit,
    val onOpenVoiceLibrary: (() -> Unit)? = null,
    val onClearBookCache: (() -> Unit)? = null
)

private enum class TtsWheelKind {
    SYSTEM_RATE,
    SYSTEM_PITCH,
    AI_SPEED,
    AI_VOLUME,
    AI_PITCH,
    MAX_CHARS,
    CONCURRENCY,
    RETRY,
    PREFETCH
}

@Composable
fun TtsTuningSections(
    settings: TtsSettings,
    actions: TtsTuningActions,
    cacheSummary: String? = null,
    includeEngineSection: Boolean = true,
    includeRateControls: Boolean = true
) {
    var activeWheel by remember { mutableStateOf<TtsWheelKind?>(null) }
    val systemEngineLabel = stringResource(R.string.pb_tts_engine_system)
    val aiEngineLabel = stringResource(R.string.pb_tts_engine_ai)
    val granularitySentence = stringResource(R.string.pb_tts_granularity_sentence)
    val granularityParagraph = stringResource(R.string.pb_tts_granularity_paragraph)
    val granularityChapter = stringResource(R.string.pb_tts_granularity_chapter)

    if (includeEngineSection) {
        TuningSection(stringResource(R.string.pb_tts_section_engine)) {
            MoReadSegmented(
                options = listOf(TtsEngineMode.SYSTEM, TtsEngineMode.AI),
                selected = settings.engineMode,
                onSelect = actions.onEngineModeChange,
                label = { mode -> if (mode == TtsEngineMode.SYSTEM) systemEngineLabel else aiEngineLabel }
            )
            if (settings.engineMode == TtsEngineMode.AI) {
                OutlinedTextField(
                    value = settings.aiVoiceId,
                    onValueChange = actions.onAiVoiceChange,
                    label = { Text(stringResource(R.string.pb_tts_voice_id)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            actions.onOpenVoiceLibrary?.let { open ->
                TextButton(onClick = open) {
                    Text(stringResource(R.string.pb_tts_open_voice_library))
                }
            }
        }
    }

    TuningSection(stringResource(R.string.pb_tts_section_reading)) {
        if (includeRateControls) {
            if (settings.engineMode == TtsEngineMode.SYSTEM) {
                MoReadWheelSettingRow(
                    title = stringResource(R.string.pb_tts_rate),
                    valueText = stringResource(R.string.pb_tts_rate_value, formatDecimalFactor(floatToHundredths(settings.systemRate))),
                    onClick = { activeWheel = TtsWheelKind.SYSTEM_RATE },
                    modifier = Modifier.testTag("tts-system-rate-row")
                )
                MoReadWheelSettingRow(
                    title = stringResource(R.string.pb_tts_pitch),
                    valueText = formatDecimalFactor(floatToHundredths(settings.systemPitch)),
                    onClick = { activeWheel = TtsWheelKind.SYSTEM_PITCH },
                    modifier = Modifier.testTag("tts-system-pitch-row")
                )
            } else {
                if (settings.aiSupportsSpeed) {
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.pb_tts_rate),
                        valueText = stringResource(R.string.pb_tts_rate_value, formatDecimalFactor(floatToHundredths(settings.aiSpeed))),
                        onClick = { activeWheel = TtsWheelKind.AI_SPEED },
                        modifier = Modifier.testTag("tts-ai-speed-row")
                    )
                }
                if (settings.aiSupportsVolume) {
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.pb_tts_volume),
                        valueText = stringResource(R.string.pb_tts_rate_value, formatDecimalFactor(floatToHundredths(settings.aiVolume))),
                        onClick = { activeWheel = TtsWheelKind.AI_VOLUME },
                        modifier = Modifier.testTag("tts-ai-volume-row")
                    )
                }
                if (settings.aiSupportsPitch) {
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.pb_tts_pitch),
                        valueText = stringResource(R.string.pb_tts_pitch_semitone, settings.aiPitch),
                        onClick = { activeWheel = TtsWheelKind.AI_PITCH },
                        modifier = Modifier.testTag("tts-ai-pitch-row")
                    )
                }
            }
        }
        TuningSwitch(
            title = stringResource(R.string.pb_tts_mix_audio),
            supporting = stringResource(R.string.pb_tts_mix_audio_desc),
            checked = settings.allowAudioMixing,
            onCheckedChange = actions.onAllowAudioMixingChange
        )
        TuningSwitch(
            title = stringResource(R.string.pb_tts_trim_silence),
            supporting = stringResource(R.string.pb_tts_trim_silence_desc),
            checked = settings.trimSilence,
            onCheckedChange = actions.onTrimSilenceChange
        )
    }

    TuningSection(stringResource(R.string.pb_tts_section_synthesis)) {
        MoReadSegmented(
            options = TtsSynthesisGranularity.entries,
            selected = settings.synthesisGranularity,
            onSelect = actions.onGranularityChange,
            label = { granularity ->
                when (granularity) {
                    TtsSynthesisGranularity.SENTENCE -> granularitySentence
                    TtsSynthesisGranularity.PARAGRAPH -> granularityParagraph
                    TtsSynthesisGranularity.CHAPTER -> granularityChapter
                }
            }
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.pb_tts_max_chars),
            valueText = stringResource(R.string.pb_tts_max_chars_value, settings.maxSynthesisChars),
            onClick = { activeWheel = TtsWheelKind.MAX_CHARS },
            modifier = Modifier.testTag("tts-max-chars-row")
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.pb_tts_concurrency),
            valueText = stringResource(R.string.pb_tts_concurrency_value, settings.synthesisConcurrency),
            onClick = { activeWheel = TtsWheelKind.CONCURRENCY },
            modifier = Modifier.testTag("tts-concurrency-row")
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.pb_tts_retry),
            valueText = stringResource(R.string.pb_tts_retry_value, settings.retryCount),
            onClick = { activeWheel = TtsWheelKind.RETRY },
            modifier = Modifier.testTag("tts-retry-row")
        )
    }

    TuningSection(stringResource(R.string.pb_tts_section_cache)) {
        MoReadWheelSettingRow(
            title = stringResource(R.string.pb_tts_prefetch),
            valueText = stringResource(R.string.pb_tts_prefetch_value, settings.prefetchCount),
            onClick = { activeWheel = TtsWheelKind.PREFETCH },
            modifier = Modifier.testTag("tts-prefetch-row")
        )
        cacheSummary?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions.onClearBookCache?.let { clear ->
            TextButton(onClick = clear) {
                Text(stringResource(R.string.pb_tts_clear_book_cache))
            }
        }
    }

    activeWheel?.let { kind ->
        TtsWheelHost(kind, settings, actions) { activeWheel = null }
    }
}

@Composable
private fun TtsWheelHost(
    kind: TtsWheelKind,
    settings: TtsSettings,
    actions: TtsTuningActions,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    when (kind) {
        TtsWheelKind.SYSTEM_RATE -> {
            val opts = remember(context) {
                factorWheelOptions((50..200 step 10).toList(), { context.getString(R.string.pb_tts_rate_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_rate),
                options = opts,
                selectedValue = nearestWheelValue(opts, floatToHundredths(settings.systemRate)),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onSystemRateChange(it / 100f) }
            )
        }
        TtsWheelKind.SYSTEM_PITCH -> {
            val opts = remember { factorWheelOptions((50..200 step 10).toList(), { it }) }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_pitch),
                options = opts,
                selectedValue = nearestWheelValue(opts, floatToHundredths(settings.systemPitch)),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onSystemPitchChange(it / 100f) }
            )
        }
        TtsWheelKind.AI_SPEED -> {
            val start = (settings.aiSpeedRange.start * 100f).roundToInt()
            val end = (settings.aiSpeedRange.endInclusive * 100f).roundToInt().coerceAtLeast(start)
            val values = (start..end step 10).toList().ifEmpty { listOf(start) }
            val opts = remember(context, start, end) {
                factorWheelOptions(values, { context.getString(R.string.pb_tts_rate_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_rate),
                options = opts,
                selectedValue = nearestWheelValue(opts, floatToHundredths(settings.aiSpeed)),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onAiSpeedChange(it / 100f) }
            )
        }
        TtsWheelKind.AI_VOLUME -> {
            val opts = remember(context) {
                factorWheelOptions((50..200 step 10).toList(), { context.getString(R.string.pb_tts_rate_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_volume),
                options = opts,
                selectedValue = nearestWheelValue(opts, floatToHundredths(settings.aiVolume)),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onAiVolumeChange(it / 100f) }
            )
        }
        TtsWheelKind.AI_PITCH -> {
            val opts = remember(context) {
                steppedIntWheelOptions(-12, 12, 1, label = { context.getString(R.string.pb_tts_pitch_semitone, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_pitch),
                options = opts,
                selectedValue = settings.aiPitch.coerceIn(-12, 12),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onAiPitchChange(it) }
            )
        }
        TtsWheelKind.MAX_CHARS -> {
            val values = listOf(80, 120, 160, 200, 260, 320, 400, 500, 600, 800, 1000, 1200, 1500, 1800, 2000)
            val opts = remember(context) {
                values.map { MoReadWheelOption(it, context.getString(R.string.pb_tts_max_chars_value, it)) }
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_max_chars),
                options = opts,
                selectedValue = nearestWheelValue(opts, settings.maxSynthesisChars),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onMaxCharsChange(it) }
            )
        }
        TtsWheelKind.CONCURRENCY -> {
            val opts = remember(context) {
                steppedIntWheelOptions(1, 4, 1, label = { context.getString(R.string.pb_tts_concurrency_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_concurrency),
                options = opts,
                selectedValue = settings.synthesisConcurrency.coerceIn(1, 4),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onConcurrencyChange(it) }
            )
        }
        TtsWheelKind.RETRY -> {
            val opts = remember(context) {
                steppedIntWheelOptions(0, 5, 1, label = { context.getString(R.string.pb_tts_retry_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_retry),
                options = opts,
                selectedValue = settings.retryCount.coerceIn(0, 5),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onRetryCountChange(it) }
            )
        }
        TtsWheelKind.PREFETCH -> {
            val opts = remember(context) {
                steppedIntWheelOptions(0, 10, 1, label = { context.getString(R.string.pb_tts_prefetch_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_tts_prefetch),
                options = opts,
                selectedValue = settings.prefetchCount.coerceIn(0, 10),
                onDismiss = onDismiss,
                onConfirm = { onDismiss(); actions.onPrefetchCountChange(it) }
            )
        }
    }
}

@Composable
private fun TuningSection(title: String, content: @Composable () -> Unit) {
    MoReadSection(title = title, tone = SemanticSlot.KNOWLEDGE) {
        MoReadBlock {
            content()
        }
    }
}

@Composable
private fun TuningSwitch(
    title: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
