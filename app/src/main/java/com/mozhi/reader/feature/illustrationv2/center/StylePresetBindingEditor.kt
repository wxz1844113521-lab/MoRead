package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.normalizeStylePixelSize
import com.mozhi.reader.core.media.NOVELAI_SAMPLERS

/** Snapshot of the active generation scheme used by the "use current settings" shortcut. */
data class StylePresetSchemeDefaults(
    val model: String = "",
    val sampler: String = "",
    val steps: Int? = null,
    val scale: Float? = null,
    val size: String? = null
)

internal val STYLE_PRESET_QUICK_MODELS = listOf("nai-diffusion-4-5-full", "nai-diffusion-5-full")

/** Editable holder for the optional style-preset model/sampling binding fields. */
internal class StylePresetBindingFields(initial: StylePreset) {
    var expanded by mutableStateOf(false)
    var model by mutableStateOf(initial.boundModel.orEmpty())
    var steps by mutableStateOf(initial.boundSteps?.toString().orEmpty())
    var scale by mutableStateOf(initial.boundScale?.let(::formatStyleScale).orEmpty())
    var sampler by mutableStateOf(initial.boundSampler.orEmpty())

    fun applyDefaults(defaults: StylePresetSchemeDefaults) {
        model = defaults.model.trim()
        sampler = defaults.sampler.trim()
        steps = defaults.steps?.toString().orEmpty()
        scale = defaults.scale?.let(::formatStyleScale).orEmpty()
    }

    fun clear() {
        model = ""
        sampler = ""
        steps = ""
        scale = ""
    }

    fun applyTo(preset: StylePreset): StylePreset = preset.copy(
        boundModel = model.trim().takeIf { it.isNotEmpty() },
        boundSteps = steps.trim().toIntOrNull()?.takeIf { it > 0 }?.coerceAtMost(50),
        boundScale = scale.trim().toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 10f),
        boundSampler = sampler.trim().takeIf { it.isNotEmpty() }
    )
}

internal fun StylePreset.hasAnyBinding(): Boolean =
    !boundModel.isNullOrBlank() || boundSteps != null || boundScale != null || !boundSampler.isNullOrBlank()

/** Paper-ink capsule used for quick size / model / sampler choices. */
@Composable
internal fun StylePresetPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer
    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val content = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = container,
        contentColor = content,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun StylePresetBindingSummary(state: StylePresetBindingFields): String {
    val model = shortStyleModelName(state.model)
    val steps = state.steps.trim().toIntOrNull()?.takeIf { it > 0 }
        ?.let { stringResource(R.string.style_preset_summary_steps, it) }
    val cfg = state.scale.trim().toFloatOrNull()?.takeIf { it.isFinite() }
        ?.let { stringResource(R.string.style_preset_summary_cfg, formatStyleScale(it)) }
    val parts = listOfNotNull(model, steps, cfg)
    if (parts.isNotEmpty()) return parts.joinToString(" · ")
    val sampler = state.sampler.trim().takeIf { it.isNotEmpty() }
    return sampler ?: stringResource(R.string.style_preset_binding_summary_follow)
}

/** Collapsible "generation parameters" card: quick pills plus custom model, steps/CFG and shortcuts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StylePresetBindingEditor(
    state: StylePresetBindingFields,
    enabled: Boolean,
    currentDefaults: StylePresetSchemeDefaults?,
    onSizeFilled: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = { state.expanded = !state.expanded },
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("style-preset-binding-toggle")
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.style_preset_binding_section_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    StylePresetBindingSummary(state),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("style-preset-binding-summary")
                )
                Icon(
                    if (state.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (state.expanded) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        stringResource(R.string.style_preset_binding_model),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_binding_model_none),
                            selected = state.model.isBlank(),
                            enabled = enabled,
                            onClick = { state.model = "" },
                            modifier = Modifier.testTag("style-preset-model-none")
                        )
                        STYLE_PRESET_QUICK_MODELS.forEach { model ->
                            StylePresetPill(
                                label = model,
                                selected = state.model.trim() == model,
                                enabled = enabled,
                                onClick = { state.model = model },
                                modifier = Modifier.testTag("style-preset-model-$model")
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.model,
                        onValueChange = { state.model = it },
                        enabled = enabled,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text(stringResource(R.string.style_preset_binding_model_custom_placeholder)) },
                        modifier = Modifier.fillMaxWidth().testTag("style-preset-field-bound-model")
                    )
                    Text(
                        stringResource(R.string.style_preset_binding_sampler),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val samplers = (NOVELAI_SAMPLERS + state.sampler.trim())
                        .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_binding_sampler_follow),
                            selected = state.sampler.isBlank(),
                            enabled = enabled,
                            onClick = { state.sampler = "" },
                            modifier = Modifier.testTag("style-preset-sampler-follow")
                        )
                        samplers.forEach { sampler ->
                            StylePresetPill(
                                label = sampler,
                                selected = state.sampler.trim() == sampler,
                                enabled = enabled,
                                onClick = { state.sampler = sampler },
                                modifier = Modifier.testTag("style-preset-sampler-$sampler")
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = state.steps,
                            onValueChange = { state.steps = it },
                            enabled = enabled,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            label = { Text(stringResource(R.string.style_preset_binding_steps)) },
                            placeholder = {
                                Text(currentDefaults?.steps?.toString() ?: "—")
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("style-preset-field-bound-steps")
                        )
                        OutlinedTextField(
                            value = state.scale,
                            onValueChange = { state.scale = it },
                            enabled = enabled,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            label = { Text(stringResource(R.string.style_preset_binding_scale)) },
                            placeholder = {
                                Text(currentDefaults?.scale?.let(::formatStyleScale) ?: "—")
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("style-preset-field-bound-scale")
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val defaults = currentDefaults ?: return@FilledTonalButton
                                state.applyDefaults(defaults)
                                onSizeFilled(normalizeStylePixelSize(defaults.size))
                            },
                            enabled = enabled && currentDefaults != null,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f).testTag("style-preset-fill-current")
                        ) {
                            Text(
                                stringResource(R.string.style_preset_binding_fill_current),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { state.clear() },
                            enabled = enabled,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f).testTag("style-preset-clear-binding")
                        ) {
                            Text(
                                stringResource(R.string.style_preset_binding_clear_all),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}