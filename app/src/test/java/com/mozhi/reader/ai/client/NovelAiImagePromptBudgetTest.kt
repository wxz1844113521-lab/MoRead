package com.mozhi.reader.ai.client

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiImagePromptBudgetTest {
    @Test
    fun providerBudgetRejectsLongPromptInsteadOfSilentlyTruncating() {
        val client = client()
        val source = "a".repeat(NovelAiImageClient.NOVELAI_PROMPT_PREFLIGHT_CHARS + 1)

        val error = runCatching { client.buildPayload(source, "832x1216") }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("1001 字符"))
        assertTrue(error?.message.orEmpty().contains("未发送请求"))
    }

    @Test
    fun relayCapabilitiesDoNotClaimOfficialPerCharacterTracks() {
        val client = NovelAiImageClient(
            baseUrl = "https://relay.example/v1", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = OkHttpClient()
        )

        assertFalse(client.capabilities.perCharacterPrompt)
        assertFalse(client.capabilities.vibe)
        assertEquals(0, client.capabilities.maxReferences)
        assertEquals(Int.MAX_VALUE, client.capabilities.maxCharacters)
    }

    @Test
    fun oversizedNovelAiPromptIsRejectedInsteadOfSilentlyClamped() {
        val client = client()
        val longPrompt = (1..240).joinToString(", ") { "very_long_tag_$it" }

        val error = runCatching { client.buildPayload(longPrompt, "832x1216") }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("未被裁短"))
    }

    private fun client() = NovelAiImageClient(
        baseUrl = "https://image.novelai.net",
        apiKey = "k",
        model = "nai-diffusion-4-5-full",
        defaultSize = "832x1216",
        negativePrompt = "",
        httpClient = OkHttpClient()
    )
}
