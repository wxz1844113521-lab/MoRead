package com.mozhi.reader.core.media

import java.net.URI
import kotlinx.serialization.Serializable

/**
 * 生图 API 的服务商预设：
 * - OPENAI_IMAGES：OpenAI 兼容 `/images/generations`（gpt-image 官方端点）
 * - OPENAI_CHAT：经 `/chat/completions` 出图的中转（gpt-image 系常见形态）
 * - NOVELAI：NovelAI `/ai/generate-image`（zip 响应）
 * - SD_WEBUI：本地或远程 Stable Diffusion WebUI `/sdapi/v1/txt2img`
 * - GEMINI：Google Gemini 原生 `:generateContent`
 * - GROK：xAI Grok `/images/generations`
 * - COMFYUI：本地 ComfyUI `/prompt` + `/history` 轮询
 * - PIXIV：Pixiv 伴读配图（默认直连 Web Ajax API，可选 proxy-pixiv 独立代理）
 */
enum class ImageApiProvider {
    OPENAI_IMAGES, OPENAI_CHAT, NOVELAI, SD_WEBUI, GEMINI, GROK, COMFYUI, PIXIV
}

fun ImageApiProvider.defaultBaseUrl(): String = when (this) {
    ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT -> "https://api.openai.com/v1"
    ImageApiProvider.NOVELAI -> "https://image.novelai.net"
    ImageApiProvider.SD_WEBUI -> "http://127.0.0.1:7860"
    ImageApiProvider.GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
    ImageApiProvider.GROK -> "https://api.x.ai/v1"
    ImageApiProvider.COMFYUI -> "http://127.0.0.1:8188"
    ImageApiProvider.PIXIV -> ""
}

fun ImageApiProvider.defaultModel(): String = when (this) {
    ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT -> "gpt-image-1"
    ImageApiProvider.NOVELAI -> "nai-diffusion-4-5-full"
    // SD-WebUI 的 checkpoint 与 ComfyUI 的模型都在工作流里，留空即用服务端当前设置。
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI, ImageApiProvider.PIXIV -> ""
    ImageApiProvider.GEMINI -> "gemini-2.5-flash-image"
    ImageApiProvider.GROK -> "grok-imagine-image"
}

fun ImageApiProvider.sizeOptions(): List<String> = when (this) {
    ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT ->
        listOf("1024x1024", "1536x1024", "1024x1536")
    ImageApiProvider.NOVELAI -> listOf("832x1216", "1216x832", "1024x1024", "1024x1536", "1536x1024")
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI ->
        listOf("832x1216", "1216x832", "1024x1024", "1024x1536", "1536x1024")
    // Gemini / Grok 用宽高比 + 分辨率档位，Pixiv 按原图比例，均不传像素尺寸。
    ImageApiProvider.GEMINI, ImageApiProvider.GROK, ImageApiProvider.PIXIV -> emptyList()
}

/** Gemini / Grok 的宽高比；auto 表示交给模型决定。 */
fun ImageApiProvider.aspectRatioOptions(): List<String> = when (this) {
    ImageApiProvider.GEMINI -> listOf("auto", "1:1", "9:16", "16:9", "3:4", "4:3", "2:3", "3:2", "4:5", "5:4", "21:9")
    ImageApiProvider.GROK -> listOf("auto", "1:1", "16:9", "9:16", "4:3", "3:4", "3:2", "2:3", "21:9", "2:1", "1:2")
    else -> emptyList()
}

/** 分辨率档位：Gemini 用 1K/2K/4K，Grok 用 1k/2k。 */
fun ImageApiProvider.resolutionOptions(): List<String> = when (this) {
    ImageApiProvider.GEMINI -> listOf("", "1K", "2K", "4K")
    ImageApiProvider.GROK -> listOf("1k", "2k")
    else -> emptyList()
}

/** 采样器下拉；空列表表示该服务商没有这个字段。 */
fun ImageApiProvider.samplerOptions(): List<String> = when (this) {
    ImageApiProvider.NOVELAI -> NOVELAI_SAMPLERS
    ImageApiProvider.SD_WEBUI ->
        listOf("Euler a", "Euler", "DPM++ 2M", "DPM++ 2M Karras", "DPM++ SDE", "DDIM", "UniPC")
    else -> emptyList()
}

/** 本地服务（SD-WebUI / ComfyUI）与 Pixiv 全年龄直连允许不填 Key/Cookie。 */
fun ImageApiProvider.requiresApiKey(): Boolean = when (this) {
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI, ImageApiProvider.PIXIV -> false
    else -> true
}

/** 模型名必填的服务商；本地工作流与 Pixiv 伴读留空即可。 */
fun ImageApiProvider.requiresModel(): Boolean = when (this) {
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI, ImageApiProvider.PIXIV -> false
    else -> true
}

/** NovelAI 模型经 OpenAI 兼容中转时，竖图尺寸同样可用，不能只给方图与横图。 */
fun ImageApiSettings.sizeOptions(): List<String> =
    if (provider != ImageApiProvider.NOVELAI && isNovelAiDialectModel(model)) {
        ImageApiProvider.NOVELAI.sizeOptions()
    } else {
        provider.sizeOptions()
    }

/**
 * 通用中转只稳定支持基础字段，NovelAI 采样参数在这里不发送。
 * 这类出口仍按 NovelAI 方言出提示词，但界面上要说明高级参数不生效。
 */
fun ImageApiSettings.usesPassThroughRelay(): Boolean =
    provider != ImageApiProvider.NOVELAI && isNovelAiDialectModel(model) && novelAiNativeProtocol != true

fun ImageApiSettings.usesOfficialNovelAi(): Boolean {
    if (provider != ImageApiProvider.NOVELAI || novelAiNativeProtocol == false) return false
    return isOfficialNovelAiHost(baseUrl)
}

/** 官方域名判定；界面设置开关也用它决定 null 覆盖值下的默认勾选态。 */
fun isOfficialNovelAiHost(baseUrl: String): Boolean {
    val host = runCatching { URI(baseUrl).host.orEmpty().lowercase() }.getOrDefault("")
    return host == "novelai.net" || host.endsWith(".novelai.net")
}

/** NovelAI 原生协议无论直连还是经兼容中转，都单独标记费用风险。 */
fun ImageApiSettings.usesNovelAiRelay(): Boolean =
    usesPassThroughRelay() || (provider == ImageApiProvider.NOVELAI && !usesOfficialNovelAi()) ||
        (novelAiNativeProtocol == true && isNovelAiDialectModel(model) && !usesOfficialNovelAi())

/** NovelAI 采样器选项（UI 下拉）；请求侧空串回落 k_euler_ancestral。 */
val NOVELAI_SAMPLERS = listOf(
    "k_euler_ancestral",
    "k_euler",
    "k_dpmpp_2m",
    "k_dpmpp_2s_ancestral",
    "k_dpmpp_sde",
    "ddim_v3"
)

/** 独立生图 API 配置；填齐后优先于「模型分配」的生图模型。 */
data class ImageApiSettings(
    val provider: ImageApiProvider = ImageApiProvider.OPENAI_IMAGES,
    val baseUrl: String = "",
    val model: String = "",
    /** 形如 1024x1024；NovelAI 可任意填，请求侧会对齐 64 的倍数。 */
    val size: String = "",
    /** 仅 NovelAI 使用；会作为固定 Danbooru tags 前缀拼到每次动态提示词前。 */
    val positivePrompt: String = "",
    /** 仅 NovelAI 使用；空串走内置默认负面词。 */
    val negativePrompt: String = "",
    /** 仅 NovelAI：采样器，空串走默认。 */
    val sampler: String = "",
    /** 仅 NovelAI：采样步数（免费档安全默认值 23）。 */
    val steps: Int = ImageApiSettingsStore.DEFAULT_SAFE_STEPS,
    /** 仅 NovelAI：提示词相关度（guidance scale）。 */
    val scale: Float = 5f,
    /** 免费档省钱锁：开启后自动将 NovelAI 分辨率钳位在 free 档（<= 1048576 px）并限制步数 <= 28。 */
    val freeTierOnly: Boolean = true,
    /** Gemini / Grok 的宽高比；auto 或空串交给模型。 */
    val aspectRatio: String = "",
    /** Gemini 的 1K/2K/4K，Grok 的 1k/2k。 */
    val resolution: String = "",
    /** ComfyUI 的 API 格式工作流 JSON，支持 %prompt% 等占位符。 */
    val workflow: String = "",
    /**
     * 「写生图提示词的 AI 助手」的系统提示词。空串走内置默认；
     * 自定义内容只替换文风与取舍，不改后端方言（NovelAI 仍会校验 tags）。
     */
    val promptAssistant: String = "",
    val systemPrompt: String = "",
    val userMessagePrefix: String = "",
    val activePresetId: String? = null,
    /** A provider restriction; an NSFW routing allowlist cannot override it. */
    val sfwOnly: Boolean = false,
    /**
     * NovelAI 传输协议覆盖：null 沿用域名判定（官方域名走原生、其余走 OpenAI 兼容中转）；
     * true 允许第三方站点走原生 `/ai/generate-image`；false 强制走 OpenAI 兼容中转。
     */
    val novelAiNativeProtocol: Boolean? = null,
    val linkedStylePresetId: String? = null,
    val linkedDirectorMode: String? = null,
    val linkedStPresetId: String? = null,
    val linkedDirectorPresetId: String? = null
) {
    val apiKeyAlias: String
        get() = activePresetId?.let(ImageApiSettingsStore::presetApiKeyAlias)
            ?: ImageApiSettingsStore.apiKeyAlias(provider)
    val configured: Boolean
        get() = provider == ImageApiProvider.PIXIV || (baseUrl.isNotBlank() && (model.isNotBlank() || !provider.requiresModel() ||
            (provider == ImageApiProvider.OPENAI_IMAGES && baseUrl.trimEnd('/').endsWith("/images/generations"))))

    val effectiveSize: String
        get() {
            val raw = size.ifBlank { sizeOptions().firstOrNull().orEmpty() }
            return if (usesSafeSizeLock() && raw.isNotBlank()) {
                ImageApiSettingsStore.clampToNovelAiFreeTier(raw)
            } else {
                raw
            }
        }

    fun usesSafeSizeLock(): Boolean = freeTierOnly && usesNovelAiDialect()

    fun effectiveSteps(): Int =
        if (usesSafeSizeLock()) steps.coerceIn(1, ImageApiSettingsStore.FREE_TIER_MAX_STEPS)
        else steps.coerceIn(1, 50)

    fun effectiveSizeFor(requestedSize: String?): String {
        val raw = requestedSize?.takeIf(String::isNotBlank) ?: effectiveSize
        return if (usesSafeSizeLock() && raw.isNotBlank()) {
            ImageApiSettingsStore.clampToNovelAiFreeTier(raw)
        } else {
            raw
        }
    }

    fun estimatedBillingTier(requestedSize: String? = null): ImageBillingTier {
        if (!usesNovelAiDialect()) return ImageBillingTier.FREE
        val target = effectiveSizeFor(requestedSize)
        val pixels = ImageApiSettingsStore.pixelAreaOf(target)
        return if ((pixels != null && pixels > ImageApiSettingsStore.FREE_TIER_MAX_PIXEL_AREA) || effectiveSteps() > ImageApiSettingsStore.FREE_TIER_MAX_STEPS) {
            ImageBillingTier.PAID_ANLAS
        } else {
            ImageBillingTier.FREE
        }
    }

    fun billingRisk(requestedSize: String? = null): ImageBillingRisk = when {
        !usesNovelAiDialect() -> ImageBillingRisk.OTHER_PROVIDER
        usesNovelAiRelay() -> ImageBillingRisk.RELAY_UNKNOWN
        estimatedBillingTier(requestedSize) == ImageBillingTier.PAID_ANLAS ->
            ImageBillingRisk.OFFICIAL_PAID_OR_UNKNOWN
        else -> ImageBillingRisk.FREE_SAFE
    }

    fun billingDecision(requestedSize: String? = null): ImageBillingDecision {
        val risk = billingRisk(requestedSize)
        return ImageBillingDecision(
            risk = risk,
            effectiveSize = effectiveSizeFor(requestedSize),
            effectiveSteps = effectiveSteps(),
            summary = billingSummary(requestedSize)
        )
    }

    fun billingSummary(requestedSize: String? = null): String {
        if (provider == ImageApiProvider.PIXIV) {
            return "Pixiv 伴读 · ${if (baseUrl.isBlank()) "直连" else "代理"}"
        }
        val targetSize = effectiveSizeFor(requestedSize).ifBlank { "默认" }
        val stepCount = effectiveSteps()
        if (!usesNovelAiDialect()) {
            return when (provider) {
                ImageApiProvider.GEMINI, ImageApiProvider.GROK ->
                    "${aspectRatio.ifBlank { targetSize }} · ${resolution.ifBlank { "标准" }} · 按次计费"
                ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT ->
                    "$targetSize · 按次计费"
                ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI ->
                    "$targetSize · ${stepCount}步 · 本地/自托管"
                else -> "$targetSize · 按次计费"
            }
        }
        if (usesNovelAiRelay()) {
            return "$targetSize · ${stepCount}步 · 实际费用未知，不能保证不扣费"
        }
        return when (estimatedBillingTier(requestedSize)) {
            ImageBillingTier.FREE -> "$targetSize · ${stepCount}步 · free 免费档"
            ImageBillingTier.PAID_ANLAS -> "$targetSize · ${stepCount}步 · ⚠️ 可能触发 anlas 点费"
        }
    }
}

enum class ImageBillingTier { FREE, PAID_ANLAS }

data class ImageBillingDecision(
    val risk: ImageBillingRisk,
    val effectiveSize: String,
    val effectiveSteps: Int,
    val summary: String
) {
    val requiresManualConfirmation: Boolean get() = risk.requiresManualConfirmation
    val pausesAutomation: Boolean get() = risk.pausesAutomation
}

enum class ImageBillingRisk {
    FREE_SAFE,
    OFFICIAL_PAID_OR_UNKNOWN,
    RELAY_UNKNOWN,
    OTHER_PROVIDER;

    val requiresManualConfirmation: Boolean
        get() = false

    val pausesAutomation: Boolean
        get() = this == OFFICIAL_PAID_OR_UNKNOWN
}

@Serializable
data class ImageProviderProfile(
    val baseUrl: String = "",
    val model: String = "",
    val size: String = "",
    val positivePrompt: String = "",
    val negativePrompt: String = "",
    val sampler: String = "",
    val steps: Int = ImageApiSettingsStore.DEFAULT_SAFE_STEPS,
    val scale: Float = 5f,
    val freeTierOnly: Boolean = true,
    val aspectRatio: String = "",
    val resolution: String = "",
    val workflow: String = "",
    val promptAssistant: String = "",
    val systemPrompt: String = "",
    val userMessagePrefix: String = "",
    val sfwOnly: Boolean = false,
    val novelAiNativeProtocol: Boolean? = null,
    val linkedStylePresetId: String? = null,
    val linkedDirectorMode: String? = null,
    val linkedStPresetId: String? = null,
    val linkedDirectorPresetId: String? = null
)

@Serializable
data class ImageApiPreset(
    val id: String,
    val name: String,
    val provider: ImageApiProvider,
    val profile: ImageProviderProfile
)

data class ImageApiSettingsSnapshot(
    val settings: ImageApiSettings,
    val presets: List<ImageApiPreset>,
    val profiles: Map<ImageApiProvider, ImageProviderProfile>,
    val categoryModels: ImageCategoryModels = ImageCategoryModels()
)

/**
 * 多张生图任务的渠道分发偏好。它独立于单套方案，切换当前方案时不会被覆盖。
 * presetIds 只保存配置标识，不包含 API Key 或任何凭据。
 */
data class ImageGenerationDispatchSettings(
    val enabled: Boolean = false,
    val presetIds: Set<String> = emptySet(),
    val maxConcurrency: Int = 2,
    val routing: ImageRoutingSettings = ImageRoutingSettings()
) {
    fun normalized(): ImageGenerationDispatchSettings = copy(
        presetIds = presetIds.toSet(),
        maxConcurrency = maxConcurrency.coerceIn(2, 3)
    )
}

