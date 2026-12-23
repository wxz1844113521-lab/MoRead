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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Google Gemini 原生生图：`POST {base}/models/{model}:generateContent`。
 * 参考图走 inlineData，安全拦截会转换成可读错误而不是空结果。
 */
class GeminiImageClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val aspectRatio: String = "",
    private val imageSize: String = "",
    private val httpClient: OkHttpClient
) : ImageGenerationClient {

    private val base = normalizeGeminiBase(baseUrl.ifBlank { DEFAULT_BASE_URL })
    override val capabilities: ImageCapabilities get() = ImageCapabilities(
        maxReferences = 3, maxCharacterReferences = 3, tags = false, multilingual = true,
        imageToImage = true, modelFamily = ModelFamily.NATURAL_LANGUAGE
    )

    override suspend fun generateImages(prompt: String, count: Int, size: String?): List<GeneratedImage> =
        generateImages(ImageRequest(prompt = prompt, count = count, size = size))

    override suspend fun generateImages(request: ImageRequest): List<GeneratedImage> {
        require(request.count in 1..4)
        require(request.references.size <= capabilities.maxReferences) { "Gemini 最多接受 3 张参考图" }
        val payload = buildPayload(request)
        observeSerializedImageRequest("Gemini", payload)
        val url = "$base/models/${model.trim()}:generateContent"
        val httpRequest = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val body = execute(httpClient, httpRequest)
        return parseResponse(body)
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray =
        image.bytes?.takeIf(ByteArray::isNotEmpty) ?: throw AiClientException.Empty()

    internal fun buildPayload(request: ImageRequest): JsonObject {
        val parts = mutableListOf<JsonElement>(JsonObject(mapOf("text" to JsonPrimitive(request.prompt))))
        request.references.forEach { ref ->
            parts += JsonObject(
                mapOf(
                    "inlineData" to JsonObject(
                        mapOf(
                            "mimeType" to JsonPrimitive(ref.mediaType),
                            "data" to JsonPrimitive(Base64.getEncoder().encodeToString(ref.bytes))
                        )
                    )
                )
            )
        }
        val imageConfig = mutableMapOf<String, JsonElement>()
        aspectRatio.trim().takeIf { it.isNotEmpty() && !it.equals("auto", true) }
            ?.let { imageConfig["aspectRatio"] = JsonPrimitive(it) }
        imageSize.trim().takeIf(String::isNotEmpty)?.let { imageConfig["imageSize"] = JsonPrimitive(it) }
        val generationConfig = mutableMapOf<String, JsonElement>(
            "responseModalities" to JsonArray(listOf(JsonPrimitive("IMAGE")))
        )
        if (imageConfig.isNotEmpty()) generationConfig["imageConfig"] = JsonObject(imageConfig)
        return JsonObject(
            mapOf(
                "contents" to JsonArray(listOf(JsonObject(mapOf("parts" to JsonArray(parts))))),
                "generationConfig" to JsonObject(generationConfig)
            )
        )
    }

    private fun parseResponse(body: String): List<GeneratedImage> {
        val root = runCatching { AiJson.parseToJsonElement(body).jsonObject }
            .getOrElse { throw AiClientException.Malformed("无法解析 Gemini 生图响应") }
        val blockReason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
        if (!blockReason.isNullOrBlank()) {
            throw AiClientException.Malformed("Gemini 请求被安全策略拦截：$blockReason")
        }
        val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiClientException.Empty()
        val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
        val images = parts.mapNotNull { part ->
            val obj = part as? JsonObject ?: return@mapNotNull null
            val inline = obj["inlineData"]?.jsonObject ?: obj["inline_data"]?.jsonObject
            val data = inline?.get("data")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val mime = inline["mimeType"]?.jsonPrimitive?.contentOrNull
                ?: inline["mime_type"]?.jsonPrimitive?.contentOrNull
            ImageClientSupport.decodeImage(data, mime)
        }
        if (images.isNotEmpty()) return images
        val reason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
        val hint = parts.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            .joinToString(" ").trim().take(160)
        throw when {
            reason in BLOCK_REASONS -> AiClientException.Malformed("Gemini 生图被拦截（$reason）")
            !hint.isNullOrBlank() -> AiClientException.Malformed("Gemini 未返回图像：$hint")
            else -> AiClientException.Empty()
        }
    }

    /** 官方 base 带 `/v1beta`；中转常只给 host，这时补默认版本段。 */
    private fun normalizeGeminiBase(raw: String): String {
        val base = normalizeBase(raw)
        val parsed = base.toHttpUrlOrNull() ?: return base
        if (parsed.encodedPath.trim('/').isNotEmpty()) return base
        return "$base/v1beta"
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val BLOCK_REASONS = setOf(
            "SAFETY", "IMAGE_SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII"
        )
    }
}
