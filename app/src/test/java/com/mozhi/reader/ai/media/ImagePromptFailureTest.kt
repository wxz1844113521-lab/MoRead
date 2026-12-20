package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ResolvedChatClient
import io.mockk.every
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ImagePromptFailureTest {
    private val factory = mockk<AiClientFactory>()
    private val chat = mockk<ChatApiClient>()
    private val store = mockk<ImageApiSettingsStore>()
    private val composer = ImagePromptComposer(factory, store)

    private fun failingChat(failure: Exception) {
        val provider = AiProviderEntity(id = 7, name = "Prompt provider", baseUrl = "https://prompt.test/v1",
            apiKeyAlias = "fixture", type = AiProviderType.CHAT, createdAt = 0)
        coEvery { factory.forRole(any()) } returns ResolvedChatClient(chat, ChatOptions.Default, provider, "prompt-model")
        every { chat.chatStream(any(), any(), any()) } returns flow { throw failure }
        coEvery { chat.chat(any(), any()) } throws failure
    }

    @Test fun conversionAuthenticationFailureIdentifiesTheChatServiceNotTheImageKey() = runTest {
        val original = AiClientException.InvalidKey()
        failingChat(original)

        val failure = runCatching { composer.compose("雨中的少女", planSettings = ImageApiSettings()) }.exceptionOrNull()

        assertNotNull(failure)
        assertSame(original, failure?.cause)
        assertTrue(failure?.message.orEmpty().contains("Prompt provider"))
        assertTrue(failure?.message.orEmpty().contains("prompt-model"))
        assertTrue(failure?.message.orEmpty().contains("对话"))
        assertTrue(failure?.message.orEmpty().contains("401"))
        verify(exactly = 1) { chat.chatStream(any(), any(), any()) }
        coVerify(exactly = 0) { chat.chat(any(), any()) }
    }

    @Test fun revisionFailureAlsoKeepsTheActualChatServiceAndCause() = runTest {
        val original = AiClientException.Http(403, "model access denied")
        failingChat(original)

        val failure = runCatching { composer.revise("1girl, rain", "change the light",
            ImageApiSettings()) }.exceptionOrNull()

        assertSame(original, failure?.cause)
        assertTrue(failure?.message.orEmpty().contains("Prompt provider"))
        assertTrue(failure?.message.orEmpty().contains("403"))
    }

    @Test fun englishTagsDoNotUseAChatService() = runTest {
        assertEquals("1girl, rain", composer.compose("1girl, rain", ImagePromptFormat.NOVELAI_DANBOORU,
            planSettings = ImageApiSettings()))
        coVerify(exactly = 0) { factory.forRole(any()) }
    }

    @Test fun cancellationIsNeverPresentedAsAnAuthenticationFailure() = runTest {
        val original = CancellationException("cancelled")
        failingChat(original)

        val failure = runCatching { composer.compose("雨中的少女", planSettings = ImageApiSettings()) }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertEquals(original.message, failure?.message)
    }

    @Test fun rejectedPrimaryAuthenticationCanUseAnotherExplicitlyAssignedChatModel() = runTest {
        failingChat(AiClientException.InvalidKey())
        val alternate = mockk<ChatApiClient>()
        val provider = AiProviderEntity(id = 8, name = "Alternate", baseUrl = "https://alternate.test/v1",
            apiKeyAlias = "alternate", type = AiProviderType.CHAT, createdAt = 0)
        coEvery { factory.forRole(ModelRole.CHEAP) } returns ResolvedChatClient(
            alternate, ChatOptions.Default, provider, "alternate-model")
        every { alternate.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("1girl, rain"))

        val result = composer.compose("雨中的少女", ImagePromptFormat.NOVELAI_DANBOORU,
            planSettings = ImageApiSettings())

        assertEquals("1girl, rain", result)
        verify(exactly = 1) { chat.chatStream(any(), any(), any()) }
        verify(exactly = 1) { alternate.chatStream(any(), any(), any()) }
        coVerify(exactly = 0) { chat.chat(any(), any()) }
    }

    @Test fun timeoutDoesNotSilentlyResubmitThePromptToAnotherProvider() = runTest {
        failingChat(AiClientException.Timeout())

        val failure = runCatching { composer.compose("雨中的少女", planSettings = ImageApiSettings()) }.exceptionOrNull()

        assertTrue(failure?.cause is AiClientException.Timeout)
        coVerify(exactly = 0) { factory.forRole(ModelRole.TRANSLATION) }
        coVerify(exactly = 0) { factory.forRole(ModelRole.CHEAP) }
    }

    @Test fun authenticationFailureKeepsUpstreamDetailAfterRoleDeduplication() = runTest {
        val original = AiClientException.InvalidKey(401, "model scope denied")
        failingChat(original)

        val failure = runCatching {
            composer.compose("雨中的少女", planSettings = ImageApiSettings())
        }.exceptionOrNull()

        assertSame(original, failure?.cause)
        assertTrue(failure?.message.orEmpty().contains("model scope denied"))
        verify(exactly = 1) { chat.chatStream(any(), any(), any()) }
        coVerify(exactly = 0) { chat.chat(any(), any()) }
        coVerify(exactly = 1) { factory.forRole(ModelRole.CHAT) }
        coVerify(exactly = 1) { factory.forRole(ModelRole.TRANSLATION) }
        coVerify(exactly = 1) { factory.forRole(ModelRole.CHEAP) }
    }
}
