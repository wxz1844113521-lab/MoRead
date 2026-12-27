package com.mozhi.reader.ai.client
import com.mozhi.reader.ai.provider.AiProviderRepository
import com.mozhi.reader.ai.provider.ModelProtocolRoute
import com.mozhi.reader.ai.provider.ProviderProtocolPolicy
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.datastore.GlobalPromptPresetStore
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.isNovelAiDialectModel
import com.mozhi.reader.core.media.requiresApiKey
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.defaultBaseUrl
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.OkHttpClient
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
/** A resolved client plus the provider's default request options. */
data class ResolvedChatClient(
    val client: ChatApiClient,
    val options: ChatOptions,
    val provider: AiProviderEntity,
    val modelName: String
)
data class ResolvedMediaClient(
    val client: OpenAiMediaClient,
    val provider: AiProviderEntity,
    val model: AiModelEntity
)
/** 生图统一出口：独立配置（OpenAI 兼容/NovelAI）或模型分配二者其一。 */
data class ResolvedImageGeneration(
    val client: ImageGenerationClient,
    val label: String,
    val billingSummary: String = "",
    val presetId: String? = null,
    val settings: ImageApiSettings? = null,
    /** Runtime-only, non-credential identity for assigned provider/model configuration. */
    val configurationIdentity: String = "",
    /** Runtime-only SHA-256 hash prefix of the active pool key; never a plaintext secret. */
    val keySlotHash: String = ""
)
@Singleton
class AiClientFactory @Inject constructor(
    private val providerDao: AiProviderDao,
    private val providerRepository: AiProviderRepository,
    private val ttsSettingsStore: TtsSettingsStore,
    private val imageApiSettingsStore: ImageApiSettingsStore,
    private val apiKeyStore: ApiKeyStore,
    private val httpClient: OkHttpClient,
    private val globalPromptPresetStore: GlobalPromptPresetStore
) {
    /** 生图经常排队数十秒；不能沿用对话请求的短读超时。 */
    private val imageHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .build()
    }
    /** Resolves the model assigned to [role] or throws a guided [AiClientException]. */
    suspend fun forRole(role: ModelRole): ResolvedChatClient {
        val (provider, model) = resolve(role)
        val resolved = forModel(provider, model)
        if (role != ModelRole.CHAT) return resolved
        val presets = globalPromptPresetStore.current().filter { it.enabled }
        return if (presets.isEmpty()) resolved else resolved.copy(
            client = GlobalPresetChatApiClient(resolved.client, presets)
        )
    }
    fun forModel(provider: AiProviderEntity, model: AiModelEntity): ResolvedChatClient {
        val apiKey = providerRepository.apiKeyFor(provider)
            ?.takeIf(String::isNotBlank)
            ?: throw AiClientException.MissingKey(provider.name)
        val mergedExtraJson = mergeExtraJson(provider.extraJson, model.extraJson)
        val route = ProviderProtocolPolicy.route(provider, model)
        val dialect = when (route) {
            is ModelProtocolRoute.Chat -> route.dialect
            is ModelProtocolRoute.Embedding -> route.dialect
            is ModelProtocolRoute.Unsupported -> throw AiClientException.Unsupported(route.reason)
            ModelProtocolRoute.Rerank -> throw AiClientException.Unsupported("重排模型请通过专用客户端调用")
            ModelProtocolRoute.Media -> throw AiClientException.Unsupported(
                "媒体模型请通过专用客户端调用"
            )
        }
        val chatEndpoint = model.endpointPath.takeIf { route is ModelProtocolRoute.Chat }.orEmpty()
        val embeddingEndpoint = model.endpointPath
            .takeIf { route is ModelProtocolRoute.Embedding }
            .orEmpty()
        val client = when (dialect) {
            ApiDialect.OPENAI -> OpenAiCompatClient(
                provider.baseUrl,
                apiKey,
                model.modelName,
                httpClient,
                chatEndpointPath = chatEndpoint,
                embeddingEndpointPath = embeddingEndpoint,
                extraJson = mergedExtraJson
            )
            ApiDialect.OPENAI_RESPONSES -> OpenAiResponsesClient(
                provider.baseUrl,
                apiKey,
                model.modelName,
                httpClient,
                responsesEndpointPath = chatEndpoint,
                embeddingEndpointPath = embeddingEndpoint,
                extraJson = mergedExtraJson
            )
            ApiDialect.CLAUDE -> ClaudeClient(
                provider.baseUrl,
                apiKey,
                model.modelName,
                httpClient,
                endpointPath = chatEndpoint
            )
            ApiDialect.GEMINI -> GeminiClient(provider.baseUrl, apiKey, model.modelName, httpClient)
        }
        return ResolvedChatClient(
            client = client,
            options = ChatOptions.fromExtraJson(mergedExtraJson),
            provider = provider,
            modelName = model.modelName
        )
    }
    /** OpenAI-compatible TTS / image client；独立 TTS 配置存在时优先于模型分配。 */
    suspend fun mediaForRole(role: ModelRole): ResolvedMediaClient {
        require(role == ModelRole.TTS || role == ModelRole.IMAGE) { "仅支持 TTS 或 IMAGE 角色" }
        if (role == ModelRole.TTS) {
            standaloneTtsClient(ttsSettingsStore.current())?.let { return it }
        }
        val (provider, model) = resolve(role)
        when (val route = ProviderProtocolPolicy.route(provider, model)) {
            ModelProtocolRoute.Media -> Unit
            is ModelProtocolRoute.Unsupported -> throw AiClientException.Unsupported(route.reason)
            else -> throw AiClientException.Unsupported("模型能力不是媒体类型")
        }
        val apiKey = providerRepository.apiKeyFor(provider)
            ?.takeIf(String::isNotBlank)
            ?: throw AiClientException.MissingKey(provider.name)
        return ResolvedMediaClient(
            client = OpenAiMediaClient(
                provider,
                model,
                apiKey,
                if (role == ModelRole.IMAGE) imageHttpClient else httpClient
            ),
            provider = provider,
            model = model
        )
    }
    /** No fallback to a chat model: reranking is enabled only by an explicit assignment. */
    suspend fun rerankerOrNull(): RerankApiClient? {
        if (providerDao.getAssignment(ModelRole.RERANK)?.modelId == null) return null
        val (provider, model) = resolve(ModelRole.RERANK)
        when (val route = ProviderProtocolPolicy.route(provider, model)) {
            ModelProtocolRoute.Rerank -> Unit
            is ModelProtocolRoute.Unsupported -> throw AiClientException.Unsupported(route.reason)
            else -> throw AiClientException.Unsupported("模型能力不是重排类型")
        }
        val key = providerRepository.apiKeyFor(provider)?.takeIf(String::isNotBlank)
            ?: throw AiClientException.MissingKey(provider.name)
        return RerankApiClient(provider.baseUrl, key, model.modelName, httpClient,
            model.endpointPath, mergeExtraJson(provider.extraJson, model.extraJson))
    }
    /** 生图出口：独立生图配置优先（含 NovelAI），否则回落到「模型分配」的生图模型。 */
    suspend fun imageGeneration(): ResolvedImageGeneration {
        imageApiSettingsStore.migrateCredentials(apiKeyStore)
        val config = imageApiSettingsStore.current()
        return imageGeneration(config)
    }

    /** 用不可变方案快照解析渠道；多张分发时每个槽位只读取一次，避免切换设置造成串线。 */
    suspend fun imageGeneration(presetId: String): ResolvedImageGeneration {
        imageApiSettingsStore.migrateCredentials(apiKeyStore)
        val config = imageApiSettingsStore.settingsForPreset(presetId)
            ?: throw AiClientException.NotConfigured("生图方案")
        return imageGeneration(config)
    }

    fun keyPoolStore() = com.mozhi.reader.core.security.ImageApiKeyPoolStore(apiKeyStore)
    suspend fun resolveKeyPool(presetId: String?): List<String> =
        resolvePresetKeyPool(imageApiSettingsStore, apiKeyStore, presetId)
    suspend fun imageGenerationWithKey(
        presetId: String?, apiKeyOverride: String, keySlotHash: String, fastFailOnRateLimit: Boolean,
        request: com.mozhi.reader.ai.novel.GenerationRequestSnapshot? = null,
        fallbackResolved: ResolvedImageGeneration? = null
    ): ResolvedImageGeneration = buildImageGenerationWithKey(
        imageApiSettingsStore, apiKeyStore, presetId, apiKeyOverride, keySlotHash, fastFailOnRateLimit,
        request, fallbackResolved,
        { cfg, key, exact, ff -> standaloneImageGeneration(cfg, key, exactPrompts = exact, fastFailOnRateLimit = ff, pixivSettings = if (cfg.provider == ImageApiProvider.PIXIV) imageApiSettingsStore.currentPixivCompanionSettings() else null) },
        { cfg, exact -> imageGenerationFromAssignedModel(cfg, exactPrompts = exact) }
    )
    /** The caller has already verified the saved configuration hash. Keys remain in encrypted storage. */
    suspend fun imageGenerationForRequest(presetId: String?, request: com.mozhi.reader.ai.novel.GenerationRequestSnapshot): ResolvedImageGeneration {
        imageApiSettingsStore.migrateCredentials(apiKeyStore)
        val original = if (presetId == null) imageApiSettingsStore.current() else
            imageApiSettingsStore.settingsForPreset(presetId) ?: throw AiClientException.NotConfigured("Image preset")
        val config = original.copy(positivePrompt = "", negativePrompt = "", userMessagePrefix = "", systemPrompt = "",
            size = request.recipe.size.orEmpty(), steps = request.steps, sampler = request.sampler, scale = request.scale,
            aspectRatio = request.aspectRatio, resolution = request.resolution)
        if (!config.configured) return imageGenerationFromAssignedModel(config, exactPrompts = true)
        val key = keyPoolStore().loadKeys(config.apiKeyAlias).firstOrNull().orEmpty()
        if (config.provider.requiresApiKey() && key.isBlank()) throw AiClientException.MissingKey("Image preset")
        return standaloneImageGeneration(config, key, exactPrompts = true, pixivSettings = if (config.provider == ImageApiProvider.PIXIV) imageApiSettingsStore.currentPixivCompanionSettings() else null)
    }

    private suspend fun imageGeneration(config: ImageApiSettings, includeLegacyFixedPrompts: Boolean = false): ResolvedImageGeneration {
        if (config.configured) {
            if (config.provider == ImageApiProvider.COMFYUI) throw AiClientException.Unsupported("ComfyUI 生图当前暂未支持；请改用 OpenAI 兼容、NovelAI、SD-WebUI、Gemini、Grok 或 Pixiv")
            val savedKey = keyPoolStore().loadKeys(config.apiKeyAlias).firstOrNull()
            val apiKey = if (config.provider.requiresApiKey()) savedKey?.takeIf(String::isNotBlank) ?: throw AiClientException.MissingKey("生图 API") else savedKey.orEmpty()
            val pixivCfg = if (config.provider == ImageApiProvider.PIXIV) imageApiSettingsStore.currentPixivCompanionSettings() else null
            return standaloneImageGeneration(config, apiKey, includeLegacyFixedPrompts = includeLegacyFixedPrompts, pixivSettings = pixivCfg)
        }
        if (config.activePresetId != null) throw AiClientException.NotConfigured("生图方案")
        return imageGenerationFromAssignedModel(config, includeLegacyFixedPrompts = includeLegacyFixedPrompts)
    }

    private suspend fun imageGenerationFromAssignedModel(config: ImageApiSettings, exactPrompts: Boolean = false,
        includeLegacyFixedPrompts: Boolean = false): ResolvedImageGeneration {
        val resolved = mediaForRole(ModelRole.IMAGE)
        val identity = listOf(resolved.provider.id, resolved.provider.baseUrl, resolved.provider.adapter,
            resolved.provider.apiFormat, resolved.provider.extraJson, resolved.model.id,
            resolved.model.modelName, resolved.model.endpointPath, resolved.model.extraJson).joinToString("|")
        val effective = config.copy(baseUrl = resolved.provider.baseUrl, model = resolved.model.modelName,
            provider = if (isNovelAiDialectModel(resolved.model.modelName)) ImageApiProvider.NOVELAI
                else if (resolved.model.endpointPath.contains("chat/completion", true)) ImageApiProvider.OPENAI_CHAT else ImageApiProvider.OPENAI_IMAGES)
        if (isNovelAiDialectModel(resolved.model.modelName)) {
            val key = providerRepository.apiKeyFor(resolved.provider)?.takeIf(String::isNotBlank)
                ?: throw AiClientException.MissingKey(resolved.provider.name)
            return standaloneImageGeneration(effective, key, exactPrompts, includeLegacyFixedPrompts).copy(configurationIdentity = identity)
        }
        val apiKey = providerRepository.apiKeyFor(resolved.provider)?.takeIf(String::isNotBlank)
            ?: throw AiClientException.MissingKey(resolved.provider.name)
        val client = OpenAiMediaClient(resolved.provider, resolved.model, apiKey, imageHttpClient,
            systemPrompt = effective.systemPrompt.takeIf { includeLegacyFixedPrompts && !exactPrompts }.orEmpty(),
            userMessagePrefix = effective.userMessagePrefix.takeIf { includeLegacyFixedPrompts }.orEmpty())
        return ResolvedImageGeneration(client = client, label = resolved.model.modelName,
            settings = effective, configurationIdentity = identity)
    }

    private fun standaloneImageGeneration(
        config: com.mozhi.reader.core.media.ImageApiSettings,
        apiKey: String,
        exactPrompts: Boolean = false,
        includeLegacyFixedPrompts: Boolean = false,
        fastFailOnRateLimit: Boolean = false,
        pixivSettings: com.mozhi.reader.core.media.PixivCompanionSettings? = null
    ): ResolvedImageGeneration {
        if (config.provider == ImageApiProvider.PIXIV) return PixivImageClient.resolveForFactory(config, apiKey, pixivSettings ?: com.mozhi.reader.core.media.PixivCompanionSettings(), imageHttpClient)
        if (config.provider == ImageApiProvider.COMFYUI) throw AiClientException.Unsupported("ComfyUI 生图当前暂未支持；请改用 OpenAI 兼容、NovelAI、SD-WebUI、Gemini、Grok 或 Pixiv")
        if (config.provider == ImageApiProvider.NOVELAI ||
            isNovelAiDialectModel(config.model)) {
            return ResolvedImageGeneration(
                client = NovelAiImageClient(
                    baseUrl = config.baseUrl,
                    apiKey = apiKey,
                    model = config.model,
                    defaultSize = config.effectiveSizeFor(config.effectiveSize).ifBlank { "832x1216" },
                    positivePrompt = config.positivePrompt.takeIf { includeLegacyFixedPrompts && !exactPrompts }.orEmpty(),
                    userMessagePrefix = config.userMessagePrefix.takeIf { includeLegacyFixedPrompts && !exactPrompts }.orEmpty(),
                    exactPrompts = exactPrompts || !includeLegacyFixedPrompts,
                    negativePrompt = config.negativePrompt.takeIf { includeLegacyFixedPrompts && !exactPrompts }.orEmpty(),
                    sampler = config.sampler,
                    steps = config.effectiveSteps(),
                    scale = config.scale,
                    httpClient = imageHttpClient,
                    maxPixelArea = if (config.freeTierOnly) NovelAiImageClient.FREE_TIER_MAX_PIXEL_AREA else NovelAiImageClient.MAX_PIXEL_AREA,
                    nativeProtocol = config.novelAiNativeProtocol, freeTierOnly = config.freeTierOnly,
                    fastFailOnRateLimit = fastFailOnRateLimit
                ),
                label = "NovelAI ${config.model}",
                billingSummary = config.billingSummary(),
                presetId = config.activePresetId,
                settings = config
            )
        }
        if (config.provider == ImageApiProvider.SD_WEBUI) {
            return ResolvedImageGeneration(
                client = SdWebUiImageClient(
                    baseUrl = config.baseUrl,
                    apiKey = apiKey,
                    model = config.model,
                    defaultSize = config.effectiveSize.ifBlank { "832x1216" },
                    negativePrompt = if (exactPrompts || !includeLegacyFixedPrompts) "" else config.negativePrompt,
                    sampler = config.sampler,
                    steps = config.steps,
                    scale = config.scale,
                    httpClient = imageHttpClient
                ),
                label = "SD-WebUI ${config.model.ifBlank { "默认模型" }}",
                billingSummary = config.billingSummary(),
                presetId = config.activePresetId,
                settings = config
            )
        }
        if (config.provider == ImageApiProvider.GEMINI) {
            return ResolvedImageGeneration(
                client = GeminiImageClient(
                    baseUrl = config.baseUrl,
                    apiKey = apiKey,
                    model = config.model,
                    aspectRatio = config.aspectRatio,
                    imageSize = config.resolution,
                    httpClient = imageHttpClient
                ),
                label = "Gemini ${config.model}",
                presetId = config.activePresetId,
                settings = config
            )
        }
        if (config.provider == ImageApiProvider.GROK) {
            return ResolvedImageGeneration(
                client = GrokImageClient(
                    baseUrl = config.baseUrl,
                    apiKey = apiKey,
                    model = config.model,
                    aspectRatio = config.aspectRatio,
                    resolution = config.resolution,
                    httpClient = imageHttpClient
                ),
                label = "Grok ${config.model}",
                presetId = config.activePresetId,
                settings = config
            )
        }
        val useChat = config.provider == ImageApiProvider.OPENAI_CHAT
        val provider = AiProviderEntity(
            id = STANDALONE_ENTITY_ID,
            name = "生图 API",
            baseUrl = config.baseUrl,
            apiKeyAlias = config.apiKeyAlias,
            type = AiProviderType.IMAGE,
            apiFormat = "OPENAI",
            adapter = AiProviderAdapter.CUSTOM,
            createdAt = 0
        )
        val model = AiModelEntity(
            id = STANDALONE_ENTITY_ID,
            providerId = STANDALONE_ENTITY_ID,
            modelName = config.model,
            type = AiModelType.IMAGE,
            endpointPath = if (useChat) "/chat/completions" else "/images/generations",
            extraJson = if (useChat) {
                "{}"
            } else {
                buildJsonObject {
                    put("body", buildJsonObject {
                        config.effectiveSize.takeIf(String::isNotBlank)
                            ?.let { put("size", JsonPrimitive(it)) }
                    })
                }.toString()
            },
            createdAt = 0
        )
        return ResolvedImageGeneration(
            client = OpenAiMediaClient(provider, model, apiKey, imageHttpClient,
                systemPrompt = config.systemPrompt.takeIf { includeLegacyFixedPrompts && !exactPrompts }.orEmpty(),
                userMessagePrefix = config.userMessagePrefix.takeIf { includeLegacyFixedPrompts && !exactPrompts }.orEmpty()),
            label = config.model,
            billingSummary = config.billingSummary(),
            presetId = config.activePresetId,
            settings = config
        )
    }

    /** 「语音朗读」二级页里的独立 TTS API；Base URL + 模型齐了才算配置生效。 */
    private suspend fun standaloneTtsClient(settings: TtsSettings): ResolvedMediaClient? {
        if (!settings.aiApiConfigured) return null
        val apiKey = apiKeyStore.migrateAlias(TtsSettingsStore.API_KEY_ALIAS, TtsSettingsStore.apiKeyAlias(settings.aiProvider))
            ?.takeIf(String::isNotBlank)
            ?: throw AiClientException.MissingKey("语音朗读 API")
        val isGmiCloud = settings.aiIsGmiCloud
        val isMiniMax = settings.aiIsMiniMax
        val provider = AiProviderEntity(
            id = STANDALONE_ENTITY_ID,
            name = "语音朗读 API",
            baseUrl = settings.aiBaseUrl,
            apiKeyAlias = TtsSettingsStore.apiKeyAlias(settings.aiProvider),
            type = AiProviderType.TTS,
            apiFormat = if (settings.aiIsGemini) "GEMINI" else "OPENAI",
            adapter = when {
                settings.aiIsGemini -> AiProviderAdapter.GEMINI
                isMiniMax -> AiProviderAdapter.MINIMAX
                else -> AiProviderAdapter.CUSTOM
            },
            createdAt = 0
        )
        val model = AiModelEntity(
            id = STANDALONE_ENTITY_ID,
            providerId = STANDALONE_ENTITY_ID,
            modelName = settings.aiModel,
            type = AiModelType.TTS,
            endpointPath = when {
                settings.aiIsGemini -> "/interactions"
                settings.aiIsMimo -> "/chat/completions"
                settings.aiIsFish -> "/tts"
                settings.aiIsElevenLabs -> "/text-to-speech"
                isGmiCloud -> "/api/v1/ie/requestqueue/apikey/requests"
                isMiniMax -> "/t2a_v2"
                else -> "/audio/speech"
            },
            extraJson = if (settings.aiIsElevenLabs) {
                buildJsonObject {
                    put("body", buildJsonObject {
                        if (settings.aiVoiceId.isNotBlank()) put("voice_id", JsonPrimitive(settings.aiVoiceId))
                        if (settings.aiSupportsSpeed) put("voice_settings", buildJsonObject {
                            put("speed", JsonPrimitive(settings.aiSpeed.coerceIn(settings.aiSpeedRange)))
                        })
                    })
                }.toString()
            } else settings.aiGroupId.takeIf { isMiniMax && it.isNotBlank() }
                ?.let { """{"body":{"group_id":"$it"}}""" }
                ?: "{}",
            createdAt = 0
        )
        return ResolvedMediaClient(
            client = OpenAiMediaClient(provider, model, apiKey, httpClient, settings.aiProvider),
            provider = provider,
            model = model
        )
    }

    suspend fun geminiTtsVoices(): List<com.mozhi.reader.core.database.entity.TtsVoiceEntity> {
        return geminiVoiceDesigner().listVoices()
    }

    /** Fish 音色库：音色 ID 即模型 `_id`，导入后可直接作为 `reference_id` 合成。 */
    internal suspend fun fishVoiceCatalog(): FishVoiceCatalogClient {
        val current = ttsSettingsStore.current()
        apiKeyStore.migrateAlias(TtsSettingsStore.API_KEY_ALIAS, TtsSettingsStore.apiKeyAlias(current.aiProvider))
        val fish = ttsSettingsStore.forProvider(TtsApiProvider.FISH_AUDIO)
        val baseUrl = fish.aiBaseUrl.ifBlank { TtsApiProvider.FISH_AUDIO.defaultBaseUrl() }
        val key = apiKeyStore.get(TtsSettingsStore.apiKeyAlias(TtsApiProvider.FISH_AUDIO))
            ?.takeIf(String::isNotBlank)
            ?: throw AiClientException.MissingKey("Fish 语音")
        return FishVoiceCatalogClient(baseUrl, key, httpClient)
    }

    suspend fun geminiVoiceDesigner(): GeminiTtsClient {
        val current = ttsSettingsStore.current()
        // Claim a legacy key for the active provider before reading a different saved profile.
        apiKeyStore.migrateAlias(TtsSettingsStore.API_KEY_ALIAS, TtsSettingsStore.apiKeyAlias(current.aiProvider))
        val gemini = ttsSettingsStore.forProvider(TtsApiProvider.GEMINI)
        val resolved = if (!apiKeyStore.get(TtsSettingsStore.apiKeyAlias(TtsApiProvider.GEMINI)).isNullOrBlank()) {
            standaloneTtsClient(gemini) ?: throw AiClientException.NotConfigured("Gemini 语音服务")
        } else mediaForRole(ModelRole.TTS)
        require(resolved.provider.adapter == AiProviderAdapter.GEMINI ||
            (resolved.provider.adapter == AiProviderAdapter.CUSTOM && ApiDialect.fromWire(resolved.provider.apiFormat) == ApiDialect.GEMINI)) {
            "请先在语音朗读中配置 Gemini 服务"
        }
        val key = apiKeyStore.get(resolved.provider.apiKeyAlias)
            ?: throw AiClientException.MissingKey("Gemini TTS")
        return GeminiTtsClient(resolved.provider, resolved.model, key, httpClient)
    }

    private suspend fun resolve(role: ModelRole): Pair<AiProviderEntity, AiModelEntity> {
        val modelId = providerDao.getAssignment(role)?.modelId
            ?: (if (role == ModelRole.ST_MULTI_DIRECTOR) providerDao.getAssignment(ModelRole.IMAGE_PROMPT)?.modelId else null)
            ?: (if (role == ModelRole.PROACTIVE_ANNOTATION) providerDao.getAssignment(ModelRole.CHEAP)?.modelId else null)
            ?: (if (role == ModelRole.IMAGE_PROMPT || role == ModelRole.ST_MULTI_DIRECTOR) providerDao.getAssignment(ModelRole.CHEAP)?.modelId else null)
            ?: (if (role == ModelRole.IMAGE_PROMPT || role == ModelRole.ST_MULTI_DIRECTOR) providerDao.getAssignment(ModelRole.CHAT)?.modelId else null)
            ?: (if (role == ModelRole.TRANSLATION) providerDao.getAssignment(ModelRole.CHAT)?.modelId else null)
            ?: throw AiClientException.NotConfigured(role.displayRoleLabel())
        val model = providerDao.getModel(modelId)
            ?: throw AiClientException.NotConfigured(role.displayRoleLabel())
        if (model.type != role.requiredModelType()) {
            throw AiClientException.NotConfigured(role.displayRoleLabel())
        }
        val provider = providerDao.getProvider(model.providerId)
            ?: throw AiClientException.NotConfigured(role.displayRoleLabel())
        return provider to model
    }

    private companion object {
        /** 独立配置合成的临时实体 ID；不落库，仅用于语音缓存 key 与错误提示。 */
        const val STANDALONE_ENTITY_ID = -1L
    }
}
