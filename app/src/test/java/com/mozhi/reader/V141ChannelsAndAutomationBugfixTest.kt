package com.mozhi.reader

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.GeminiImageClient
import com.mozhi.reader.ai.client.GeneratedImage
import com.mozhi.reader.ai.client.GrokImageClient
import com.mozhi.reader.ai.client.ImageReferenceInput
import com.mozhi.reader.ai.client.ImageRequest
import com.mozhi.reader.ai.client.OpenAiImageResponseSupport
import com.mozhi.reader.ai.client.OpenAiMediaClient
import com.mozhi.reader.ai.client.SdWebUiImageClient
import com.mozhi.reader.ai.client.execute
import com.mozhi.reader.ai.illustrationv2.IllustrationSessionService
import com.mozhi.reader.ai.illustrationv2.SessionEnvironment
import com.mozhi.reader.ai.illustrationv2.SessionGateway
import com.mozhi.reader.ai.illustrationv2.SessionValidity
import com.mozhi.reader.ai.illustrationv2.generateSingleApprovedShot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import com.mozhi.reader.feature.illustrationautomation.ConsecutiveFailureTracker
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationWorker
import com.mozhi.reader.feature.illustrationautomation.PipelineTaskAction
import com.mozhi.reader.feature.illustrationautomation.PreGenDailyLimitReachedException
import com.mozhi.reader.feature.illustrationautomation.isNonFallbackAutomationError
import com.mozhi.reader.feature.illustrationautomation.runAutomationPipeline
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V141ChannelsAndAutomationBugfixTest {
    private val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val pngB64 = Base64.getEncoder().encodeToString(pngBytes)

    private fun fakeHttp(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain -> handler(chain.request()) }.build()

    private fun jsonResponse(request: Request, body: String, code: Int = 200, retryAfter: String? = null): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun imageResponse(request: Request, bytes: ByteArray): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(bytes.toResponseBody("image/png".toMediaType()))
            .build()

    private fun ref(mediaType: String = "image/png"): ImageReferenceInput =
        ImageReferenceInput(ReferenceSpec("r1", ReferenceKind.CHARACTER, "hero", 0.6f, 0.8f, 0.9f), pngBytes, mediaType)

    @Test
    fun grokDoesNotLeakBearerTokenToThirdPartyCdnAndMapsRequestSize() = runBlocking {
        val seenAuth = mutableMapOf<String, String?>()
        val http = fakeHttp { request ->
            seenAuth[request.url.host] = request.header("Authorization")
            imageResponse(request, pngBytes)
        }
        val client = GrokImageClient("https://api.x.ai/v1", "secret-xai-key", "grok-2-image", httpClient = http)

        client.materializeImage(GeneratedImage(null, "https://cdn.example-storage.test/presigned.png?sig=1", "image/png"))
        client.materializeImage(GeneratedImage(null, "https://api.x.ai/v1/files/1.png", "image/png"))

        assertNull(seenAuth["cdn.example-storage.test"])
        assertEquals("Bearer secret-xai-key", seenAuth["api.x.ai"])

        val payload = client.buildPayload(ImageRequest("moonlit harbor", size = "1024x1536"), hasReference = false)
        assertEquals("2:3", payload["aspect_ratio"]?.jsonPrimitive?.content)

        val nullJsonHttp = fakeHttp { jsonResponse(it, """{"data":null,"error":null}""") }
        val nullClient = GrokImageClient("https://api.x.ai/v1", "k", "grok-2-image", httpClient = nullJsonHttp)
        val err = runCatching { nullClient.generateImages("test") }.exceptionOrNull()
        assertTrue(err is AiClientException.Malformed)
    }

    @Test
    fun geminiHonorsCountMapsSizeStripsModelsPrefixAndHandlesNullOrErrorJson() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        val http = fakeHttp { request ->
            requestedUrls += request.url.encodedPath
            bodies += Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            jsonResponse(
                request,
                """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$pngB64"}}]}}]}"""
            )
        }
        val client = GeminiImageClient(
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            apiKey = "k",
            model = "models/gemini-2.5-flash-image",
            httpClient = http
        )
        val images = client.generateImages(ImageRequest("lantern night", count = 3, size = "1024x1536"))
        assertEquals(3, images.size)
        assertEquals(3, requestedUrls.size)
        assertTrue(requestedUrls.all { it == "/v1beta/models/gemini-2.5-flash-image:generateContent" })
        val ratio = Json.parseToJsonElement(bodies.first()).jsonObject["generationConfig"]!!
            .jsonObject["imageConfig"]!!.jsonObject["aspectRatio"]!!.jsonPrimitive.content
        assertEquals("2:3", ratio)

        val errHttp = fakeHttp { jsonResponse(it, """{"error":{"message":"quota exceeded"}}""") }
        val err = runCatching {
            GeminiImageClient("https://generativelanguage.googleapis.com/v1beta", "k", "gemini-2.5-flash-image", httpClient = errHttp)
                .generateImages("test")
        }.exceptionOrNull()
        assertTrue(err is AiClientException.Malformed)
        assertTrue(err!!.message.orEmpty().contains("quota exceeded"))

        val nullHttp = fakeHttp { jsonResponse(it, """{"candidates":null,"promptFeedback":null}""") }
        val nullErr = runCatching {
            GeminiImageClient("https://generativelanguage.googleapis.com/v1beta", "k", "gemini-2.5-flash-image", httpClient = nullHttp)
                .generateImages("test")
        }.exceptionOrNull()
        assertTrue(nullErr is AiClientException.Empty)
    }

    @Test
    fun sdWebUiRejectsExcessReferencesSkipsBlankImagesAndSurfacesErrorDetail() = runBlocking {
        val http = fakeHttp { request ->
            jsonResponse(request, """{"images":["", "   ", "$pngB64"]}""")
        }
        val client = SdWebUiImageClient("http://127.0.0.1:7860", "", "", "832x1216", httpClient = http)
        val extraRefErr = runCatching {
            client.generateImages(ImageRequest("test", references = listOf(ref(), ref())))
        }.exceptionOrNull()
        assertTrue(extraRefErr is IllegalArgumentException)

        val decoded = client.generateImages("test").single()
        assertArrayEquals(pngBytes, decoded.bytes)

        val detailHttp = fakeHttp { jsonResponse(it, """{"images":null,"detail":"model busy"}""") }
        val detailErr = runCatching {
            SdWebUiImageClient("http://127.0.0.1:7860", "", "", "832x1216", httpClient = detailHttp)
                .generateImages("test")
        }.exceptionOrNull()
        assertTrue(detailErr is AiClientException.Malformed)
        assertTrue(detailErr!!.message.orEmpty().contains("model busy"))
    }

    @Test
    fun openAiMediaClientDecodesDataUriAndWhitespaceRejectsZeroByteAndSurfacesHttp200Error() = runBlocking {
        val wrapped = pngB64.chunked(4).joinToString("\n")
        val dataUriResp = """{"data":[{"b64_json":"data:image/png;base64,$wrapped"}]}"""
        val decoded = OpenAiImageResponseSupport.parseOpenAiImageResponse(dataUriResp).single()
        assertArrayEquals(pngBytes, decoded.bytes)
        assertEquals("image/png", decoded.mediaType)

        val urlDataUri = OpenAiImageResponseSupport.parseOpenAiImageResponse(
            """{"data":[{"url":"data:image/png;base64,$pngB64"}]}"""
        ).single()
        assertArrayEquals(pngBytes, urlDataUri.bytes)

        val zeroByteErr = runCatching {
            OpenAiImageResponseSupport.parseOpenAiImageResponse("""{"data":[{"b64_json":""}]}""")
        }.exceptionOrNull()
        assertTrue(zeroByteErr is AiClientException.Empty)

        val http200Err = runCatching {
            OpenAiImageResponseSupport.parseOpenAiImageResponse("""{"error":{"message":"insufficient_quota"}}""")
        }.exceptionOrNull()
        assertTrue(http200Err is AiClientException.Malformed)
        assertTrue(http200Err!!.message.orEmpty().contains("insufficient_quota"))
    }

    @Test
    fun openAiEditsConvertsXiadengSizeSkipsNullOverridesAndUsesReferenceExtension() = runBlocking {
        var multipartBody = ""
        val http = fakeHttp { request ->
            assertTrue(request.body is MultipartBody)
            multipartBody = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            jsonResponse(request, """{"data":[{"b64_json":"$pngB64"}]}""")
        }
        val provider = AiProviderEntity(
            name = "relay", baseUrl = "https://relay.example.test/v1", apiKeyAlias = "k",
            type = AiProviderType.IMAGE, adapter = AiProviderAdapter.CUSTOM, createdAt = 0
        )
        val model = AiModelEntity(
            providerId = 0, modelName = "xiadeng-image-1", type = AiModelType.IMAGE,
            endpointPath = "/images/generations",
            extraJson = """{"body":{"size":"1536x1024","seed":null}}""", createdAt = 0
        )
        val err = runCatching {
            OpenAiMediaClient(provider, model, "k", http)
                .generateImages(ImageRequest("portrait", references = listOf(ref("image/jpeg")), size = "1536x1024"))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)

        val gptModel = model.copy(modelName = "gpt-image-1", extraJson = """{"body":{"seed":null,"optional_null":null}}""")
        val images = OpenAiMediaClient(provider, gptModel, "k", http)
            .generateImages(ImageRequest("portrait", references = listOf(ref("image/jpeg")), size = ""))
        assertEquals(1, images.size)
        assertTrue(multipartBody.contains("filename=\"reference-1.jpg\""))
        assertFalse(multipartBody.contains("name=\"optional_null\""))
        assertFalse(multipartBody.contains("name=\"size\""))
    }

    @Test
    fun executePreservesRetryAfterHeaderOnHttp429() = runBlocking {
        val http = fakeHttp { request ->
            jsonResponse(request, """{"error":{"message":"rate limited"}}""", code = 429, retryAfter = "17")
        }
        val request = Request.Builder().url("https://example.test/v1/images/generations").build()
        val error = runCatching { execute(http, request) }.exceptionOrNull()
        assertTrue(error is AiClientException.RateLimited)
        assertEquals(17L, (error as AiClientException.RateLimited).retryAfterSeconds)

        val future = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(42)
        val formatted = DateTimeFormatter.RFC_1123_DATE_TIME.format(future)
        val parsed = OpenAiImageResponseSupport.parseRetryAfterSeconds(formatted)
        assertNotNull(parsed)
        assertTrue(parsed!! in 1L..45L)
    }

    @Test
    fun aiClientFactoryRejectsComfyUiInRequestPathAndUsesKeyPoolFallback() = runBlocking {
        val settings = mockk<ImageApiSettingsStore>()
        val keys = mockk<ApiKeyStore>()
        coEvery { settings.migrateCredentials(any()) } just Runs
        val comfy = ImageApiSettings(provider = ImageApiProvider.COMFYUI, baseUrl = "http://127.0.0.1:8188", workflow = "{}")
        coEvery { settings.current() } returns comfy
        every { keys.get(any()) } returns null

        val factory = AiClientFactory(mockk(), mockk(), mockk(), settings, keys, fakeHttp { jsonResponse(it, "{}") }, mockk())
        val snapshot = GenerationRequestSnapshot(ImageRecipe(promptOverride = "city", exactRequest = true), emptyList(), 20, "", 5f, "", "", true)

        assertTrue(runCatching { factory.imageGenerationForRequest(null, snapshot) }.exceptionOrNull() is AiClientException.Unsupported)
        assertTrue(runCatching { factory.imageGenerationWithKey(null, "", "hash", false, snapshot) }.exceptionOrNull() is AiClientException.Unsupported)

        val grok = ImageApiSettings(provider = ImageApiProvider.GROK, baseUrl = "https://api.x.ai/v1", model = "grok-2-image")
        coEvery { settings.current() } returns grok
        every { keys.get(grok.apiKeyAlias) } returns null
        every { keys.get(ImageApiKeyPoolStore.poolAlias(grok.apiKeyAlias)) } returns """["pool-key-1","pool-key-2"]"""
        val resolved = factory.imageGeneration()
        assertTrue(resolved.client is GrokImageClient)
    }

    @Test
    fun activeGeneratingSessionIsRefCountedAndGenerateSingleReleasesOnFailure() = runBlocking {
        val repository = mockk<IllustrationSessionRepository>(relaxed = true)
        coEvery { repository.get("s-fail") } throws IllegalStateException("boom")
        val service = IllustrationSessionService(
            repository = repository,
            gateway = mockk<SessionGateway>(relaxed = true),
            environment = SessionEnvironment { SessionValidity(mockk(relaxed = true), true) }
        )

        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val job1 = async {
            service.withActiveGeneratingSession("s-overlap") {
                firstEntered.complete(Unit)
                releaseFirst.await()
            }
        }
        firstEntered.await()
        service.withActiveGeneratingSession("s-overlap") {
            assertTrue(service.isSessionActivelyGenerating("s-overlap"))
        }
        assertTrue(service.isSessionActivelyGenerating("s-overlap"))
        releaseFirst.complete(Unit)
        job1.await()
        assertFalse(service.isSessionActivelyGenerating("s-overlap"))

        val err = runCatching { service.generateSingleApprovedShot("s-fail", "shot-1") }.exceptionOrNull()
        assertTrue(err is IllegalStateException)
        assertFalse(service.isSessionActivelyGenerating("s-fail"))
    }

    @Test
    fun circuitBreakerHonorsLiveThresholdAndNonFallbackErrorsAreRethrown() {
        val tracker = ConsecutiveFailureTracker(threshold = 0)
        assertFalse(tracker.onFailed(overrideThreshold = 3))
        assertFalse(tracker.onFailed(overrideThreshold = 3))
        assertTrue(tracker.onFailed(overrideThreshold = 3))

        assertTrue(isNonFallbackAutomationError(IllustrationAutomationWorker.AutomationStoppedException()))
        assertTrue(isNonFallbackAutomationError(PreGenDailyLimitReachedException(50, 50)))
        assertTrue(isNonFallbackAutomationError(CancellationException("stop")))
        assertTrue(isNonFallbackAutomationError(AiClientException.InvalidKey(401)))
        assertTrue(isNonFallbackAutomationError(AiClientException.MissingKey("Image")))
        assertTrue(isNonFallbackAutomationError(AiClientException.NotConfigured("Image")))
        assertFalse(isNonFallbackAutomationError(IllegalStateException("parser hiccup")))
    }

    @Test
    fun pipelineSchedulerReleasesSlotAndPropagatesPrepareTaskFailure() = runBlocking {
        val task = IllustrationAutomationTask(
            id = "t1", bookId = 1L, chapterIndex = 0, sourceFingerprint = "fp",
            mode = com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode.AUTO_ILLUSTRATION,
            origin = IllustrationAutomationTask.Origin.PREGENERATE,
            status = IllustrationAutomationTask.Status.QUEUED,
            createdAt = 1L, updatedAt = 1L
        )
        var ended = false
        val err = runCatching {
            runAutomationPipeline(
                bookId = 1L,
                planningConcurrency = 1,
                loadTasks = { listOf(task) },
                isPolicyEnabled = { true },
                prepareTask = { throw IllegalStateException("db glitch") },
                disablePolicyIfQueued = {},
                runTask = { _, _ -> PipelineTaskAction.COMPLETED },
                clearLiveProgress = { _, _ -> },
                onPipelineEnded = { ended = true }
            )
        }.exceptionOrNull()
        assertTrue(err is IllegalStateException)
        assertTrue(ended)
    }
}
