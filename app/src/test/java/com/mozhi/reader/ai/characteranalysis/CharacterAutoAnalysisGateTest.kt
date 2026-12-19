package com.mozhi.reader.ai.characteranalysis

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.core.database.entity.ModelRole
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterAutoAnalysisGateTest {

    private fun resolved(client: ChatApiClient) = ResolvedChatClient(client, ChatOptions.Default, mockk(), "cheap")

    @Test
    fun analyzerCallRunsThroughInjectedGateAndAppliesCooldown() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { slept -> now += slept },
            baseCooldownMillis = 300L
        )
        val factory = mockk<AiClientFactory>()
        val client = mockk<ChatApiClient>()
        coEvery { factory.forRole(ModelRole.CHEAP) } returns resolved(client)
        coEvery { client.chat(any(), any()) } returns
            """{"suggestions":[{"key":"","name":"沈棠","field":"appearance","value":"黑发"}],"roles":[]}"""

        val analyzer = NovelAiCharacterAnalyzer(factory, gate)
        val result = analyzer.analyze(
            listOf(AnalysisChapter(0, "第一章", "沈棠有黑发。")),
            emptyList()
        )

        assertEquals(1, result.suggestions.size)
        assertEquals("黑发", result.suggestions.single().newValue)
        assertEquals(300L, gate.nextAllowedAt - now)
        assertEquals(0, gate.transientFailureCount)
    }

    @Test
    fun transient503EscalatesGateBackoffBeforeRethrowing() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest(nowMillis = { now }, sleeper = { now += it })
        val factory = mockk<AiClientFactory>()
        val client = mockk<ChatApiClient>()
        coEvery { factory.forRole(ModelRole.CHEAP) } returns resolved(client)
        coEvery { client.chat(any(), any()) } throws AiClientException.Http(503, "overloaded")

        val error = runCatching {
            NovelAiCharacterAnalyzer(factory, gate).analyze(
                listOf(AnalysisChapter(0, "第一章", "正文")), emptyList()
            )
        }.exceptionOrNull()

        assertTrue(error is AiClientException.Http)
        assertEquals(1, gate.transientFailureCount)
        assertEquals(5_000L, gate.nextAllowedAt - now)
    }

    @Test
    fun cancellationFromLlmCallIsNeverSwallowedOrBackedOff() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest(nowMillis = { now }, sleeper = { now += it })
        val factory = mockk<AiClientFactory>()
        val client = mockk<ChatApiClient>()
        coEvery { factory.forRole(ModelRole.CHEAP) } returns resolved(client)
        coEvery { client.chat(any(), any()) } throws CancellationException("stop")

        val error = runCatching {
            NovelAiCharacterAnalyzer(factory, gate).analyze(
                listOf(AnalysisChapter(0, "第一章", "正文")), emptyList()
            )
        }.exceptionOrNull()

        assertTrue(error is CancellationException)
        assertEquals(0, gate.transientFailureCount)
        assertEquals(0L, gate.nextAllowedAt)
    }
}