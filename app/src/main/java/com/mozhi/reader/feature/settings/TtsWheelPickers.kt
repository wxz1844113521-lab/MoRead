package com.mozhi.reader.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.floatToHundredths
import com.mozhi.reader.ui.components.nearestWheelValue
import java.util.Locale
import kotlin.math.roundToInt

internal enum class TtsWheelKind {
    SPEED,
    VOLUME,
    PITCH
}

@Composable
internal fun TtsTuningWheelDialog(
    kind: TtsWheelKind,
    isSystem: Boolean,
    speed: Float,
    speedRange: ClosedFloatingPointRange<Float>,
    volume: Float,
    pitchFloat: Float,
    pitchInt: Int,
    onDismiss: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectVolume: (Float) -> Unit,
    onSelectPitchFloat: (Float) -> Unit,
    onSelectPitchInt: (Int) -> Unit
) {
    when (kind) {
        TtsWheelKind.SPEED -> {
            val min = (speedRange.start * 10).roundToInt()
            val max = (speedRange.endInclusive * 10).roundToInt()
            val options = (min..max).map { tenths ->
                val text = String.format(Locale.ROOT, "%.1f", tenths / 10f)
                MoReadWheelOption(tenths * 10, stringResource(R.string.tts_redesign_wheel_speed_value, text))
            }
            val selected = nearestWheelValue(options, floatToHundredths(speed))
            MoReadWheelPickerSheet(
                title = stringResource(R.string.tts_redesign_speed),
                options = options,
                selectedValue = selected,
                onDismiss = onDismiss,
                onConfirm = { picked ->
                    onDismiss()
                    onSelectSpeed(picked / 100f)
                }
            )
        }
        TtsWheelKind.VOLUME -> {
            val options = (50..200 step 10).map { pct ->
                MoReadWheelOption(pct, stringResource(R.string.tts_redesign_wheel_volume_value, pct))
            }
            val selected = nearestWheelValue(options, floatToHundredths(volume))
            MoReadWheelPickerSheet(
                title = stringResource(R.string.tts_redesign_volume),
                options = options,
                selectedValue = selected,
                onDismiss = onDismiss,
                onConfirm = { picked ->
                    onDismiss()
                    onSelectVolume(picked / 100f)
                }
            )
        }
        TtsWheelKind.PITCH -> {
            if (isSystem) {
                val options = (5..20).map { tenths ->
                    val text = String.format(Locale.ROOT, "%.1f", tenths / 10f)
                    MoReadWheelOption(tenths * 10, stringResource(R.string.tts_redesign_wheel_speed_value, text))
                }
                val selected = nearestWheelValue(options, floatToHundredths(pitchFloat))
                MoReadWheelPickerSheet(
                    title = stringResource(R.string.tts_redesign_pitch),
                    options = options,
                    selectedValue = selected,
                    onDismiss = onDismiss,
                    onConfirm = { picked ->
                        onDismiss()
                        onSelectPitchFloat(picked / 100f)
                    }
                )
            } else {
                val options = (-12..12).map { step ->
                    val text = if (step > 0) "+$step" else step.toString()
                    MoReadWheelOption(step, stringResource(R.string.tts_redesign_wheel_pitch_value, text))
                }
                val selected = pitchInt.coerceIn(-12, 12)
                MoReadWheelPickerSheet(
                    title = stringResource(R.string.tts_redesign_pitch),
                    options = options,
                    selectedValue = selected,
                    onDismiss = onDismiss,
                    onConfirm = { picked ->
                        onDismiss()
                        onSelectPitchInt(picked)
                    }
                )
            }
        }
    }
}
