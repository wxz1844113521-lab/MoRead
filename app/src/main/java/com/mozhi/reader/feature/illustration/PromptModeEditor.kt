package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.RecipeAssembler
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.components.MoReadTextField
import com.mozhi.reader.ui.theme.MoReadSpacing

/** Shared two-mode editor for the full panel and the image-to-image revision panel. */
@Composable
internal fun PromptModeEditor(
    state: StudioState,
    actions: StudioActions,
    exactPromptTestTag: String = "prompt-positive"
) {
    val sceneLabel = stringResource(R.string.image_prompt_mode_scene)
    val exactLabel = stringResource(R.string.image_prompt_mode_exact)
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        Text(stringResource(R.string.image_prompt_edit_mode), style = MaterialTheme.typography.labelLarge)
        MoReadSegmented(
            listOf(PromptEditMode.SCENE, PromptEditMode.EXACT),
            state.promptEditMode,
            actions.promptEditMode,
            Modifier.fillMaxWidth().testTag("prompt-edit-mode")
        ) {
            if (it == PromptEditMode.SCENE) sceneLabel else exactLabel
        }
        Text(
            stringResource(if (state.promptEditMode == PromptEditMode.SCENE) {
                R.string.image_prompt_scene_hint
            } else {
                R.string.image_prompt_exact_hint
            }),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.promptEditMode == PromptEditMode.SCENE) {
            MoReadTextField(
                state.sceneDirection,
                actions.sceneDirection,
                Modifier.fillMaxWidth().testTag("scene-direction"),
                label = stringResource(R.string.image_prompt_scene_direction),
                singleLine = false,
                minLines = 3,
                maxLines = 6
            )
            val preview = state.recipe?.let { RecipeAssembler.assemble(it, state.capabilities).prompt }.orEmpty()
            if (preview.isNotBlank()) {
                MoReadTextField(
                    preview,
                    {},
                    Modifier.fillMaxWidth().testTag("assembled-prompt-preview"),
                    label = stringResource(R.string.image_prompt_assembled_preview),
                    singleLine = false,
                    minLines = 3,
                    readOnly = true,
                    maxLines = 8
                )
            }
        } else {
            MoReadTextField(
                state.promptOverride,
                actions.prompt,
                Modifier.fillMaxWidth().testTag(exactPromptTestTag),
                label = stringResource(R.string.image_studio_prompt),
                singleLine = false,
                minLines = 4,
                maxLines = 8
            )
            if (state.promptOverride.containsHan()) {
                Text(
                    stringResource(R.string.studio_english_only),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
