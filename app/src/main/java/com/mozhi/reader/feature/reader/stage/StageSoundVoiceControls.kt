package com.mozhi.reader.feature.reader.stage

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.stage.StageBeat
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import java.util.Locale

/**
 * Sound tab quick entries: global TTS speed paper-ink wheel picker & direct shortcut to
 * this book's audiobook cast/voice settings without leaving Stage.
 */
@Composable
internal fun StageSoundVoiceExtras(
    ttsSettings: TtsSettings?,
    onTtsSpeedChange: ((Float) -> Unit)?,
    onOpenAudiobookRoles: (() -> Unit)?
) {
    var showSpeedWheel by remember { mutableStateOf(false) }
    if (ttsSettings != null && onTtsSpeedChange != null) {
        val speedText = stringResource(R.string.stage_sound_tts_speed_value, formatStageTtsSpeed(ttsSettings))
        MoReadWheelSettingRow(
            title = stringResource(R.string.stage_sound_tts_speed),
            subtitle = stringResource(R.string.stage_sound_tts_speed_hint),
            valueText = speedText,
            onClick = { showSpeedWheel = true },
            valueTestTag = "stage-sound-tts-speed",
            modifier = Modifier.padding(top = 6.dp)
        )
    }
    if (onOpenAudiobookRoles != null) {
        MoReadRow(
            title = stringResource(R.string.stage_sound_roles_title),
            subtitle = stringResource(R.string.stage_sound_roles_subtitle),
            icon = Icons.Outlined.RecordVoiceOver,
            onClick = onOpenAudiobookRoles
        )
    }
    if (showSpeedWheel && ttsSettings != null && onTtsSpeedChange != null) {
        val speedFormat = stringResource(R.string.stage_sound_tts_speed_value)
        val options = remember(ttsSettings.engineMode, ttsSettings.aiProvider, ttsSettings.aiModel, speedFormat) {
            stageTtsSpeedOptions(ttsSettings) { formatted -> String.format(Locale.ROOT, speedFormat, formatted) }
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.stage_sound_tts_speed),
            hint = stringResource(R.string.stage_sound_tts_speed_hint),
            options = options,
            selectedValue = stageTtsSpeedHundredths(ttsSettings),
            onDismiss = { showSpeedWheel = false },
            onConfirm = { scaled ->
                showSpeedWheel = false
                onTtsSpeedChange(stageTtsSpeedValue(applyStageTtsSpeed(ttsSettings, scaled)))
            }
        )
    }
}

/** Wraps a single-beat or embedded Stage line so it supports speak button & long-press tune. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StageLineVoiceWrapper(
    beat: StageBeat,
    showSpeakButton: Boolean,
    speaking: Boolean,
    palette: StagePalette,
    onSpeak: (StageBeat) -> Unit,
    onTune: (StageBeat) -> Unit,
    onAdvance: () -> Unit,
    content: @Composable () -> Unit
) {
    val speakable = isSpeakableStageBeat(beat)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (speakable) Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onAdvance,
                    onLongClick = { onTune(beat) }
                ) else Modifier
            )
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            content()
            if (speakable && showSpeakButton) {
                Spacer(Modifier.height(4.dp))
                StageSpeakButton(speaking = speaking, palette = palette, onClick = { onSpeak(beat) })
            }
        }
    }
}
