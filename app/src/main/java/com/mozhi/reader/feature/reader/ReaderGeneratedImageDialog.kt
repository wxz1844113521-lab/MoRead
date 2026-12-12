package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustration.ImageGenerationTaskDetails
import com.mozhi.reader.feature.illustration.ImageGenerationTaskSummary
import com.mozhi.reader.feature.illustration.ImageTaskRevisionControls
import com.mozhi.reader.feature.illustration.imageGenerationTasks
import com.mozhi.reader.ui.components.ImageExportActions
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.theme.MoReadSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderGeneratedImageDialog(
    state: SelectionMediaUiState,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onReroll: (String, String, Boolean, Float?) -> Unit,
    onKeep: () -> Unit,
    onCancel: () -> Unit = {},
    onRetry: () -> Unit = {},
    onRewrite: suspend (String, String) -> String = { prompt, _ -> prompt },
    onRegenerate: () -> Unit = {}
) {
    var editablePrompt by remember(state.imagePath) { mutableStateOf(state.imagePrompt.orEmpty()) }
    var improvement by remember(state.imagePath) { mutableStateOf("") }
    var imageToImage by remember(state.imagePath) { mutableStateOf(false) }
    var strength by remember(state.imagePath) { mutableFloatStateOf(state.imageGeneration?.redrawStrength ?: 0.6f) }
    var details by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    val tasks = state.imageProgress.imageGenerationTasks(
        state.isImageWorking, state.imagePrompt.orEmpty(), state.imageRevisionAdvice,
        state.imageGeneration?.inputImagePath, state.imagePath
    ).map { it.copy(savedAudit = state.imageGeneration?.frozenRecipe?.savedAudit) }
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).padding(horizontal = MoReadSpacing.xl)) {
            Text(stringResource(R.string.image_task_reader_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = MoReadSpacing.s))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                ImageGenerationTaskSummary(tasks, { detailId = it; details = true })
                if (!state.isImageWorking && state.imagePath != null && state.imageGeneration != null) {
                    ImageTaskRevisionControls(editablePrompt, improvement, imageToImage, state.supportsImageToImage,
                        { editablePrompt = it }, { improvement = it }, { imageToImage = it }, !state.isImageWorking, onRewrite)
                    if (imageToImage && state.supportsRedrawStrength) com.mozhi.reader.feature.illustration.RedrawStrength(strength) { strength = it }
                    Text(stringResource(if (state.imageCandidate != null) R.string.reader_image_candidate_hidden
                        else R.string.reader_image_saved_local), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!state.isImageWorking) state.imagePath?.let { ImageExportActions(it) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = MoReadSpacing.m),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                if (state.isImageWorking) TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.image_task_cancel_action), color = palette.accent)
                } else if (state.imageGeneration != null && state.imagePath != null) {
                    TextButton(onClick = onKeep, enabled = state.imageCandidate != null) {
                        Text(stringResource(R.string.reader_image_keep))
                    }
                    TextButton(enabled = if (imageToImage) state.supportsImageToImage else editablePrompt.isNotBlank() && improvement.isBlank(),
                        onClick = { onReroll(editablePrompt, improvement, imageToImage, strength.takeIf { imageToImage && state.supportsRedrawStrength }); improvement = "" }) {
                        Text(stringResource(if (imageToImage) R.string.image_edit_mode_image else R.string.selection_image))
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.image_task_done)) }
            }
        }
    }
    if (details) ImageGenerationTaskDetails(tasks, detailId, { details = false },
        onCancel = if (state.isImageWorking) onCancel else null,
        onRetry = if (!state.isImageWorking) ({ onRetry() }) else null,
        onRegenerate = if (!state.isImageWorking) ({ details = false; onRegenerate() }) else null)
}
