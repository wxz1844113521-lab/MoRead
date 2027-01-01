package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.client.OpenAiImageResponseSupport.asJsonArrayOrNull
import com.mozhi.reader.ai.client.OpenAiImageResponseSupport.asJsonObjectOrNull
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.ModelFamily
import java.util.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Stable Diffusion WebUI（A1111 / Forge）客户端：`POST /sdapi/v1/txt2img`。
 * 本地部署通常不校验 Key，允许留空；远程实例可填 Bearer。
 */
class SdWebUiImageClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val defaultSize: String,
    private val negativePrompt: String = "",
    private val sampler: String = "",
    private val steps: Int = 28,
    private val scale: Float = 5.5f,
    private val httpClient: OkHttpClient,
    private val waitBeforeRetry: suspend (Long) -> Unit = { delay(it) }
) : ImageGenerationClient {

    private val base = normalizeBase(baseUrl.ifBlank { DEFAULT_BASE_URL })
    override val defaultImageSize: String get() = defaultSize
    override val capabilities: ImageCapabilities get() = ImageCapabilities(
        maxReferences = 1, tags = true, seed = true, imageToImage = true, supportsRedrawStrength = true,
        modelFamily = ModelFamily.SDXL_ILLUSTRIOUS
    )

    override suspend fun generateImages(prompt: String, count: Int, size: String?): List<GeneratedImage> =
        generateImages(ImageRequest(prompt = prompt, count = count, size = size))

    override suspend fun generateImages(request: ImageRequest): List<GeneratedImage> {
        require(request.count in 1..4)
        ImageHttpRetrySupport.requireNoUnsupportedMask(request, "SD WebUI")
        require(request.references.size <= capabilities.maxReferences) { "SD-WebUI 最多接受 1 张参考图" }
        return (0 until request.count).map { index ->
            currentCoroutineContext().ensureActive()
            generateOne(request, index)
        }
    }

    private suspend fun generateOne(request: ImageRequest, index: Int): GeneratedImage {
        require(request.prompt.isNotBlank()) { "生图提示词不能为空" }
        val payload = buildPayload(request, request.size ?: defaultSize, index)
        observeSerializedImageRequest("SD WebUI", payload)
        val httpRequest = Request.Builder()
            .url("$base/sdapi/v1/${if (request.references.isEmpty()) "txt2img" else "img2img"}")
            .header("Accept", "application/json")
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val body = ImageHttpRetrySupport.executeImageWithRetry(
            httpClient, httpRequest, errorMapper = ::imageHttpError, waitBeforeRetry = waitBeforeRetry
        )
        val root = runCatching { AiJson.parseToJsonElement(body) }.getOrNull().asJsonObjectOrNull()
            ?: throw AiClientException.Malformed("无法解析 SD-WebUI 生图响应")
        val images = root["images"].asJsonArrayOrNull()
            ?: throw AiClientException.Malformed(
                extractErrorMessage(body) ?: "无法解析 SD-WebUI 生图响应"
            )
        val first = images.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            .firstOrNull()
            ?: throw AiClientException.Empty()
        return ImageClientSupport.decodeImage(first)
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray =
        image.bytes?.takeIf(ByteArray::isNotEmpty) ?: throw AiClientException.Empty()

    internal fun buildPayload(request: ImageRequest, size: String, index: Int = 0): JsonObject {
        val (width, height) = parseSize(size)
        val seed = request.seed?.plus(index)?.and(0xffffffffL)
            ?: ((System.nanoTime() and 0x7fffffffL) + index)
        val fields = linkedMapOf<String, JsonElement>(
            "prompt" to JsonPrimitive(request.prompt),
            "negative_prompt" to JsonPrimitive(
                ImagePromptQuality.mergeUniqueTags(negativePrompt, request.negative)
            ),
            "width" to JsonPrimitive(width),
            "height" to JsonPrimitive(height),
            "steps" to JsonPrimitive((request.generation?.steps ?: steps).coerceIn(1, 150)),
            "cfg_scale" to JsonPrimitive((request.generation?.scale ?: scale).coerceIn(1f, 30f)),
            "sampler_name" to JsonPrimitive((request.generation?.sampler ?: sampler).trim().ifBlank { DEFAULT_SAMPLER }),
            "batch_size" to JsonPrimitive(1),
            "n_iter" to JsonPrimitive(1),
            "seed" to JsonPrimitive(seed),
            "save_images" to JsonPrimitive(false)
        )
        request.references.firstOrNull()?.let { ref ->
            fields["init_images"] = JsonArray(listOf(JsonPrimitive(Base64.getEncoder().encodeToString(ref.bytes))))
            fields["denoising_strength"] = JsonPrimitive(request.redrawStrength)
        }
        if (model.isNotBlank()) {
            fields["override_settings"] = JsonObject(mapOf("sd_model_checkpoint" to JsonPrimitive(model)))
            fields["override_settings_restore_afterwards"] = JsonPrimitive(true)
        }
        return JsonObject(fields)
    }

    private fun parseSize(size: String): Pair<Int, Int> {
        val parts = size.lowercase().split('x', '×')
        val width = parts.getOrNull(0)?.trim()?.toIntOrNull()
        val height = parts.getOrNull(1)?.trim()?.toIntOrNull()
        if (width == null || height == null || width <= 0 || height <= 0) return 832 to 1216
        fun align(value: Int): Int = (value / 8 * 8).coerceIn(64, 4096)
        return align(width) to align(height)
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://127.0.0.1:7860"
        const val DEFAULT_SAMPLER = "Euler a"
    }
}
