package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.components.MoReadTextField
import com.mozhi.reader.ui.theme.MoReadSpacing

@Composable
internal fun ImageRevisionEditor(state: StudioState, actions: StudioActions) {
    val modes = listOf(stringResource(R.string.image_edit_mode_prompt), stringResource(R.string.image_edit_mode_image))
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        MoReadSegmented(listOf(false, true), state.imageToImage, actions.editMode) {
            modes[if (it) 1 else 0]
        }
        if (state.imageToImage && state.capabilities.supportsRedrawStrength) RedrawStrength(state.editStrength, actions.editStrength)
        MoReadTextField(state.revisionAdvice, actions.revisionAdvice,
            label = stringResource(R.string.image_edit_advice), singleLine = false, minLines = 2)
        MoReadTextField(state.promptOverride, actions.prompt,
            label = stringResource(R.string.image_studio_prompt), singleLine = false, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            if (!state.imageToImage) TextButton(onClick = actions.revisePrompt,
                enabled = !state.busy && state.revisionAdvice.isNotBlank()) {
                Text(stringResource(R.string.image_edit_rewrite_action))
            }
            Button(onClick = { actions.generate(false) }, enabled = !state.busy && state.configured &&
                (!state.imageToImage || state.capabilities.imageToImage)) {
                Text(stringResource(if (state.imageToImage) R.string.image_edit_apply_image else R.string.selection_image))
            }
        }
    }
}

@Composable
internal fun RedrawStrength(strength: Float, onChange: (Float) -> Unit) {
    Text(stringResource(R.string.image_redraw_strength, (strength * 100).toInt()))
    Slider(value = strength, onValueChange = onChange, valueRange = 0f..1f)
}
