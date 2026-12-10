package com.mozhi.reader.core.media

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.mozhi.reader.core.security.ApiKeyStore
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 生图 API 的服务商预设：
 * - OPENAI_IMAGES：OpenAI 兼容 `/images/generations`（gpt-image 官方端点）
 * - OPENAI_CHAT：经 `/chat/completions` 出图的中转（gpt-image 系常见形态）
 * - NOVELAI：NovelAI `/ai/generate-image`（zip 响应）
 * - SD_WEBUI：本地或远程 Stable Diffusion WebUI `/sdapi/v1/txt2img`
 * - GEMINI：Google Gemini 原生 `:generateContent`
 * - GROK：xAI Grok `/images/generations`
 * - COMFYUI：本地 ComfyUI `/prompt` + `/history` 轮询
 */
enum class ImageApiProvider {
    OPENAI_IMAGES, OPENAI_CHAT, NOVELAI, SD_WEBUI, GEMINI, GROK, COMFYUI
}

fun ImageApiProvider.defaultBaseUrl(): String = when (this) {
    ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT -> "https://api.openai.com/v1"
    ImageApiProvider.NOVELAI -> "https://image.novelai.net"
    ImageApiProvider.SD_WEBUI -> "http://127.0.0.1:7860"
    ImageApiProvider.GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
    ImageApiProvider.GROK -> "https://api.x.ai/v1"
    ImageApiProvider.COMFYUI -> "http://127.0.0.1:8188"
}

fun ImageApiProvider.defaultModel(): String = when (this) {
    ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT -> "gpt-image-1"
    ImageApiProvider.NOVELAI -> "nai-diffusion-4-5-full"
    // SD-WebUI 的 checkpoint 与 ComfyUI 的模型都在工作流里，留空即用服务端当前设置。
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI -> ""
    ImageApiProvider.GEMINI -> "gemini-2.5-flash-image"
    ImageApiProvider.GROK -> "grok-imagine-image"
}

fun ImageApiProvider.sizeOptions(): List<String> = when (this) {
    ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT ->
        listOf("1024x1024", "1536x1024", "1024x1536")
    ImageApiProvider.NOVELAI -> listOf("832x1216", "1216x832", "1024x1024", "1024x1536", "1536x1024")
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI ->
        listOf("832x1216", "1216x832", "1024x1024", "1024x1536", "1536x1024")
    // Gemini 与 Grok 用宽高比 + 分辨率档位，不传像素尺寸。
    ImageApiProvider.GEMINI, ImageApiProvider.GROK -> emptyList()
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

/** 本地服务（SD-WebUI / ComfyUI）允许不填 Key。 */
fun ImageApiProvider.requiresApiKey(): Boolean = when (this) {
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI -> false
    else -> true
}

/** 模型名必填的服务商；本地工作流类留空即可。 */
fun ImageApiProvider.requiresModel(): Boolean = when (this) {
    ImageApiProvider.SD_WEBUI, ImageApiProvider.COMFYUI -> false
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
    provider != ImageApiProvider.NOVELAI && isNovelAiDialectModel(model)

fun ImageApiSettings.usesOfficialNovelAi(): Boolean {
    if (provider != ImageApiProvider.NOVELAI) return false
    val host = runCatching { URI(baseUrl).host.orEmpty().lowercase() }.getOrDefault("")
    return host == "novelai.net" || host.endsWith(".novelai.net")
}

/** NovelAI 原生协议无论直连还是经兼容中转，都单独标记费用风险。 */
fun ImageApiSettings.usesNovelAiRelay(): Boolean =
    usesPassThroughRelay() || (provider == ImageApiProvider.NOVELAI && !usesOfficialNovelAi())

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
    val sfwOnly: Boolean = false
) {
    val apiKeyAlias: String
        get() = activePresetId?.let(ImageApiSettingsStore::presetApiKeyAlias)
            ?: ImageApiSettingsStore.apiKeyAlias(provider)
    val configured: Boolean
        get() = baseUrl.isNotBlank() && (model.isNotBlank() || !provider.requiresModel() ||
            (provider == ImageApiProvider.OPENAI_IMAGES && baseUrl.trimEnd('/').endsWith("/images/generations")))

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
        val targetSize = effectiveSizeFor(requestedSize).ifBlank { "默认" }
        val stepCount = effectiveSteps()
        if (!usesNovelAiDialect()) return "$targetSize · ${stepCount}步"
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
        get() = this == OFFICIAL_PAID_OR_UNKNOWN || this == RELAY_UNKNOWN

    val pausesAutomation: Boolean
        get() = requiresManualConfirmation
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
    val sfwOnly: Boolean = false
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
    val profiles: Map<ImageApiProvider, ImageProviderProfile>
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

@Singleton
class ImageApiSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val settings: Flow<ImageApiSettings> = dataStore.data.map(::readFrom)

    val profilesByProvider: Flow<Map<ImageApiProvider, ImageProviderProfile>> = dataStore.data.map(::readProfiles)

    val presets: Flow<List<ImageApiPreset>> = dataStore.data.map(::readPresets)

    /** The one preset currently supplying the live settings, if the user selected a saved preset. */
    val activePresetId: Flow<String?> = dataStore.data.map { it[KEY_ACTIVE_PRESET_ID] }

    /** Read the selection, parameters and cards from a single DataStore emission. */
    val snapshot: Flow<ImageApiSettingsSnapshot> = dataStore.data.map {
        ImageApiSettingsSnapshot(readFrom(it), readPresets(it), readProfiles(it))
    }

    val generationDispatchSettings: Flow<ImageGenerationDispatchSettings> = dataStore.data.map {
        readGenerationDispatchSettings(it)
    }

    /** Infer the legacy selected preset and move the old shared key into its isolated alias. */
    suspend fun migrateCredentials(keys: ApiKeyStore) {
        dataStore.edit { prefs ->
            if (prefs[KEY_CREDENTIALS_MIGRATED] == true) return@edit
            val storedSettings = readFrom(prefs)
            val presets = readPresets(prefs)
            val activePreset = storedSettings.activePresetId
                ?.let { id -> presets.firstOrNull { it.id == id } }
                ?: if (storedSettings.activePresetId == null) {
                    presets.firstOrNull { it.matchesLegacySelection(storedSettings) }
                } else null
            val current = storedSettings.copy(activePresetId = activePreset?.id)
            writeCurrent(prefs, current)
            keys.migrateAlias(API_KEY_ALIAS, apiKeyAlias(current.provider))
            // Every legacy preset previously shared its provider's key. Copy once during
            // upgrade; newly created presets must never inherit a key just by being selected.
            presets.forEach { preset ->
                keys.copyAlias(apiKeyAlias(preset.provider), presetApiKeyAlias(preset.id))
            }
            syncActivePreset(prefs, current)
            prefs[KEY_CREDENTIALS_MIGRATED] = true
        }
    }

    suspend fun current(): ImageApiSettings = settings.first()

    suspend fun settingsForPreset(presetId: String): ImageApiSettings? =
        presets.first().firstOrNull { it.id == presetId }?.toSettings()

    suspend fun currentGenerationDispatchSettings(): ImageGenerationDispatchSettings =
        generationDispatchSettings.first().normalized()

    suspend fun updateGenerationDispatchSettings(
        transform: (ImageGenerationDispatchSettings) -> ImageGenerationDispatchSettings
    ) {
        dataStore.edit { prefs ->
            val next = transform(readGenerationDispatchSettings(prefs)).normalized()
            prefs[KEY_DISPATCH_ENABLED] = next.enabled
            prefs[KEY_DISPATCH_PRESET_IDS] = profileJson.encodeToString(
                ListSerializer(String.serializer()),
                next.presetIds.toList()
            )
            prefs[KEY_DISPATCH_CONCURRENCY] = next.maxConcurrency
            prefs[KEY_ROUTING_JSON] = profileJson.encodeToString(ImageRoutingSettings.serializer(), next.routing)
        }
    }

    suspend fun update(transform: (ImageApiSettings) -> ImageApiSettings) {
        dataStore.edit { prefs ->
            val next = transform(readFrom(prefs))
            writeCurrent(prefs, next)
            syncActivePreset(prefs, next)
        }
    }

    /** 切换服务商时自动保存当前配置并恢复目标服务商的历史设置（首次切换则填官方默认值）。 */
    suspend fun switchProvider(nextProvider: ImageApiProvider) {
        dataStore.edit { prefs ->
            val current = readFrom(prefs)
            if (nextProvider == current.provider) return@edit
            writeCurrent(prefs, current)
            val targetId = readProviderSelections(prefs)[nextProvider.name]
            val targetPreset = readPresets(prefs).firstOrNull {
                it.id == targetId && it.provider == nextProvider
            }
            if (targetPreset != null) {
                writeCurrent(prefs, targetPreset.toSettings())
                return@edit
            }
            val profiles = readProfiles(prefs)
            val targetProfile = profiles[nextProvider] ?: ImageProviderProfile(
                baseUrl = nextProvider.defaultBaseUrl(),
                model = nextProvider.defaultModel(),
                steps = DEFAULT_SAFE_STEPS,
                freeTierOnly = true
            )
            val next = current.copy(
                activePresetId = null,
                provider = nextProvider,
                baseUrl = targetProfile.baseUrl.ifBlank { nextProvider.defaultBaseUrl() },
                model = targetProfile.model.ifBlank { nextProvider.defaultModel() },
                size = targetProfile.size,
                positivePrompt = targetProfile.positivePrompt,
                negativePrompt = targetProfile.negativePrompt,
                sampler = targetProfile.sampler,
                steps = targetProfile.steps,
                scale = targetProfile.scale,
                freeTierOnly = targetProfile.freeTierOnly,
                aspectRatio = targetProfile.aspectRatio,
                resolution = targetProfile.resolution,
                workflow = targetProfile.workflow,
                promptAssistant = targetProfile.promptAssistant,
                systemPrompt = targetProfile.systemPrompt,
                userMessagePrefix = targetProfile.userMessagePrefix,
                sfwOnly = targetProfile.sfwOnly
            )
            writeCurrent(prefs, next)
        }
    }

    suspend fun saveNamedPreset(
        name: String,
        presetId: String? = null,
        settings: ImageApiSettings? = null
    ): ImageApiPreset {
        val requestedName = name.trim().ifBlank { "未命名方案" }
        var created: ImageApiPreset? = null
        dataStore.edit { prefs ->
            val current = settings ?: readFrom(prefs)
            val list = readPresets(prefs).toMutableList()
            val existingIdx = presetId?.let { id -> list.indexOfFirst { it.id == id } } ?: -1
            val id = if (existingIdx >= 0) list[existingIdx].id else presetId ?: UUID.randomUUID().toString()
            val uniqueName = uniquePresetName(requestedName, list, exceptId = id)
            val preset = ImageApiPreset(
                id = id,
                name = uniqueName,
                provider = current.provider,
                profile = current.toProfile()
            )
            if (existingIdx >= 0) list[existingIdx] = preset else list.add(0, preset)
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
            writeCurrent(prefs, current.copy(activePresetId = preset.id))
            created = preset
        }
        return created!!
    }

    suspend fun renamePreset(presetId: String, name: String): ImageApiPreset? {
        val requestedName = name.trim().ifBlank { return null }
        var renamed: ImageApiPreset? = null
        dataStore.edit { prefs ->
            val list = readPresets(prefs).toMutableList()
            val index = list.indexOfFirst { it.id == presetId }
            if (index < 0) return@edit
            val current = list[index]
            val next = current.copy(name = uniquePresetName(requestedName, list, exceptId = presetId))
            list[index] = next
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
            renamed = next
        }
        return renamed
    }

    suspend fun applyPreset(presetId: String): ImageApiPreset? {
        var applied: ImageApiPreset? = null
        dataStore.edit { prefs ->
            val preset = readPresets(prefs).firstOrNull { it.id == presetId } ?: return@edit
            val current = readFrom(prefs)
            writeCurrent(prefs, current)
            writeCurrent(prefs, preset.toSettings())
            applied = preset
        }
        return applied
    }

    suspend fun deletePreset(presetId: String) {
        dataStore.edit { prefs ->
            val current = readFrom(prefs)
            val presets = readPresets(prefs)
            val deletedIndex = presets.indexOfFirst { it.id == presetId }
            if (deletedIndex < 0) return@edit
            val list = presets.filterNot { it.id == presetId }
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
            prefs[KEY_PROVIDER_SELECTIONS] = profileJson.encodeToString(
                MapSerializer(String.serializer(), String.serializer()),
                readProviderSelections(prefs).filterValues { it != presetId }
            )
            val dispatch = readGenerationDispatchSettings(prefs)
            prefs[KEY_ROUTING_JSON] = profileJson.encodeToString(ImageRoutingSettings.serializer(), dispatch.routing.remove(presetId))
            if (presetId in dispatch.presetIds) {
                val nextDispatch = dispatch.copy(presetIds = dispatch.presetIds - presetId)
                prefs[KEY_DISPATCH_PRESET_IDS] = profileJson.encodeToString(
                    ListSerializer(String.serializer()),
                    nextDispatch.presetIds.toList()
                )
            }
            if (current.activePresetId == presetId) {
                val next = list.getOrNull(deletedIndex) ?: list.firstOrNull()
                if (next != null) {
                    writeCurrent(prefs, next.toSettings())
                } else {
                    writeCurrent(prefs, ImageApiSettings(provider = current.provider))
                }
            }
        }
    }

    private fun syncActivePreset(
        prefs: MutablePreferences,
        settings: ImageApiSettings
    ) {
        val activeId = prefs[KEY_ACTIVE_PRESET_ID] ?: return
        val list = readPresets(prefs).toMutableList()
        val index = list.indexOfFirst { it.id == activeId }
        if (index < 0) {
            prefs.remove(KEY_ACTIVE_PRESET_ID)
            return
        }
        list[index] = list[index].copy(
            provider = settings.provider,
            profile = settings.toProfile()
        )
        prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
    }

    private fun uniquePresetName(requested: String, presets: List<ImageApiPreset>, exceptId: String? = null): String {
        val occupied = presets.asSequence()
            .filterNot { it.id == exceptId }
            .map { it.name }
            .toSet()
        if (requested !in occupied) return requested
        var suffix = 2
        while ("$requested ($suffix)" in occupied) suffix++
        return "$requested ($suffix)"
    }

    private fun writeCurrent(prefs: MutablePreferences, next: ImageApiSettings) {
        writeSettings(prefs, next)
        val profiles = readProfiles(prefs).toMutableMap().apply { this[next.provider] = next.toProfile() }
        prefs[KEY_PROFILES_JSON] = profileJson.encodeToString(
            MapSerializer(String.serializer(), ImageProviderProfile.serializer()),
            profiles.mapKeys { it.key.name }
        )
        val selections = readProviderSelections(prefs).toMutableMap()
        if (next.activePresetId == null) selections.remove(next.provider.name)
        else selections[next.provider.name] = next.activePresetId
        prefs[KEY_PROVIDER_SELECTIONS] = profileJson.encodeToString(
            MapSerializer(String.serializer(), String.serializer()), selections
        )
    }

    private fun readProviderSelections(prefs: Preferences): Map<String, String> = runCatching {
        profileJson.decodeFromString(
            MapSerializer(String.serializer(), String.serializer()),
            prefs[KEY_PROVIDER_SELECTIONS] ?: "{}"
        )
    }.getOrDefault(emptyMap())

    private fun writeSettings(prefs: androidx.datastore.preferences.core.MutablePreferences, next: ImageApiSettings) {
        if (next.activePresetId == null) prefs.remove(KEY_ACTIVE_PRESET_ID)
        else prefs[KEY_ACTIVE_PRESET_ID] = next.activePresetId
        prefs[KEY_PROVIDER] = next.provider.name
        prefs[KEY_BASE_URL] = next.baseUrl
        prefs[KEY_MODEL] = next.model
        prefs[KEY_SIZE] = next.size
        prefs[KEY_POSITIVE] = next.positivePrompt
        prefs[KEY_NEGATIVE] = next.negativePrompt
        prefs[KEY_SAMPLER] = next.sampler
        prefs[KEY_STEPS] = next.steps
        prefs[KEY_SCALE] = next.scale
        prefs[KEY_FREE_TIER_ONLY] = next.freeTierOnly
        prefs[KEY_SFW_ONLY] = next.sfwOnly
        prefs[KEY_ASPECT_RATIO] = next.aspectRatio
        prefs[KEY_RESOLUTION] = next.resolution
        prefs[KEY_WORKFLOW] = next.workflow
        prefs[KEY_PROMPT_ASSISTANT] = next.promptAssistant
        prefs[KEY_SYSTEM_PROMPT] = next.systemPrompt
        prefs[KEY_USER_MESSAGE_PREFIX] = next.userMessagePrefix
    }

    private fun readFrom(prefs: Preferences): ImageApiSettings = ImageApiSettings(
        provider = prefs[KEY_PROVIDER]
            ?.let { raw -> ImageApiProvider.entries.firstOrNull { it.name == raw } }
            ?: ImageApiProvider.OPENAI_IMAGES,
        baseUrl = prefs[KEY_BASE_URL].orEmpty(),
        model = prefs[KEY_MODEL].orEmpty(),
        size = prefs[KEY_SIZE].orEmpty(),
        positivePrompt = prefs[KEY_POSITIVE].orEmpty(),
        negativePrompt = prefs[KEY_NEGATIVE].orEmpty(),
        sampler = prefs[KEY_SAMPLER].orEmpty(),
        steps = prefs[KEY_STEPS] ?: DEFAULT_SAFE_STEPS,
        scale = prefs[KEY_SCALE] ?: 5f,
        freeTierOnly = prefs[KEY_FREE_TIER_ONLY] ?: true,
        sfwOnly = prefs[KEY_SFW_ONLY] ?: false,
        aspectRatio = prefs[KEY_ASPECT_RATIO].orEmpty(),
        resolution = prefs[KEY_RESOLUTION].orEmpty(),
        workflow = prefs[KEY_WORKFLOW].orEmpty(),
        promptAssistant = prefs[KEY_PROMPT_ASSISTANT].orEmpty(),
        systemPrompt = prefs[KEY_SYSTEM_PROMPT].orEmpty(),
        userMessagePrefix = prefs[KEY_USER_MESSAGE_PREFIX].orEmpty(),
        activePresetId = prefs[KEY_ACTIVE_PRESET_ID]
    )

    private fun readProfiles(prefs: Preferences): Map<ImageApiProvider, ImageProviderProfile> {
        val raw = prefs[KEY_PROFILES_JSON].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            profileJson.decodeFromString(MapSerializer(String.serializer(), ImageProviderProfile.serializer()), raw)
                .mapNotNull { (key, value) ->
                    ImageApiProvider.entries.firstOrNull { it.name == key }?.let { it to value }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun readPresets(prefs: Preferences): List<ImageApiPreset> {
        val raw = prefs[KEY_PRESETS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            profileJson.decodeFromString(ListSerializer(ImageApiPreset.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun readGenerationDispatchSettings(prefs: Preferences): ImageGenerationDispatchSettings {
        val ids = runCatching {
            profileJson.decodeFromString(
                ListSerializer(String.serializer()),
                prefs[KEY_DISPATCH_PRESET_IDS].orEmpty()
            )
        }.getOrDefault(emptyList()).toSet()
        return ImageGenerationDispatchSettings(
            enabled = prefs[KEY_DISPATCH_ENABLED] ?: false,
            presetIds = ids,
            maxConcurrency = (prefs[KEY_DISPATCH_CONCURRENCY] ?: 2).coerceIn(2, 3),
            routing = prefs[KEY_ROUTING_JSON]?.let { raw -> runCatching {
                profileJson.decodeFromString(ImageRoutingSettings.serializer(), raw)
            }.getOrElse { ImageRoutingSettings(invalid = true) } } ?: ImageRoutingSettings()
        )
    }

    private fun ImageApiSettings.toProfile(): ImageProviderProfile = ImageProviderProfile(
        baseUrl = baseUrl,
        model = model,
        size = size,
        positivePrompt = positivePrompt,
        negativePrompt = negativePrompt,
        sampler = sampler,
        steps = steps,
        scale = scale,
        freeTierOnly = freeTierOnly,
        aspectRatio = aspectRatio,
        resolution = resolution,
        workflow = workflow,
        promptAssistant = promptAssistant,
        systemPrompt = systemPrompt,
        userMessagePrefix = userMessagePrefix,
        sfwOnly = sfwOnly
    )

    /** The old settings page highlighted presets by these five fields. */
    private fun ImageApiPreset.matchesLegacySelection(settings: ImageApiSettings): Boolean =
        provider == settings.provider &&
            profile.baseUrl == settings.baseUrl &&
            profile.model == settings.model &&
            profile.steps == settings.steps &&
            profile.freeTierOnly == settings.freeTierOnly

    private fun ImageApiPreset.toSettings(): ImageApiSettings = ImageApiSettings(
        provider = provider,
        baseUrl = profile.baseUrl,
        model = profile.model,
        size = profile.size,
        positivePrompt = profile.positivePrompt,
        negativePrompt = profile.negativePrompt,
        sampler = profile.sampler,
        steps = profile.steps,
        scale = profile.scale,
        freeTierOnly = profile.freeTierOnly,
        aspectRatio = profile.aspectRatio,
        resolution = profile.resolution,
        workflow = profile.workflow,
        promptAssistant = profile.promptAssistant,
        systemPrompt = profile.systemPrompt,
        userMessagePrefix = profile.userMessagePrefix,
        activePresetId = id,
        sfwOnly = profile.sfwOnly
    )

    companion object {
        /** 独立生图 API Key 在 EncryptedSharedPreferences 里的旧共享别名（向各服务商平滑迁移）。 */
        const val API_KEY_ALIAS = "standalone-image-api"
        const val API_KEY_PRESET_ALIAS_PREFIX = "image-preset-key-"
        const val DEFAULT_SAFE_STEPS = 23
        const val FREE_TIER_MAX_STEPS = 28
        /** NovelAI 免费档（free）总像素上限 1024x1024 = 1,048,576。 */
        const val FREE_TIER_MAX_PIXEL_AREA = 1024L * 1024L

        fun apiKeyAlias(provider: ImageApiProvider): String =
            "standalone-image-api-${provider.name.lowercase()}"

        fun presetApiKeyAlias(presetId: String): String = "$API_KEY_PRESET_ALIAS_PREFIX$presetId"

        fun suggestedPresetName(provider: ImageApiProvider, presets: List<ImageApiPreset>): String {
            val providerName = when (provider) {
                ImageApiProvider.OPENAI_IMAGES -> "OpenAI Images"
                ImageApiProvider.OPENAI_CHAT -> "OpenAI Chat"
                ImageApiProvider.NOVELAI -> "NovelAI"
                ImageApiProvider.SD_WEBUI -> "SD WebUI"
                ImageApiProvider.GEMINI -> "Gemini"
                ImageApiProvider.GROK -> "Grok"
                ImageApiProvider.COMFYUI -> "ComfyUI"
            }
            val prefix = "$providerName 方案"
            val existingNumbers = presets.asSequence()
                .filter { it.name.startsWith(prefix) }
                .mapNotNull { it.name.removePrefix(prefix).trim().toIntOrNull() }
                .toSet()
            var number = 1
            while (number in existingNumbers) number++
            return "$prefix $number"
        }

        fun pixelAreaOf(rawSize: String): Long? {
            val parts = rawSize.lowercase().split('x', '×')
            val w = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
            val h = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return null
            if (w <= 0 || h <= 0) return null
            return w.toLong() * h
        }

        /** 将超额分辨率按比例收回到 NovelAI 免费档上限（1536x1024 -> 1216x832，1024x1536 -> 832x1216）。 */
        fun clampToNovelAiFreeTier(rawSize: String): String {
            val parts = rawSize.lowercase().split('x', '×')
            val width = parts.getOrNull(0)?.trim()?.toIntOrNull()
            val height = parts.getOrNull(1)?.trim()?.toIntOrNull()
            if (width == null || height == null || width <= 0 || height <= 0) return "832x1216"
            if (width == 1536 && height == 1024) return "1216x832"
            if (width == 1024 && height == 1536) return "832x1216"
            if (width == height && width.toLong() * height > FREE_TIER_MAX_PIXEL_AREA) return "1024x1024"
            fun align(value: Int): Int = (value / 64 * 64).coerceIn(64, 1280)
            var w = align(width)
            var h = align(height)
            while (w.toLong() * h > FREE_TIER_MAX_PIXEL_AREA) {
                val factor = sqrt(FREE_TIER_MAX_PIXEL_AREA.toDouble() / (w.toLong() * h)).toFloat() * 0.99f
                val nextW = align((w * factor).toInt())
                val nextH = align((h * factor).toInt())
                if (nextW == w && nextH == h) break
                w = nextW
                h = nextH
            }
            return "${w}x$h"
        }

        private val profileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val KEY_PROVIDER = stringPreferencesKey("image_api_provider")
        private val KEY_BASE_URL = stringPreferencesKey("image_api_base_url")
        private val KEY_MODEL = stringPreferencesKey("image_api_model")
        private val KEY_SIZE = stringPreferencesKey("image_api_size")
        private val KEY_POSITIVE = stringPreferencesKey("image_api_positive")
        private val KEY_NEGATIVE = stringPreferencesKey("image_api_negative")
        private val KEY_SAMPLER = stringPreferencesKey("image_api_sampler")
        private val KEY_STEPS = intPreferencesKey("image_api_steps")
        private val KEY_SCALE = floatPreferencesKey("image_api_scale")
        private val KEY_FREE_TIER_ONLY = booleanPreferencesKey("image_api_free_tier_only")
        private val KEY_SFW_ONLY = booleanPreferencesKey("image_api_sfw_only")
        private val KEY_ASPECT_RATIO = stringPreferencesKey("image_api_aspect_ratio")
        private val KEY_RESOLUTION = stringPreferencesKey("image_api_resolution")
        private val KEY_WORKFLOW = stringPreferencesKey("image_api_workflow")
        private val KEY_PROMPT_ASSISTANT = stringPreferencesKey("image_api_prompt_assistant")
        private val KEY_SYSTEM_PROMPT = stringPreferencesKey("image_api_system_prompt")
        private val KEY_USER_MESSAGE_PREFIX = stringPreferencesKey("image_api_user_message_prefix")
        private val KEY_PROFILES_JSON = stringPreferencesKey("image_api_provider_profiles")
        private val KEY_PRESETS_JSON = stringPreferencesKey("image_api_presets")
        private val KEY_ACTIVE_PRESET_ID = stringPreferencesKey("image_api_active_preset_id")
        private val KEY_PROVIDER_SELECTIONS = stringPreferencesKey("image_api_provider_active_presets")
        private val KEY_DISPATCH_ENABLED = booleanPreferencesKey("image_api_dispatch_enabled")
        private val KEY_DISPATCH_PRESET_IDS = stringPreferencesKey("image_api_dispatch_preset_ids")
        private val KEY_DISPATCH_CONCURRENCY = intPreferencesKey("image_api_dispatch_concurrency")
        private val KEY_ROUTING_JSON = stringPreferencesKey("image_api_routing_v1")
        private val KEY_CREDENTIALS_MIGRATED = booleanPreferencesKey("image_api_preset_keys_migrated_v1")
    }
}
