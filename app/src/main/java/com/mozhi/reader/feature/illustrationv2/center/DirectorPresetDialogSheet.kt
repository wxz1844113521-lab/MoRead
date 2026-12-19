package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectorPresetDialog(
    preset: DirectorPreset,
    busy: Boolean,
    error: String?,
    notice: String? = null,
    onDismiss: () -> Unit,
    onSave: (DirectorPreset) -> Unit
) {
    var name by remember(preset.id) { mutableStateOf(preset.name) }
    var targetType by remember(preset.id) { mutableStateOf(preset.targetModelType) }
    var systemPrompt by remember(preset.id) { mutableStateOf(preset.systemPrompt) }
    var prefill by remember(preset.id) { mutableStateOf(preset.prefill) }
    var temperatureText by remember(preset.id) { mutableStateOf(preset.temperature?.toString().orEmpty()) }
    var topPText by remember(preset.id) { mutableStateOf(preset.topP?.toString().orEmpty()) }
    var maxTokensText by remember(preset.id) { mutableStateOf(preset.maxTokens?.toString().orEmpty()) }
    var qualityPrefix by remember(preset.id) { mutableStateOf(preset.qualityPrefix) }
    var negativePrompt by remember(preset.id) { mutableStateOf(preset.negativePrompt) }

    val temperature = if (temperatureText.isBlank()) null else temperatureText.trim().toFloatOrNull()
    val topP = if (topPText.isBlank()) null else topPText.trim().toFloatOrNull()
    val maxTokens = if (maxTokensText.isBlank()) null else maxTokensText.trim().toIntOrNull()
    val temperatureInvalid = temperatureText.isNotBlank() && (temperature == null || temperature !in 0f..2f)
    val topPInvalid = topPText.isNotBlank() && (topP == null || topP !in 0f..1f)
    val maxTokensInvalid = maxTokensText.isNotBlank() && (maxTokens == null || maxTokens <= 0)
    val canSave = !busy && name.isNotBlank() && systemPrompt.isNotBlank() &&
        !temperatureInvalid && !topPInvalid && !maxTokensInvalid
    val fieldShape = RoundedCornerShape(14.dp)

    MoReadBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
                .testTag("director-preset-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.director_preset_edit_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(
                            if (preset.builtIn) R.string.director_preset_builtin_badge
                            else R.string.director_preset_custom_badge
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.testTag("director-preset-close")
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.iv2_center_close))
                }
            }
            error?.takeIf(String::isNotBlank)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            notice?.takeIf(String::isNotBlank)?.let {
                Text(it, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                enabled = !busy,
                singleLine = true,
                shape = fieldShape,
                label = { Text(stringResource(R.string.director_preset_field_name), maxLines = 1) },
                modifier = Modifier.fillMaxWidth().testTag("director-field-name")
            )
            Text(
                stringResource(R.string.director_preset_field_type),
                style = MaterialTheme.typography.labelMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DirectorModelType.entries.forEach { option ->
                    FilterChip(
                        selected = targetType == option,
                        enabled = !busy,
                        onClick = { targetType = option },
                        label = { Text(directorTypeLabel(option)) },
                        modifier = Modifier.testTag("director-type-${option.name}")
                    )
                }
            }
            OutlinedTextField(
                value = systemPrompt,
                onValueChange = { systemPrompt = it },
                enabled = !busy,
                minLines = 5,
                shape = fieldShape,
                label = { Text(stringResource(R.string.director_preset_field_system), maxLines = 1) },
                modifier = Modifier.fillMaxWidth().testTag("director-field-system")
            )
            OutlinedTextField(
                value = prefill,
                onValueChange = { prefill = it },
                enabled = !busy,
                shape = fieldShape,
                label = { Text(stringResource(R.string.director_preset_field_prefill), maxLines = 1) },
                supportingText = { Text(stringResource(R.string.director_preset_prefill_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("director-field-prefill")
            )
            OutlinedTextField(
                value = temperatureText,
                onValueChange = { temperatureText = it },
                enabled = !busy,
                singleLine = true,
                isError = temperatureInvalid,
                shape = fieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text(stringResource(R.string.v134_director_field_temperature_label), maxLines = 1) },
                placeholder = { Text(stringResource(R.string.v134_director_field_temperature_hint), maxLines = 1) },
                supportingText = if (temperatureInvalid) {
                    { Text(stringResource(R.string.director_preset_temperature_range), maxLines = 1) }
                } else null,
                modifier = Modifier.fillMaxWidth().testTag("director-field-temperature")
            )
            OutlinedTextField(
                value = topPText,
                onValueChange = { topPText = it },
                enabled = !busy,
                singleLine = true,
                isError = topPInvalid,
                shape = fieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text(stringResource(R.string.v134_director_field_top_p_label), maxLines = 1) },
                placeholder = { Text(stringResource(R.string.v134_director_field_top_p_hint), maxLines = 1) },
                supportingText = if (topPInvalid) {
                    { Text(stringResource(R.string.director_preset_top_p_range), maxLines = 1) }
                } else null,
                modifier = Modifier.fillMaxWidth().testTag("director-field-top-p")
            )
            OutlinedTextField(
                value = maxTokensText,
                onValueChange = { maxTokensText = it },
                enabled = !busy,
                singleLine = true,
                isError = maxTokensInvalid,
                shape = fieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(stringResource(R.string.v134_director_field_max_tokens_label), maxLines = 1) },
                placeholder = { Text(stringResource(R.string.v134_director_field_max_tokens_hint), maxLines = 1) },
                supportingText = if (maxTokensInvalid) {
                    { Text(stringResource(R.string.director_preset_max_tokens_range), maxLines = 1) }
                } else null,
                modifier = Modifier.fillMaxWidth().testTag("director-field-max-tokens")
            )
            OutlinedTextField(
                value = qualityPrefix,
                onValueChange = { qualityPrefix = it },
                enabled = !busy,
                minLines = 2,
                shape = fieldShape,
                label = { Text(stringResource(R.string.director_preset_field_quality), maxLines = 1) },
                supportingText = { Text(stringResource(R.string.director_preset_quality_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("director-field-quality")
            )
            OutlinedTextField(
                value = negativePrompt,
                onValueChange = { negativePrompt = it },
                enabled = !busy,
                minLines = 3,
                shape = fieldShape,
                label = { Text(stringResource(R.string.director_preset_field_negative), maxLines = 1) },
                supportingText = { Text(stringResource(R.string.director_preset_negative_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("director-field-negative")
            )
            if (name.isBlank() || systemPrompt.isBlank()) {
                Text(
                    stringResource(R.string.director_preset_required),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).testTag("director-preset-cancel")
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
                Button(
                    onClick = {
                        onSave(
                            preset.copy(
                                name = name.trim(),
                                targetModelType = targetType,
                                systemPrompt = systemPrompt.trim(),
                                prefill = prefill.trim(),
                                temperature = temperature,
                                topP = topP,
                                maxTokens = maxTokens,
                                qualityPrefix = qualityPrefix.trim(),
                                negativePrompt = negativePrompt.trim()
                            )
                        )
                    },
                    enabled = canSave,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).testTag("director-preset-save")
                ) {
                    Text(stringResource(R.string.common_save))
                }
            }
        }
    }
}
