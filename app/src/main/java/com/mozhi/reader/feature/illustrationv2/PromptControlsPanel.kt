package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.PromptControlOptions
import com.mozhi.reader.ai.illustrationv2.PromptControls
import com.mozhi.reader.ui.components.MoReadSection

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PromptControlsPanel(controls: PromptControls, enabled: Boolean, manualEdited: Boolean,
    onChange: (PromptControls) -> Unit) {
    MoReadSection(title = stringResource(R.string.iv2_controls_title),
        footer = stringResource(R.string.iv2_controls_note)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (manualEdited) Text(stringResource(R.string.iv2_controls_manual),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            SingleChoice(stringResource(R.string.iv2_control_framing), "framing", PromptControlOptions.framing,
                controls.framing, enabled) { onChange(controls.copy(framing = it)) }
            SingleChoice(stringResource(R.string.iv2_control_angle), "angle", PromptControlOptions.angle,
                controls.angle, enabled) { onChange(controls.copy(angle = it)) }
            SingleChoice(stringResource(R.string.iv2_control_time), "time", PromptControlOptions.timeOfDay,
                controls.timeOfDay, enabled) { onChange(controls.copy(timeOfDay = it)) }
            SingleChoice(stringResource(R.string.iv2_control_lighting), "lighting", PromptControlOptions.lighting,
                controls.lighting, enabled) { onChange(controls.copy(lighting = it)) }
            SingleChoice(stringResource(R.string.iv2_control_mood), "mood", PromptControlOptions.mood,
                controls.mood, enabled) { onChange(controls.copy(mood = it)) }
            Text(stringResource(R.string.iv2_control_negative), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PromptControlOptions.negativeFlags.forEach { key ->
                    FilterChip(selected = key in controls.negativeFlags,
                        enabled = enabled,
                        onClick = {
                            val next = if (key in controls.negativeFlags) controls.negativeFlags - key
                                else controls.negativeFlags + key
                            onChange(controls.copy(negativeFlags = next))
                        },
                        label = { Text(controlOptionLabel("negative", key)) },
                        modifier = Modifier.testTag("iv2-control-negative-$key"))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SingleChoice(title: String, group: String, options: List<String>, selected: String,
    enabled: Boolean, onSelect: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { key ->
            FilterChip(selected = selected == key, enabled = enabled,
                onClick = { onSelect(if (selected == key) "" else key) },
                label = { Text(controlOptionLabel(group, key)) },
                modifier = Modifier.testTag("iv2-control-$group-$key"))
        }
    }
}

@Composable
internal fun controlOptionLabel(group: String, key: String): String = stringResource(when ("$group.$key") {
    "framing.close_up" -> R.string.iv2_option_framing_close_up
    "framing.upper_body" -> R.string.iv2_option_framing_upper_body
    "framing.full_body" -> R.string.iv2_option_framing_full_body
    "framing.wide_shot" -> R.string.iv2_option_framing_wide_shot
    "angle.eye_level" -> R.string.iv2_option_angle_eye_level
    "angle.from_above" -> R.string.iv2_option_angle_from_above
    "angle.from_below" -> R.string.iv2_option_angle_from_below
    "time.day" -> R.string.iv2_option_time_day
    "time.dusk" -> R.string.iv2_option_time_dusk
    "time.night" -> R.string.iv2_option_time_night
    "lighting.natural_light" -> R.string.iv2_option_lighting_natural
    "lighting.backlight" -> R.string.iv2_option_lighting_backlight
    "lighting.dim" -> R.string.iv2_option_lighting_dim
    "mood.quiet" -> R.string.iv2_option_mood_quiet
    "mood.tense" -> R.string.iv2_option_mood_tense
    "mood.warm" -> R.string.iv2_option_mood_warm
    "mood.cold" -> R.string.iv2_option_mood_cold
    "negative.text" -> R.string.iv2_option_negative_text
    "negative.watermark" -> R.string.iv2_option_negative_watermark
    "negative.lowres" -> R.string.iv2_option_negative_lowres
    "negative.extra_fingers" -> R.string.iv2_option_negative_extra_fingers
    "negative.bad_anatomy" -> R.string.iv2_option_negative_bad_anatomy
    else -> R.string.iv2_control_framing
})
