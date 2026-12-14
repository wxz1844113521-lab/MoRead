package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.media.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal data class ImageSchemeSelection(
    val modelPresetId: String?,
    val style: StyleSpec,
    val saveCategoryDefault: Boolean = false,
    val replaceEditedPrompt: Boolean = false,
    val saveBookStyleDefault: Boolean = false,
    val saveGlobalStyleDefault: Boolean = false
)

/** Changes only the current draft unless the user explicitly saves this category's default. */
internal class StudioGenerationScheme(
    private val state: MutableStateFlow<StudioState>,
    private val clients: AiClientFactory,
    private val settings: ImageApiSettingsStore
) {
    suspend fun apply(selection: ImageSchemeSelection) {
        val original = state.value
        val resolved = selection.modelPresetId?.let { clients.imageGeneration(it) } ?: clients.imageGeneration()
        if (state.value.imagePurpose != original.imagePurpose || state.value.bookId != original.bookId) return
        if (selection.saveCategoryDefault) {
            settings.setCategoryModel(ImageModelCategory.forPurpose(original.imagePurpose), selection.modelPresetId)
        }
        state.update { current ->
            val reset = selection.replaceEditedPrompt
            current.copy(selectedModelPresetId = selection.modelPresetId, modelSelectionExplicit = true,
                sessionStyle = selection.style, styleDraft = selection.style,
                useReferences = current.useReferences || selection.style.referenceIds.isNotEmpty(),
                backend = resolved.label, capabilities = resolved.client.capabilities, configured = true,
                billingSummary = resolved.billingSummary,
                // Re-plan using the selected model's dialect; never relabel an old model's shot.
                recipe = null,
                promptOverride = if (reset || !current.promptDirty) "" else current.promptOverride,
                promptEditMode = if (reset) PromptEditMode.SCENE else current.promptEditMode,
                sceneDirection = if (reset) "" else current.sceneDirection,
                negativeOverride = if (reset || !current.negativeDirty) "" else current.negativeOverride,
                promptDirty = !reset && current.promptDirty, negativeDirty = !reset && current.negativeDirty,
                sceneDirty = !reset && current.sceneDirty)
        }
    }

    suspend fun refresh() {
        val original = state.value
        val id = if (original.modelSelectionExplicit) original.selectedModelPresetId
            else settings.categoryPresetId(original.imagePurpose)
        val resolved = id?.let { clients.imageGeneration(it) } ?: clients.imageGeneration()
        if (state.value.imagePurpose != original.imagePurpose || state.value.bookId != original.bookId) return
        state.update { it.copy(configured = true, capabilities = resolved.client.capabilities,
            backend = resolved.label, billingSummary = resolved.billingSummary) }
    }
}
