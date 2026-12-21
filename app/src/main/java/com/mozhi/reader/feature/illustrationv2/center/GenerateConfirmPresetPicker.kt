package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmCoordinator
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmShotState
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmState
import com.mozhi.reader.ui.components.MoReadWheelSettingRow

@Composable
internal fun GenerateConfirmPresetSection(
    state: GenerateConfirmState,
    shot: GenerateConfirmShotState,
    busy: Boolean,
    coordinator: GenerateConfirmCoordinator
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val selectedPreset = state.presets.firstOrNull { it.id == shot.presetId }
    MoReadWheelSettingRow(
        title = stringResource(R.string.pb_confirm_preset_row_title),
        valueText = selectedPreset?.name.orEmpty(),
        enabled = !busy && state.presets.isNotEmpty(),
        onClick = { pickerOpen = true },
        valueTestTag = "generate-confirm-preset-value",
        modifier = Modifier.testTag("generate-confirm-preset-row")
    )
    if (pickerOpen) {
        AlertDialog(
            onDismissRequest = { pickerOpen = false },
            title = { Text(stringResource(R.string.generate_confirm_preset_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        stringResource(R.string.pb_confirm_preset_picker_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    state.presets.forEach { preset ->
                        val isSelected = shot.presetId == preset.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pickerOpen = false
                                    coordinator.selectPreset(preset.id)
                                }
                                .padding(vertical = 6.dp)
                                .testTag("generate-confirm-preset-${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(start = 4.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerOpen = false }) {
                    Text(stringResource(R.string.iv2_center_close))
                }
            }
        )
    }
    if (shot.needsRepolish) {
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.generate_confirm_repolish_needed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier
                    .padding(8.dp)
                    .testTag("generate-confirm-dirty-hint")
            )
        }
    } else if (shot.repolished) {
        Text(
            text = stringResource(R.string.generate_confirm_repolished),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("generate-confirm-repolished-hint")
        )
    }
}
