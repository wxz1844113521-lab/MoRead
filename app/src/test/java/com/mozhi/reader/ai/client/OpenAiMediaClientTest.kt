package com.mozhi.reader.ai.client

import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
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
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiMediaClientTest {
    @Test fun xiadengConvertsConfiguredDefaultSizeAfterBodyOverridesAreMerged() = runBlocking {
        val sent = mutableListOf<String>()
        val http = fakeClient { request ->
            sent += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                .jsonObject.getValue("size").jsonPrimitive.content
            """{"data":[{"b64_json":"AQID"}]}""".toByteArray() to "application/json"
        }
        for ((name, configuredSize) in listOf("xiadeng-image-1" to "1536x1024",
            "xiadeng-image-1" to "1024x1024", "other-image-model" to "1536x1024")) {
            val client = OpenAiMediaClient(provider(AiProviderAdapter.CUSTOM),
                model(AiModelType.IMAGE, extraJson = """{"body":{"size":"$configuredSize"}}""")
                    .copy(modelName = name), "fixture", http)
            client.generateImages("ordinary landscape")
        }
        assertEquals(listOf("16*9", "1*1", "1536x1024"), sent)
    }

    @Test fun xiadengUsesItsSupportedSizeDialectWhileOtherModelsKeepPixelSizes() = runBlocking {
        val sent = mutableListOf<String>()
        val http = fakeClient { request ->
            sent += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                .jsonObject.getValue("size").jsonPrimitive.content
            """{"data":[{"b64_json":"AQID"}]}""".toByteArray() to "application/json"
        }
        val xiadeng = OpenAiMediaClient(provider(AiProviderAdapter.CUSTOM),
            model(AiModelType.IMAGE).copy(modelName = "xiadeng-image-1"), "fixture", http)
        for (size in listOf("1536x1024", "1024x1536", "1024x1024", "1920x1080")) {
            xiadeng.generateImages("ordinary landscape", size = size)
        }
        val other = OpenAiMediaClient(provider(AiProviderAdapter.CUSTOM), model(AiModelType.IMAGE), "fixture", http)
        other.generateImages("ordinary landscape", size = "1536x1024")
        assertEquals(listOf("16*9", "9*16", "1*1", "1920*1080", "1536x1024"), sent)
    }

    @Test fun fullGenerationEndpointIsNotAppendedTwiceAndEmptyModelUsesServerDefault() = runBlocking {
        var capturedPath = ""
        var capturedBody = ""
        val client = OpenAiMediaClient(provider(AiProviderAdapter.CUSTOM).copy(baseUrl = "https://example.test/draw/api/v1/images/generations/"),
            model(AiModelType.IMAGE).copy(modelName = "", endpointPath = "/images/generations"), "fixture", fakeClient { request ->
                capturedPath = request.url.encodedPath
                capturedBody = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                """{"data":[{"b64_json":"AQID"}]}""".toByteArray() to "application/json"
            })
        client.generateImages("ordinary landscape", size = "1024x1024")
        assertEquals("/draw/api/v1/images/generations", capturedPath)
        assertFalse(Json.parseToJsonElement(capturedBody).jsonObject.containsKey("model"))
    }
    @Test
    fun openRouterImageUsesDedicatedEndpointAndModelBody() = runBlocking {
        var capturedPath = ""
        var capturedBody = ""
        val expected = byteArrayOf(1, 2, 3, 4)
        val client = fakeClient { request ->
            capturedPath = request.url.encodedPath
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val json = """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(expected)}","media_type":"image/png"}]}"""
            json.toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.OPENROUTER),
            model = model(
                AiModelType.IMAGE,
                extraJson = """{"body":{"aspect_ratio":"16:9","resolution":"2K"}}"""
            ),
            apiKey = "secret",
            httpClient = client
        )

        val result = media.generateImages("水墨山川").single()

        assertEquals("/api/v1/images", capturedPath)
        assertTrue(capturedBody.contains("\"aspect_ratio\":\"16:9\""))
        assertArrayEquals(expected, result.bytes)
        assertEquals("image/png", result.mediaType)
    }

    @Test
    fun temporaryImageUrlIsDownloadedImmediately() = runBlocking {
        val expected = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        var capturedPath = ""
        var capturedAuthorization: String? = null
        val client = fakeClient { request ->
            capturedPath = request.url.encodedPath
            capturedAuthorization = request.header("Authorization")
            expected to "image/png"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE),
            apiKey = "secret",
            httpClient = client
        )

        val bytes = media.materializeImage(
            GeneratedImage(bytes = null, url = "https://example.test/generated/1.png", mediaType = null)
        )

        assertEquals("/generated/1.png", capturedPath)
        assertEquals("Bearer secret", capturedAuthorization)
        assertArrayEquals(expected, bytes)
    }

    @Test
    fun nonImageTemporaryUrlResponseIsRejected() = runBlocking {
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE),
            apiKey = "secret",
            httpClient = fakeClient { "not an image".toByteArray() to "text/plain" }
        )

        val error = runCatching {
            media.materializeImage(
                GeneratedImage(
                    bytes = null,
                    url = "https://example.test/generated/result",
                    mediaType = null
                )
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("不是可识别的图片"))
    }

    @Test
    fun externalPlainHttpImageUrlIsRejected() = runBlocking {
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE),
            apiKey = "secret",
            httpClient = fakeClient { byteArrayOf(1) to "image/png" }
        )

        val error = runCatching {
            media.materializeImage(
                GeneratedImage(bytes = null, url = "http://example.test/image.png", mediaType = null)
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun speechUsesOpenAiCompatibleEndpointAndReturnsBinaryBody() = runBlocking {
        var capturedPath = ""
        var capturedBody = ""
        val expected = byteArrayOf(9, 8, 7)
        val client = fakeClient { request ->
            capturedPath = request.url.encodedPath
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            expected to "audio/mpeg"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.TTS),
            apiKey = "secret",
            httpClient = client
        )

        val result = media.synthesizeSpeech("你好", voice = "nova", speed = 1.5f)

        assertEquals("/api/v1/audio/speech", capturedPath)
        assertTrue(capturedBody.contains("\"voice\":\"nova\""))
        assertTrue(capturedBody.contains("\"speed\":1.5"))
        assertArrayEquals(expected, result.bytes)
        assertEquals("audio/mpeg", result.mediaType)
    }

    @Test
    fun gmiSpeechSubmitsQueueRequestPollsAndDownloadsAudio() = runBlocking {
        val paths = mutableListOf<String>()
        var submittedBody = ""
        val expected = byteArrayOf(4, 5, 6)
        val client = fakeClient { request ->
            paths += request.url.encodedPath
            when {
                request.method == "POST" -> {
                    submittedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
                    """{"id":"req-1","status":"queued"}"""
                        .toByteArray() to "application/json"
                }
                request.url.host == "cdn.example.test" -> expected to "audio/mpeg"
                else -> """{"id":"req-1","status":"success","outcome":{"media_urls":[{"id":"0","url":"https://cdn.example.test/result.mp3"}]}}"""
                    .toByteArray() to "application/json"
            }
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM).copy(
                baseUrl = "https://console.gmicloud.ai"
            ),
            model = model(AiModelType.TTS).copy(
                modelName = "minimax-tts-speech-2.8-hd",
                endpointPath = "/api/v1/ie/requestqueue/apikey/requests"
            ),
            apiKey = "secret",
            httpClient = client
        )

        val result = media.synthesizeSpeech(
            text = "你好",
            voice = "English_expressive_narrator",
            speed = 1f,
            volume = 1f,
            pitch = 0
        )

        val request = Json.parseToJsonElement(submittedBody).jsonObject
        val payload = request.getValue("payload").jsonObject
        assertEquals("minimax-tts-speech-2.8-hd", request.getValue("model").jsonPrimitive.content)
        assertEquals("你好", payload.getValue("text").jsonPrimitive.content)
        assertEquals("English_expressive_narrator", payload.getValue("voice_id").jsonPrimitive.content)
        assertEquals("auto", payload.getValue("emotion").jsonPrimitive.content)
        assertEquals(
            listOf(
                "/api/v1/ie/requestqueue/apikey/requests",
                "/api/v1/ie/requestqueue/apikey/requests/req-1",
                "/result.mp3"
            ),
            paths
        )
        assertArrayEquals(expected, result.bytes)
        assertEquals("audio/mpeg", result.mediaType)
        assertEquals("req-1", result.generationId)
    }

    @Test
    fun miniMaxSpeechUsesVoiceIdSpeedAndDecodesHexAudio() = runBlocking {
        var capturedPath = ""
        var capturedGroupId: String? = null
        var capturedBody = ""
        val expected = byteArrayOf(0x01, 0x2A, 0x7F)
        val client = fakeClient { request ->
            capturedPath = request.url.encodedPath
            capturedGroupId = request.url.queryParameter("GroupId")
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            """{"data":{"audio":"012a7f"},"trace_id":"trace-1","base_resp":{"status_code":0}}"""
                .toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.MINIMAX),
            model = model(
                AiModelType.TTS,
                extraJson = """{"body":{"group_id":"group-9","voice_setting":{"voice_id":"default"}}}"""
            ),
            apiKey = "secret",
            httpClient = client
        )

        val result = media.synthesizeSpeech(
            text = "你好",
            voice = "voice-clone-42",
            speed = 1.25f,
            volume = 2f,
            pitch = -2
        )

        assertEquals("/api/v1/t2a_v2", capturedPath)
        assertEquals("group-9", capturedGroupId)
        assertTrue(capturedBody.contains("\"voice_id\":\"voice-clone-42\""))
        assertTrue(capturedBody.contains("\"speed\":1.25"))
        assertTrue(capturedBody.contains("\"vol\":2.0"))
        assertTrue(capturedBody.contains("\"pitch\":-2"))
        assertFalse(capturedBody.contains("\"emotion\""))
        assertArrayEquals(expected, result.bytes)
        assertEquals("audio/mpeg", result.mediaType)
    }

    @Test
    fun miniMaxSpeechPreservesConfiguredEmotionWhenCallDoesNotOverrideIt() = runBlocking {
        var capturedBody = ""
        val client = fakeClient { request ->
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            """{"data":{"audio":"01"},"base_resp":{"status_code":0}}"""
                .toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.MINIMAX),
            model = model(
                AiModelType.TTS,
                extraJson = """{"body":{"voice_setting":{"emotion":"happy"}}}"""
            ),
            apiKey = "secret",
            httpClient = client
        )

        media.synthesizeSpeech(text = "你好")

        val payload = Json.parseToJsonElement(capturedBody).jsonObject
        val voiceSetting = payload.getValue("voice_setting").jsonObject
        assertEquals("happy", voiceSetting.getValue("emotion").jsonPrimitive.contentOrNull)
    }

    @Test
    fun miniMaxSpeechAppliesEmotionPerformanceAndPauseMarker() = runBlocking {
        var capturedBody = ""
        val client = fakeClient { request ->
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            """{"data":{"audio":"01"},"base_resp":{"status_code":0}}"""
                .toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.MINIMAX),
            model = model(AiModelType.TTS),
            apiKey = "secret",
            httpClient = client
        )

        media.synthesizeSpeech(
            text = "“别怕。”",
            voice = "voice-1",
            speed = 1f,
            volume = 1f,
            pitch = 0,
            emotion = "悲伤",
            instruction = "轻声，句末短停"
        )

        val payload = Json.parseToJsonElement(capturedBody).jsonObject
        val voiceSetting = payload.getValue("voice_setting").jsonObject
        assertEquals("sad", voiceSetting.getValue("emotion").jsonPrimitive.contentOrNull)
        assertEquals(0.846f, voiceSetting.getValue("speed").jsonPrimitive.float, 0.001f)
        assertEquals(0.7544f, voiceSetting.getValue("vol").jsonPrimitive.float, 0.001f)
        assertEquals(-2, voiceSetting.getValue("pitch").jsonPrimitive.int)
        assertEquals("“别怕。<#0.28#>”", payload.getValue("text").jsonPrimitive.contentOrNull)
    }

    @Test
    fun chatCompletionEndpointExtractsDataUriImages() = runBlocking {
        var capturedPath = ""
        var capturedBody = ""
        val expected = byteArrayOf(11, 22, 33)
        val encoded = Base64.getEncoder().encodeToString(expected)
        val client = fakeClient { request ->
            capturedPath = request.url.encodedPath
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val json = """{"choices":[{"message":{"images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$encoded"}}]}}]}"""
            json.toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE).copy(endpointPath = "/chat/completions"),
            apiKey = "secret",
            httpClient = client
        )

        val result = media.generateImages("画一只窗台上晒太阳的猫").single()

        assertEquals("/api/v1/chat/completions", capturedPath)
        assertTrue(capturedBody.contains("\"messages\""))
        assertTrue(capturedBody.contains("\"modalities\""))
        assertArrayEquals(expected, result.bytes)
        assertEquals("image/png", result.mediaType)
    }

    @Test
    fun chatCompletionOmitsModelWhenServerDefaultIsConfigured() = runBlocking {
        var capturedBody = ""
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val client = fakeClient { request ->
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            """{"choices":[{"message":{"images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$encoded"}}]}}]}"""
                .toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE).copy(modelName = "", endpointPath = "/chat/completions"),
            apiKey = "secret",
            httpClient = client
        )

        media.generateImages("普通风景：雨后的江南水乡，柔和晨光，远景构图")

        val payload = Json.parseToJsonElement(capturedBody).jsonObject
        assertFalse("Chat 请求应省略空模型名，让服务端选择默认模型", payload.containsKey("model"))
    }

    @Test
    fun bareRelayBaseGetsV1Prefix() = runBlocking {
        var capturedPath = ""
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(1))
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM).copy(baseUrl = "https://api.cunzaijiang.cn"),
            model = model(AiModelType.IMAGE).copy(modelName = "nai-diffusion-4-5-full"),
            apiKey = "secret",
            httpClient = fakeClient { request ->
                capturedPath = request.url.encodedPath
                """{"data":[{"b64_json":"$encoded"}]}""".toByteArray() to "application/json"
            }
        )

        media.generateImages("1girl")

        assertEquals("/v1/images/generations", capturedPath)
    }

    @Test
    fun baseWithExistingPathKeepsV1Unchanged() {
        assertEquals(
            "https://relay.test/api/v1",
            openAiCompatibleBase("https://relay.test/api/v1")
        )
        assertEquals(
            "https://relay.test",
            openAiCompatibleBase("https://relay.test", "/v1/images/generations")
        )
        assertEquals(
            "https://relay.test",
            openAiCompatibleBase("https://relay.test", "", skipVersionPrefix = true)
        )
    }

    @Test
    fun novelAiRelayRequestsOneImageAtATimeAndForcesBase64() = runBlocking {
        val bodies = mutableListOf<String>()
        val expected = byteArrayOf(7, 8, 9)
        val encoded = Base64.getEncoder().encodeToString(expected)
        val client = fakeClient { request ->
            bodies += Buffer().also { request.body?.writeTo(it) }.readUtf8()
            """{"data":[{"b64_json":"$encoded"}]}""".toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM).copy(baseUrl = "https://relay.test/v1"),
            model = model(AiModelType.IMAGE).copy(modelName = "nai-diffusion-4-5-full"),
            apiKey = "secret",
            httpClient = client
        )

        val result = media.generateImages("1girl, silver hair", count = 2)

        assertEquals(2, bodies.size)
        bodies.forEach { body ->
            val payload = Json.parseToJsonElement(body).jsonObject
            assertEquals(1, payload.getValue("n").jsonPrimitive.int)
            assertEquals("b64_json", payload.getValue("response_format").jsonPrimitive.content)
            assertEquals("nai-diffusion-4-5-full", payload.getValue("model").jsonPrimitive.content)
        }
        assertEquals(2, result.size)
        assertArrayEquals(expected, result.first().bytes)
    }

    @Test
    fun imageGenerationEndpointAddsConfiguredInstructionsAndUserOpeningToPrompt() = runBlocking {
        var capturedBody = ""
        val image = Base64.getEncoder().encodeToString(byteArrayOf(4, 5, 6))
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE),
            apiKey = "secret",
            httpClient = fakeClient { request ->
                capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
                """{"data":[{"b64_json":"$image"}]}""".toByteArray() to "application/json"
            },
            systemPrompt = "Use a muted palette.",
            userMessagePrefix = "Editorial illustration."
        )

        media.generateImages("A reader in a quiet library")

        val prompt = Json.parseToJsonElement(capturedBody).jsonObject
            .getValue("prompt").jsonPrimitive.contentOrNull
        assertEquals(
            "Global image instructions:\nUse a muted palette.\n\n" +
                "Image prompt:\nEditorial illustration.\n\nA reader in a quiet library",
            prompt
        )
    }

    @Test
    fun configuredChatCompletionIncludesSystemAndUserOpening() = runBlocking {
        var capturedPath = ""
        var capturedBody = ""
        val expected = byteArrayOf(11, 22, 33)
        val encoded = Base64.getEncoder().encodeToString(expected)
        val client = fakeClient { request ->
            capturedPath = request.url.encodedPath
            capturedBody = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val json = """{"choices":[{"message":{"images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,$encoded"}}]}}]}"""
            json.toByteArray() to "application/json"
        }
        val media = OpenAiMediaClient(
            provider = provider(AiProviderAdapter.CUSTOM),
            model = model(AiModelType.IMAGE).copy(endpointPath = "/chat/completions"),
            apiKey = "secret",
            httpClient = client,
            systemPrompt = "Keep the scene uncluttered.",
            userMessagePrefix = "Soft illustrated style."
        )

        val result = media.generateImages("画一只窗台上晒太阳的猫").single()

        assertEquals("/api/v1/chat/completions", capturedPath)
        assertTrue(capturedBody.contains("\"messages\""))
        assertTrue(capturedBody.contains("\"modalities\""))
        val messages = Json.parseToJsonElement(capturedBody).jsonObject.getValue("messages").jsonArray
        assertEquals("system", messages[0].jsonObject.getValue("role").jsonPrimitive.contentOrNull)
        assertEquals(
            "Keep the scene uncluttered.",
            messages[0].jsonObject.getValue("content").jsonPrimitive.contentOrNull
        )
        assertTrue(messages[1].jsonObject.getValue("content").jsonPrimitive.contentOrNull!!
            .startsWith("Soft illustrated style.\n\n"))
        assertArrayEquals(expected, result.bytes)
        assertEquals("image/png", result.mediaType)
    }

    private fun provider(adapter: AiProviderAdapter) = AiProviderEntity(
        id = 1,
        name = adapter.name,
        baseUrl = "https://example.test/api/v1",
        apiKeyAlias = "alias",
        type = AiProviderType.CHAT,
        apiFormat = "OPENAI",
        adapter = adapter,
        createdAt = 1
    )

    private fun model(type: AiModelType, extraJson: String = "{}") = AiModelEntity(
        id = 1,
        providerId = 1,
        modelName = "test/model",
        type = type,
        extraJson = extraJson,
        createdAt = 1
    )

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
}
