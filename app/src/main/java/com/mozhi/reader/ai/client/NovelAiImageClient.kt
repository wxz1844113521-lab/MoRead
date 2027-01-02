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
    private val freeTierOnly: Boolean = false,
    private val fastFailOnRateLimit: Boolean = false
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
    private val isV5 = model.startsWith("nai-diffusion-5")
    private val isThirdPartyNative = isOfficial && nativeProtocol == true && !hostIsOfficial
    private val relayBase = openAiCompatibleBase(baseUrl.ifBlank { DEFAULT_BASE_URL }, "/images/generations")
    @Volatile private var resolvedNativeUrl: String? = null
    override val defaultImageSize: String get() = defaultSize
    override val capabilities: ImageCapabilities get() {
        val v45 = model.startsWith("nai-diffusion-4-5")
        val v4 = model.startsWith("nai-diffusion-4")
        val v5 = isV5
        // 通道能力如实声明：原生支持结构化角色分栏/坐标/种子/Vibe；中转只承诺平铺 prompt 透传，
        // 其他参数在请求体中尽力而为附带并以 savedAudit.wireFields 为准。预算由 token 感知预检接管。
        if (!isOfficial) {
            return ImageCapabilities(
                maxReferences = 0,
                maxCharacterReferences = 0,
                maxCharacters = 1,
                perCharacterPrompt = false,
                seed = false,
                vibe = false,
                exclusiveCharacterAndStyle = true,
                characterReferenceCost = 5,
                tags = true,
                multilingual = false,
                imageToImage = false,
                supportsRedrawStrength = false,
                maxPromptChars = null,
                maxNegativePromptChars = null,
                maxCharacterPromptChars = null,
                promptCharLimitsAreEstimates = false,
                modelFamily = if (v4 || v5) ModelFamily.NOVELAI_V4 else ModelFamily.NOVELAI_LEGACY
            )
        }
        return ImageCapabilities(maxReferences = if (v4 || v5) 3 else 0,
            maxCharacterReferences = if (v45 || v5) 1 else 0,
            maxCharacters = if (v5) 22 else if (v4) 6 else Int.MAX_VALUE,
            perCharacterPrompt = v4 || v5, seed = true, vibe = v4 || v5,
            exclusiveCharacterAndStyle = true, characterReferenceCost = 5, tags = true, multilingual = v5,
            imageToImage = true, supportsRedrawStrength = true,
            maxPromptChars = null,
            maxNegativePromptChars = null,
            maxCharacterPromptChars = null,
            promptCharLimitsAreEstimates = false,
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
        allowCharacterFallback: Boolean = true,
        tokenRetryDone: Boolean = false,
        budgets: NativeTokenBudgets = NativeTokenBudgets()
    ): GeneratedImage {
        val payload = buildPayloadWithBudgets(input, size, budgets)
        observeSerializedImageRequest("NovelAI official", payload)
        val urls = nativeCandidateUrls()
        val attemptLimit: (Int, String?) -> Int = if (allowCharacterFallback) { _, _ -> MAX_IMAGE_ATTEMPTS } else { _, _ -> 1 }
        var lastError: Exception? = null
        for ((index, url) in urls.withIndex()) {
            val request = Request.Builder().url(url)
                .header("Authorization", "Bearer $apiKey").header("Accept", "*/*")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
            try {
                val imageBytes = executeImage(request, attemptLimitFor = attemptLimit) { decodeNativeResponse(it) }
                resolvedNativeUrl = url
                return GeneratedImage(imageBytes, null, NovelAiPromptGuard.sniffMediaType(imageBytes))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (index < urls.lastIndex && isNativeProbeFallback(error)) { lastError = error; continue }
                if (error is AiClientException.Http && error.code == 400 && NovelAiTokenBudget.isTokenLimitDetail(error.detail)) {
                    if (!tokenRetryDone) {
                        val tighter = NovelAiNativePayload.nextTighterBudgets(error.detail, payload, budgets)
                        return generateViaOfficial(input, size, allowCharacterFallback, tokenRetryDone = true, budgets = tighter)
                    }
                    throw AiClientException.Http(400, "提示词超出服务端 token 上限（已按约 ${budgets.base} token 预算自动精简并重试一次仍被拒绝）。请减少固定正面词/画风 tag，或精简当前提示词后重试。原始错误：${error.detail.orEmpty()}")
                }
                if (allowCharacterFallback && input.characterPrompts.isNotEmpty() &&
                    error is AiClientException.Http && error.code in setOf(500, 502, 503)) {
                    val merged = input.copy(
                        prompt = NovelAiPromptGuard.mergeCharacterPrompts(input.prompt, input.characterPrompts),
                        characterPrompts = emptyList(), characterCenters = emptyList()
                    )
                    return generateViaOfficial(merged, size, allowCharacterFallback = false, tokenRetryDone = tokenRetryDone, budgets = budgets)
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
        val preparedPrompt = (if (capabilities.multilingual) rawPrompt else ImageClientSupport.sanitizeEnglishTags(rawPrompt))
            .let(NovelAiPromptGuard::fixNumericWeightSpacing)
        val preparedNegative = NovelAiTokenBudget.enforceBudget(
            NovelAiRelayPayload.resolveNegative(
                input.negative, negativePrompt, exactPrompts,
                modelFamilyIsV4 = capabilities.modelFamily == ModelFamily.NOVELAI_V4
            )
                .let(NovelAiPromptGuard::fixNumericWeightSpacing),
            NovelAiTokenBudget.NEGATIVE_TOKEN_BUDGET,
            "负面提示词"
        )
        var baseBudget = NovelAiTokenBudget.BASE_TOKEN_BUDGET
        var currentPrompt = NovelAiTokenBudget.enforceBudget(preparedPrompt, baseBudget, "主提示词")
        for (tokenAttempt in 0 until 2) {
            val fields = NovelAiRelayPayload.build(
                model = model,
                prompt = currentPrompt,
                negative = preparedNegative,
                size = "${width}x$height",
                generation = input.generation,
                freeTierOnly = freeTierOnly,
                seed = input.seed,
                defaultSteps = steps,
                defaultScale = scale,
                defaultSampler = sampler
            )
            val request = relayRequest("NovelAI relay", fields)
            try {
                return requestRelayImage(request) { _, _ -> MAX_IMAGE_ATTEMPTS }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (tokenAttempt == 0 && NovelAiRelayPayload.isRetryableTokenLimitError(error)) {
                    val reportedLimit = NovelAiRelayPayload.tokenLimitErrorFrom(error)?.limitTokens ?: 512
                    baseBudget = NovelAiTokenBudget.tighterRetryBudget(reportedLimit, NovelAiTokenBudget.estimateTokens(currentPrompt))
                    currentPrompt = NovelAiTokenBudget.enforceBudget(preparedPrompt, baseBudget, "主提示词")
                    continue
                }
                if (tokenAttempt == 1 && NovelAiRelayPayload.isRetryableTokenLimitError(error)) {
                    throw AiClientException.Http(
                        400,
                        "中转提示词超出服务端 token 上限（已按约 $baseBudget token 预算自动精简并重试一次仍被拒绝）。" +
                            "请在「设置 → 生图 API」减少固定正面词/画风 tag，或精简提示词后重试。原始错误：${(error as AiClientException.Http).detail.orEmpty()}"
                    )
                }
                throw error
            }
        }
        throw AiClientException.Empty()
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
                val retryAfterSeconds = it.header("Retry-After")?.trim()?.toLongOrNull()
                if (it.code == 429 && fastFailOnRateLimit) throw AiClientException.RateLimited(retryAfterSeconds)
                if (!isRetryableImageFailure(it.code, detail) || attempt >= attemptLimit) {
                    throw mapped
                }
                last = mapped
                waitMillis = retryDelayMillis(attempt, retryAfterSeconds, it.code)
            }
            waitBeforeRetry(waitMillis)
        }
        throw last ?: AiClientException.Empty()
    }

    internal fun retryDelayMillis(attempt: Int, retryAfterSeconds: Long?, httpStatus: Int? = null): Long {
        if (retryAfterSeconds != null) return retryAfterSeconds.coerceIn(1L, 15L) * 1_000L
        val mult = (1L shl (attempt - 1)).coerceAtMost(8L)
        val base = if (httpStatus != null && httpStatus in 500..599) 1_600L * mult else 800L * mult
        return base + Random.nextLong(0L, base / 2 + 1L)
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray =
        image.bytes?.takeIf(ByteArray::isNotEmpty)
            ?: run {
                val safeUrl = ImageClientSupport.requireSafeUrl(image.url.orEmpty())
                val auth = "Bearer $apiKey".takeIf {
                    apiKey.isNotBlank() && isSameOriginAsEndpoint(safeUrl.toString(), base, relayBase)
                }
                ImageClientSupport.download(httpClient, safeUrl, auth)
            }

    internal fun isSameOriginAsEndpoint(targetUrl: String, vararg endpoints: String): Boolean {
        val target = targetUrl.toHttpUrlOrNull() ?: return false
        return endpoints.any { raw ->
            val origin = raw.toHttpUrlOrNull() ?: return@any false
            target.scheme.equals(origin.scheme, ignoreCase = true) &&
                target.host.equals(origin.host, ignoreCase = true) &&
                target.port == origin.port
        }
    }

    /** 拆出来便于单测校验请求体结构。 */
    internal fun buildPayload(prompt: String, size: String): JsonObject {
        return buildPayload(ImageRequest(prompt), size)
    }

    internal fun buildPayload(request: ImageRequest, size: String): JsonObject =
        buildPayloadWithBudgets(request, size, NativeTokenBudgets())

    internal fun buildPayloadWithBudgets(request: ImageRequest, size: String, budgets: NativeTokenBudgets): JsonObject {
        val (width, height) = parseNovelAiSize(size, maxPixelArea)
        val multilingual = capabilities.multilingual
        fun prepare(raw: String, label: String): String =
            (if (multilingual) NovelAiPromptGuard.normalizePromptDelimiters(raw) else ImageClientSupport.sanitizeEnglishTags(raw, label))
                .let(NovelAiPromptGuard::fixNumericWeightSpacing)
        val effectivePrompt = prepare(mergePositivePrompt(userMessagePrefix, mergePositivePrompt(positivePrompt, request.prompt)), "提示词")
        val negative = prepare(
            ImagePromptQuality.mergeUniqueTags(if (exactPrompts) negativePrompt.trim() else negativePrompt.trim().ifBlank { DEFAULT_NEGATIVE_PROMPT }, request.negative),
            "负面提示词"
        )
        val isV4 = capabilities.perCharacterPrompt
        if (isV4) require(request.characterPrompts.size <= capabilities.maxCharacters) { "当前 NovelAI 模型的出场人物数量已达上限" }
        val budgetedPrompt = NovelAiTokenBudget.enforceBudget(effectivePrompt, budgets.base, "主提示词", allowAggressiveDrop = budgets.allowAggressiveDrop)
        val budgetedNegative = NovelAiTokenBudget.enforceBudget(negative, budgets.negative, "负面提示词", allowAggressiveDrop = budgets.allowAggressiveDrop)
        val preparedCharacters = request.characterPrompts.mapIndexed { index, character ->
            NovelAiTokenBudget.enforceBudget(NovelAiPromptGuard.cleanCharacterCaption(prepare(character, "人物提示词")),
                budgets.character, "人物 ${index + 1} 提示词", isCharacter = true, allowAggressiveDrop = budgets.allowAggressiveDrop)
        }
        val preparedCharacterNegatives = if (isV4 && preparedCharacters.isNotEmpty() && request.characterNegativePrompts.any { it.isNotBlank() }) {
            preparedCharacters.indices.map { index ->
                val rawUc = request.characterNegativePrompts.getOrElse(index) { "" }
                if (rawUc.isBlank()) "" else NovelAiTokenBudget.enforceBudget(
                    NovelAiPromptGuard.cleanCharacterCaption(prepare(rawUc, "人物负面提示词")),
                    budgets.character, "人物 ${index + 1} 负面提示词", isCharacter = true, allowAggressiveDrop = budgets.allowAggressiveDrop)
            }
        } else emptyList()
        val parameters = NovelAiNativePayload.parameters(
            request = request, width = width, height = height,
            budgetedPrompt = budgetedPrompt, budgetedNegative = budgetedNegative,
            preparedCharacters = preparedCharacters, preparedCharacterNegatives = preparedCharacterNegatives,
            defaultSteps = steps, defaultScale = scale, defaultSampler = sampler,
            isV4 = isV4, isV5 = isV5, capabilities = capabilities,
            freeTierOnly = freeTierOnly, isMultilingual = multilingual, isThirdPartyNative = isThirdPartyNative
        )
        val finalInput = NovelAiNativePayload.finalizeMergedBase(parameters, budgetedPrompt, budgets)
        return JsonObject(mapOf(
            "input" to JsonPrimitive(finalInput), "model" to JsonPrimitive(model),
            "action" to JsonPrimitive(if (request.mask != null) "infill" else if (request.imageToImage) "img2img" else "generate"),
            "parameters" to JsonObject(parameters)
        ))
    }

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
        const val NOVELAI_PROMPT_PREFLIGHT_CHARS = 2_400
        /** V5 支持自然语言长提示词，单独放行更宽预算；V4.5 对应 T5-XXL 512 tokens 约 2_400 字符。 */
        const val NOVELAI_V5_PROMPT_PREFLIGHT_CHARS = 4_000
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
