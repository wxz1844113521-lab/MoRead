package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.configurationHash
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.defaultBaseUrl
import com.mozhi.reader.core.media.defaultModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiProviderSessionSupportTest {
    private val clients = mockk<AiClientFactory>()
    private val media = mockk<AiMediaGenerationService>()
    private val illustrations = mockk<IllustrationRepository>()
    private val planner = mockk<SessionPlanner>()

    private fun capsFor(provider: ImageApiProvider): ImageCapabilities = when (provider) {
        ImageApiProvider.NOVELAI -> sessionCaps.copy(maxReferences = 4, maxCharacterReferences = 2,
            imageToImage = true, vibe = true)
        ImageApiProvider.OPENAI_IMAGES -> ImageCapabilities(maxReferences = 16, maxCharacterReferences = 4,
            maxCharacters = 4, seed = true, imageToImage = true, maxPromptChars = 4000)
        ImageApiProvider.OPENAI_CHAT -> ImageCapabilities(maxReferences = 4, maxCharacterReferences = 2,
            maxCharacters = 2, seed = true, imageToImage = true, maxPromptChars = 4000)
        ImageApiProvider.GEMINI -> ImageCapabilities(maxReferences = 3, maxCharacterReferences = 3,
            maxCharacters = 3, seed = true, multilingual = true, imageToImage = true, maxPromptChars = 4000)
        ImageApiProvider.GROK -> ImageCapabilities(maxReferences = 1, maxCharacterReferences = 1,
            maxCharacters = 1, seed = true, imageToImage = true, maxPromptChars = 4000)
        ImageApiProvider.SD_WEBUI -> ImageCapabilities(maxReferences = 1, maxCharacterReferences = 1,
            seed = true, tags = true, imageToImage = true, maxPromptChars = 2000)
        ImageApiProvider.COMFYUI -> ImageCapabilities()
        ImageApiProvider.PIXIV -> ImageCapabilities(tags = true, multilingual = true, pixivTagSearch = true)
    }

    private fun settingsFor(provider: ImageApiProvider): ImageApiSettings = when (provider) {
        ImageApiProvider.NOVELAI -> ImageApiSettings(provider = provider, model = "nai-diffusion-4-5-full",
            baseUrl = "https://image.novelai.net", sampler = "k_euler_ancestral")
        ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT -> ImageApiSettings(provider = provider,
            model = "gpt-image-1", size = "1024x1024")
        ImageApiProvider.GEMINI -> ImageApiSettings(provider = provider, model = "gemini-3-pro-image-preview",
            aspectRatio = "16:9", resolution = "2K")
        ImageApiProvider.GROK -> ImageApiSettings(provider = provider, model = "grok-2-image",
            aspectRatio = "16:9", resolution = "2k")
        ImageApiProvider.SD_WEBUI -> ImageApiSettings(provider = provider, model = "sd_xl_base_1.0",
            size = "1024x1024")
        ImageApiProvider.COMFYUI -> ImageApiSettings(provider = provider, workflow = "{}")
        ImageApiProvider.PIXIV -> ImageApiSettings(provider = provider, baseUrl = "", model = "")
    }

    private fun install(provider: ImageApiProvider, schemeId: String,
        settings: ImageApiSettings = settingsFor(provider)): ResolvedImageGeneration {
        val client = mockk<ImageGenerationClient>()
        val resolved = ResolvedImageGeneration(client, provider.name, presetId = schemeId, settings = settings)
        every { client.capabilities } returns capsFor(provider)
        coEvery { clients.imageGeneration(schemeId) } returns resolved
        coEvery { clients.imageGenerationForRequest(schemeId, any()) } returns resolved
        return resolved
    }

    @Test fun configurationFingerprintAcceptsEveryImageProvider() = runBlocking {
        val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
        ImageApiProvider.entries.forEach { provider ->
            val schemeId = "fingerprint-${provider.name.lowercase()}"
            val resolved = install(provider, schemeId, ImageApiSettings(provider = provider,
                baseUrl = provider.defaultBaseUrl(), model = provider.defaultModel()))
            assertEquals(resolved.configurationHash(), gateway.configurationFingerprint(schemeId))
        }
    }

    @Test fun nonTagProvidersAcceptNaturalLanguagePromptsAndSkipSamplingParameters() = runBlocking {
        val sentence = "A silver-haired woman stands under the rain at night."
        for (provider in listOf(ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT,
            ImageApiProvider.GEMINI, ImageApiProvider.GROK)) {
            val schemeId = "natural-${provider.name.lowercase()}"
            val resolved = install(provider, schemeId)
            val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
            val input = sessionInput().copy(schemeId = schemeId,
                configFingerprint = resolved.configurationHash())
            val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
            coEvery { planner.analyze(input, shot) } returns DirectorPlan(input.recipe, sentence, LoreHits())
            if (provider != ImageApiProvider.GEMINI) {
                coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
                    resolved.settings!!.billingDecision("1024x1024")
            }

            val frozen = gateway.analyze(input, shot)

            assertFalse(frozen.draft)
            assertTrue(frozen.positive.contains(sentence))
            assertEquals(schemeId, frozen.recipe.generationChannelPresetId)
            assertEquals(resolved.configurationHash(), frozen.recipe.generationChannelConfigHash)
            assertNull(frozen.recipe.generation?.steps)
            assertNull(frozen.recipe.generation?.sampler)
            assertNull(frozen.recipe.generation?.scale)
            gateway.validateReview(input, frozen)
            if (provider == ImageApiProvider.GEMINI) {
                assertEquals("16:9", frozen.recipe.generation?.aspectRatio)
                assertEquals("2K", frozen.recipe.generation?.resolution)
                assertEquals("", frozen.recipe.size)
            }
        }
    }

    @Test fun tagProvidersKeepTagValidationAndSamplingParameters() = runBlocking {
        for (provider in listOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI)) {
            val schemeId = "tag-${provider.name.lowercase()}"
            val resolved = install(provider, schemeId)
            val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
            val input = sessionInput().copy(schemeId = schemeId,
                configFingerprint = resolved.configurationHash())
            val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
            coEvery { planner.analyze(input, shot) } returns DirectorPlan(input.recipe, "1girl, solo, rain", LoreHits())
            coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
                resolved.settings!!.billingDecision("832x1216")

            val frozen = gateway.analyze(input, shot)

            assertFalse(frozen.draft)
            assertEquals(23, frozen.recipe.generation?.steps)
            assertEquals("k_euler_ancestral", frozen.recipe.generation?.sampler)
            assertEquals(5f, frozen.recipe.generation?.scale)
            gateway.validateReview(input, frozen)

            assertTrue(runCatching {
                validateDirectedFields("1girl. solo.", "", input.director.targetModelType, capsFor(provider))
            }.isFailure)
            val sentencePlan = DirectorPlan(input.recipe, "1girl. solo.", LoreHits())
            val sentenceResult = runCatching {
                freezeDirectedPrompt(input, sentencePlan, capsFor(provider),
                    novelAiProtocol = provider == ImageApiProvider.NOVELAI) { error("不应调用英文整理") }
            }
            assertTrue(
                sentenceResult.isFailure ||
                    sentenceResult.getOrThrow().draft ||
                    !sentenceResult.getOrThrow().positive.trimEnd().endsWith('.')
            )
        }
    }

    @Test fun genericReferencesUseCapabilitiesWhileNovelAiKeepsNativeGuard() = runBlocking {
        val styleReference = ReferenceSpec("asset-style", ReferenceKind.STYLE, strength = 0.5f)
        val versions = mapOf("asset-style" to "a".repeat(64))
        val recipe = sessionInput().recipe.copy(references = listOf(styleReference), referenceVersions = versions)

        validateGeneralReferences(recipe, ImageCapabilities(maxReferences = 1, imageToImage = true))
        assertTrue(runCatching {
            validateGeneralReferences(recipe, ImageCapabilities(maxReferences = 0, imageToImage = true))
        }.isFailure)
        assertTrue(runCatching {
            validateGeneralReferences(recipe, ImageCapabilities(maxReferences = 1, imageToImage = false))
        }.isFailure)
        assertTrue(runCatching {
            validateGeneralReferences(recipe.copy(referenceVersions = emptyMap()),
                ImageCapabilities(maxReferences = 1, imageToImage = true))
        }.isFailure)
        assertTrue(runCatching {
            validateNovelAiReferences(recipe, ImageCapabilities(maxReferences = 4, maxCharacterReferences = 2,
                imageToImage = true, vibe = false))
        }.isFailure)
        validateNovelAiReferences(recipe, ImageCapabilities(maxReferences = 4, maxCharacterReferences = 2,
            imageToImage = true, vibe = true))
        validateGeneralReferences(recipe, capsFor(ImageApiProvider.GROK))
        assertTrue(runCatching {
            validateGeneralReferences(recipe, capsFor(ImageApiProvider.COMFYUI))
        }.isFailure)

        val resolved = install(ImageApiProvider.OPENAI_IMAGES, "openai-ref")
        val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
        val input = sessionInput().copy(schemeId = "openai-ref",
            configFingerprint = resolved.configurationHash(), recipe = recipe)
        val shot = PlannedShot("shot", 0, listOf("two"), "chosen")
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            resolved.settings!!.billingDecision("1024x1024")
        coEvery { planner.analyze(input, shot) } returns
            DirectorPlan(input.recipe, "A woman in the rain at night.", LoreHits())
        val frozen = gateway.analyze(input, shot)
        assertEquals(listOf(styleReference), frozen.recipe.references)
        gateway.validateReview(input, frozen)
    }

    @Test fun pixivProviderPreservesPicTagsSkipsStylePrefixAndPassesReview() = runBlocking {
        val resolved = install(ImageApiProvider.PIXIV, "pixiv-companion")
        val gateway = NovelAiSessionGateway(clients, media, illustrations, planner)
        val input = sessionInput().copy(
            schemeId = "pixiv-companion",
            configFingerprint = resolved.configurationHash()
        )
        val shot = PlannedShot("shot", 0, listOf("two"), "pixiv-scene")
        coEvery { planner.analyze(input, shot) } returns DirectorPlan(
            input.recipe,
            """<pic tags="銀髪, 笑顔, カフェ" />""",
            LoreHits()
        )

        val frozen = gateway.analyze(input, shot)
        assertFalse(frozen.draft)
        assertEquals("""<pic tags="銀髪, 笑顔, カフェ" />""", frozen.positive)
        assertEquals("", frozen.negative)
        assertEquals("", frozen.recipe.size)
        assertFalse(frozen.positive.contains("masterpiece"))
        gateway.validateReview(input, frozen)
    }
}