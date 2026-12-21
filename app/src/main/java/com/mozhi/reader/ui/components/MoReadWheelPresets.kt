package com.mozhi.reader.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Clean single-row picker trigger that pairs with [MoReadWheelPickerSheet].
 * Replaces dense FilterChip walls and bulky sliders with a consistent paper-ink affordance.
 */
@Composable
fun MoReadWheelSettingRow(
    title: String,
    valueText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    valueTestTag: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    inkColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) inkColor else mutedColor.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = mutedColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) mutedColor else mutedColor.copy(alpha = 0.5f),
                maxLines = 1,
                modifier = if (valueTestTag != null) Modifier.testTag(valueTestTag) else Modifier
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = mutedColor.copy(alpha = if (enabled) 0.75f else 0.35f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Builds chapter-prefetch wheel options from [range] (supports 0 = disabled). */
@Composable
fun chapterCountWheelOptions(range: IntRange): List<MoReadWheelOption> {
    val zeroLabel = stringResource(R.string.pb_wheel_chapters_zero)
    val zeroDesc = stringResource(R.string.pb_wheel_chapters_zero_desc)
    return range.map { count ->
        if (count == 0) {
            MoReadWheelOption(0, zeroLabel, zeroDesc)
        } else {
            MoReadWheelOption(
                value = count,
                label = stringResource(R.string.pb_wheel_chapters_value, count),
                subtitle = stringResource(R.string.pb_wheel_chapters_desc, count)
            )
        }
    }
}

/** Builds discrete percentage/factor wheel options encoded as hundredths (e.g. 100 = 1.0×). */
fun factorWheelOptions(
    valuesHundredths: List<Int>,
    formatLabel: (String) -> String,
    subtitle: String? = null
): List<MoReadWheelOption> = valuesHundredths.map { scaled ->
    val formatted = formatDecimalFactor(scaled)
    MoReadWheelOption(value = scaled, label = formatLabel(formatted), subtitle = subtitle)
}

fun formatDecimalFactor(scaledHundredths: Int): String {
    val value = scaledHundredths / 100f
    return if (scaledHundredths % 10 == 0) {
        String.format(Locale.ROOT, "%.1f", value)
    } else {
        String.format(Locale.ROOT, "%.2f", value)
    }
}

/** Finds the nearest option value in [options] to [target]. */
fun nearestWheelValue(options: List<MoReadWheelOption>, target: Int): Int =
    options.minByOrNull { kotlin.math.abs(it.value - target) }?.value ?: target

fun floatToHundredths(value: Float): Int = (value * 100f).roundToInt()

/** Convenience helper for stepped integer options. */
fun steppedIntWheelOptions(
    start: Int,
    endInclusive: Int,
    step: Int,
    label: (Int) -> String,
    subtitle: ((Int) -> String)? = null
): List<MoReadWheelOption> {
    val safeStep = step.coerceAtLeast(1)
    return (start..endInclusive step safeStep).map { value ->
        MoReadWheelOption(value = value, label = label(value), subtitle = subtitle?.invoke(value))
    }
}

@Composable
fun candidateCountWheelOptions(): List<MoReadWheelOption> = (1..4).map { count ->
    MoReadWheelOption(
        value = count,
        label = stringResource(R.string.pb_wheel_candidate_count_value, count),
        subtitle = stringResource(R.string.pb_wheel_candidate_count_desc, count)
    )
}

@Composable
fun customShotCountWheelOptions(range: IntRange = 1..20): List<MoReadWheelOption> = range.map { count ->
    MoReadWheelOption(
        value = count,
        label = stringResource(R.string.pb_wheel_custom_count_value, count),
        subtitle = stringResource(R.string.pb_wheel_custom_count_desc, count)
    )
}
