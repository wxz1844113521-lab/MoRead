package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageWireAudit
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.captureImageWire
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiChannelAndTokenBudgetTest {
    private val pngBytes = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
    )
    private val b64 = Base64.getEncoder().encodeToString(pngBytes)

    @Test fun capabilitiesSplitNativeFromRelayAndHonorNativeProtocolOverride() {
        val v45 = nativeClient("nai-diffusion-4-5-full").capabilities
        assertTrue(v45.perCharacterPrompt)
        assertTrue(v45.seed)
        assertEquals(6, v45.maxCharacters)
        assertTrue(v45.vibe)
        assertTrue(v45.imageToImage)
        assertFalse(v45.multilingual)

        val v5 = nativeClient("nai-diffusion-5-full").capabilities
        assertEquals(22, v5.maxCharacters)
        assertTrue(v5.perCharacterPrompt && v5.multilingual)

        val v3 = nativeClient("nai-diffusion-3").capabilities
        assertFalse(v3.perCharacterPrompt)
        assertTrue(v3.seed)

        val relay = client("nai-diffusion-4-5-full", "https://relay.example.com/v1", nativeProtocol = false)
        val rCaps = relay.capabilities
        assertFalse(rCaps.perCharacterPrompt)
        assertFalse(rCaps.seed)
        assertFalse(rCaps.vibe)
        assertFalse(rCaps.imageToImage)
        assertEquals(1, rCaps.maxCharacters)
        assertEquals(0, rCaps.maxReferences)

        // Explicit nativeProtocol=true on non-official host keeps native capability track.
        val thirdPartyNative = client(
            "nai-diffusion-4-5-full", "https://proxy.example.com", nativeProtocol = true
        ).capabilities
        assertTrue(thirdPartyNative.perCharacterPrompt)
        assertTrue(thirdPartyNative.seed)
    }

    @Test fun relayWireSendsBestEffortOptionalFieldsAndRecordsPlainValuesInWireFields() = runBlocking {
        val bodies = mutableListOf<String>()
        val http = mockHttp { request, _ ->
            bodies += Buffer().also { request.body?.writeTo(it) }.readUtf8()
            Triple(200, """{"data":[{"b64_json":"$b64"}]}""", "application/json")
        }
        val relay = NovelAiImageClient(
            baseUrl = "https://relay.example.com/v1", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "low_quality, bad hands", steps = 28, scale = 5.5f,
            sampler = "k_euler_a", httpClient = http, nativeProtocol = false
        )
        val wires = mutableListOf<ImageWireAudit>()
        val images = captureImageWire({ wires += it }) {
            relay.generateImages(
                ImageRequest("1girl, silver hair", negative = "watermark", seed = 4242L)
            )
        }
        assertEquals(1, images.size)
        assertEquals(1, bodies.size)
        val sent = Json.parseToJsonElement(bodies.single()).jsonObject
        assertEquals("1girl, silver hair", sent.getValue("prompt").jsonPrimitive.content)
        val negative = sent.getValue("negative_prompt").jsonPrimitive.content
        assertTrue(negative.contains("low_quality") && negative.contains("watermark"))
        assertEquals(28, sent.getValue("steps").jsonPrimitive.content.toInt())
        assertEquals(5.5, sent.getValue("scale").jsonPrimitive.content.toDouble(), 0.001)
        assertEquals("k_euler_a", sent.getValue("sampler").jsonPrimitive.content)
        assertEquals(4242L, sent.getValue("seed").jsonPrimitive.content.toLong())
        assertEquals(1, sent.getValue("n_samples").jsonPrimitive.content.toInt())
        assertFalse(sent.containsKey("input"))
        assertFalse(sent.containsKey("parameters"))

        val fields = wires.single().fields
        listOf("prompt", "negative_prompt", "steps", "scale", "sampler", "seed", "n_samples",
            "v4_prompt.caption.base_caption", "v4_prompt.use_order", "v4_negative_prompt.caption.base_caption"
        ).forEach { key -> assertTrue("relay wireFields 缺少 $key", fields.containsKey(key)) }
        assertEquals(sent.getValue("prompt").jsonPrimitive.content, fields["prompt"])
        assertEquals(negative, fields["negative_prompt"])
        assertFalse(fields["negative_prompt"].orEmpty().contains("\""))
        assertFalse(fields["negative_prompt"].orEmpty().contains("{"))

        // Non-v4 model relay omits v4_prompt optional extension while keeping base extensions.
        val bodiesV3 = mutableListOf<String>()
        val httpV3 = mockHttp { request, _ ->
            bodiesV3 += Buffer().also { request.body?.writeTo(it) }.readUtf8()
            Triple(200, """{"data":[{"b64_json":"$b64"}]}""", "application/json")
        }
        val relayV3 = NovelAiImageClient(
            baseUrl = "https://relay.example.com/v1", apiKey = "k", model = "nai-diffusion-3",
            defaultSize = "832x1216", negativePrompt = "lowres", httpClient = httpV3, nativeProtocol = false
        )
        relayV3.generateImages(ImageRequest("castle", size = "832x1216"))
        val sentV3 = Json.parseToJsonElement(bodiesV3.single()).jsonObject
        assertFalse(sentV3.containsKey("v4_prompt"))
        assertTrue(sentV3.containsKey("negative_prompt"))
        assertTrue(sentV3.containsKey("seed"))
    }

    @Test fun nativeWireFieldsContainNegativeStepsScaleSamplerSeedAndCharCaptions() = runBlocking {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("image.png"))
                z.write(pngBytes)
                z.closeEntry()
            }
        }.toByteArray()
        val bodies = mutableListOf<String>()
        // Use byte-preserving interceptor for binary zip body.
        val binaryHttp = OkHttpClient.Builder().addInterceptor { chain ->
            bodies += Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/zip")
                .body(zip.toResponseBody("application/zip".toMediaType())).build()
        }.build()
        val native = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "lowres", steps = 25, scale = 5.5f,
            sampler = "k_euler_ancestral", httpClient = binaryHttp, nativeProtocol = true
        )
        val wires = mutableListOf<ImageWireAudit>()
        captureImageWire({ wires += it }) {
            native.generateImages(
                ImageRequest(
                    prompt = "2girls, outdoors", negative = "text", seed = 99L,
                    characterPrompts = listOf("silver hair", "black hair"),
                    characterCenters = listOf(
                        listOf(com.mozhi.reader.ai.media.SlotCenter(0.3f, 0.4f)),
                        listOf(com.mozhi.reader.ai.media.SlotCenter(0.7f, 0.4f))
                    ),
                    characterNegativePrompts = listOf("hat", "glasses"),
                    generation = RecipeGenerationParameters(steps = 26, scale = 6.0f, sampler = "k_euler_a")
                )
            )
        }
        val fields = wires.single().fields
        listOf("input", "parameters.negative_prompt", "parameters.steps", "parameters.scale",
            "parameters.sampler", "parameters.seed", "parameters.v4_prompt.caption.base_caption",
            "parameters.v4_prompt.caption.char_captions[0].char_caption",
            "parameters.v4_prompt.caption.char_captions[1].char_caption",
            "parameters.v4_negative_prompt.caption.base_caption").forEach { key ->
            assertTrue("原生 wireFields 缺少 $key", fields.containsKey(key))
        }
        assertEquals("silver hair", fields["parameters.v4_prompt.caption.char_captions[0].char_caption"])
        assertEquals("26", fields["parameters.steps"])
        assertEquals("99", fields["parameters.seed"])
    }

    @Test fun tokenBudgetTrimsByPriorityKeepingArtistsCoreWeightBlocksAndCentersUnderBudgets() {
        val prompt = (1..90).joinToString(", ") { "extremely_specific_background_architecture_detail_$it" }
        val rich = "artist:ginhaha, 1girl, 1.3::white dress::, best quality, $prompt"
        assertTrue(NovelAiTokenBudget.estimateTokens(rich) > NovelAiTokenBudget.BASE_TOKEN_BUDGET)
        val trimmed = NovelAiTokenBudget.trimToBudget(rich, NovelAiTokenBudget.BASE_TOKEN_BUDGET)
        assertTrue(trimmed.wasTrimmed && trimmed.finalTokens <= NovelAiTokenBudget.BASE_TOKEN_BUDGET)
        assertTrue(trimmed.text.contains("artist:ginhaha"))
        assertTrue(trimmed.text.contains("1girl"))
        assertTrue(trimmed.text.contains("1.3::white dress::"))

        // Priority tiers: generic tail (tier 1) -> quality (tier 2) -> non-artist low weight block (tier 3) -> core never.
        val small = NovelAiTokenBudget.trimToBudget(
            "artist:ginhaha, 1girl, masterpiece, castle_in_distance, 0.8::flowing_water::", 12
        )
        assertTrue(small.text.contains("artist:ginhaha") && small.text.contains("1girl"))
        assertFalse(small.text.contains("castle_in_distance") || small.text.contains("masterpiece") || small.text.contains("flowing_water"))

        // buildPayload enforces 390 base / 300 character token budgets automatically.
        val native = nativeClient("nai-diffusion-4-5-full")
        val longChar = "artist:atdan, white hair, " + (1..80).joinToString(", ") { "intricate_ribbon_lace_pattern_$it" }
        val payload = native.buildPayload(
            ImageRequest("artist:ginhaha, " + (1..70).joinToString(", ") { "very_long_scenic_background_tag_$it" },
                characterPrompts = listOf(longChar)), "832x1216"
        )
        val sentBase = payload.getValue("input").jsonPrimitive.content
        assertTrue(NovelAiTokenBudget.estimateTokens(sentBase) <= 390)
        assertTrue(sentBase.contains("artist:ginhaha"))
        val caption = payload.getValue("parameters").jsonObject.getValue("v4_prompt").jsonObject
            .getValue("caption").jsonObject.getValue("char_captions").jsonArray.single().jsonObject
            .getValue("char_caption").jsonPrimitive.content
        assertTrue(NovelAiTokenBudget.estimateTokens(caption) <= 300)
        assertTrue(caption.contains("artist:atdan"))
    }

    @Test fun unbreakableOverBudgetTagStopsBeforeAnyNetworkCall() = runBlocking {
        var httpCalls = 0
        val http = mockHttp { _, _ -> httpCalls++; Triple(200, "{}", "application/json") }
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = http
        )
        val error = runCatching {
            client.generateImages("x".repeat(2401))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("token 预算"))
        assertEquals(0, httpCalls)
    }

    @Test fun relay400TokenLimitTriggersExactlyOneTighterBudgetRetryAndSyncsWireFields() = runBlocking {
        val bodies = mutableListOf<String>()
        var calls = 0
        val http = mockHttp { request, _ ->
            calls++
            bodies += Buffer().also { request.body?.writeTo(it) }.readUtf8()
            if (calls == 1) {
                Triple(400, """{"error":{"message":"prompt_tokens 640 exceeds maximum 512 tokens"}}""", "application/json")
            } else {
                Triple(200, """{"data":[{"b64_json":"$b64"}]}""", "application/json")
            }
        }
        val relay = NovelAiImageClient(
            baseUrl = "https://relay.example.com/v1", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "lowres", httpClient = http, nativeProtocol = false
        )
        val longPrompt = "artist:ginhaha, 1girl, " + (1..45).joinToString(", ") { "silver_hair_ribbon_detail_$it" }
        val wires = mutableListOf<ImageWireAudit>()
        val images = captureImageWire({ wires += it }) { relay.generateImages(longPrompt) }
        assertEquals(1, images.size)
        assertEquals(2, calls)
        val firstPrompt = Json.parseToJsonElement(bodies[0]).jsonObject.getValue("prompt").jsonPrimitive.content
        val secondPrompt = Json.parseToJsonElement(bodies[1]).jsonObject.getValue("prompt").jsonPrimitive.content
        assertTrue(NovelAiTokenBudget.estimateTokens(secondPrompt) < NovelAiTokenBudget.estimateTokens(firstPrompt))
        assertTrue(secondPrompt.contains("artist:ginhaha"))
        assertEquals(2, wires.size)
        assertEquals(secondPrompt, wires.last().fields["prompt"])
    }

    @Test fun relayRepeated400TokenLimitFailsWithActionableMessageAfterExactlyOneRetry() = runBlocking {
        var calls = 0
        val http = mockHttp { _, _ ->
            calls++
            Triple(400, """{"error":{"message":"prompt_tokens: 800 exceeds maximum 512"}}""", "application/json")
        }
        val relay = NovelAiImageClient(
            baseUrl = "https://relay.example.com/v1", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "lowres", httpClient = http, nativeProtocol = false
        )
        val longPrompt = "artist:ginhaha, 1girl, " + (1..60).joinToString(", ") { "long_fantasy_scene_element_tag_$it" }
        val error = runCatching { relay.generateImages(longPrompt) }.exceptionOrNull()
        assertEquals(2, calls)
        assertTrue(error is AiClientException.Http)
        assertEquals(400, (error as AiClientException.Http).code)
        val msg = error.message.orEmpty()
        assertTrue(msg.contains("token") && msg.contains("精简") && msg.contains("重试"))
        assertNotNull(NovelAiTokenBudget.parseTokenLimitError((error as AiClientException.Http).detail))
    }

    @Test fun tokenLimitErrorParserAndHttpMappingRecognizeRelay512Messages() {
        val parsed = NovelAiTokenBudget.parseTokenLimitError("prompt_tokens: 812 exceeds the maximum of 512 tokens")
        assertNotNull(parsed)
        assertEquals(512, parsed!!.limitTokens)
        assertEquals(812, parsed.actualTokens)
        assertNull(NovelAiTokenBudget.parseTokenLimitError("model_not_found: no available channel"))
        assertFalse(NovelAiTokenBudget.isTokenLimitDetail("invalid api key"))

        val httpErr = imageHttpError(400, "prompt_tokens: 700 exceeds maximum 512 tokens")
        assertTrue(httpErr is AiClientException.Http && httpErr.code == 400)
        assertTrue(httpErr.message.orEmpty().contains("token"))
    }

    @Test fun sanitizeEnglishTagsStripsMacroResidueAndPreservesWeightBlocks() {
        val clean = ImageClientSupport.sanitizeEnglishTags(
            """masterpiece, ${'$'}{"angle":"high angle","upperBody":"white coat","unknownKey":"secretbar"}$,""" +
                """ stray { brace } and "quote" and ${'$'}tail${'$'}"""
        )
        assertTrue(clean.contains("masterpiece") && clean.contains("high angle") && clean.contains("white coat"))
        assertFalse(clean.contains("secretbar") || clean.contains("unknownKey") || clean.contains("angle:"))
        assertTrue(clean.none { it == '"' || it == '{' || it == '}' || it == '$' })

        val weighted = "0.7::artist:freng::, 1.3::white dress::, -3::multiple views, blurry::"
        assertEquals(weighted, ImageClientSupport.sanitizeEnglishTags(weighted))
    }

    private fun mockHttp(handler: (okhttp3.Request, Int) -> Triple<Int, String, String>): OkHttpClient {
        var counter = 0
        return OkHttpClient.Builder().addInterceptor { chain ->
            val (code, body, contentType) = handler(chain.request(), counter++)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code)
                .message(if (code in 200..299) "OK" else "Error")
                .header("Content-Type", contentType)
                .body(body.toResponseBody(contentType.toMediaType())).build()
        }.build()
    }

    private fun client(model: String, baseUrl: String, nativeProtocol: Boolean? = null) = NovelAiImageClient(
        baseUrl = baseUrl, apiKey = "k", model = model, defaultSize = "832x1216",
        negativePrompt = "lowres", httpClient = OkHttpClient(), nativeProtocol = nativeProtocol
    )

    private fun nativeClient(model: String) = client(model, "https://image.novelai.net", nativeProtocol = true)
}
