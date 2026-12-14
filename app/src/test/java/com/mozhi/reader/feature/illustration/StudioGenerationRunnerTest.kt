package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageGenerationChannelResolver
import com.mozhi.reader.ai.media.ImageGenerationFailure
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImagePlanStatus
import com.mozhi.reader.ai.media.ImageGenerationEvent
import com.mozhi.reader.ai.media.ImageRequestAudit
import com.mozhi.reader.ai.media.observeImageGeneration
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.media.ImageGenerationChannel
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageBillingRisk
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioGenerationRunnerTest {
    private val recipe = ImageRecipe(promptOverride = "a quiet riverside")

    @Test
    fun degradedPlanningStopsBeforeChannelResolutionOrGeneration() = runTest {
        val state = MutableStateFlow(StudioState(bookId = 7, source = "riverside", count = 1))
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        val settings = mockk<ImageApiSettingsStore>()
        val channels = mockk<ImageGenerationChannelResolver>()
        val degraded = recipe.copy(planStatus = ImagePlanStatus.DEGRADED_FALLBACK,
            planFailureReason = "scene-planning-unavailable")
        val runner = StudioGenerationRunner(state, media, settings, channels, { degraded }, { _, _ -> })

        runner.generate(reroll = false)

        assertFalse(state.value.busy)
        val error = state.value.error
        assertTrue(error is UiText.Resource)
        assertEquals(R.string.image_planning_failed_body, (error as UiText.Resource).id)
        assertEquals(ImagePlanStatus.DEGRADED_FALLBACK, state.value.recipe?.planStatus)
        assertTrue(state.value.generationProgress.slots.isEmpty())
        coVerify(exactly = 0) { settings.currentGenerationDispatchSettings() }
        coVerify(exactly = 0) { channels.resolve(any(), any()) }
        coVerify(exactly = 0) { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun noCompatibleChannelFinishesPreparationWithTypedFailureAndNoSlot() = runTest {
        val state = MutableStateFlow(StudioState(bookId = 7, source = "riverside", count = 1))
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        val settings = mockk<ImageApiSettingsStore>()
        val channels = mockk<ImageGenerationChannelResolver>()
        coEvery { settings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
        coEvery { channels.resolve(any(), any()) } returns emptyList()
        val runner = StudioGenerationRunner(state, media, settings, channels, { recipe }, { _, _ -> })

        runner.generate(reroll = false)

        val progress = state.value.generationProgress
        assertFalse(state.value.busy)
        assertEquals(0, progress.slots.size)
        assertEquals(ImageGenerationFailure.NoCompatibleChannel, progress.preparationTrace.current?.failure)
        assertEquals(GenerationSlotStatus.Failed,
            progress.imageGenerationTasks(false, error = state.value.error.toString()).single().status)
        coVerify(exactly = 0) { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun manualRetryKeepsPreviousFailureAndRecordsUnavailableChannelSeparately() = runTest {
        val failedAttempt = ImageGenerationTrace().start(10).finish(error = "first timeout", now = 20)
        val slot = GenerationSlot(0, recipe, status = GenerationSlotStatus.Failed, error = "first timeout",
            trace = failedAttempt)
        val state = MutableStateFlow(StudioState(bookId = 7, source = "riverside",
            generationProgress = GenerationProgress(slots = listOf(slot))))
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        val settings = mockk<ImageApiSettingsStore>(relaxed = true)
        val channels = mockk<ImageGenerationChannelResolver>()
        coEvery { channels.resolveOne(null, any()) } returns null
        val runner = StudioGenerationRunner(state, media, settings, channels, { recipe }, { _, _ -> })

        runner.retry(0)

        val attempts = state.value.generationProgress.slots.single().trace.attempts
        assertEquals(2, attempts.size)
        assertEquals("first timeout", attempts.first().error)
        assertEquals(ImageGenerationFailure.ChannelUnavailable, attempts.last().failure)
        assertFalse(state.value.busy)
        assertEquals("first timeout", attempts.first().error)
        coVerify(exactly = 0) { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test fun retryUsesSentWordsOriginalImageAndStrengthWhileNewGenerationReadsNewScheme() = runTest {
        val state = MutableStateFlow(StudioState(bookId = 7, source = "source", count = 1,
            imageToImage = true, inputImagePath = "/original.png", revisionAdvice = "change pose"))
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        val settings = mockk<ImageApiSettingsStore>()
        val channels = mockk<ImageGenerationChannelResolver>()
        val resolved = ResolvedImageGeneration(mockk(), "old model")
        val channel = ImageGenerationChannel("old lane", "old", resolved)
        var currentRecipe = recipe.copy(editStrength = .35f)
        val sent = mutableListOf<ImageRecipe>()
        val inputs = mutableListOf<Pair<String?, String>>()
        coEvery { settings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
        coEvery { channels.resolve(any(), any()) } returns listOf(channel)
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageBillingDecision(ImageBillingRisk.FREE_SAFE, "832x1216", 28, "local")
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(),
            any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            val request = arg<ImageRecipe>(10)
            sent += request
            inputs += arg<String?>(17) to arg<String>(18)
            observeImageGeneration(ImageGenerationEvent.Request(ImageRequestAudit("sent old words", "old negative"),
                request.copy(promptOverride = "sent old words", exactRequest = true,
                    style = StyleSpec(negative = "old negative")), resolved))
            if (sent.size == 1) throw IllegalStateException("local failure")
            IllustrationEntity(bookId = 7, imagePath = "/result.png", prompt = "result", createdAt = 1)
        }
        val runner = StudioGenerationRunner(state, media, settings, channels, { currentRecipe }, { _, _ -> })
        runner.generate(false)
        currentRecipe = recipe.copy(promptOverride = "new scheme", editStrength = .8f)
        state.value = state.value.copy(source = "changed source", inputImagePath = "/new.png", revisionAdvice = "new advice")
        runner.retry(0)
        assertEquals("sent old words", sent[1].promptOverride)
        assertEquals("old negative", sent[1].style.negative)
        assertEquals(.35f, sent[1].editStrength)
        assertEquals("/original.png" to "", inputs[1])
        coVerify(exactly = 0) { channels.resolveOne(any(), any()) }
        runner.generate(false)
        assertEquals("new scheme", sent[2].promptOverride)
        assertEquals("/new.png" to "new advice", inputs[2])
    }
}
