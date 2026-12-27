package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.media.ImagePurposeRule
import com.mozhi.reader.core.media.ImageRoutingSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenerationChannelResolverTest {
    private val factory = mockk<AiClientFactory>()
    private val settings = mockk<ImageApiSettingsStore>()
    private val resolver = ImageGenerationChannelResolver(factory, settings)

    @Test
    fun configurationHashAcceptsPrePromptSnapshotsButStillTracksNewInstructions() {
        val baseSettings = ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://relay.example",
            model = "nai-diffusion-4-5-full"
        )
        val resolved = ResolvedImageGeneration(
            client = mockk(), label = "NovelAI model", settings = baseSettings, configurationIdentity = "provider-model"
        )
        val previousSettingsShape = "ImageApiSettings(" + listOf(
            "provider=NOVELAI", "baseUrl=https://relay.example", "model=nai-diffusion-4-5-full",
            "size=", "positivePrompt=", "negativePrompt=", "sampler=", "steps=23", "scale=5.0",
            "freeTierOnly=true", "aspectRatio=", "resolution=", "workflow=", "promptAssistant=",
            "activePresetId=null", "sfwOnly=false"
        ).joinToString(", ") + ")"
        val oldHash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(("NovelAI model|$previousSettingsShape|provider-model").toByteArray())
            .joinToString("") { "%02x".format(it) }

        assertTrue(resolved.matchesSavedConfigurationHash(oldHash))
        val updated = resolved.copy(settings = baseSettings.copy(systemPrompt = "new instructions"))
        assertTrue(updated.matchesSavedConfigurationHash(oldHash))

        val currentHash = resolved.configurationHash()
        assertFalse(updated.matchesSavedConfigurationHash(currentHash))
    }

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
    fun modelNamesDoNotPreventAutomaticNaturalLanguageDispatch() = runBlocking {
        every { settings.presets } returns flowOf(emptyList())
        coEvery { settings.current() } returns ImageApiSettings()
        coEvery { factory.imageGeneration() } returns resolved(null, "xiadeng-image-1")
        coEvery { factory.imageGeneration("default") } returns resolved("default", "server-default")
        coEvery { factory.imageGeneration("flare") } returns resolved("flare", "gpt-image-2.6-flare")

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("default", "flare")),
            ImageGenerationChannelRequirements()
        )

        assertEquals(3, channels.size)
    }

    @Test
    fun reusedRecipeUsesCurrentInteractiveDispatchSetting() = runBlocking {
        val ids = listOf("relay-a", "relay-b", "relay-c")
        every { settings.presets } returns flowOf(ids.map(::preset))
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "relay-a")
        coEvery { factory.imageGeneration() } returns resolved("relay-a", "xiadeng-image-1")
        coEvery { factory.imageGeneration("relay-a") } returns resolved("relay-a", "xiadeng-image-1")
        coEvery { factory.imageGeneration("relay-b") } returns resolved("relay-b", "server-default")
        coEvery { factory.imageGeneration("relay-c") } returns resolved("relay-c", "gpt-image-2.6-flare")

        val dispatch = ImageGenerationDispatchSettings(
            enabled = true,
            presetIds = setOf("relay-b", "relay-c"),
            maxConcurrency = 3
        )
        val storedRecipe = ImageRecipe(
            backend = "xiadeng-image-1",
            generationChannelPresetId = "relay-a",
            automaticRouting = false
        )
        val recipeForNewGeneration = storedRecipe.forInteractiveGeneration(dispatch.enabled)
        assertTrue(recipeForNewGeneration.automaticRouting)

        val channels = resolver.resolve(dispatch, recipeForNewGeneration.generationChannelRequirements())

        assertEquals(listOf("relay-a", "relay-b", "relay-c"), channels.map { it.presetId })

        val dispatchDisabledRecipe = storedRecipe.copy(automaticRouting = true)
            .forInteractiveGeneration(dispatchEnabled = false)
        val singleChannel = resolver.resolve(
            dispatch.copy(enabled = false),
            dispatchDisabledRecipe.generationChannelRequirements()
        )

        assertEquals(listOf("relay-a"), singleChannel.map { it.presetId })
    }

    @Test
    fun disabledDispatchCollapsesStaleAutomaticRecipeToItsPreferredChannel() = runBlocking {
        val ids = listOf("relay-a", "relay-b", "relay-c")
        every { settings.presets } returns flowOf(ids.map(::preset))
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "relay-a")
        coEvery { factory.imageGeneration() } returns resolved("relay-a", "xiadeng-image-1")
        ids.forEach { id -> coEvery { factory.imageGeneration(id) } returns resolved(id, "model-$id") }

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(enabled = false, presetIds = setOf("relay-b", "relay-c")),
            ImageGenerationChannelRequirements(
                preferredPresetId = "relay-a",
                automatic = true
            )
        )

        assertEquals(listOf("relay-a"), channels.map { it.presetId })
    }

    @Test
    fun enabledPurposePoolsSelectBackgroundAndSpriteChannelsAndExcludeNsfw() = runBlocking {
        val ids = listOf("relay-a", "relay-b", "relay-c")
        every { settings.presets } returns flowOf(ids.map(::preset))
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "relay-a")
        ids.forEach { id -> coEvery { factory.imageGeneration(id) } returns resolved(id, "model-$id") }
        coEvery { factory.imageGeneration() } returns resolved("relay-a", "model-relay-a")

        val dispatch = ImageGenerationDispatchSettings(
            enabled = true,
            presetIds = setOf("relay-b", "relay-c"),
            routing = ImageRoutingSettings(
                purposes = mapOf(
                    ImagePurpose.BACKGROUND to ImagePurposeRule(
                        enabled = true,
                        presetIds = setOf("relay-b")
                    ),
                    ImagePurpose.SPRITE to ImagePurposeRule(
                        enabled = true,
                        presetIds = setOf("relay-c")
                    )
                ),
                sfwOnlyPresetIds = setOf("relay-c")
            )
        )

        val background = resolver.resolve(
            dispatch,
            ImageGenerationChannelRequirements(purpose = ImagePurpose.BACKGROUND)
        )
        val sprite = resolver.resolve(
            dispatch,
            ImageGenerationChannelRequirements(purpose = ImagePurpose.SPRITE)
        )
        val nsfw = resolver.resolve(
            dispatch,
            ImageGenerationChannelRequirements(purpose = ImagePurpose.SPRITE, nsfw = true)
        )

        assertEquals(listOf("relay-a", "relay-b", "relay-c"), background.map { it.presetId })
        assertEquals(listOf("relay-a", "relay-b", "relay-c"), sprite.map { it.presetId })
        assertEquals("SFW-only profiles must never enter the NSFW pool", listOf("relay-a", "relay-b"), nsfw.map { it.presetId })
    }

    @Test
    fun automaticNsfwRoutingCannotExpandBeyondTheNormalDispatchPool() = runBlocking {
        val ids = listOf("current", "dispatch", "nsfw-only")
        every { settings.presets } returns flowOf(ids.map(::preset))
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "current")
        ids.forEach { id -> coEvery { factory.imageGeneration(id) } returns resolved(id, "model-$id") }
        coEvery { factory.imageGeneration() } returns resolved("current", "model-current")

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(
                enabled = true,
                presetIds = setOf("dispatch"),
                routing = ImageRoutingSettings(
                    sfwOnlyPresetIds = setOf("current", "dispatch"),
                    nsfwPresetIds = setOf("nsfw-only")
                )
            ),
            ImageGenerationChannelRequirements(nsfw = true)
        )

        assertTrue("Non-dispatch entries outside the normal pool must not be auto-dispatched", channels.isEmpty())
    }

    @Test
    fun resolveOneNeverFallsBackWhenPersistedPresetWasDeleted() = runBlocking {
        every { settings.presets } returns flowOf(emptyList())

        assertNull(resolver.resolveOne("deleted-relay"))
    }

    @Test
    fun fixedHistoricalRecipeNeverFallsBackToAnotherDispatchPreset() = runBlocking {
        every { settings.presets } returns flowOf(listOf(preset("relay-a"), preset("relay-b")))
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "relay-b")
        coEvery { factory.imageGeneration("relay-a") } throws IllegalStateException("missing key")

        val channels = resolver.resolve(
            ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("relay-b")),
            ImageGenerationChannelRequirements(backend = "NovelAI model", preferredPresetId = "relay-a",
                automatic = false)
        )

        assertTrue(channels.isEmpty())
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

    @Test
    fun resolvePropagatesCancellationWhileResolvingCurrentChannel() = runBlocking {
        every { settings.presets } returns flowOf(emptyList())
        coEvery { settings.current() } returns ImageApiSettings()
        coEvery { factory.imageGeneration() } throws CancellationException("cancel resolve")

        val error = runCatching {
            resolver.resolve(
                ImageGenerationDispatchSettings(enabled = true),
                ImageGenerationChannelRequirements()
            )
        }.exceptionOrNull()

        assertTrue("resolve must propagate coroutine cancellation", error is CancellationException)
    }

    @Test
    fun resolveOnePropagatesCancellationWhileResolvingCurrentChannel() = runBlocking {
        coEvery { factory.imageGeneration() } throws CancellationException("cancel resolveOne")

        val error = runCatching { resolver.resolveOne(presetId = null) }.exceptionOrNull()

        assertTrue("resolveOne must propagate coroutine cancellation", error is CancellationException)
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
