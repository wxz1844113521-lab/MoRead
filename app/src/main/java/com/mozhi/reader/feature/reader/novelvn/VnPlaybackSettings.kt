package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.ui.components.MoReadSwitchRow

@Composable
internal fun VnPlaybackSettings(
    settings: StageSettings,
    onTypewriterChange: (Boolean) -> Unit,
    onTypingSpeedChange: (Float) -> Unit,
    onAutoSpeedChange: (Float) -> Unit,
    onFullscreenChange: (Boolean) -> Unit = {},
    onMotionChange: (Boolean) -> Unit = {},
    onEnsembleChange: (Boolean) -> Unit = {},
    onTextSizeChange: (Float) -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        Text(stringResource(R.string.vn_playback), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoReadSwitchRow(title = stringResource(R.string.vn_fullscreen), subtitle = stringResource(R.string.vn_fullscreen_hint), checked = settings.novelFullscreen, onCheckedChange = onFullscreenChange)
        MoReadSwitchRow(title = stringResource(R.string.vn_motion), subtitle = stringResource(R.string.vn_motion_hint), checked = settings.novelMotion, onCheckedChange = onMotionChange)
        MoReadSwitchRow(title = stringResource(R.string.vn_ensemble), subtitle = stringResource(R.string.vn_ensemble_hint), checked = settings.novelEnsemble, onCheckedChange = onEnsembleChange)
        Text(stringResource(R.string.vn_text_size, settings.novelTextSize.toInt()), style = MaterialTheme.typography.bodyMedium)
        Slider(value = settings.novelTextSize, onValueChange = onTextSizeChange, valueRange = 14f..26f, steps = 11)
        MoReadSwitchRow(
            title = stringResource(R.string.vn_typewriter),
            subtitle = stringResource(R.string.vn_typewriter_hint),
            checked = settings.novelTypewriter,
            onCheckedChange = onTypewriterChange
        )
        if (settings.novelTypewriter) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.stage_settings_typing), style = MaterialTheme.typography.bodyMedium)
                val typingOptions = listOf(
                    0.7f to stringResource(R.string.stage_speed_slow),
                    1f to stringResource(R.string.stage_speed_normal),
                    1.6f to stringResource(R.string.stage_speed_fast)
                )
                val selectedSpeed = typingOptions.minBy { kotlin.math.abs(settings.typingSpeed - it.first) }.first
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    typingOptions.forEach { (speed, label) ->
                        FilterChip(
                            selected = selectedSpeed == speed,
                            onClick = { onTypingSpeedChange(speed) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.stage_settings_auto_speed), style = MaterialTheme.typography.bodyMedium)
            val autoOptions = listOf(
                0.75f to stringResource(R.string.stage_speed_slow),
                1f to stringResource(R.string.stage_speed_normal),
                1.5f to stringResource(R.string.stage_speed_fast)
            )
            val selectedSpeed = autoOptions.minBy { kotlin.math.abs(settings.autoSpeed - it.first) }.first
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                autoOptions.forEach { (speed, label) ->
                    FilterChip(
                        selected = selectedSpeed == speed,
                        onClick = { onAutoSpeedChange(speed) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}
