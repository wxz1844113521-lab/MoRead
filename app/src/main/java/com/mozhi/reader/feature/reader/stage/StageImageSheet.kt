package com.mozhi.reader.feature.reader.stage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustration.ImageGenerationTaskDetails
import com.mozhi.reader.feature.illustration.ImageGenerationTaskSummary
import com.mozhi.reader.feature.illustration.ImageTaskRevisionControls
import com.mozhi.reader.feature.illustration.imageGenerationTasks
import com.mozhi.reader.feature.reader.SelectionMediaUiState
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.theme.MoReadSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StageImageSheet(
    state: SelectionMediaUiState,
    palette: StagePalette,
    fonts: StageFonts,
    onReroll: (String, String, Boolean, Float?) -> Unit,
    onCancel: () -> Unit = {}, onKeep: () -> Unit = {},
    onRetry: () -> Unit = {},
    onRewrite: suspend (String, String) -> String = { prompt, _ -> prompt },
    onRegenerate: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var editablePrompt by remember(state.imagePath) { mutableStateOf(state.imagePrompt.orEmpty()) }
    var improvement by remember(state.imagePath) { mutableStateOf("") }
    var imageToImage by remember(state.imagePath) { mutableStateOf(false) }
    var strength by remember(state.imagePath) { mutableFloatStateOf(state.imageGeneration?.redrawStrength ?: 0.6f) }
    var details by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    val tasks = state.imageProgress.imageGenerationTasks(state.isImageWorking, state.imagePrompt.orEmpty(),
        state.imageGeneration?.imageEditAdvice.orEmpty(), state.imageGeneration?.inputImagePath, state.imagePath)
    StageSurfaceTheme(palette) {
    MoReadBottomSheet(onDismissRequest = onDismiss, containerColor = palette.slip.copy(alpha = 1f), contentColor = palette.ink) {
        Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).padding(horizontal = MoReadSpacing.xl)) {
            Text(stringResource(R.string.stage_image_title), color = palette.ink,
                fontFamily = fonts.brush ?: fonts.body,
                fontSize = if (fonts.brush != null) 24.sp else 18.sp,
                fontWeight = if (fonts.brush != null) FontWeight.Normal else FontWeight.SemiBold)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(top = MoReadSpacing.m), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                ImageGenerationTaskSummary(tasks, { detailId = it; details = true })
                if (!state.isImageWorking && state.imagePath != null && state.imageGeneration != null) {
                    ImageTaskRevisionControls(editablePrompt, improvement, imageToImage, state.supportsImageToImage,
                        { editablePrompt = it }, { improvement = it }, { imageToImage = it }, !state.isImageWorking, onRewrite)
                    if (imageToImage && state.supportsRedrawStrength) com.mozhi.reader.feature.illustration.RedrawStrength(strength) { strength = it }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = MoReadSpacing.m),
                horizontalArrangement = Arrangement.End) {
                if (state.isImageWorking) TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.stage_image_cancel), color = palette.inkSoft, fontFamily = fonts.body)
                }
                if (state.imageGeneration != null && state.imagePath != null && !state.isImageWorking) {
                    if (state.imageCandidate != null) TextButton(onClick = onKeep) { Text(stringResource(R.string.reader_image_keep)) }
                    TextButton(enabled = if (imageToImage) state.supportsImageToImage else editablePrompt.isNotBlank() && improvement.isBlank(),
                        onClick = { onReroll(editablePrompt, improvement, imageToImage, strength.takeIf { imageToImage && state.supportsRedrawStrength }); improvement = "" }) {
                        Text(stringResource(R.string.stage_image_revise), color = palette.accent, fontFamily = fonts.body)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.stage_image_collapse), color = palette.ink, fontFamily = fonts.body)
                }
            }
        }
    }
    if (details) ImageGenerationTaskDetails(tasks, detailId, { details = false },
        onCancel = if (state.isImageWorking) onCancel else null,
        onRetry = { onRetry() }, onRegenerate = { details = false; onRegenerate() })
}
}
