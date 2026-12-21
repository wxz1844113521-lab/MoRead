package com.mozhi.reader.ai.client

import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UncensoredPromptFallbackTest {
    private val safeProvider = AiProviderEntity(
        id = 1L, name = "主力服务", baseUrl = "https://safe.test/v1",
        apiKeyAlias = "k1", type = AiProviderType.CHAT, apiFormat = "OPENAI",
        adapter = AiProviderAdapter.CUSTOM, createdAt = 1L
    )
    private val uncensoredProvider = AiProviderEntity(
        id = 2L, name = "无审查中转", baseUrl = "https://uncensored.test/v1",
        apiKeyAlias = "k2", type = AiProviderType.CHAT, apiFormat = "OPENAI",
        adapter = AiProviderAdapter.CUSTOM, createdAt = 2L
    )
    private val safeModel = AiModelEntity(10L, 1L, "gpt-safe", AiModelType.CHAT, createdAt = 1L)
    private val uncensoredModel = AiModelEntity(20L, 2L, "grok-uncensored", AiModelType.CHAT, createdAt = 2L)

    private fun buildResolver(
        settings: UncensoredPromptSettings
    ): Triple<IllustrationPromptClientResolver, ResolvedChatClient, ResolvedChatClient> {
        val store = UncensoredPromptSettingsStore.inMemory(settings)
        val dao = mockk<AiProviderDao>(relaxed = true)
        coEvery { dao.getProvider(2L) } returns uncensoredProvider
        coEvery { dao.findModel(2L, "grok-uncensored", AiModelType.CHAT) } returns uncensoredModel
        val safeResolved = ResolvedChatClient(mockk(relaxed = true), ChatOptions.Default, safeProvider, safeModel.modelName)
        val uncensoredResolved = ResolvedChatClient(mockk(relaxed = true), ChatOptions.Default, uncensoredProvider, uncensoredModel.modelName)
        val factory = mockk<AiClientFactory>(relaxed = true)
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } returns safeResolved
        every { factory.forModel(uncensoredProvider, uncensoredModel) } returns uncensoredResolved
        return Triple(IllustrationPromptClientResolver(factory, store, dao), safeResolved, uncensoredResolved)
    }

    @Test fun nsfwModeSelectsUncensoredClientDirectly() = runBlocking {
        val (resolver, safe, uncensored) = buildResolver(
            UncensoredPromptSettings(uncensoredProviderId = 2L, uncensoredModelName = "grok-uncensored")
        )
        assertEquals(safe.modelName, resolver.resolvePromptClient(isNsfw = false).modelName)
        assertEquals(uncensored.modelName, resolver.resolvePromptClient(isNsfw = true).modelName)
    }

    @Test fun contentFilteredTriggersOneTimeFallbackToUncensoredModelWhenEnabled() = runBlocking {
        val (resolver, safe, uncensored) = buildResolver(
            UncensoredPromptSettings(
                uncensoredProviderId = 2L,
                uncensoredModelName = "grok-uncensored",
                autoFallbackOnContentFilter = true
            )
        )
        val calledModels = mutableListOf<String>()
        val output = resolver.runWithContentFilterFallback(isNsfw = false) { client ->
            calledModels += client.modelName
            if (client.modelName == safe.modelName) {
                throw AiClientException.ContentFiltered("safety policy")
            }
            "1girl, bedroom"
        }
        assertEquals("1girl, bedroom", output)
        assertEquals(listOf(safe.modelName, uncensored.modelName), calledModels)
    }

    @Test fun contentFilteredDoesNotFallbackWhenDisabledOrUnconfigured() = runBlocking {
        val (disabledResolver, _, _) = buildResolver(
            UncensoredPromptSettings(
                uncensoredProviderId = 2L,
                uncensoredModelName = "grok-uncensored",
                autoFallbackOnContentFilter = false
            )
        )
        val calls = mutableListOf<String>()
        val error = runCatching {
            disabledResolver.runWithContentFilterFallback(isNsfw = false) { client ->
                calls += client.modelName
                throw AiClientException.ContentFiltered("blocked")
            }
        }.exceptionOrNull()
        assertTrue(error is AiClientException.ContentFiltered)
        assertEquals(listOf("gpt-safe"), calls)

        val emptyStore = UncensoredPromptSettingsStore.inMemory()
        assertFalse(emptyStore.current().isConfigured)
        emptyStore.setUncensoredModel(2L, "grok-uncensored")
        emptyStore.setNsfwDirectorPresetId("nsfw-dir")
        assertTrue(emptyStore.current().isConfigured)
        assertEquals("nsfw-dir", emptyStore.current().nsfwDirectorPresetId)
        emptyStore.setUncensoredModel(null, "")
        assertNull(emptyStore.current().uncensoredProviderId)
    }

    @Test fun nsfwModeThrowsExplicitlyWhenUncensoredModelMissingOrDeletedWithoutFallingBackToCensored() = runBlocking {
        val store = UncensoredPromptSettingsStore.inMemory(
            UncensoredPromptSettings(uncensoredProviderId = 99L, uncensoredModelName = "deleted-model")
        )
        val dao = mockk<AiProviderDao>(relaxed = true)
        coEvery { dao.getProvider(99L) } returns null
        val safeResolved = ResolvedChatClient(mockk(relaxed = true), ChatOptions.Default, safeProvider, safeModel.modelName)
        val factory = mockk<AiClientFactory>(relaxed = true)
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } returns safeResolved
        val resolver = IllustrationPromptClientResolver(factory, store, dao)

        val thrown = runCatching {
            resolver.runWithContentFilterFallback(isNsfw = true) { "should-not-run" }
        }.exceptionOrNull()
        assertTrue(thrown is UncensoredModelUnavailableException)
        coVerify(exactly = 0) { factory.forRole(ModelRole.IMAGE_PROMPT) }
    }
}
