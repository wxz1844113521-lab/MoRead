package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.LinkedDirectorModes
import com.mozhi.reader.core.media.samplerOptions
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import java.util.Locale

@Composable
internal fun SchemeEditorWheelsAndDialogs(
    provider: ImageApiProvider,
    freeTierOnly: Boolean,
    steps: Int,
    scale: Float,
    sampler: String,
    showStepsWheel: Boolean,
    showScaleWheel: Boolean,
    showSamplerWheel: Boolean,
    showDeleteKeyConfirm: Boolean,
    onStepsDismiss: () -> Unit,
    onStepsConfirm: (Int) -> Unit,
    onScaleDismiss: () -> Unit,
    onScaleConfirm: (Float) -> Unit,
    onSamplerDismiss: () -> Unit,
    onSamplerConfirm: (String) -> Unit,
    onDeleteKeyDismiss: () -> Unit,
    onDeleteKeyConfirm: () -> Unit
) {
    if (showStepsWheel) {
        val max = if (freeTierOnly) 28 else 50
        MoReadWheelPickerSheet(
            title = stringResource(R.string.iv2_center_settings_steps),
            options = (1..max).map { MoReadWheelOption(it, it.toString()) },
            selectedValue = steps.coerceIn(1, max),
            onDismiss = onStepsDismiss,
            onConfirm = onStepsConfirm
        )
    }
    if (showScaleWheel) {
        val opts = (10..100 step 5).map { MoReadWheelOption(it, String.format(Locale.ROOT, "%.1f", it / 10f)) }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.iv2_center_settings_scale),
            options = opts,
            selectedValue = (scale * 10f).toInt().coerceIn(10, 100),
            onDismiss = onScaleDismiss,
            onConfirm = { onScaleConfirm(it / 10f) }
        )
    }
    if (showSamplerWheel) {
        val samplers = ImageApiProvider.NOVELAI.samplerOptions()
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v1398_scheme_sampler_label),
            options = samplers.mapIndexed { index, item -> MoReadWheelOption(index, item) },
            selectedValue = samplers.indexOf(sampler).coerceAtLeast(0),
            onDismiss = onSamplerDismiss,
            onConfirm = { selectedIndex -> onSamplerConfirm(samplers.getOrElse(selectedIndex) { samplers.first() }) }
        )
    }
    if (showDeleteKeyConfirm) {
        AlertDialog(
            onDismissRequest = onDeleteKeyDismiss,
            title = { Text(stringResource(R.string.v133_image_gen_delete_key_title)) },
            text = { Text(stringResource(R.string.v133_image_gen_delete_key_message)) },
            confirmButton = {
                TextButton(
                    onClick = onDeleteKeyConfirm,
                    modifier = Modifier.testTag("center-settings-key-delete-confirm")
                ) { Text(stringResource(R.string.v133_image_gen_delete_key_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    onClick = onDeleteKeyDismiss,
                    modifier = Modifier.testTag("center-settings-key-delete-cancel")
                ) { Text(stringResource(R.string.v133_image_gen_delete_key_cancel)) }
            }
        )
    }
}

@Composable
internal fun LinkedStylePickerDialog(
    styles: List<StylePreset>,
    selectedId: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v1398_scheme_link_style_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DialogCheckRow(
                    label = stringResource(R.string.v1398_scheme_link_none),
                    selected = selectedId.isNullOrBlank(),
                    tag = "scheme-link-style-none",
                    onClick = { onSelect(null) }
                )
                styles.forEach { style ->
                    DialogCheckRow(
                        label = stylePresetName(style),
                        selected = selectedId == style.id,
                        tag = "scheme-link-style-${style.id}",
                        onClick = { onSelect(style.id) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
internal fun LinkedDirectorPickerDialog(
    stPresets: List<StPresetDocument>,
    linkedDirectorMode: String?,
    linkedStPresetId: String?,
    onDismiss: () -> Unit,
    onSelect: (mode: String?, stId: String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v1398_scheme_link_director_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DialogCheckRow(
                    label = stringResource(R.string.v1398_scheme_link_none),
                    selected = linkedDirectorMode.isNullOrBlank() && linkedStPresetId.isNullOrBlank(),
                    tag = "scheme-link-director-none",
                    onClick = { onSelect(null, null) }
                )
                DialogCheckRow(
                    label = stringResource(R.string.v139_recipe_mode_builtin),
                    selected = linkedDirectorMode == LinkedDirectorModes.BUILTIN,
                    tag = "scheme-link-director-builtin",
                    onClick = { onSelect(LinkedDirectorModes.BUILTIN, null) }
                )
                stPresets.forEach { st ->
                    DialogCheckRow(
                        label = st.name,
                        selected = linkedDirectorMode == LinkedDirectorModes.ST && linkedStPresetId == st.id,
                        tag = "scheme-link-director-st-${st.id}",
                        onClick = { onSelect(LinkedDirectorModes.ST, st.id) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun DialogCheckRow(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (selected) {
            Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
