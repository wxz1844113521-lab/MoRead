package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ModelFamily
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    private val httpClient: OkHttpClient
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
        val body = execute(httpClient, httpRequest)
        return parseResponse(body)
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray {
        image.bytes?.takeIf(ByteArray::isNotEmpty)?.let { return it }
        val url = ImageClientSupport.requireSafeUrl(image.url.orEmpty())
        return ImageClientSupport.download(httpClient, url, "Bearer $apiKey".takeIf { apiKey.isNotBlank() })
    }

    internal fun buildPayload(request: ImageRequest, hasReference: Boolean): JsonObject {
        val fields = linkedMapOf<String, JsonElement>(
            "model" to JsonPrimitive(model),
            "prompt" to JsonPrimitive(request.prompt),
            "n" to JsonPrimitive(request.count),
            "response_format" to JsonPrimitive("b64_json")
        )
        aspectRatio.trim().takeIf { it.isNotEmpty() && !it.equals("auto", true) }
            ?.let { fields["aspect_ratio"] = JsonPrimitive(it) }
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
        val root = runCatching { AiJson.parseToJsonElement(body).jsonObject }
            .getOrElse { throw AiClientException.Malformed("无法解析 Grok 生图响应") }
        val data = root["data"]?.jsonArray
            ?: throw AiClientException.Malformed(
                root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: "Grok 响应里没有图片数据"
            )
        val images = data.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val encoded = obj["b64_json"]?.jsonPrimitive?.contentOrNull
            if (!encoded.isNullOrBlank()) {
                ImageClientSupport.decodeImage(encoded)
            } else {
                obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                    ?.let { GeneratedImage(bytes = null, url = it, mediaType = null) }
            }
        }
        if (images.isEmpty()) throw AiClientException.Empty()
        return images
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.x.ai/v1"
    }
}
