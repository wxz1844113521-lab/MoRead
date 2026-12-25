package com.mozhi.reader.ai.client

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiImageClientTest {

    @Test
    fun configuredUserMessageOpeningPrecedesPlanTagsAndDynamicTags() {
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            positivePrompt = "best quality",
            negativePrompt = "",
            httpClient = OkHttpClient(),
            userMessagePrefix = "1girl, solo"
        )

        val payload = client.buildPayload("reading, book", "832x1216")

        assertEquals("1girl, solo, best quality, reading, book", payload.string("input"))
        assertEquals(
            payload.string("input"),
            payload.obj("parameters").obj("v4_prompt").obj("caption").string("base_caption")
        )
    }

    @Test
    fun v4ModelBuildsStructuredPrompt() {
        val client = client(model = "nai-diffusion-4-5-full", negative = "")
        val payload = client.buildPayload("starry_sky, town", "832x1216")

        assertEquals("starry_sky, town", payload.string("input"))
        assertEquals("nai-diffusion-4-5-full", payload.string("model"))
        assertEquals("generate", payload.string("action"))
        val parameters = payload.obj("parameters")
        assertEquals(832, parameters.int("width"))
        assertEquals(1216, parameters.int("height"))
        assertEquals(28, parameters.int("steps"))
        val v4Prompt = parameters.obj("v4_prompt")
        assertEquals("starry_sky, town", v4Prompt.obj("caption").string("base_caption"))
        assertTrue(
            parameters.obj("v4_negative_prompt").obj("caption").string("base_caption").isNotBlank()
        )
    }

    @Test
    fun customPositiveTagsArePrependedToDynamicTags() {
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            positivePrompt = "masterpiece, best quality,",
            negativePrompt = "",
            httpClient = OkHttpClient()
        )

        val payload = client.buildPayload("1girl, reading", "832x1216")

        assertEquals("masterpiece, best quality, 1girl, reading", payload.string("input"))
        assertEquals(
            payload.string("input"),
            payload.obj("parameters").obj("v4_prompt").obj("caption").string("base_caption")
        )
    }

    @Test
    fun v3ModelUsesFlatNegativePromptOnly() {
        val client = client(model = "nai-diffusion-3", negative = "low_quality")
        val parameters = client.buildPayload("lakeside", "1216x832").obj("parameters")

        assertEquals(1216, parameters.int("width"))
        assertEquals(832, parameters.int("height"))
        assertEquals("low_quality", parameters.string("negative_prompt"))
        assertFalse(parameters.containsKey("v4_prompt"))
    }

    @Test
    fun oddSizeFallsBackAndAlignsTo64() {
        val client = client(model = "nai-diffusion-4-5-full", negative = "")
        val aligned = client.buildPayload("x", "1000x700").obj("parameters")
        assertEquals(960, aligned.int("width"))
        assertEquals(640, aligned.int("height"))
        val fallback = client.buildPayload("x", "无效尺寸").obj("parameters")
        assertEquals(832, fallback.int("width"))
        assertEquals(1216, fallback.int("height"))
    }

    @Test
    fun zipResponseYieldsFirstImageBytes() = runBlocking {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        var capturedUrl = ""
        var capturedAuth: String? = null
        var capturedBody = ""
        val http = fakeClient { request ->
            capturedUrl = request.url.toString()
            capturedAuth = request.header("Authorization")
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            zipOf("metadata.json" to "{}".toByteArray(), "image_0.png" to png) to "application/x-zip-compressed"
        }
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "pst-token",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http
        )

        val result = client.generateImages("moonlit_bridge").single()

        assertEquals("https://image.novelai.net/ai/generate-image", capturedUrl)
        assertEquals("Bearer pst-token", capturedAuth)
        assertTrue(capturedBody.contains("\"action\":\"generate\""))
        assertArrayEquals(png, result.bytes)
        assertEquals("image/png", result.mediaType)
        assertArrayEquals(png, client.materializeImage(result))
    }

    @Test
    fun zipWithoutImageEntryReturnsNull() {
        assertNull(NovelAiZipParser.firstImage(zipOf("readme.txt" to "hi".toByteArray())))
    }

    @Test
    fun customSamplerStepsAndScaleReachPayload() {
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            sampler = "k_dpmpp_2m",
            steps = 35,
            scale = 6.5f,
            httpClient = OkHttpClient()
        )
        val parameters = client.buildPayload("courtyard", "832x1216").obj("parameters")
        assertEquals("k_dpmpp_2m", parameters.string("sampler"))
        assertEquals(35, parameters.int("steps"))
        assertEquals(6.5f, parameters.string("scale").toFloat(), 0.001f)
    }

    @Test
    fun blankSamplerFallsBackToDefaultAndStepsClamp() {
        val client = client(model = "nai-diffusion-3", negative = "")
        val parameters = client.buildPayload("x", "832x1216").obj("parameters")
        assertEquals("k_euler_ancestral", parameters.string("sampler"))
        assertEquals(28, parameters.int("steps"))
    }

    @Test
    fun relayUsesFlatOpenAiPayloadAndOneImagePerRequest() = runBlocking {
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val bodies = mutableListOf<String>()
        val http = statusClient { request ->
            assertEquals("https://api.example.test/v1/images/generations", request.url.toString())
            bodies += Buffer().also { request.body?.writeTo(it) }.readUtf8()
            Triple(200, """{"data":[{"b64_json":"$encoded"}]}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "low_quality",
            httpClient = http
        )

        val images = client.generateImages(
            ImageRequest("starry_sky, town", count = 2, negative = "text", seed = 12)
        )

        assertEquals(2, images.size)
        assertEquals(2, bodies.size)
        bodies.forEachIndexed { bodyIndex, body ->
            val payload = AiJson.parseToJsonElement(body).jsonObject
            assertEquals("nai-diffusion-4-5-full", payload.string("model"))
            assertEquals("starry_sky, town", payload.string("prompt"))
            assertEquals("832x1216", payload.string("size"))
            assertEquals(1, payload.int("n"))
            assertEquals("b64_json", payload.string("response_format"))
            assertEquals(
                setOf(
                    "model", "prompt", "size", "n", "response_format",
                    "negative_prompt", "steps", "scale", "sampler", "seed", "n_samples",
                    "v4_prompt", "v4_negative_prompt"
                ),
                payload.keys
            )
            assertFalse(payload.containsKey("input"))
            assertFalse(payload.containsKey("parameters"))
            assertFalse(payload.containsKey("characterPrompts"))
            val sentNegative = payload.string("negative_prompt")
            assertTrue(sentNegative.contains("low_quality"))
            assertTrue(sentNegative.contains("text"))
            assertEquals(28, payload.int("steps"))
            assertEquals(5.0, payload.getValue("scale").jsonPrimitive.content.toDouble(), 0.001)
            assertEquals("k_euler_ancestral", payload.string("sampler"))
            assertEquals(12L + bodyIndex, payload.getValue("seed").jsonPrimitive.content.toLong())
            assertEquals(1, payload.int("n_samples"))
            val v4Caption = payload.obj("v4_prompt").obj("caption")
            assertEquals("starry_sky, town", v4Caption.string("base_caption"))
            assertTrue(v4Caption.getValue("char_captions").jsonArray.isEmpty())
        }
    }

    @Test
    fun relayRejectsChinesePromptBeforeSendingNetworkRequest() = runBlocking {
        var requests = 0
        val http = statusClient {
            requests++
            Triple(200, """{"data":[]}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http
        )

        val error = runCatching { client.generateImages("星空下的小镇") }.exceptionOrNull()

        assertTrue(error is AiClientException.Unsupported)
        assertTrue(error?.message.orEmpty().contains("只接受英文提示词"))
        assertEquals(0, requests)
    }

    @Test
    fun relayDropsResidualChineseTagsButKeepsUsableEnglishTags() = runBlocking {
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(2, 4, 6))
        var sentPrompt = ""
        val http = statusClient { request ->
            val payload = AiJson.parseToJsonElement(
                Buffer().also { request.body?.writeTo(it) }.readUtf8()
            ).jsonObject
            sentPrompt = payload.string("prompt")
            assertTrue(payload.string("negative_prompt").contains("lowres"))
            Triple(200, """{"data":[{"b64_json":"$encoded"}]}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http
        )

        client.generateImages(ImageRequest("masterpiece, 星空下的少女, 1girl, night", negative = "lowres, 模糊"))

        assertEquals("masterpiece, 1girl, night", sentPrompt)
    }

    @Test
    fun chineseFixedNegativePromptIsRejectedBeforeNetworkRequest() = runBlocking {
        var requests = 0
        val http = statusClient {
            requests++
            Triple(200, """{"data":[]}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "低质量",
            httpClient = http
        )

        val error = runCatching { client.generateImages("moonlit_bridge") }.exceptionOrNull()

        assertTrue(error is AiClientException.Unsupported)
        assertTrue(error?.message.orEmpty().contains("负面提示词"))
        assertEquals(0, requests)
    }

    @Test
    fun promptWithinBudgetIsPreservedAndOversizedCanvasIsReduced() {
        val client = client(model = "nai-diffusion-4-5-full", negative = "")
        val prompt = "masterpiece, 1girl, moonlit_bridge"
        val payload = client.buildPayload(prompt, "2048x2048")
        val parameters = payload.obj("parameters")
        val sentPrompt = payload.string("input")
        val width = parameters.int("width")
        val height = parameters.int("height")

        assertEquals(prompt, sentPrompt)
        assertFalse(sentPrompt.endsWith(","))
        assertTrue(width.toLong() * height <= NovelAiImageClient.MAX_PIXEL_AREA)
        assertEquals(0, width % 64)
        assertEquals(0, height % 64)
    }

    @Test
    fun freeTierMaxPixelAreaClampsOversizedCanvasToFreeSizes() {
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            steps = 23,
            httpClient = OkHttpClient(),
            maxPixelArea = NovelAiImageClient.FREE_TIER_MAX_PIXEL_AREA
        )
        val portraitParams = client.buildPayload("1girl", "1024x1536").obj("parameters")
        assertEquals(832, portraitParams.int("width"))
        assertEquals(1216, portraitParams.int("height"))
        assertEquals(23, portraitParams.int("steps"))

        val landscapeParams = client.buildPayload("scenery", "1536x1024").obj("parameters")
        assertEquals(1216, landscapeParams.int("width"))
        assertEquals(832, landscapeParams.int("height"))
    }

    @Test
    fun transient500IsRetriedAndCanSucceed() = runBlocking {
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(7, 8, 9))
        var attempts = 0
        val http = statusClient {
            attempts++
            if (attempts < 3) {
                Triple(500, """{"error":{"message":"upstream overloaded"}}""", "application/json")
            } else {
                Triple(200, """{"data":[{"b64_json":"$encoded"}]}""", "application/json")
            }
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http,
            waitBeforeRetry = {}
        )

        val image = client.generateImages("moonlit_bridge").single()

        assertEquals(3, attempts)
        assertArrayEquals(byteArrayOf(7, 8, 9), image.bytes)
    }

    @Test
    fun persistent500DoesNotSilentlySimplifyOrStripRelayPrompt() = runBlocking {
        val bodies = mutableListOf<JsonObject>()
        val http = statusClient { request ->
            val payload = AiJson.parseToJsonElement(
                Buffer().also { request.body?.writeTo(it) }.readUtf8()
            ).jsonObject
            bodies += payload
            Triple(500, """{"error":{"message":"prompt preprocessing failed"}}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            positivePrompt = "(masterpiece:1.2), 星空下的少女",
            negativePrompt = "low_quality",
            sampler = "k_euler",
            steps = 35,
            scale = 6f,
            httpClient = http,
            waitBeforeRetry = {}
        )

        val error = runCatching {
            client.generateImages(
                ImageRequest("1girl, night", negative = "text", seed = 12)
            )
        }.exceptionOrNull()

        assertTrue(error is AiClientException.Http)
        assertEquals(NovelAiImageClient.MAX_IMAGE_ATTEMPTS, bodies.size)
        assertEquals(
            setOf(
                "model", "prompt", "size", "n", "response_format",
                "negative_prompt", "steps", "scale", "sampler", "seed", "n_samples",
                "v4_prompt", "v4_negative_prompt"
            ),
            bodies.first().keys
        )
        assertTrue(bodies.all { it == bodies.first() })
        assertTrue(bodies.first().string("prompt").contains("(masterpiece:1.2)"))
        assertTrue(bodies.first().string("negative_prompt").contains("low_quality"))
        assertEquals("k_euler", bodies.first().string("sampler"))
        assertEquals(35, bodies.first().int("steps"))
        assertEquals(6.0, bodies.first().getValue("scale").jsonPrimitive.content.toDouble(), 0.001)
        assertEquals(12L, bodies.first().getValue("seed").jsonPrimitive.content.toLong())
    }

    @Test
    fun persistent500EndsWithOriginalHttpErrorInsteadOfSilentFallback() = runBlocking {
        val bodies = mutableListOf<JsonObject>()
        val http = statusClient { request ->
            bodies += AiJson.parseToJsonElement(
                Buffer().also { request.body?.writeTo(it) }.readUtf8()
            ).jsonObject
            Triple(500, """{"error":{"message":"upstream overloaded"}}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http,
            waitBeforeRetry = {}
        )

        val error = runCatching { client.generateImages("moonlit_bridge") }.exceptionOrNull()

        assertEquals(NovelAiImageClient.MAX_IMAGE_ATTEMPTS, bodies.size)
        assertTrue(error is AiClientException.Http)
        val message = error?.message.orEmpty()
        assertTrue(message.contains("500") || message.contains("upstream overloaded"))
        assertTrue(bodies.all { it.string("prompt") == "moonlit_bridge" })
    }

    @Test
    fun officialV4PayloadWiresCharacterCentersAndEnablesUseCoords() {
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "1216x832",
            negativePrompt = "",
            httpClient = OkHttpClient()
        )
        val payload = client.buildPayload(
            ImageRequest(
                prompt = "anime illustration, rainy cafe",
                characterPrompts = listOf("silver hair, white sweater", "black hair, trench coat"),
                characterCenters = listOf(
                    listOf(com.mozhi.reader.ai.media.SlotCenter(0.25f, 0.5f)),
                    listOf(com.mozhi.reader.ai.media.SlotCenter(0.75f, 0.5f))
                )
            ),
            size = "1216x832"
        )
        val v4 = payload["parameters"]!!.jsonObject["v4_prompt"]!!.jsonObject
        assertEquals(true, v4["use_coords"]!!.jsonPrimitive.content.toBoolean())
        val captions = v4["caption"]!!.jsonObject["char_captions"]!!.jsonArray
        assertEquals(2, captions.size)
        val firstCenters = captions[0].jsonObject["centers"]!!.jsonArray
        assertEquals(1, firstCenters.size)
        assertEquals(0.25f, firstCenters[0].jsonObject["x"]!!.jsonPrimitive.content.toFloat(), 0.001f)
        val v4Neg = payload["parameters"]!!.jsonObject["v4_negative_prompt"]!!.jsonObject["caption"]!!.jsonObject["base_caption"]!!.jsonPrimitive.content
        assertTrue(v4Neg.contains("bad anatomy"))
        assertTrue(v4Neg.contains("extra digits"))
    }

    @Test
    fun hanRejectionOn500DoesNotTriggerSimplifiedFallback() = runBlocking {
        var attempts = 0
        val http = statusClient {
            attempts++
            Triple(500, """{"error":{"message":"Han characters are not supported"}}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http,
            waitBeforeRetry = {}
        )

        val error = runCatching { client.generateImages("moonlit_bridge") }.exceptionOrNull()

        assertEquals(1, attempts)
        assertTrue(error is AiClientException.Http)
        assertTrue(error?.message.orEmpty().contains("只接受英文提示词"))
    }

    @Test
    fun persistent503EndsWithActionableTransientMessage() = runBlocking {
        var attempts = 0
        val http = statusClient {
            attempts++
            Triple(503, """{"error":{"message":"No available channel"}}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http,
            waitBeforeRetry = {}
        )

        val error = runCatching { client.generateImages("moonlit_bridge") }.exceptionOrNull()

        assertEquals(NovelAiImageClient.MAX_IMAGE_ATTEMPTS, attempts)
        assertTrue(error is AiClientException.Http)
        assertTrue(error?.message.orEmpty().contains("暂时不可用"))
        assertFalse(error?.message.orEmpty().contains("只接受英文提示词"))
    }

    @Test
    fun modelNotFound503FailsFastWithoutRetry() = runBlocking {
        var attempts = 0
        val detail =
            """{"error":{"code":"model_not_found","message":"No available channel for model nai-diffusion-unknown-model under group NovelAI分组"}}"""
        val http = statusClient {
            attempts++
            Triple(503, detail, "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http
        )

        val error = runCatching { client.generateImages("moonlit_bridge") }.exceptionOrNull()

        assertEquals(1, attempts)
        assertTrue(error is AiClientException.Http)
        assertTrue(error?.message.orEmpty().contains("模型"))
        assertFalse(error?.message.orEmpty().contains("暂时不可用"))
    }

    @Test
    fun emptyRelayDataIsRetriedOnce() = runBlocking {
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(4, 5, 6))
        var attempts = 0
        val http = statusClient {
            attempts++
            if (attempts == 1) {
                Triple(200, """{"data":[]}""", "application/json")
            } else {
                Triple(200, """{"data":[{"b64_json":"$encoded"}]}""", "application/json")
            }
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http
        )

        val image = client.generateImages("moonlit_bridge").single()

        assertEquals(2, attempts)
        assertArrayEquals(byteArrayOf(4, 5, 6), image.bytes)
    }

    @Test
    fun relayTopLevelErrorIsReportedInsteadOfEmptyResponse() = runBlocking {
        val http = statusClient {
            Triple(
                200,
                """{"code":"model_not_found","message":"No available channel for model nai-diffusion-4-5-full"}""",
                "application/json"
            )
        }
        val client = NovelAiImageClient(
            baseUrl = "https://api.example.test",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = http
        )

        val error = runCatching { client.generateImages("moonlit_bridge") }.exceptionOrNull()

        assertTrue(error is AiClientException.Malformed)
        assertTrue(error?.message.orEmpty().contains("No available channel"))
    }

    private fun client(model: String, negative: String) = NovelAiImageClient(
        baseUrl = "https://image.novelai.net",
        apiKey = "k",
        model = model,
        defaultSize = "832x1216",
        negativePrompt = negative,
        httpClient = OkHttpClient()
    )

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.content.toInt()

    private fun fakeClient(
        response: (okhttp3.Request) -> Pair<ByteArray, String>
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                val request = chain.request()
                val (bytes, contentType) = response(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", contentType)
                    .body(bytes.toResponseBody(contentType.toMediaType()))
                    .build()
            }
        )
        .build()

    private fun statusClient(
        response: (okhttp3.Request) -> Triple<Int, String, String>
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val (code, body, contentType) = response(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "Server Error")
                .header("Content-Type", contentType)
                .body(body.toByteArray().toResponseBody(contentType.toMediaType()))
                .build()
        }
        .build()
}
