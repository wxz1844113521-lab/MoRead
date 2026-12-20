package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.SlotCenter
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiProtocolGuardClientTest {
    @Test
    fun v5PayloadUsesParamsVersion4TagHintQtBrownianFlagsAndAllowsChinese() {
        val client = officialClient("nai-diffusion-5-full")
        val payload = client.buildPayload(
            ImageRequest(
                prompt = "雨夜少女，year 2025::",
                negative = "模糊",
                characterPrompts = listOf("1girl, 银发, as109::"),
                characterCenters = listOf(listOf(SlotCenter(0f, 1.5f)))
            ),
            "832x1216"
        )
        val parameters = payload.obj("parameters")
        assertEquals(4, parameters.int("params_version"))
        assertEquals(1, parameters.int("tag_hint_qt"))
        assertTrue(parameters.bool("prefer_brownian"))
        assertFalse(parameters.bool("deliberate_euler_ancestral_bug"))
        assertTrue(payload.string("input").contains("雨夜少女"))
        assertTrue(payload.string("input").contains("year 2025 ::"))
        val caption = parameters.obj("v4_prompt").obj("caption")
        assertEquals("girl, 银发, as109 ::", caption.jsonArray("char_captions")[0].jsonObject["char_caption"]!!.jsonPrimitive.content)
        val center = caption.jsonArray("char_captions")[0].jsonObject["centers"]!!.jsonArray[0].jsonObject
        assertEquals(0.1f, center.float("x"), 0.001f)
        assertEquals(0.9f, center.float("y"), 0.001f)
    }

    @Test
    fun v4StructuredPayloadKeepsParamsVersion3AndCleansCharacterCaptions() {
        val payload = officialClient("nai-diffusion-4-5-full").buildPayload(
            ImageRequest(
                prompt = "1girl, rain",
                characterPrompts = listOf("1girl, silver hair, as109::"),
                characterCenters = listOf(listOf(SlotCenter(0.25f, 0.75f)))
            ),
            "832x1216"
        )
        val parameters = payload.obj("parameters")
        assertEquals(3, parameters.int("params_version"))
        assertFalse(parameters.containsKey("tag_hint_qt"))
        assertTrue(parameters.bool("prefer_brownian"))
        assertFalse(parameters.bool("deliberate_euler_ancestral_bug"))
        val caption = parameters.obj("v4_prompt").obj("caption")
        assertEquals("1girl, rain", caption.string("base_caption"))
        assertEquals(
            "girl, silver hair, as109 ::",
            caption.jsonArray("char_captions")[0].jsonObject["char_caption"]!!.jsonPrimitive.content
        )
        val center = caption.jsonArray("char_captions")[0].jsonObject["centers"]!!.jsonArray[0].jsonObject
        assertEquals(0.25f, center.float("x"), 0.001f)
        assertEquals(0.75f, center.float("y"), 0.001f)
    }

    @Test
    fun characterRequest500FallsBackToMergedPromptOnceAndDropsCharacterSlots() = runBlocking {
        val png = pngBytes(7)
        val bodies = mutableListOf<JsonObject>()
        val http = statusClient { request ->
            val body = AiJson.parseToJsonElement(
                Buffer().also { request.body?.writeTo(it) }.readUtf8()
            ).jsonObject
            bodies += body
            val charCaptions = body.obj("parameters").obj("v4_prompt").obj("caption")
                .jsonArray("char_captions")
            if (charCaptions.isNotEmpty()) {
                Triple(500, """{"error":{"message":"server exploded"}}""", "application/json")
            } else {
                Triple(200, "", "application/zip")
            }
        }
        val mixedClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val result = http.newCall(request).execute()
                val body = result.body.bytes()
                val bytes = if (result.code == 200) zipOf("image.png" to png) else body
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(result.code).message(result.message)
                    .header("Content-Type", if (result.code == 200) "application/zip" else "application/json")
                    .body(bytes.toResponseBody("application/zip".toMediaType()))
                    .build()
            }
            .build()
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = mixedClient,
            waitBeforeRetry = {}
        )
        val image = client.generateImages(
            ImageRequest(prompt = "rain", characterPrompts = listOf("silver hair", "red scarf"))
        ).single()

        assertArrayEquals(png, image.bytes)
        assertEquals(NovelAiImageClient.MAX_IMAGE_ATTEMPTS + 1, bodies.size)
        val last = bodies.last().obj("parameters").obj("v4_prompt")
        assertEquals(0, last.obj("caption").jsonArray("char_captions").size)
        assertFalse(last.bool("use_coords"))
        val mergedInput = bodies.last().string("input")
        assertTrue(mergedInput.contains("rain"))
        assertTrue(mergedInput.contains("silver hair"))
        assertTrue(mergedInput.contains("red scarf"))
    }

    @Test
    fun thirdPartyNativeProbesCandidateUrlsAndRejectsHtmlFakeSuccess() = runBlocking {
        val png = pngBytes(3)
        val paths = mutableListOf<String>()
        val http = Interceptor { chain ->
            val request = chain.request()
            paths += request.url.encodedPath
            val isFirst = request.url.encodedPath == "/ai/generate-image"
            val response = if (isFirst) {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(404)
                    .message("Not Found").header("Content-Type", "text/plain")
                    .body("not found".toResponseBody("text/plain".toMediaType())).build()
            } else {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK").header("Content-Type", "application/zip")
                    .body(zipOf("image.png" to png).toResponseBody("application/zip".toMediaType())).build()
            }
            response
        }.let { OkHttpClient.Builder().addInterceptor(it).build() }
        val client = NovelAiImageClient(
            baseUrl = "https://third.example.test", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = http, nativeProtocol = true
        )

        val image = client.generateImages("rain").single()

        assertArrayEquals(png, image.bytes)
        assertEquals(listOf("/ai/generate-image", "/api/ai/generate-image"), paths)

        val htmlPaths = mutableListOf<String>()
        val htmlHttp = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            htmlPaths += request.url.encodedPath
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").header("Content-Type", "text/html")
                .body("<html><body>login</body></html>".toResponseBody("text/html".toMediaType())).build()
        }.build()
        val htmlClient = NovelAiImageClient(
            baseUrl = "https://third.example.test", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = htmlHttp, nativeProtocol = true
        )
        val error = runCatching { htmlClient.generateImages("rain") }.exceptionOrNull()
        assertTrue(error is AiClientException.Malformed)
        assertTrue(error?.message.orEmpty().contains("网页"))
        assertEquals(4, htmlPaths.distinct().size)
        assertEquals(
            listOf("/ai/generate-image", "/api/ai/generate-image", "/v1/ai/generate-image", "/"),
            htmlPaths.distinct()
        )
    }

    @Test
    fun nativeProtocolFalseForcesOpenAiRelayEvenOnOfficialHost() = runBlocking {
        var path = ""
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val http = statusClient { request ->
            path = request.url.encodedPath
            Triple(200, """{"data":[{"b64_json":"$encoded"}]}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = http, nativeProtocol = false
        )
        val image = client.generateImages("rain").single()
        assertArrayEquals(byteArrayOf(1, 2, 3), image.bytes)
        assertTrue(path.endsWith("/images/generations"))
        assertFalse(client.capabilities.perCharacterPrompt)
    }

    @Test
    fun freeTierGuardClampsStepsKeepsSingleSampleAndCapsVibesAtFour() {
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", steps = 40, httpClient = OkHttpClient(),
            maxPixelArea = NovelAiImageClient.FREE_TIER_MAX_PIXEL_AREA, freeTierOnly = true
        )
        val vibes = (1..6).map { VibeTransferInput(bytes = byteArrayOf(it.toByte())) }
        val payload = client.buildPayload(
            ImageRequest(
                prompt = "rain",
                generation = RecipeGenerationParameters(40, "k_euler_ancestral", 5f),
                vibeTransfers = vibes
            ),
            "1024x1536"
        )
        val parameters = payload.obj("parameters")
        assertEquals(28, parameters.int("steps"))
        assertEquals(1, parameters.int("n_samples"))
        assertEquals(4, parameters.jsonArray("reference_image_multiple").size)
        assertEquals(4, parameters.jsonArray("reference_strength_multiple").size)
    }

    @Test
    fun recaptchaTrialFailureSurfacesChineseAnlasGuidance() = runBlocking {
        val http = statusClient {
            Triple(400, """{"message":"Recaptcha token is required for trial generation"}""", "application/json")
        }
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = http
        )
        val error = runCatching { client.generateImages("rain") }.exceptionOrNull()
        assertTrue(error is AiClientException.Http)
        val message = error?.message.orEmpty()
        assertTrue(message.contains("Anlas"))
        assertTrue(message.contains("Opus"))
        val classified = ImageGenerationErrorClassifier.classify(error)
        assertEquals(ImageFailureCategory.REQUEST_INVALID, classified.category)
        assertTrue(classified.userMessage.contains("V5"))
    }

    @Test
    fun barePngResponseIsAcceptedWithoutZip() = runBlocking {
        val png = pngBytes(5)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").header("Content-Type", "application/octet-stream")
                .body(png.toResponseBody("application/octet-stream".toMediaType())).build()
        }.build()
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = http
        )
        val image = client.generateImages("rain").single()
        assertArrayEquals(png, image.bytes)
        assertEquals("image/png", image.mediaType)
    }

    @Test
    fun v5CharacterReferenceUsesMappedStrengthZeroSecondaryAndAnyOutfitCaption() {
        val ref = ImageReferenceInput(
            ReferenceSpec("asset-1", ReferenceKind.CHARACTER, strength = 0.6f, fidelity = 0.9f),
            pngBytes(9)
        )
        val request = ImageRequest(prompt = "rain", references = listOf(ref))
        val v5 = officialClient("nai-diffusion-5-full")
        assertEquals(1, v5.capabilities.maxCharacterReferences)

        val params = v5.buildPayload(request, "832x1216")["parameters"]!!.jsonObject
        assertEquals(
            "character&style_anyoutfit",
            params["director_reference_descriptions"]!!.jsonArray[0].jsonObject.obj("caption").string("base_caption")
        )
        assertEquals(3.4f, params["director_reference_strength_values"]!!.jsonArray[0].jsonPrimitive.content.toFloat(), 0.001f)
        assertEquals(0f, params["director_reference_secondary_strength_values"]!!.jsonArray[0].jsonPrimitive.content.toFloat(), 0.001f)
        assertEquals(
            Base64.getEncoder().encodeToString(pngBytes(9)),
            params["director_reference_images"]!!.jsonArray[0].jsonPrimitive.content
        )
        assertEquals(1f, params["director_reference_information_extracted"]!!.jsonArray[0].jsonPrimitive.content.toFloat(), 0.001f)

        val v45 = officialClient("nai-diffusion-4-5-full")
        val v45Params = v45.buildPayload(request, "832x1216")["parameters"]!!.jsonObject
        assertEquals(
            "character",
            v45Params["director_reference_descriptions"]!!.jsonArray[0].jsonObject.obj("caption").string("base_caption")
        )
        assertEquals(0.6f, v45Params["director_reference_strength_values"]!!.jsonArray[0].jsonPrimitive.content.toFloat(), 0.001f)
        assertEquals(0.9f, v45Params["director_reference_secondary_strength_values"]!!.jsonArray[0].jsonPrimitive.content.toFloat(), 0.001f)
    }

    @Test
    fun characterReferenceCapabilityOpensForOfficialV5Only() {
        assertEquals(1, officialClient("nai-diffusion-5-full").capabilities.maxCharacterReferences)
        assertEquals(1, officialClient("nai-diffusion-4-5-full").capabilities.maxCharacterReferences)
        assertEquals(0, officialClient("nai-diffusion-4-full").capabilities.maxCharacterReferences)
        val relay = NovelAiImageClient(
            baseUrl = "https://relay.example.test", apiKey = "k", model = "nai-diffusion-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = OkHttpClient()
        )
        assertEquals(0, relay.capabilities.maxCharacterReferences)
    }

    private fun officialClient(model: String) = NovelAiImageClient(
        baseUrl = "https://image.novelai.net", apiKey = "k", model = model,
        defaultSize = "832x1216", negativePrompt = "", httpClient = OkHttpClient()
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

    private fun pngBytes(tag: Int): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, tag.toByte(), 1, 2, 3
    )

    private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.content.toInt()
    private fun JsonObject.bool(key: String): Boolean = getValue(key).jsonPrimitive.content.toBoolean()
    private fun JsonObject.jsonArray(key: String) = getValue(key).jsonArray
    private fun JsonObject.float(key: String): Float = getValue(key).jsonPrimitive.content.toFloat()

    private fun statusClient(
        response: (Request) -> Triple<Int, String, String>
    ): OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val (code, body, contentType) = response(request)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message(if (code in 200..299) "OK" else "Error")
            .header("Content-Type", contentType)
            .body(body.toByteArray().toResponseBody(contentType.toMediaType()))
            .build()
    }.build()
}