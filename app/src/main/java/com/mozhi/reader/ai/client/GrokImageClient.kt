package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.client.OpenAiImageResponseSupport.asJsonArrayOrNull
import com.mozhi.reader.ai.client.OpenAiImageResponseSupport.asJsonObjectOrNull
import com.mozhi.reader.ai.client.OpenAiImageResponseSupport.asStringOrNull
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ModelFamily
import java.util.Base64
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * xAI Grok 生图：`POST {base}/images/generations`，带参考底图时走 `/images/edits`。
 * 默认返回 b64_json；也兼容返回 url 的中转。
 */
class GrokImageClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val aspectRatio: String = "",
    private val resolution: String = "",
    private val httpClient: OkHttpClient,
    private val waitBeforeRetry: suspend (Long) -> Unit = { delay(it) }
) : ImageGenerationClient {

    private val base = openAiCompatibleBase(baseUrl.ifBlank { DEFAULT_BASE_URL }, "/images/generations")
    override val capabilities: ImageCapabilities get() = ImageCapabilities(
        maxReferences = 1, maxCharacterReferences = 1, tags = false, seed = false,
        multilingual = true, imageToImage = true, modelFamily = ModelFamily.NATURAL_LANGUAGE
    )

    override suspend fun generateImages(prompt: String, count: Int, size: String?): List<GeneratedImage> =
        generateImages(ImageRequest(prompt = prompt, count = count, size = size))

    override suspend fun generateImages(request: ImageRequest): List<GeneratedImage> {
        require(request.count in 1..4)
        ImageHttpRetrySupport.requireNoUnsupportedMask(request, "Grok")
        require(request.references.size <= capabilities.maxReferences) { "Grok 最多接受 1 张参考图" }
        val hasReference = request.references.isNotEmpty()
        val payload = buildPayload(request, hasReference)
        observeSerializedImageRequest("Grok", payload)
        val path = if (hasReference) "/images/edits" else "/images/generations"
        val httpRequest = Request.Builder()
            .url("$base$path")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val body = ImageHttpRetrySupport.executeImageWithRetry(
            httpClient, httpRequest, errorMapper = ::imageHttpError, waitBeforeRetry = waitBeforeRetry
        )
        return parseResponse(body)
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray {
        image.bytes?.takeIf(ByteArray::isNotEmpty)?.let { return it }
        val url = ImageClientSupport.requireSafeUrl(image.url.orEmpty())
        val baseUrl = base.toHttpUrlOrNull()
        val sameOrigin = baseUrl != null && baseUrl.scheme == url.scheme &&
            baseUrl.host == url.host && baseUrl.port == url.port
        val authHeader = "Bearer $apiKey".takeIf { sameOrigin && apiKey.isNotBlank() }
        return ImageClientSupport.download(httpClient, url, authHeader)
    }

    internal fun buildPayload(request: ImageRequest, hasReference: Boolean): JsonObject {
        val fields = linkedMapOf<String, JsonElement>(
            "model" to JsonPrimitive(model),
            "prompt" to JsonPrimitive(request.prompt),
            "n" to JsonPrimitive(request.count),
            "response_format" to JsonPrimitive("b64_json")
        )
        val derivedRatio = OpenAiImageResponseSupport.nearestAspectRatio(
            request.size,
            OpenAiImageResponseSupport.GROK_ASPECT_RATIOS
        )
        val effectiveRatio = derivedRatio
            ?: aspectRatio.trim().takeIf { it.isNotEmpty() && !it.equals("auto", true) }
        effectiveRatio?.let { fields["aspect_ratio"] = JsonPrimitive(it) }
        resolution.trim().takeIf(String::isNotEmpty)?.let { fields["resolution"] = JsonPrimitive(it) }
        request.references.firstOrNull()?.let { ref ->
            fields["image"] = JsonObject(
                mapOf(
                    "url" to JsonPrimitive(
                        "data:${ref.mediaType};base64,${Base64.getEncoder().encodeToString(ref.bytes)}"
                    ),
                    "type" to JsonPrimitive("image_url")
                )
            )
        }
        require(!hasReference || fields.containsKey("image"))
        return JsonObject(fields)
    }

    private fun parseResponse(body: String): List<GeneratedImage> {
        val root = runCatching { AiJson.parseToJsonElement(body) }.getOrNull().asJsonObjectOrNull()
            ?: throw AiClientException.Malformed("无法解析 Grok 生图响应")
        val data = root["data"].asJsonArrayOrNull()
            ?: throw AiClientException.Malformed(
                root["error"].asJsonObjectOrNull()?.get("message").asStringOrNull()
                    ?: extractErrorMessage(body)
                    ?: "Grok 响应里没有图片数据"
            )
        val images = data.mapNotNull { item ->
            val obj = item.asJsonObjectOrNull() ?: return@mapNotNull null
            val encoded = obj["b64_json"].asStringOrNull()?.takeIf(String::isNotBlank)
            val url = obj["url"].asStringOrNull()?.takeIf(String::isNotBlank)
            when {
                encoded != null -> OpenAiImageResponseSupport.decodeBase64OrDataUri(encoded)
                url?.startsWith("data:", ignoreCase = true) == true ->
                    OpenAiImageResponseSupport.decodeBase64OrDataUri(url)
                url != null -> GeneratedImage(bytes = null, url = url, mediaType = null)
                else -> null
            }
        }
        if (images.isEmpty()) throw AiClientException.Empty()
        return images
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.x.ai/v1"
    }
}
