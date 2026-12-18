package com.mozhi.reader.ai.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.ai.media.ReferenceKind
import java.util.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.random.Random

/**
 * NovelAI 生图客户端：`/ai/generate-image` 返回 zip（内含 PNG）。
 * v4 系模型走 v4_prompt 结构化提示词；v3 及更早用平铺 negative_prompt。
 */
class NovelAiImageClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val defaultSize: String,
    private val positivePrompt: String = "",
    private val exactPrompts: Boolean = false,
    private val negativePrompt: String,
    private val sampler: String = "",
    private val steps: Int = 28,
    private val scale: Float = 5f,
    private val httpClient: OkHttpClient,
    private val maxPixelArea: Long = MAX_PIXEL_AREA,
    /** Tests pass a no-op waiter; production uses real exponential backoff. */
    private val waitBeforeRetry: suspend (Long) -> Unit = { delay(it) },
    private val userMessagePrefix: String = "",
    /** null keeps host-based detection; true forces native /ai/generate-image; false forces OpenAI relay. */
    private val nativeProtocol: Boolean? = null,
    private val freeTierOnly: Boolean = false
) : ImageGenerationClient {

    private val base = normalizeBase(baseUrl.ifBlank { DEFAULT_BASE_URL }, "/ai/generate-image")
    /**
     * 官方宿主走 `/ai/generate-image`（zip）；其余地址视为 OpenAI 兼容中转，
     * 走 `/images/generations`（JSON），并自动补 `/v1`。中转只透传平铺 prompt，
     * 官方 v4 结构化体会被以「prompt 必填」拒绝。
     */
    private val hostIsOfficial = base.toHttpUrlOrNull()?.host
        ?.let { it == "image.novelai.net" || it.endsWith(".novelai.net") } ?: true
    private val isOfficial = when (nativeProtocol) { true -> true; false -> false; null -> hostIsOfficial }
    private val isThirdPartyNative = isOfficial && nativeProtocol == true && !hostIsOfficial
    private val relayBase = openAiCompatibleBase(baseUrl.ifBlank { DEFAULT_BASE_URL }, "/images/generations")
    @Volatile private var resolvedNativeUrl: String? = null
    override val defaultImageSize: String get() = defaultSize
    override val capabilities: ImageCapabilities get() {
        val v45 = model.startsWith("nai-diffusion-4-5")
        val v4 = model.startsWith("nai-diffusion-4")
        val v5 = model.startsWith("nai-diffusion-5")
        // 中转不保证支持 Vibe / 角色参考，官方端点才声明参考图能力。
        return ImageCapabilities(maxReferences = if (isOfficial && (v4 || v5)) 3 else 0,
            maxCharacterReferences = if (isOfficial && v45) 1 else 0,
            maxCharacters = if (!isOfficial) Int.MAX_VALUE else if (v5) 22 else if (v4) 6 else Int.MAX_VALUE,
            perCharacterPrompt = isOfficial && (v4 || v5), seed = true, vibe = isOfficial && (v4 || v5),
            exclusiveCharacterAndStyle = true, characterReferenceCost = 5, tags = true, multilingual = v5,
            imageToImage = isOfficial, supportsRedrawStrength = isOfficial,
            maxPromptChars = NOVELAI_PROMPT_PREFLIGHT_CHARS,
            maxNegativePromptChars = NOVELAI_PROMPT_PREFLIGHT_CHARS,
            maxCharacterPromptChars = NOVELAI_PROMPT_PREFLIGHT_CHARS,
            promptCharLimitsAreEstimates = true,
            modelFamily = if (v4 || v5) ModelFamily.NOVELAI_V4 else ModelFamily.NOVELAI_LEGACY)
    }

    override suspend fun generateImages(
        prompt: String,
        count: Int,
        size: String?
    ): List<GeneratedImage> {
        return generateImages(ImageRequest(prompt = prompt, count = count, size = size))
    }

    override suspend fun generateImages(request: ImageRequest): List<GeneratedImage> {
        require(request.count in 1..4)
        return (0 until request.count).map { index ->
            currentCoroutineContext().ensureActive()
            generateOne(request.copy(count = 1, seed = request.seed?.let { (it + index) and 0xffffffffL }))
        }
    }

    private suspend fun generateOne(input: ImageRequest): GeneratedImage {
        require(input.prompt.isNotBlank()) { "生图提示词不能为空" }
        val size = input.size ?: defaultSize
        require(!input.imageToImage || isOfficial) { "当前 NovelAI 中转不支持图生图" }
        require(input.mask == null || isOfficial) { "当前 NovelAI 中转不支持局部重绘" }
        return if (isOfficial) generateViaOfficial(input, size) else generateViaRelay(input, size)
    }

    private suspend fun generateViaOfficial(
        input: ImageRequest,
        size: String,
        allowCharacterFallback: Boolean = true
    ): GeneratedImage {
        val payload = buildPayload(input, size)
        observeSerializedImageRequest("NovelAI official", payload)
        val urls = nativeCandidateUrls()
        var lastError: Exception? = null
        for ((index, url) in urls.withIndex()) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "*/*")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            try {
                val imageBytes = executeImage(request) { response -> decodeNativeResponse(response) }
                resolvedNativeUrl = url
                return GeneratedImage(bytes = imageBytes, url = null,
                    mediaType = NovelAiPromptGuard.sniffMediaType(imageBytes))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (index < urls.lastIndex && isNativeProbeFallback(error)) {
                    lastError = error
                    continue
                }
                if (allowCharacterFallback && input.characterPrompts.isNotEmpty() &&
                    error is AiClientException.Http && error.code in 500..504) {
                    val merged = input.copy(
                        prompt = NovelAiPromptGuard.mergeCharacterPrompts(input.prompt, input.characterPrompts),
                        characterPrompts = emptyList(),
                        characterCenters = emptyList()
                    )
                    return generateViaOfficial(merged, size, allowCharacterFallback = false)
                }
                throw error
            }
        }
        throw lastError ?: AiClientException.Malformed("NovelAI 响应里没有图片文件")
    }

    private fun nativeCandidateUrls(): List<String> {
        resolvedNativeUrl?.let { return listOf(it) }
        return if (isThirdPartyNative) NovelAiPromptGuard.candidateNativeUrls(base)
        else listOf("$base/ai/generate-image")
    }

    private fun isNativeProbeFallback(error: Exception): Boolean =
        (error is AiClientException.Http && error.code in setOf(404, 405)) ||
            (error is AiClientException.Malformed && "返回了网页" in error.message.orEmpty())

    private fun decodeNativeResponse(response: okhttp3.Response): ByteArray {
        val contentType = response.header("Content-Type").orEmpty()
        if (contentType.contains("json", ignoreCase = true)) {
            throw AiClientException.Malformed(
                extractErrorMessage(response.body.string()) ?: "NovelAI 返回的不是图片"
            )
        }
        if (contentType.contains("html", ignoreCase = true)) {
            throw AiClientException.Malformed(HTML_PAGE_MESSAGE)
        }
        val declaredLength = response.body.contentLength()
        require(declaredLength < 0 || declaredLength <= MAX_ARCHIVE_BYTES) {
            "生成图片超过 30 MB，已取消保存"
        }
        val raw = response.body.bytes().also { bytes ->
            require(bytes.size <= MAX_ARCHIVE_BYTES) { "生成图片超过 30 MB，已取消保存" }
        }
        val image = NovelAiZipParser.extractImage(raw) ?: throw AiClientException.Malformed(
            if (NovelAiPromptGuard.looksLikeHtml(raw)) HTML_PAGE_MESSAGE
            else extractErrorMessage(raw.toString(Charsets.UTF_8)) ?: "NovelAI 响应里没有图片文件"
        )
        if (image.isEmpty()) throw AiClientException.Empty()
        return image
    }

    private suspend fun generateViaRelay(input: ImageRequest, size: String): GeneratedImage {
        val (width, height) = parseNovelAiSize(size, maxPixelArea)
        val rawPrompt = mergePositivePrompt(userMessagePrefix, mergePositivePrompt(positivePrompt, input.prompt))
        val prompt = (if (capabilities.multilingual) rawPrompt else ImageClientSupport.sanitizeEnglishTags(rawPrompt))
            .let(NovelAiPromptGuard::fixNumericWeightSpacing)
        requirePromptBudget("主提示词", prompt)
        val request = relayRequest("NovelAI relay",
            linkedMapOf<String, JsonElement>(
                "model" to JsonPrimitive(model),
                "prompt" to JsonPrimitive(prompt),
                "size" to JsonPrimitive("${width}x$height"),
                // 该中转只接受 n=1，逐张循环由 generateImages(request) 负责。
                "n" to JsonPrimitive(1),
                "response_format" to JsonPrimitive("b64_json")
            )
        )
        // 已关闭中转失败后的静默 simplifyEnglishTags 删词重试：失败时直接抛错并保留原始提示词，
        // 避免悄悄丢掉原文动作、服装与细节。
        return requestRelayImage(request) { _, _ -> MAX_IMAGE_ATTEMPTS }
    }

    private suspend fun relayRequest(label: String, fields: LinkedHashMap<String, JsonElement>): Request {
        val payload = JsonObject(fields)
        observeSerializedImageRequest(label, payload)
        return Request.Builder()
            .url("$relayBase/images/generations")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private suspend fun requestRelayImage(
        request: Request,
        attemptLimitFor: (Int, String?) -> Int
    ): GeneratedImage {
        // 少数中转会在上游抖动时返回 200 + data:[]，这种空响应重试一次通常就能出图。
        repeat(2) { attempt ->
            val body = executeImage(request, attemptLimitFor = attemptLimitFor) { it.body.string() }
            try {
                return parseRelayResponse(body)
            } catch (error: AiClientException.Empty) {
                if (attempt == 1) throw error
                delay(600L)
            }
        }
        throw AiClientException.Empty()
    }

    private fun parseRelayResponse(body: String): GeneratedImage {
        val root = runCatching { AiJson.parseToJsonElement(body).jsonObject }.getOrElse {
            throw AiClientException.Malformed("无法解析 NovelAI 中转响应")
        }
        root["error"]?.let { error ->
            val message = runCatching {
                error.jsonObject["message"]?.jsonPrimitive?.contentOrNull
            }.getOrNull() ?: runCatching {
                error.jsonPrimitive.contentOrNull
            }.getOrNull()
            throw AiClientException.Malformed(message ?: "NovelAI 中转返回了错误")
        }
        val data = root["data"]
        if (data == null) {
            val message = runCatching { root["message"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            val code = runCatching { root["code"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            if (!message.isNullOrBlank() || !code.isNullOrBlank()) {
                throw AiClientException.Malformed(message ?: "NovelAI 中转返回错误（$code）")
            }
        }
        val item = (data as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw AiClientException.Empty()
        val encoded = item["b64_json"]?.jsonPrimitive?.contentOrNull
        if (!encoded.isNullOrBlank()) {
            return ImageClientSupport.decodeImage(encoded)
        }
        val url = item["url"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank)
            ?: throw AiClientException.Empty()
        return GeneratedImage(bytes = null, url = url, mediaType = item["media_type"]?.jsonPrimitive?.contentOrNull)
    }

    /** 执行生图请求；对 5xx / 429 做指数退避重试，并尊重服务端 Retry-After。 */
    private suspend fun <T> executeImage(
        request: Request,
        attemptLimitFor: (Int, String?) -> Int = { _, _ -> MAX_IMAGE_ATTEMPTS },
        consume: (okhttp3.Response) -> T
    ): T = withContext(Dispatchers.IO) {
        var last: AiClientException? = null
        var attemptLimit = MAX_IMAGE_ATTEMPTS
        for (attempt in 1..MAX_IMAGE_ATTEMPTS) {
            currentCoroutineContext().ensureActive()
            val response = try {
                httpClient.newCall(request).execute()
            } catch (error: Throwable) {
                throw mapTransportError(error)
            }
            var waitMillis = 0L
            response.use {
                if (it.isSuccessful) return@withContext consume(it)
                val detail = extractErrorMessage(it.body.string())
                val mapped = imageHttpError(it.code, detail)
                attemptLimit = attemptLimitFor(it.code, detail).coerceIn(1, MAX_IMAGE_ATTEMPTS)
                if (!isRetryableImageFailure(it.code, detail) || attempt >= attemptLimit) {
                    throw mapped
                }
                last = mapped
                val retryAfterSeconds = it.header("Retry-After")?.trim()?.toLongOrNull()
                waitMillis = retryDelayMillis(attempt, retryAfterSeconds)
            }
            waitBeforeRetry(waitMillis)
        }
        throw last ?: AiClientException.Empty()
    }

    internal fun retryDelayMillis(attempt: Int, retryAfterSeconds: Long?): Long {
        if (retryAfterSeconds != null) {
            return retryAfterSeconds.coerceIn(1L, 15L) * 1_000L
        }
        val base = 800L * (1L shl (attempt - 1))
        return base + Random.nextLong(0L, base / 2 + 1L)
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray =
        image.bytes?.takeIf(ByteArray::isNotEmpty)
            ?: ImageClientSupport.download(
                httpClient,
                ImageClientSupport.requireSafeUrl(image.url.orEmpty()),
                "Bearer $apiKey".takeIf { apiKey.isNotBlank() }
            )

    /** 拆出来便于单测校验请求体结构。 */
    internal fun buildPayload(prompt: String, size: String): JsonObject {
        return buildPayload(ImageRequest(prompt), size)
    }

    internal fun buildPayload(request: ImageRequest, size: String): JsonObject {
        val (width, height) = parseNovelAiSize(size, maxPixelArea)
        val multilingual = capabilities.multilingual
        fun prepare(raw: String, label: String): String =
            (if (multilingual) raw else ImageClientSupport.sanitizeEnglishTags(raw, label))
                .let(NovelAiPromptGuard::fixNumericWeightSpacing)
        val effectivePrompt = prepare(
            mergePositivePrompt(userMessagePrefix, mergePositivePrompt(positivePrompt, request.prompt)), "提示词"
        )
        val negative = prepare(
            ImagePromptQuality.mergeUniqueTags(
                if (exactPrompts) negativePrompt.trim() else negativePrompt.trim().ifBlank { DEFAULT_NEGATIVE_PROMPT },
                request.negative
            ),
            "负面提示词"
        )
        val isV4 = capabilities.perCharacterPrompt
        require(request.characterPrompts.size <= capabilities.maxCharacters) { "当前 NovelAI 模型的出场人物数量已达上限" }
        requirePromptBudget("主提示词", effectivePrompt)
        requirePromptBudget("负面提示词", negative)
        val preparedCharacters = request.characterPrompts.mapIndexed { index, character ->
            NovelAiPromptGuard.cleanCharacterCaption(prepare(character, "人物提示词")).also {
                requirePromptBudget("人物 ${index + 1} 提示词", it)
            }
        }
        val requestedSteps = request.generation?.steps ?: steps
        val effectiveSteps = if (freeTierOnly) requestedSteps.coerceIn(1, NovelAiPromptGuard.FREE_TIER_MAX_STEPS)
            else requestedSteps.coerceIn(1, 50)
        val effectiveSampler = (request.generation?.sampler ?: sampler).trim().ifBlank { DEFAULT_SAMPLER }
        val parameters = linkedMapOf<String, JsonElement>(
            "width" to JsonPrimitive(width),
            "height" to JsonPrimitive(height),
            "scale" to JsonPrimitive((request.generation?.scale ?: scale).coerceIn(0f, 10f)),
            "sampler" to JsonPrimitive(effectiveSampler),
            "steps" to JsonPrimitive(effectiveSteps),
            "n_samples" to JsonPrimitive(1),
            "ucPreset" to JsonPrimitive(0),
            "qualityToggle" to JsonPrimitive(true),
            "negative_prompt" to JsonPrimitive(negative)
        )
        request.seed?.let { parameters["seed"] = JsonPrimitive(it and 0xffffffffL) }
        request.mask?.let { mask ->
            require(request.imageToImage) { "局部重绘需要一张原图" }
            require(mask.isNotEmpty()) { "局部重绘蒙版不能为空" }
            validateInfillMask(
                mask = mask,
                targetWidth = width,
                targetHeight = height,
                reference = request.references.singleOrNull()?.bytes
            )
        }
        if (request.imageToImage) {
            require(request.references.size == 1) { "图生图需要一张原图" }
            parameters["image"] = JsonPrimitive(Base64.getEncoder().encodeToString(request.references.single().bytes))
            parameters["strength"] = JsonPrimitive(request.redrawStrength.coerceIn(0f, 1f))
            parameters["noise"] = JsonPrimitive(0f)
            parameters["extra_noise_seed"] = JsonPrimitive(request.seed?.and(0xffffffffL) ?: Random.nextLong(0x100000000L))
            // NovelAI infill: a mask where white pixels are repainted and black pixels stay untouched.
            request.mask?.let { mask -> parameters["mask"] = JsonPrimitive(Base64.getEncoder().encodeToString(mask)) }
        }
        val referenceInputs = request.references.takeUnless { request.imageToImage }.orEmpty()
        val characterRefs = referenceInputs.filter { it.spec.kind == ReferenceKind.CHARACTER }
        val styleRefs = referenceInputs.filter { it.spec.kind == ReferenceKind.STYLE }
        require(characterRefs.size <= capabilities.maxCharacterReferences)
        require(characterRefs.isEmpty() || styleRefs.isEmpty()) { "角色参考不能与 Vibe 同时使用" }
        if (characterRefs.isNotEmpty()) {
            parameters["director_reference_images"] = JsonArray(characterRefs.map { JsonPrimitive(Base64.getEncoder().encodeToString(it.bytes)) })
            parameters["director_reference_descriptions"] = JsonArray(characterRefs.map {
                JsonObject(mapOf("caption" to JsonObject(mapOf("base_caption" to JsonPrimitive("character"), "char_captions" to JsonArray(emptyList())))))
            })
            parameters["director_reference_information_extracted"] = JsonArray(characterRefs.map { JsonPrimitive(1f) })
            parameters["director_reference_strength_values"] = JsonArray(characterRefs.map { JsonPrimitive(it.spec.strength.coerceIn(0f, 1f)) })
            parameters["director_reference_secondary_strength_values"] = JsonArray(characterRefs.map { JsonPrimitive(it.spec.fidelity.coerceIn(0f, 1f)) })
        }
        if (styleRefs.isNotEmpty()) {
            require(capabilities.vibe && styleRefs.all { it.encodedVibe })
            parameters["reference_image_multiple"] = JsonArray(styleRefs.map { JsonPrimitive(Base64.getEncoder().encodeToString(it.bytes)) })
            parameters["reference_information_extracted_multiple"] = JsonArray(styleRefs.map { JsonPrimitive(1f) })
            parameters["reference_strength_multiple"] = JsonArray(styleRefs.map { JsonPrimitive(it.spec.strength.coerceIn(0f, 1f)) })
        }
        val vibeTransfers = if (freeTierOnly) request.vibeTransfers.take(NovelAiPromptGuard.FREE_TIER_MAX_VIBES)
            else request.vibeTransfers
        if (vibeTransfers.isNotEmpty()) {
            require(capabilities.vibe) { "当前 NovelAI 模型或渠道不支持 Vibe Transfer" }
            require(vibeTransfers.size <= MAX_VIBE_TRANSFERS) {
                "Vibe Transfer 参考图最多 $MAX_VIBE_TRANSFERS 张"
            }
            require(vibeTransfers.all { it.bytes.isNotEmpty() }) { "Vibe Transfer 参考图不能为空" }
            require(characterRefs.isEmpty()) { "角色参考不能与 Vibe 同时使用" }
            require(styleRefs.isEmpty()) { "Vibe Transfer 不能与风格参考同时提交" }
            parameters["reference_image_multiple"] = JsonArray(
                vibeTransfers.map { JsonPrimitive(Base64.getEncoder().encodeToString(it.bytes)) }
            )
            parameters["reference_information_extracted_multiple"] = JsonArray(
                vibeTransfers.map { JsonPrimitive(clampVibeWeight(it.informationExtracted, 1f)) }
            )
            parameters["reference_strength_multiple"] = JsonArray(
                vibeTransfers.map { JsonPrimitive(clampVibeWeight(it.referenceStrength, 0.6f)) }
            )
        }
        if (isV4) {
            parameters.putAll(
                NovelAiPayloadSupport.structuredPromptFields(
                    effectivePrompt, negative, preparedCharacters, request.characterCenters,
                    paramsVersion = if (multilingual) 4 else 3,
                    tagHintQt = if (multilingual) 1 else null
                )
            )
        }
        if (multilingual && effectiveSampler == DEFAULT_SAMPLER) {
            parameters["prefer_brownian"] = JsonPrimitive(true)
            parameters["deliberate_euler_ancestral_bug"] = JsonPrimitive(false)
        }
        return JsonObject(
            mapOf(
                "input" to JsonPrimitive(effectivePrompt),
                "model" to JsonPrimitive(model),
                "action" to JsonPrimitive(if (request.mask != null) "infill"
                    else if (request.imageToImage) "img2img" else "generate"),
                "parameters" to JsonObject(parameters)
            )
        )
    }

    private fun requirePromptBudget(label: String, value: String) {
        val maxChars = NOVELAI_PROMPT_PREFLIGHT_CHARS
        require(value.length <= maxChars) {
            "$label ${value.length} 字符，超过 NovelAI 单字段约 $maxChars 字符的预检预算。提示词未被裁短，也未发送请求；请手动压缩后重试。该预算是 token 限制的保守字符估算，不等同于服务端精确上限。"
        }
    }

    private fun clampVibeWeight(value: Float, fallback: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else fallback

    /** Official /ai/encode-vibe returns binary. Caller caches by image hash + model + extraction. */
    suspend fun encodeVibe(bytes: ByteArray, information: Float): ByteArray = withContext(Dispatchers.IO) {
        val payload = JsonObject(mapOf("model" to JsonPrimitive(model),
            "image" to JsonPrimitive(Base64.getEncoder().encodeToString(bytes)),
            "information_extracted" to JsonPrimitive(information.coerceIn(0f, 1f))))
        val request = Request.Builder().url("$base/ai/encode-vibe").header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw httpError(response.code, extractErrorMessage(response.body.string()))
            val data = response.body.bytes()
            require(data.isNotEmpty() && data.size <= MAX_ARCHIVE_BYTES) { "Vibe 编码响应无效" }
            data
        }
    }

    companion object {
        /** Conservative adapter preflight estimate; NovelAI's actual limit is token based. */
        const val NOVELAI_PROMPT_PREFLIGHT_CHARS = 1_000
        const val DEFAULT_BASE_URL = "https://image.novelai.net"
        const val DEFAULT_SAMPLER = "k_euler_ancestral"
        internal const val MAX_IMAGE_ATTEMPTS = 5
        internal const val RELAY_PROMPT_ATTEMPTS = 2
        internal const val RELAY_SIMPLIFIED_ATTEMPTS = 2
        internal const val RELAY_MINIMAL_ATTEMPTS = 1
        internal const val RELAY_MINIMAL_TAGS = 12
        internal const val RELAY_MINIMAL_PROMPT_CHARS = 240
        internal val RELAY_PROMPT_FALLBACK_CODES = setOf(500, 502, 504)
        /** NovelAI 免费额度档（free）像素上限（1024x1024）。 */
        const val FREE_TIER_MAX_PIXEL_AREA = 1024L * 1024L
        /** NovelAI v4.5 的面积上限（1536x2048）。 */
        const val MAX_PIXEL_AREA = 1536L * 2048L
        const val DEFAULT_NEGATIVE_PROMPT = ImagePromptQuality.NEGATIVE_NOVELAI_V4_SAFE
        const val MAX_VIBE_TRANSFERS = 4
        private const val MAX_ARCHIVE_BYTES = 30 * 1024 * 1024
        private const val HTML_PAGE_MESSAGE = "NovelAI 返回了网页而不是图片；请检查 Base URL 是否指向生图接口"

        internal fun mergePositivePrompt(fixed: String, dynamic: String): String =
            listOf(fixed, dynamic)
                .map { it.trim().trim(',') }
                .filter(String::isNotBlank)
                .joinToString(", ")
    }
}
