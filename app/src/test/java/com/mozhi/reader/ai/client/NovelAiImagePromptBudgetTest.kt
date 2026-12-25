package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ModelFamily
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiImagePromptBudgetTest {
    @Test fun v45AndV5ShareNativeSlotCapabilitiesAndTokenBudgetInsteadOfCharCap() {
        val v45 = client("nai-diffusion-4-5-full", "https://image.novelai.net").capabilities
        assertEquals(6, v45.maxCharacters)
        assertTrue(v45.perCharacterPrompt)
        assertTrue(v45.seed)
        assertFalse(v45.multilingual)
        assertEquals(ModelFamily.NOVELAI_V4, v45.modelFamily)
        assertNull(v45.maxPromptChars)
        assertNull(v45.maxNegativePromptChars)
        assertNull(v45.maxCharacterPromptChars)

        val v5 = client("nai-diffusion-5-full", "https://image.novelai.net").capabilities
        assertEquals(22, v5.maxCharacters)
        assertTrue(v5.perCharacterPrompt)
        assertTrue(v5.multilingual)
        assertNull(v5.maxPromptChars)
    }

    @Test fun unbreakableOversizeSingleTagFailsWithTokenBudgetReason() {
        val c = client("nai-diffusion-4-5-full", "https://image.novelai.net")
        val error = runCatching { c.buildPayload("a".repeat(2401), "832x1216") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("token"))
        assertTrue(error?.message.orEmpty().contains("预算"))
    }

    @Test fun overBudgetMultiTagPromptIsAutoTrimmedInsteadOfRejected() {
        val c = client("nai-diffusion-4-5-full", "https://image.novelai.net")
        val prompt = "artist:ginhaha, 1girl, " + (1..300).joinToString(", ") { "very_long_environment_tag_$it" }
        val payload = c.buildPayload(prompt, "832x1216")
        val sent = payload["input"]!!.jsonPrimitive.content
        assertTrue(sent.isNotBlank() && sent.contains("artist:ginhaha"))
        assertTrue(sent.length < prompt.length)
        assertTrue(NovelAiTokenBudget.estimateTokens(sent) <= NovelAiTokenBudget.BASE_TOKEN_BUDGET)
    }

    @Test fun relayCapabilitiesDoNotPromiseCharacterSlotsSeedOrVibeAndUseTokenBudget() {
        val relay = client("nai-diffusion-4-5-full", "https://relay.example.com/v1")
        val caps = relay.capabilities
        assertEquals(1, caps.maxCharacters)
        assertFalse(caps.perCharacterPrompt)
        assertFalse(caps.seed)
        assertFalse(caps.vibe)
        assertFalse(caps.imageToImage)
        assertNull(caps.maxPromptChars)
        assertEquals(ModelFamily.NOVELAI_V4, caps.modelFamily)

        val relayFields = NovelAiRelayPayload.build(
            model = "nai-diffusion-4-5-full", prompt = "starry sky, town", negative = "lowres",
            size = "832x1216", generation = null, freeTierOnly = false, seed = null
        )
        assertFalse(relayFields.containsKey("input") || relayFields.containsKey("parameters"))
        assertTrue(relayFields.getValue("negative_prompt").toString().contains("lowres"))
        assertTrue(relayFields.getValue("steps").toString().toInt() > 0)
        assertTrue(relayFields.containsKey("seed") && relayFields.containsKey("v4_prompt"))
    }

    private fun client(model: String, baseUrl: String) = NovelAiImageClient(
        baseUrl = baseUrl, apiKey = "test", model = model, defaultSize = "832x1216",
        negativePrompt = "", httpClient = okhttp3.OkHttpClient()
    )
}
