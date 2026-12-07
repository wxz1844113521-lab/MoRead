package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenerationChannelResolverTest {
    private val factory = mockk<AiClientFactory>()
    private val settings = mockk<ImageApiSettingsStore>()
    private val resolver = ImageGenerationChannelResolver(factory, settings)

    @Test
    fun resolverUsesCurrentFirstThenPreferredAndDispatchIdsWithoutDuplicates() = runBlocking {
        val presets = listOf(preset("relay-a"), preset("relay-b"), preset("relay-c"))
        every { settings.presets } returns flowOf(presets)
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "relay-b")
        coEvery { factory.imageGeneration() } returns resolved("relay-b", "NovelAI model")
        coEvery { factory.imageGeneration("relay-a") } returns resolved("relay-a", "NovelAI model")
        coEvery { factory.imageGeneration("relay-b") } returns resolved("relay-b", "NovelAI model")
        coEvery { factory.imageGeneration("relay-c") } returns resolved("relay-c", "NovelAI model")

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(
                enabled = true,
                presetIds = setOf("relay-a", "relay-c"),
                maxConcurrency = 3
            ),
            ImageGenerationChannelRequirements(backend = "NovelAI model")
        )

        assertEquals(listOf("relay-b", "relay-a", "relay-c"), channels.map { it.presetId })
        assertEquals(listOf("中转 B", "中转 A", "中转 C"), channels.map { it.name })
    }

    @Test
    fun resolverKeepsSameFamilyRelaysButDropsAnotherModelFamily() = runBlocking {
        every { settings.presets } returns flowOf(emptyList())
        coEvery { settings.current() } returns ImageApiSettings()
        coEvery { factory.imageGeneration() } returns resolved(null, "NovelAI nai-diffusion-4-5-full")
        coEvery { factory.imageGeneration("relay-a") } returns resolved(
            "relay-a", "NovelAI nai-diffusion-4-5-full"
        )
        coEvery { factory.imageGeneration("gpt") } returns resolved("gpt", "gpt-image-1")

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-a", "gpt")),
            ImageGenerationChannelRequirements(backend = "NovelAI nai-diffusion-4-5-full")
        )

        assertEquals(2, channels.size)
        assertTrue(channels.all { it.resolved.label.startsWith("NovelAI") })
    }

    @Test
    fun resolverSkipsMissingKeysAndCapabilityMismatches() = runBlocking {
        every { settings.presets } returns flowOf(emptyList())
        coEvery { settings.current() } returns ImageApiSettings()
        coEvery { factory.imageGeneration() } returns resolved(null, "NovelAI model")
        coEvery { factory.imageGeneration("missing-key") } throws IllegalStateException("missing")
        coEvery { factory.imageGeneration("limited") } returns resolved(
            "limited", "NovelAI model",
            capabilities = ImageCapabilities(maxReferences = 0, maxCharacters = 0, seed = false)
        )

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("missing-key", "limited")),
            ImageGenerationChannelRequirements(
                backend = "NovelAI model",
                characterCount = 1,
                needsSeed = true
            )
        )

        assertEquals(1, channels.size)
        assertNull(channels.single().presetId)
    }

    @Test
    fun resolveOneNeverFallsBackWhenPersistedPresetWasDeleted() = runBlocking {
        every { settings.presets } returns flowOf(emptyList())

        assertNull(resolver.resolveOne("deleted-relay"))
    }

    @Test
    fun resolveOneUsesPreferredLaneAndChecksRecipeCapabilities() = runBlocking {
        every { settings.presets } returns flowOf(listOf(preset("relay-a")))
        coEvery { factory.imageGeneration("relay-a") } returns resolved(
            "relay-a", "NovelAI model",
            capabilities = ImageCapabilities(maxCharacters = 2, maxReferences = 2, seed = true)
        )

        val channel = resolver.resolveOne(
            "relay-a",
            ImageGenerationChannelRequirements(
                backend = "NovelAI model",
                characterCount = 2,
                referenceCount = 2,
                needsSeed = true
            )
        )

        assertEquals("relay-a", channel?.presetId)
        assertEquals("中转 A", channel?.name)
    }

    private fun preset(id: String): ImageApiPreset = ImageApiPreset(
        id = id,
        name = when (id) {
            "relay-a" -> "中转 A"
            "relay-b" -> "中转 B"
            else -> "中转 C"
        },
        provider = ImageApiProvider.NOVELAI,
        profile = ImageProviderProfile(
            baseUrl = "https://$id.example",
            model = "nai-diffusion-4-5-full"
        )
    )

    private fun resolved(
        presetId: String?,
        label: String,
        capabilities: ImageCapabilities = ImageCapabilities(
            maxCharacters = 10,
            maxReferences = 10,
            maxCharacterReferences = 10,
            seed = true
        )
    ): ResolvedImageGeneration {
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns capabilities
        return ResolvedImageGeneration(
            client = client,
            label = label,
            presetId = presetId,
            settings = ImageApiSettings(
                provider = ImageApiProvider.NOVELAI,
                baseUrl = "https://${presetId ?: "current"}.example",
                model = label.substringAfter(' '),
                activePresetId = presetId
            )
        )
    }
}
