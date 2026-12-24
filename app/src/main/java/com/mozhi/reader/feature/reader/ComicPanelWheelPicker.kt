package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ViewAgenda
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

@Composable
internal fun comicPanelLabel(mode: ComicPanelMode): String = when (mode) {
    ComicPanelMode.SINGLE -> stringResource(R.string.sw2_panel_single)
    ComicPanelMode.TWO_PANEL -> stringResource(R.string.sw2_panel_two)
    ComicPanelMode.THREE_PANEL -> stringResource(R.string.sw2_panel_three)
    ComicPanelMode.FOUR_PANEL -> stringResource(R.string.sw2_panel_four)
}

@Composable
internal fun comicPanelShortLabel(mode: ComicPanelMode): String = when (mode) {
    ComicPanelMode.SINGLE -> stringResource(R.string.sw2_panel_single_short)
    ComicPanelMode.TWO_PANEL -> stringResource(R.string.sw2_panel_two_short)
    ComicPanelMode.THREE_PANEL -> stringResource(R.string.sw2_panel_three_short)
    ComicPanelMode.FOUR_PANEL -> stringResource(R.string.sw2_panel_four_short)
}

@Composable
internal fun comicPanelWheelOptions(): List<MoReadWheelOption> = listOf(
    MoReadWheelOption(
        value = ComicPanelMode.SINGLE.panelCount,
        label = stringResource(R.string.sw2_panel_single),
        subtitle = stringResource(R.string.sw2_panel_single_desc)
    ),
    MoReadWheelOption(
        value = ComicPanelMode.TWO_PANEL.panelCount,
        label = stringResource(R.string.sw2_panel_two),
        subtitle = stringResource(R.string.sw2_panel_two_desc)
    ),
    MoReadWheelOption(
        value = ComicPanelMode.THREE_PANEL.panelCount,
        label = stringResource(R.string.sw2_panel_three),
        subtitle = stringResource(R.string.sw2_panel_three_desc)
    ),
    MoReadWheelOption(
        value = ComicPanelMode.FOUR_PANEL.panelCount,
        label = stringResource(R.string.sw2_panel_four),
        subtitle = stringResource(R.string.sw2_panel_four_desc)
    )
)

@Composable
internal fun ComicPanelWheelPickerSheet(
    current: ComicPanelMode,
    onDismiss: () -> Unit,
    onConfirm: (ComicPanelMode) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    MoReadWheelPickerSheet(
        title = stringResource(R.string.sw2_panel_picker_title),
        options = comicPanelWheelOptions(),
        selectedValue = current.panelCount,
        hint = stringResource(R.string.sw2_panel_picker_hint),
        onDismiss = onDismiss,
        onConfirm = { picked -> onConfirm(ComicPanelMode.fromPanelCount(picked)) },
        containerColor = containerColor,
        contentColor = contentColor,
        mutedColor = mutedColor,
        accentColor = accentColor
    )
}

/** Single-line paper-ink selector row opening the vertical [ComicPanelWheelPickerSheet]. */
@Composable
internal fun ComicPanelSettingRow(
    mode: ComicPanelMode,
    onSelect: (ComicPanelMode) -> Unit,
    ink: Color,
    muted: Color,
    accent: Color = MaterialTheme.colorScheme.primary,
    surfaceColor: Color = ink.copy(alpha = 0.045f),
    borderColor: Color = ink.copy(alpha = 0.12f),
    pickerContainerColor: Color = MaterialTheme.colorScheme.surface,
    testTag: String = "comic-panel-format-row",
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth().testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ViewAgenda,
                contentDescription = null,
                tint = if (mode.isMultiPanel) accent else muted,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.sw2_panel_format_label),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = comicPanelShortLabel(mode),
                style = MaterialTheme.typography.labelLarge,
                color = if (mode.isMultiPanel) accent else muted,
                fontWeight = if (mode.isMultiPanel) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("$testTag-value")
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = muted.copy(alpha = 0.8f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
    if (open) {
        ComicPanelWheelPickerSheet(
            current = mode,
            onDismiss = { open = false },
            onConfirm = { picked ->
                open = false
                onSelect(picked)
            },
            containerColor = pickerContainerColor,
            contentColor = ink,
            mutedColor = muted,
            accentColor = accent
        )
    }
}

/** Compact top-right chip for switching frame format right from the Draft Confirm page. */
@Composable
internal fun ComicPanelCompactChip(
    mode: ComicPanelMode,
    onClick: () -> Unit,
    ink: Color,
    accent: Color,
    surfaceColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier
) {
    val active = mode.isMultiPanel
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) accent.copy(alpha = 0.14f) else surfaceColor,
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.45f) else borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("draft-panel-format-chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ViewAgenda,
                contentDescription = null,
                tint = if (active) accent else ink.copy(alpha = 0.78f),
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = comicPanelShortLabel(mode),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = if (active) accent else ink,
                maxLines = 1
            )
        }
    }
}
