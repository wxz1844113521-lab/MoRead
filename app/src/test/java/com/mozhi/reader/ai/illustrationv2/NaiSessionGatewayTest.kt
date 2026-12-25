package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageGenerationEvent
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRequestAudit
import com.mozhi.reader.ai.media.configurationHash
import com.mozhi.reader.ai.media.observeImageGeneration
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NaiSessionGatewayTest {
    @get:Rule val temporary = TemporaryFolder()

    private val clients = mockk<AiClientFactory>()
    private val media = mockk<AiMediaGenerationService>()
    private val illustrations = mockk<IllustrationRepository>()
    private val planner = mockk<SessionPlanner>()
    private val resolved = ResolvedImageGeneration(mockk(), "NovelAI", presetId = "scheme",
        settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full",
            baseUrl = "https://image.novelai.net", sampler = "k_euler_ancestral"))

    private fun gateway(): NovelAiSessionGateway {
        every { resolved.client.capabilities } returns sessionCaps
        coEvery { clients.imageGeneration("scheme") } returns resolved
        coEvery { clients.imageGenerationForRequest("scheme", any()) } returns resolved
        coEvery { media.currentDispatchSettings() } returns com.mozhi.reader.core.media.ImageGenerationDispatchSettings()
        coEvery { media.currentImageConcurrency() } returns 1
        every { media.imageSettingsStore() } returns mockk(relaxed = true)
        coEvery { clients.resolveKeyPool(any()) } returns listOf("mock-key-1")
        coEvery { clients.imageGenerationWithKey(any(), any(), any(), any(), any(), any()) } returns resolved
        return NovelAiSessionGateway(clients, media, illustrations, planner)
    }

    @Test fun realWrapperFreezesEffectiveParametersAndBlocksConfigurationDrift() = runBlocking {
        val gateway = gateway()
        val input = sessionInput().copy(configFingerprint = resolved.configurationHash())
        val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
        coEvery { planner.analyze(input, shot) } returns DirectorPlan(input.recipe, "walking in rain", LoreHits())
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns resolved.settings!!.billingDecision("832x1216")
        val frozen = gateway.analyze(input, shot)
        assertEquals("832x1216", frozen.recipe.size)
        assertEquals(17L, frozen.recipe.seed)
        assertEquals(input.configFingerprint, frozen.recipe.generationChannelConfigHash)
        gateway.validateReview(input, frozen)
        assertTrue(runCatching { gateway.validateReview(input.copy(configFingerprint = "changed"), frozen) }.isFailure)
        coVerify(exactly = 1) { planner.analyze(any(), any()) }
    }

    @Test fun realWrapperChecksAuditBeforeSendingAndUsesOnlyDiscreteShotExcerpt() = runBlocking {
        val gateway = gateway()
        val input = sessionInput().copy(configFingerprint = resolved.configurationHash())
        val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
        val frozen = freezeDirectedPrompt(
            input,
            DirectorPlan(input.recipe, "walking in rain", LoreHits()),
            sessionCaps
        ) { error("测试不应调用英文整理") }
        var sending = 0
        var mismatch = false
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
            any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            assertEquals("她回头", arg<String>(3))
            assertEquals(30, arg<Int>(2))
            assertEquals("anchor-two", arg<String>(6))
            assertFalse(arg<Boolean>(7))
            assertEquals(frozen.recipe, arg<ImageRecipe>(10))
            assertNull(arg<String?>(17))
            assertTrue(arg<suspend () -> Boolean>(8).invoke())
            observeImageGeneration(ImageGenerationEvent.Request(ImageRequestAudit(
                if (mismatch) "changed" else frozen.positive, frozen.negative, frozen.character,
                frozen.recipe.size, frozen.recipe.seed), frozen.recipe))
            observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Requesting))
            IllustrationEntity(bookId = input.bookId, imagePath = "candidate", prompt = frozen.positive,
                recipeJson = frozen.recipe.encode(), createdAt = 1)
        }
        gateway.generate(input, shot, frozen, {}, { sending++ })
        assertEquals(1, sending)
        mismatch = true
        assertTrue(runCatching { gateway.generate(input, shot, frozen, {}, { sending++ }) }.isFailure)
        assertEquals(1, sending)
    }

    @Test fun adoptionKeepsFormalPathAndReconciliationSeesLegacyReaderReference() = runBlocking {
        val gateway = gateway()
        val input = sessionInput()
        val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
        val candidate = SessionAsset(temporary.newFile("candidate.png").absolutePath,
            recipeJson = input.recipe.encode(), createdAt = 1)
        val formal = IllustrationEntity(id = 14, bookId = input.bookId, chapterIndex = input.chapterIndex,
            charOffset = 30, textAnchorJson = "anchor-two", imagePath = temporary.newFile("formal.png").absolutePath,
            prompt = "", recipeJson = candidate.recipeJson, createdAt = 1)
        coEvery { illustrations.keepStudioCandidate(any(), true, null) } returns formal
        val adopted = gateway.adopt(input, shot, candidate, null)
        assertEquals(14L, adopted.assetId)
        assertEquals(formal.imagePath, adopted.path)
        coEvery { illustrations.get(14) } returns formal
        every { illustrations.observeForReader(input.bookId) } returns flowOf(listOf(formal))
        assertTrue(gateway.confirmAdoption(input, shot, adopted))
        every { illustrations.observeForReader(input.bookId) } returns flowOf(emptyList())
        assertFalse(gateway.confirmAdoption(input, shot, adopted))
        assertTrue(runCatching { gateway.adopt(input, shot, adopted, null) }.isFailure)
        coVerify(exactly = 1) { illustrations.keepStudioCandidate(any(), true, null) }
    }

    @Test fun historicalAdoptionSwitchesTheActualReaderOccurrenceWithoutInsertingOrDeletingAssets() = runBlocking {
        val gateway = gateway()
        val input = sessionInput()
        val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
        val recipeJson = input.recipe.encode()
        val historical = IllustrationEntity(id = 14, bookId = input.bookId, chapterIndex = 9,
            charOffset = 900, textAnchorJson = "other-reference", imagePath = temporary.newFile("old.png").absolutePath,
            prompt = "", recipeJson = recipeJson, createdAt = 1)
        val currentOccurrence = historical.copy(id = 15, chapterIndex = input.chapterIndex,
            charOffset = 30, textAnchorJson = "anchor-two", imagePath = "current.png")
        val switched = historical.copy(chapterIndex = input.chapterIndex, charOffset = 30, textAnchorJson = "anchor-two")
        val asset = SessionAsset(historical.imagePath, historical.id, recipeJson = recipeJson, createdAt = 1)
        coEvery { illustrations.get(14) } returns historical
        every { illustrations.observeForReader(input.bookId) } returns flowOf(listOf(currentOccurrence))
        coEvery { illustrations.switchReaderReference(currentOccurrence, 14) } returns switched

        val adopted = gateway.adopt(input, shot, asset, 15)

        assertEquals(14L, adopted.assetId)
        assertEquals(asset.path, adopted.path)
        coVerify(exactly = 1) { illustrations.switchReaderReference(currentOccurrence, 14) }
        coVerify(exactly = 0) { illustrations.keepStudioCandidate(any(), any(), any()) }
        every { illustrations.observeForReader(input.bookId) } returns flowOf(emptyList())
        assertTrue(runCatching { gateway.adopt(input, shot, asset, 15) }.isFailure)
        coVerify(exactly = 1) { illustrations.switchReaderReference(any(), any()) }
    }
}
