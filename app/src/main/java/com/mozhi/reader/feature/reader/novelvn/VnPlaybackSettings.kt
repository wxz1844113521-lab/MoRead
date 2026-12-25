package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.components.floatToHundredths
import com.mozhi.reader.ui.components.nearestWheelValue
import com.mozhi.reader.ui.components.steppedIntWheelOptions
import kotlin.math.roundToInt

private enum class VnWheelKind { TEXT_SIZE, TYPING_SPEED, AUTO_SPEED }

@Composable
internal fun VnPlaybackSettings(
    settings: StageSettings,
    onTypewriterChange: (Boolean) -> Unit,
    onTypingSpeedChange: (Float) -> Unit,
    onAutoSpeedChange: (Float) -> Unit,
    onFullscreenChange: (Boolean) -> Unit = {},
    onMotionChange: (Boolean) -> Unit = {},
    onEnsembleChange: (Boolean) -> Unit = {},
    onTextSizeChange: (Float) -> Unit = {},
    onVoiceFollowChange: ((Boolean) -> Unit)? = null,
    narrationStyle: NarrationStyle? = null,
    onNarrationStyleChange: ((NarrationStyle) -> Unit)? = null,
    ambientSummary: String? = null,
    onOpenAmbient: (() -> Unit)? = null
) {
    var activeWheel by remember { mutableStateOf<VnWheelKind?>(null) }
    val typingOptions = listOf(
        MoReadWheelOption(70, stringResource(R.string.stage_speed_slow)),
        MoReadWheelOption(100, stringResource(R.string.stage_speed_normal)),
        MoReadWheelOption(160, stringResource(R.string.stage_speed_fast))
    )
    val autoOptions = listOf(
        MoReadWheelOption(75, stringResource(R.string.stage_speed_slow)),
        MoReadWheelOption(100, stringResource(R.string.stage_speed_normal)),
        MoReadWheelOption(150, stringResource(R.string.stage_speed_fast))
    )
    val selectedTyping = nearestWheelValue(typingOptions, floatToHundredths(settings.typingSpeed))
    val selectedAuto = nearestWheelValue(autoOptions, floatToHundredths(settings.autoSpeed))
    val currentSize = settings.novelTextSize.roundToInt().coerceIn(14, 26)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider()
        Text(
            stringResource(R.string.vn_playback),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MoReadSwitchRow(
            title = stringResource(R.string.vn_fullscreen),
            subtitle = stringResource(R.string.vn_fullscreen_hint),
            checked = settings.novelFullscreen,
            onCheckedChange = onFullscreenChange
        )
        MoReadSwitchRow(
            title = stringResource(R.string.vn_motion),
            subtitle = stringResource(R.string.vn_motion_hint),
            checked = settings.novelMotion,
            onCheckedChange = onMotionChange
        )
        MoReadSwitchRow(
            title = stringResource(R.string.vn_ensemble),
            subtitle = stringResource(R.string.vn_ensemble_hint),
            checked = settings.novelEnsemble,
            onCheckedChange = onEnsembleChange
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.pb_vn_text_size_title),
            valueText = stringResource(R.string.pb_vn_text_size_value, currentSize),
            onClick = { activeWheel = VnWheelKind.TEXT_SIZE },
            modifier = Modifier.testTag("vn-text-size-row")
        )
        MoReadSwitchRow(
            title = stringResource(R.string.vn_typewriter),
            subtitle = stringResource(R.string.vn_typewriter_hint),
            checked = settings.novelTypewriter,
            onCheckedChange = onTypewriterChange
        )
        if (settings.novelTypewriter) {
            MoReadWheelSettingRow(
                title = stringResource(R.string.stage_settings_typing),
                valueText = typingOptions.first { it.value == selectedTyping }.label,
                onClick = { activeWheel = VnWheelKind.TYPING_SPEED },
                modifier = Modifier.testTag("vn-typing-speed-row")
            )
        }
        MoReadWheelSettingRow(
            title = stringResource(R.string.stage_settings_auto_speed),
            valueText = autoOptions.first { it.value == selectedAuto }.label,
            onClick = { activeWheel = VnWheelKind.AUTO_SPEED },
            modifier = Modifier.testTag("vn-auto-speed-row")
        )
        if (onVoiceFollowChange != null) {
            MoReadSwitchRow(
                title = stringResource(R.string.vn_voice_follow_title),
                subtitle = stringResource(R.string.vn_voice_follow_hint),
                checked = settings.novelVoiceFollow,
                onCheckedChange = onVoiceFollowChange
            )
        }
        if (narrationStyle != null && onNarrationStyleChange != null) {
            HorizontalDivider()
            Text(
                stringResource(R.string.vn_ambient_section_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MoReadWheelSettingRow(
                title = stringResource(R.string.theater_narration_style_label),
                valueText = stringResource(
                    if (narrationStyle == NarrationStyle.THEATER) R.string.theater_narration_style_theater
                    else R.string.theater_narration_style_natural
                ),
                onClick = {
                    onNarrationStyleChange(
                        if (narrationStyle == NarrationStyle.NATURAL) NarrationStyle.THEATER else NarrationStyle.NATURAL
                    )
                }
            )
        }
        if (ambientSummary != null && onOpenAmbient != null) {
            MoReadWheelSettingRow(
                title = stringResource(R.string.theater_ambient_row_label),
                valueText = ambientSummary,
                onClick = onOpenAmbient
            )
        }
    }

    val context = LocalContext.current
    when (activeWheel) {
        VnWheelKind.TEXT_SIZE -> {
            val opts = remember(context) {
                steppedIntWheelOptions(14, 26, 1, label = { context.getString(R.string.pb_vn_text_size_value, it) })
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.pb_vn_text_size_title),
                options = opts,
                selectedValue = currentSize,
                onDismiss = { activeWheel = null },
                onConfirm = { picked ->
                    activeWheel = null
                    onTextSizeChange(picked.toFloat())
                }
            )
        }
        VnWheelKind.TYPING_SPEED -> {
            MoReadWheelPickerSheet(
                title = stringResource(R.string.stage_settings_typing),
                options = typingOptions,
                selectedValue = selectedTyping,
                hint = stringResource(R.string.pb_vn_speed_picker_hint),
                onDismiss = { activeWheel = null },
                onConfirm = { picked ->
                    activeWheel = null
                    onTypingSpeedChange(picked / 100f)
                }
            )
        }
        VnWheelKind.AUTO_SPEED -> {
            MoReadWheelPickerSheet(
                title = stringResource(R.string.stage_settings_auto_speed),
                options = autoOptions,
                selectedValue = selectedAuto,
                hint = stringResource(R.string.pb_vn_speed_picker_hint),
                onDismiss = { activeWheel = null },
                onConfirm = { picked ->
                    activeWheel = null
                    onAutoSpeedChange(picked / 100f)
                }
            )
        }
        null -> Unit
    }
}
