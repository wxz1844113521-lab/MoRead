package com.mozhi.reader.feature.reader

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.AutoComicStrategy
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

@Composable
internal fun autoComicStrategyShortLabel(value: Int): String = when (AutoComicStrategy.fromValue(value)) {
    AutoComicStrategy.OFF -> stringResource(R.string.sw2_comic_strategy_off_short)
    AutoComicStrategy.KEY_MOMENTS -> stringResource(R.string.sw2_comic_strategy_key_short)
    AutoComicStrategy.ACTIVE -> stringResource(R.string.sw2_comic_strategy_active_short)
}

@Composable
internal fun autoComicStrategyWheelOptions(): List<MoReadWheelOption> = listOf(
    MoReadWheelOption(
        value = AutoComicStrategy.OFF.value,
        label = stringResource(R.string.sw2_comic_strategy_off),
        subtitle = stringResource(R.string.sw2_comic_strategy_off_desc)
    ),
    MoReadWheelOption(
        value = AutoComicStrategy.KEY_MOMENTS.value,
        label = stringResource(R.string.sw2_comic_strategy_key),
        subtitle = stringResource(R.string.sw2_comic_strategy_key_desc)
    ),
    MoReadWheelOption(
        value = AutoComicStrategy.ACTIVE.value,
        label = stringResource(R.string.sw2_comic_strategy_active),
        subtitle = stringResource(R.string.sw2_comic_strategy_active_desc)
    )
)

@Composable
internal fun AutoComicStrategyWheelPickerSheet(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    MoReadWheelPickerSheet(
        title = stringResource(R.string.sw2_comic_strategy_title),
        options = autoComicStrategyWheelOptions(),
        selectedValue = AutoComicStrategy.fromValue(current).value,
        hint = stringResource(R.string.sw2_comic_strategy_hint),
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        containerColor = containerColor,
        contentColor = contentColor,
        mutedColor = mutedColor,
        accentColor = accentColor
    )
}

/** Single-line paper-ink setting row for the auto-illustration multi-panel comic strategy. */
@Composable
internal fun ReaderComicStrategyRow(
    autoComicStrategy: Int,
    onAutoComicStrategyChange: (Int) -> Unit,
    ink: Color,
    muted: Color,
    modifier: Modifier = Modifier
) {
    var pickerOpen by remember { mutableStateOf(false) }

    Surface(
        onClick = { pickerOpen = true },
        shape = RoundedCornerShape(14.dp),
        color = ink.copy(alpha = 0.045f),
        border = BorderStroke(1.dp, ink.copy(alpha = 0.10f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("reader-illustration-comic-strategy-row")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.sw2_comic_strategy_label),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = autoComicStrategyShortLabel(autoComicStrategy),
                style = MaterialTheme.typography.labelLarge,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("reader-illustration-comic-strategy-value")
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = muted.copy(alpha = 0.78f),
                modifier = Modifier.size(18.dp)
            )
        }
    }

    if (pickerOpen) {
        AutoComicStrategyWheelPickerSheet(
            current = autoComicStrategy,
            onDismiss = { pickerOpen = false },
            onConfirm = { picked ->
                pickerOpen = false
                onAutoComicStrategyChange(picked)
            }
        )
    }
}
