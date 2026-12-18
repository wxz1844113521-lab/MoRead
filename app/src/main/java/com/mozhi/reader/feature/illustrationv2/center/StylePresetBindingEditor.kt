package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset

/** Editable holder for the optional style-preset model/sampling binding fields. */
internal class StylePresetBindingFields(initial: StylePreset) {
    var expanded by mutableStateOf(initial.hasAnyBinding())
    var model by mutableStateOf(initial.boundModel.orEmpty())
    var steps by mutableStateOf(initial.boundSteps?.toString().orEmpty())
    var scale by mutableStateOf(initial.boundScale?.toString().orEmpty())
    var sampler by mutableStateOf(initial.boundSampler.orEmpty())

    fun applyTo(preset: StylePreset): StylePreset = preset.copy(
        boundModel = model.trim().takeIf { it.isNotEmpty() },
        boundSteps = steps.trim().toIntOrNull()?.takeIf { it > 0 }?.coerceAtMost(50),
        boundScale = scale.trim().toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 10f),
        boundSampler = sampler.trim().takeIf { it.isNotEmpty() }
    )
}

internal fun StylePreset.hasAnyBinding(): Boolean =
    !boundModel.isNullOrBlank() || boundSteps != null || boundScale != null || !boundSampler.isNullOrBlank()

/** Compact collapsible editor section for optional bound model and sampling parameters. */
@Composable
internal fun StylePresetBindingEditor(
    state: StylePresetBindingFields,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = { state.expanded = !state.expanded },
            enabled = enabled,
            modifier = Modifier.testTag("style-preset-binding-toggle")
        ) {
            Text(
                stringResource(
                    if (state.expanded) R.string.style_preset_binding_toggle_collapse
                    else R.string.style_preset_binding_toggle_expand
                ),
                style = MaterialTheme.typography.labelLarge
            )
        }
        if (state.expanded) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.model,
                        onValueChange = { state.model = it },
                        enabled = enabled,
                        singleLine = true,
                        label = { Text(stringResource(R.string.style_preset_binding_model)) },
                        placeholder = {
                            Text(stringResource(R.string.style_preset_binding_placeholder_optional))
                        },
                        modifier = Modifier.fillMaxWidth().testTag("style-preset-field-bound-model")
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.steps,
                            onValueChange = { state.steps = it },
                            enabled = enabled,
                            singleLine = true,
                            label = { Text(stringResource(R.string.style_preset_binding_steps)) },
                            placeholder = {
                                Text(stringResource(R.string.style_preset_binding_placeholder_optional))
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("style-preset-field-bound-steps")
                        )
                        OutlinedTextField(
                            value = state.scale,
                            onValueChange = { state.scale = it },
                            enabled = enabled,
                            singleLine = true,
                            label = { Text(stringResource(R.string.style_preset_binding_scale)) },
                            placeholder = {
                                Text(stringResource(R.string.style_preset_binding_placeholder_optional))
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("style-preset-field-bound-scale")
                        )
                    }
                    OutlinedTextField(
                        value = state.sampler,
                        onValueChange = { state.sampler = it },
                        enabled = enabled,
                        singleLine = true,
                        label = { Text(stringResource(R.string.style_preset_binding_sampler)) },
                        placeholder = {
                            Text(stringResource(R.string.style_preset_binding_sampler_placeholder))
                        },
                        modifier = Modifier.fillMaxWidth().testTag("style-preset-field-bound-sampler")
                    )
                }
            }
        }
    }
}