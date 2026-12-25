package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.normalizeStylePixelSize
import com.mozhi.reader.core.media.NOVELAI_SAMPLERS
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.theme.sectionHairline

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

/** Quiet paper-ink capsule used for single-row size / model / sampler choices. */
@Composable
internal fun StylePresetPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
    else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f)
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = container,
        contentColor = content,
        border = if (selected) null else BorderStroke(0.6.dp, sectionHairline()),
        modifier = modifier
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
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

/**
 * Collapsible paper-ink "generation parameters" group: single-row scrollable pills for
 * model/sampler, compact numeric inputs paired with optional wheel pickers for steps & CFG.
 */
@Composable
internal fun StylePresetBindingEditor(
    state: StylePresetBindingFields,
    enabled: Boolean,
    currentDefaults: StylePresetSchemeDefaults?,
    onSizeFilled: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var showStepsWheel by remember { mutableStateOf(false) }
    var showScaleWheel by remember { mutableStateOf(false) }
    val followLabel = stringResource(R.string.v140_style_wheel_follow_option)

    PaperInkGroupCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("style-preset-binding-toggle")
                .clickable(enabled = enabled) { state.expanded = !state.expanded }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    stringResource(R.string.style_preset_binding_section_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (!state.expanded) {
                    Text(
                        stringResource(R.string.v140_style_editor_binding_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                StylePresetBindingSummary(state),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("style-preset-binding-summary")
            )
            Icon(
                if (state.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        if (state.expanded) {
            PaperInkRowDivider(startIndent = 14.dp)
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.style_preset_binding_model),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                PaperInkInputField(
                    value = state.model,
                    onValueChange = { state.model = it },
                    enabled = enabled,
                    singleLine = true,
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
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                // Single-row wheel-picker triggers alongside compact editable fields.
                PaperInkWheelTriggerRow(
                    label = stringResource(R.string.v140_style_binding_steps_row),
                    valueText = state.steps.trim().ifBlank { followLabel },
                    enabled = enabled,
                    onClick = { showStepsWheel = true },
                    modifier = Modifier.testTag("style-preset-steps-wheel-trigger")
                )
                PaperInkWheelTriggerRow(
                    label = stringResource(R.string.v140_style_binding_scale_row),
                    valueText = state.scale.trim().ifBlank { followLabel },
                    enabled = enabled,
                    onClick = { showScaleWheel = true },
                    modifier = Modifier.testTag("style-preset-scale-wheel-trigger")
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PaperInkInputField(
                        value = state.steps,
                        onValueChange = { state.steps = it },
                        enabled = enabled,
                        singleLine = true,
                        label = { Text(stringResource(R.string.style_preset_binding_steps)) },
                        placeholder = { Text(currentDefaults?.steps?.toString() ?: "—") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("style-preset-field-bound-steps")
                    )
                    PaperInkInputField(
                        value = state.scale,
                        onValueChange = { state.scale = it },
                        enabled = enabled,
                        singleLine = true,
                        label = { Text(stringResource(R.string.style_preset_binding_scale)) },
                        placeholder = { Text(currentDefaults?.scale?.let(::formatStyleScale) ?: "—") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("style-preset-field-bound-scale")
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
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
                    TextButton(
                        onClick = { state.clear() },
                        enabled = enabled,
                        modifier = Modifier.testTag("style-preset-clear-binding")
                    ) {
                        Text(
                            stringResource(R.string.style_preset_binding_clear_all),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showStepsWheel) {
        val options = buildList {
            add(MoReadWheelOption(0, followLabel))
            for (value in listOf(12, 16, 20, 24, 28, 32, 36, 40, 44, 50)) {
                add(MoReadWheelOption(value, stringResource(R.string.style_preset_summary_steps, value)))
            }
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v140_style_wheel_steps_title),
            options = options,
            selectedValue = state.steps.trim().toIntOrNull() ?: 0,
            hint = stringResource(R.string.v140_style_wheel_steps_hint),
            onDismiss = { showStepsWheel = false },
            onConfirm = { picked ->
                state.steps = if (picked <= 0) "" else picked.toString()
                showStepsWheel = false
            }
        )
    }
    if (showScaleWheel) {
        val options = buildList {
            add(MoReadWheelOption(0, followLabel))
            for (tenths in 20..100 step 5) {
                val value = tenths / 10f
                add(MoReadWheelOption(tenths, formatStyleScale(value)))
            }
        }
        val currentTenths = state.scale.trim().toFloatOrNull()?.let { (it * 10f).toInt() } ?: 0
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v140_style_wheel_scale_title),
            options = options,
            selectedValue = currentTenths,
            hint = stringResource(R.string.v140_style_wheel_scale_hint),
            onDismiss = { showScaleWheel = false },
            onConfirm = { picked ->
                state.scale = if (picked <= 0) "" else formatStyleScale(picked / 10f)
                showScaleWheel = false
            }
        )
    }
}
