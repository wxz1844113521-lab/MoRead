package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageGenerationEvent
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRequestAudit
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.media.observeImageGeneration
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageBillingRisk
import com.mozhi.reader.feature.illustration.GenerationProgress
import com.mozhi.reader.feature.illustration.GenerationStage
import io.mockk.coEvery
import io.mockk.every
import com.mozhi.reader.ai.media.ImageCapabilities
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderImageGenerationControllerTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun firstRequestHasTaskBeforeAnyImageAndUsesObservedPhases() = runTest {
        val finish = CompletableDeferred<IllustrationEntity>()
        val fixture = Fixture(this)
        fixture.generate = {
            observeImageGeneration(ImageGenerationEvent.Channel("test channel", "test model"))
            observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Requesting))
            val image = finish.await()
            observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Persisting))
            image
        }
        fixture.controller.generate(generation, "prompt")
        assertTrue(fixture.state.value.isImageWorking)
        assertNotNull(fixture.state.value.imageGeneration)
        assertNull(fixture.state.value.imagePath)
        assertEquals(ImageGenerationPhase.Preparing, fixture.current.phases.single().phase)
        runCurrent()
        assertEquals("test channel", fixture.current.channel)
        assertEquals("test model", fixture.current.model)
        finish.complete(image())
        runCurrent()
        assertFalse(fixture.state.value.isImageWorking)
        assertEquals(GenerationStage.Finished, fixture.state.value.imageProgress.stage)
        assertEquals(listOf(ImageGenerationPhase.Preparing, ImageGenerationPhase.Requesting,
            ImageGenerationPhase.Persisting), fixture.current.phases.map { it.phase })
        assertTrue(fixture.current.phases.all { it.endedAt != null })
        assertNotNull(fixture.current.endedAt)
        assertEquals(1, fixture.stoppedAudio)
    }

    @Test
    fun failureClosesActualFailedStageAndLeavesOriginalSelectionForRetry() = runTest {
        val fixture = Fixture(this)
        fixture.generate = {
            observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Requesting))
            throw IllegalStateException("provider unavailable")
        }
        fixture.controller.generate(generation, "prompt")
        runCurrent()
        assertEquals("provider unavailable", fixture.current.error)
        assertEquals(ImageGenerationPhase.Requesting, fixture.current.phases.last().phase)
        assertTrue(fixture.current.phases.all { it.endedAt != null })
        assertFalse(fixture.state.value.isImageWorking)
        assertEquals(generation.sourceText, fixture.state.value.imageGeneration?.sourceText)
        assertEquals(generation.textAnchorJson, fixture.state.value.imageGeneration?.textAnchorJson)
        assertEquals(1, fixture.messages.size)
    }

    @Test
    fun timeoutEndsTraceAndDoesNotAutomaticallyRetry() = runTest {
        val fixture = Fixture(this, timeoutMs = 25)
        fixture.generate = {
            observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Requesting))
            awaitCancellation()
        }
        fixture.controller.generate(generation, "prompt")
        runCurrent()
        advanceTimeBy(25)
        runCurrent()
        assertFalse(fixture.state.value.isImageWorking)
        assertNotNull(fixture.current.endedAt)
        assertTrue(fixture.current.error.isNotBlank())
        assertFalse(fixture.current.cancelled)
        assertEquals(1, fixture.calls)
        assertEquals(1, fixture.messages.size)
    }

    @Test
    fun cancelClosesTraceAndLateCandidateIsDiscardedWithoutReopening() = runTest {
        val finish = CompletableDeferred<IllustrationEntity>()
        val fixture = Fixture(this)
        fixture.generate = { withContext(NonCancellable) { finish.await() } }
        fixture.controller.generate(generation, "prompt")
        runCurrent()
        assertTrue(fixture.controller.cancel())
        assertTrue(fixture.current.cancelled)
        assertNotNull(fixture.current.endedAt)
        fixture.controller.dismiss()
        finish.complete(image())
        runCurrent()
        assertNull(fixture.state.value.imageGeneration)
        assertNull(fixture.state.value.imagePath)
        assertTrue(fixture.state.value.imageProgress.preparationTrace.attempts.isEmpty())
        coVerify(exactly = 1) { fixture.media.discardSelectionCandidate(7, "/test/result.png") }
    }

    @Test
    fun manualRetryRetainsFailureHistoryAndTracksPromptRevisionInSameAttempt() = runTest {
        val revision = CompletableDeferred<String>()
        val fixture = Fixture(this)
        fixture.generate = { throw IllegalArgumentException("first failure") }
        fixture.controller.generate(generation, "first prompt")
        runCurrent()
        coEvery { fixture.media.revisePrompt("first prompt", "warmer light") } coAnswers { revision.await() }
        fixture.generate = { image(prompt = "revised prompt") }
        fixture.controller.reroll("first prompt", "warmer light", imageToImage = false)
        runCurrent()
        assertEquals(2, fixture.state.value.imageProgress.preparationTrace.attempts.size)
        assertEquals("first failure", fixture.state.value.imageProgress.preparationTrace.attempts.first().error)
        assertNull(fixture.current.endedAt)
        assertEquals(ImageGenerationPhase.Preparing, fixture.current.phases.single().phase)
        assertEquals("warmer light", fixture.state.value.imageRevisionAdvice)
        revision.complete("revised prompt")
        runCurrent()
        assertNotNull(fixture.current.endedAt)
        assertEquals("", fixture.current.error)
        assertEquals(2, fixture.calls)
        assertEquals("revised prompt", fixture.state.value.imageGeneration?.basePrompt)
        assertEquals(2, fixture.state.value.imageProgress.preparationTrace.attempts.size)
    }

    @Test
    fun promptRevisionFailureAndCancellationBothEndPreparingTrace() = runTest {
        val fixture = Fixture(this, initial = SelectionMediaUiState(imageGeneration = generation,
            imagePath = "/test/old.png"))
        coEvery { fixture.media.revisePrompt(any(), any()) } throws IllegalStateException("rewrite unavailable")
        fixture.controller.reroll("prompt", "change light", false)
        runCurrent()
        assertEquals("rewrite unavailable", fixture.current.error)
        assertNotNull(fixture.current.phases.single().endedAt)
        coEvery { fixture.media.revisePrompt(any(), any()) } coAnswers { awaitCancellation() }
        fixture.controller.reroll("prompt", "change pose", false)
        runCurrent()
        assertTrue(fixture.controller.cancel())
        runCurrent()
        assertTrue(fixture.current.cancelled)
        assertNotNull(fixture.current.endedAt)
        assertEquals(0, fixture.calls)
        assertEquals(2, fixture.state.value.imageProgress.preparationTrace.attempts.size)
    }

    @Test
    fun imageToImageUsesOneShotPathKeepsCandidateHiddenAndCleansReplacedPreview() = runTest {
        val original = image("/test/old.png")
        val fixture = Fixture(this, initial = SelectionMediaUiState(imageGeneration = generation,
            imagePath = original.imagePath, imageCandidate = original))
        fixture.controller.reroll("prompt", "change pose", imageToImage = true)
        runCurrent()
        assertEquals(false, fixture.persist)
        assertEquals(original.imagePath, fixture.inputImagePath)
        assertEquals("change pose", fixture.imageEditAdvice)
        assertEquals(generation.sourceText, fixture.sourceText)
        assertEquals(generation.textAnchorJson, fixture.textAnchor)
        assertNotNull(fixture.state.value.imageCandidate)
        coVerify(exactly = 1) { fixture.media.discardSelectionCandidate(7, original.imagePath) }
        coVerify(exactly = 0) { fixture.media.keepSelectionIllustration(any()) }
        coVerify(exactly = 0) { fixture.media.revisePrompt(any(), any()) }
    }

    @Test
    fun savedImageClearsOldTraceAndLateProbeCannotApplyToNewSession() = runTest {
        val firstProbe = CompletableDeferred<Boolean>()
        val secondProbe = CompletableDeferred<Boolean>()
        val saved = image(temporaryFolder.newFile("saved.png").absolutePath)
        val fixture = Fixture(this, initial = SelectionMediaUiState(imageGeneration = generation,
            imageProgress = GenerationProgress(preparationTrace = ImageGenerationTrace().start().finish("old error"))))
        var probes = 0
        coEvery { fixture.media.readerImageCapabilities() } coAnswers {
            com.mozhi.reader.ai.media.ImageCapabilities(imageToImage = if (probes++ == 0) firstProbe.await() else secondProbe.await())
        }
        fixture.controller.showSaved(saved)
        runCurrent()
        assertTrue(fixture.state.value.imageProgress.preparationTrace.attempts.isEmpty())
        fixture.controller.dismiss()
        fixture.controller.showSaved(saved)
        runCurrent()
        firstProbe.complete(true)
        runCurrent()
        assertFalse(fixture.state.value.supportsImageToImage)
        secondProbe.complete(true)
        runCurrent()
        assertTrue(fixture.state.value.supportsImageToImage)
        fixture.controller.dismiss()
        assertNull(fixture.state.value.imageGeneration)
        assertTrue(fixture.state.value.imageProgress.preparationTrace.attempts.isEmpty())
    }

    @Test
    fun keepingPreviewUsesIndependentJobAndClearsTaskTraceOnSuccess() = runTest {
        val candidate = image()
        val fixture = Fixture(this, initial = SelectionMediaUiState(imageGeneration = generation,
            imagePath = candidate.imagePath, imageCandidate = candidate,
            imageProgress = GenerationProgress(preparationTrace = ImageGenerationTrace().start().finish())))
        coEvery { fixture.media.keepSelectionIllustration(candidate) } returns candidate.copy(id = 10)
        fixture.controller.keep()
        runCurrent()
        assertNull(fixture.state.value.imageGeneration)
        assertNull(fixture.state.value.imageCandidate)
        assertEquals(candidate.imagePath, fixture.state.value.imagePath)
        assertTrue(fixture.state.value.imageProgress.preparationTrace.attempts.isEmpty())
        assertFalse(fixture.state.value.isWorking)
    }

    @Test fun exactRetryUsesFrozenRequestAndDoesNotRewriteAdviceAgain() = runTest {
        val fixture = Fixture(this, initial = SelectionMediaUiState(imageGeneration = generation, imagePath = "/original.png"))
        val frozen = ImageRecipe(promptOverride = "sent words", exactRequest = true, editStrength = .4f)
        val resolved = ResolvedImageGeneration(mockk { every { capabilities } returns ImageCapabilities(imageToImage = true) }, "original model")
        fixture.generate = {
            observeImageGeneration(ImageGenerationEvent.Request(ImageRequestAudit("sent words", "old negative"), frozen, resolved))
            throw IllegalStateException("local failure")
        }
        fixture.controller.reroll("prompt", "change pose", true)
        runCurrent()
        fixture.generate = { image() }
        fixture.controller.retry()
        runCurrent()
        assertEquals(frozen, fixture.recipe)
        assertEquals(resolved, fixture.resolved)
        assertEquals("/original.png", fixture.inputImagePath)
        assertEquals("", fixture.imageEditAdvice)
        assertEquals(2, fixture.calls)
        coVerify(exactly = 0) { fixture.media.revisePrompt(any(), any()) }
    }

    private inner class Fixture(
        scope: TestScope,
        timeoutMs: Long = 180_000L,
        initial: SelectionMediaUiState = SelectionMediaUiState()
    ) {
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        val state = MutableStateFlow(initial)
        val messages = mutableListOf<UiText>()
        var stoppedAudio = 0
        var calls = 0
        var persist: Boolean? = null
        var inputImagePath: String? = null
        var imageEditAdvice = ""
        var sourceText = ""
        var textAnchor = ""
        var recipe: ImageRecipe? = null
        var resolved: ResolvedImageGeneration? = null
        var generate: suspend () -> IllustrationEntity = { image() }
        val current get() = state.value.imageProgress.preparationTrace.current!!
        val controller = ReaderImageGenerationController(media, state, scope, { stoppedAudio++ }, timeoutMs,
            emit = { messages += it })

        init {
            coEvery { media.readerImageCapabilities() } returns com.mozhi.reader.ai.media.ImageCapabilities(imageToImage = true)
            coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns ImageBillingDecision(
                ImageBillingRisk.FREE_SAFE, "832x1216", 28, "test only")
            coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                calls++
                sourceText = arg(3)
                textAnchor = arg(6)
                persist = arg(7)
                inputImagePath = arg(17)
                imageEditAdvice = arg(18)
                recipe = arg(10)
                resolved = arg(13)
                generate()
            }
        }
    }

    private fun image(path: String = "/test/result.png", prompt: String = "prompt") =
        IllustrationEntity(bookId = 7, chapterIndex = 2, imagePath = path, prompt = prompt, createdAt = 1)

    private val generation = SelectionImageGeneration(7, 2, 15, "original anchor", "full original quote", "prompt")
}
