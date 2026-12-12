package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.client.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.media.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class StudioGenerationSchemeTest {
    private val clients = mockk<AiClientFactory>()
    private val settings = mockk<ImageApiSettingsStore>()
    private val client = mockk<ImageGenerationClient> {
        every { capabilities } returns ImageCapabilities(tags = true)
    }
    private val style = StyleSpec(natural = "new style", negative = "blur", referenceIds = listOf("existing-ref"))

    @Test fun applyPreservesHandwrittenDraftAndReplansWithoutPersisting() = runTest {
        coEvery { clients.imageGeneration("background") } returns ResolvedImageGeneration(client, "New model")
        val state = MutableStateFlow(StudioState(imagePurpose = ImagePurpose.BACKGROUND,
            recipe = ImageRecipe(backend = "Old model"), promptOverride = "my prompt", promptDirty = true,
            negativeOverride = "my negative", negativeDirty = true))
        StudioGenerationScheme(state, clients, settings).apply(ImageSchemeSelection("background", style))
        assertNull(state.value.recipe)
        assertEquals("my prompt", state.value.promptOverride)
        assertEquals("my negative", state.value.negativeOverride)
        assertEquals(style, state.value.sessionStyle)
        assertEquals("background", state.value.selectedModelPresetId)
        assertTrue(state.value.useReferences)
        coVerify(exactly = 0) { settings.setCategoryModel(any(), any()) }
    }

    @Test fun explicitReplaceClearsDraftAndSavesOnlySelectedCategory() = runTest {
        coEvery { clients.imageGeneration() } returns ResolvedImageGeneration(client, "Current model")
        coEvery { settings.setCategoryModel(ImageModelCategory.SPRITE, null) } just Runs
        val state = MutableStateFlow(StudioState(imagePurpose = ImagePurpose.SPRITE,
            promptOverride = "handwritten", promptDirty = true, negativeOverride = "negative", negativeDirty = true))
        StudioGenerationScheme(state, clients, settings).apply(ImageSchemeSelection(null, style, true, true))
        assertEquals("", state.value.promptOverride)
        assertEquals("", state.value.negativeOverride)
        assertFalse(state.value.hasManualPrompt)
        coVerify(exactly = 1) { settings.setCategoryModel(ImageModelCategory.SPRITE, null) }
        coVerify(exactly = 0) { settings.setCategoryModel(ImageModelCategory.CG, any()) }
    }

    @Test fun failedResolutionDoesNotWriteDefaultsOrReplaceDraft() = runTest {
        coEvery { clients.imageGeneration("missing") } throws IllegalStateException("missing key")
        val original = StudioState(promptOverride = "draft", promptDirty = true)
        val state = MutableStateFlow(original)
        try { StudioGenerationScheme(state, clients, settings).apply(ImageSchemeSelection("missing", style, true))
            fail("Expected resolution failure") } catch (_: IllegalStateException) { }
        assertEquals(original, state.value)
        coVerify(exactly = 0) { settings.setCategoryModel(any(), any()) }
    }

    @Test fun delayedResolutionCannotApplyToAnotherCategory() = runTest {
        val resolved = CompletableDeferred<ResolvedImageGeneration>()
        coEvery { clients.imageGeneration("slow") } coAnswers { resolved.await() }
        val state = MutableStateFlow(StudioState(imagePurpose = ImagePurpose.BACKGROUND))
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            StudioGenerationScheme(state, clients, settings).apply(ImageSchemeSelection("slow", style, true))
        }
        state.value = state.value.copy(imagePurpose = ImagePurpose.CG)
        resolved.complete(ResolvedImageGeneration(client, "Slow"))
        job.join()
        assertNull(state.value.sessionStyle)
        coVerify(exactly = 0) { settings.setCategoryModel(any(), any()) }
    }
}
