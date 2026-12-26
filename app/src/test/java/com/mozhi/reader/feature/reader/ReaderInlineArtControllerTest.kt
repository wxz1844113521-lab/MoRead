package com.mozhi.reader.feature.reader

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderInlineArtControllerTest {
    private val media = mockk<AiMediaGenerationService>()
    private val illustrations = mockk<IllustrationRepository>()
    private val settingsStore = mockk<ImageApiSettingsStore>()
    private val composer = mockk<ImagePromptComposer>()

    private val v5 = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI, baseUrl = "https://example.test",
        model = "nai-diffusion-5-full", size = "1024x1024"
    )
    private val v45 = v5.copy(model = "nai-diffusion-4-5-full")

    @Test fun performRedrawSendsStrippedPromptThroughAndReplacesKeepingHistory() = runTest {
        coEvery { settingsStore.current() } returns v5
        val prompts = mutableListOf<String>()
        val candidate = candidate(id = 2L)
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), capture(prompts), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns candidate
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate

        controller(backgroundScope).performRedraw(1L, art("1girl, snow （备注）"))

        assertEquals(listOf("1girl, snow"), prompts)
        coVerify(exactly = 1) {
            illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = true, replace = art("1girl, snow （备注）"))
        }
    }

    @Test fun performPromptEditTranslatesChineseForNonV5AndSkipsComposerForV5() = runTest {
        val prompts = mutableListOf<String>()
        val candidate = candidate(id = 2L)
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), capture(prompts), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns candidate
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate

        coEvery { settingsStore.current() } returns v45
        // compose gets stripped notes before translation
        coEvery { composer.compose("白发少女", negative = false, planSettings = v45) } returns "1girl, white hair, smile"
        val controller = controller(backgroundScope)
        controller.performPromptEdit(1L, art("old"), "白发少女（微笑）", "")
        assertEquals(listOf("1girl, white hair, smile"), prompts)
        coVerify(exactly = 1) { composer.compose("白发少女", negative = false, planSettings = v45) }

        coEvery { settingsStore.current() } returns v5
        controller.performPromptEdit(1L, art("old"), "白发少女", "")
        assertEquals("白发少女", prompts.last())
        coVerify(exactly = 1) { composer.compose(any(), any(), any(), any()) }
    }

    @Test fun blankPromptIsRejectedWithoutCallingImageService() = runTest {
        coEvery { settingsStore.current() } returns v5
        var caught: Throwable? = null
        try {
            controller(backgroundScope).performPromptEdit(1L, art("old"), "（只有备注）", "")
        } catch (error: Throwable) {
            caught = error
        }
        assertTrue(caught is BlankInlinePromptException)
        coVerify(exactly = 0) { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(),
            any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test fun performAiTweakRevisesPromptAndReplacesArt() = runTest {
        coEvery { settingsStore.current() } returns v5
        coEvery { composer.revise("1girl, snow", any(), planSettings = v5, preferUncensored = true) } returns "1girl, smile, snow（自然）"
        val prompts = mutableListOf<String>()
        val candidate = candidate(id = 2L)
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), capture(prompts), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns candidate
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate

        controller(backgroundScope).performAiTweak(1L, art("1girl, snow"), "改成笑脸")

        assertEquals(listOf("1girl, smile, snow"), prompts)
        coVerify(exactly = 1) { illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = true, replace = art("1girl, snow")) }
    }

    @Test fun inPlaceRedrawingFlagTracksBackgroundJobAndBusyEmitsMessage() = runTest {
        coEvery { settingsStore.current() } returns v5
        val gate = CompletableDeferred<Unit>()
        val candidate = candidate(id = 2L)
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers { gate.await(); candidate }
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = controller(CoroutineScope(dispatcher))
        val messages = mutableListOf<Int>()
        val collector = backgroundScope.launch {
            controller.messages.collect { messages += (it as? UiText.Resource)?.id ?: -1 }
        }
        runCurrent()

        controller.redrawInPlace(1L, art("1girl, snow"))
        controller.redrawInPlace(1L, art("1girl, snow"))
        runCurrent()
        assertTrue(1L in controller.inPlaceRedrawingIds.value)
        assertEquals(listOf(R.string.reader_art_inline_busy), messages)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(1L in controller.inPlaceRedrawingIds.value)
        coVerify(exactly = 1) { illustrations.keepStudioCandidate(candidate, any(), any()) }
        collector.cancel()
    }

    private fun controller(scope: CoroutineScope) = ReaderInlineArtController(
        context = mockk<Context>(relaxed = true),
        media = media,
        illustrations = illustrations,
        settingsStore = settingsStore,
        promptComposer = composer,
        scope = scope
    )

    private fun art(prompt: String) = IllustrationEntity(
        id = 1L, bookId = 1L, chapterIndex = 0, charOffset = 20, textAnchorJson = "anchor",
        sourceText = "雪夜", imagePath = "old.png", prompt = prompt, recipeJson = "{}", createdAt = 1L
    )

    private fun candidate(id: Long) = IllustrationEntity(
        id = id, bookId = 1L, chapterIndex = 0, charOffset = 20, textAnchorJson = "anchor",
        sourceText = "雪夜", imagePath = "new.png", prompt = "1girl, snow", recipeJson = "{}", createdAt = 2L
    )
}