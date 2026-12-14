package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import com.mozhi.reader.ai.client.containsHan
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
        Column(Modifier.fillMaxWidth().testTag("image-prompt-languages"), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
            Text(stringResource(R.string.studio_prompt_cn), style = MaterialTheme.typography.labelLarge)
            MoReadTextField(state.promptChineseDraft, actions.chinesePrompt,
                Modifier.fillMaxWidth().testTag("prompt-chinese"), singleLine = false, minLines = 3)
            OutlinedButton(onClick = actions.composeChinesePrompt,
                enabled = !state.busy && state.configured && state.promptChineseDraft.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("rewrite-prompt-only")) {
                Text(stringResource(R.string.studio_rewrite))
            }
            TextButton(onClick = actions.translateEnglishPrompt,
                enabled = !state.busy && state.promptOverride.isNotBlank(), modifier = Modifier.align(androidx.compose.ui.Alignment.End)) {
                Text(stringResource(R.string.studio_translate))
            }
            Text(stringResource(R.string.studio_prompt_en), style = MaterialTheme.typography.labelLarge)
            MoReadTextField(state.promptOverride, actions.prompt,
                Modifier.fillMaxWidth().testTag("prompt-english"), singleLine = false, minLines = 4)
            if (state.promptOverride.containsHan()) Text(stringResource(R.string.studio_english_only),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        Text(stringResource(R.string.studio_generate_section), style = MaterialTheme.typography.labelLarge)
        Button(onClick = { actions.generate(false) }, enabled = !state.busy && state.configured && !state.promptOverride.containsHan() &&
            (!state.imageToImage || state.capabilities.imageToImage), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (state.imageToImage) R.string.image_edit_apply_image else R.string.image_edit_generate))
        }
    }
}

@Composable
internal fun RedrawStrength(strength: Float, onChange: (Float) -> Unit) {
    Text(stringResource(R.string.image_redraw_strength, (strength * 100).toInt()))
    Slider(value = strength, onValueChange = onChange, valueRange = 0f..1f)
}
