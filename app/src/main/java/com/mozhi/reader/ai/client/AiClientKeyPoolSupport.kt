package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore

/**
 * Clean extension support for multi-key encrypted pools on [AiClientFactory],
 * keeping `AiClientFactory.kt` strictly under the repository line-count governance baseline.
 */
internal suspend fun resolvePresetKeyPool(
    settingsStore: ImageApiSettingsStore,
    apiKeyStore: ApiKeyStore,
    presetId: String?
): List<String> {
    settingsStore.migrateCredentials(apiKeyStore)
    val config = if (presetId == null) settingsStore.current()
    else settingsStore.settingsForPreset(presetId) ?: return emptyList()
    return if (!config.configured) emptyList() else ImageApiKeyPoolStore(apiKeyStore).loadKeys(config.apiKeyAlias)
}

internal suspend fun buildImageGenerationWithKey(
    settingsStore: ImageApiSettingsStore,
    apiKeyStore: ApiKeyStore,
    presetId: String?,
    apiKeyOverride: String,
    keySlotHash: String,
    fastFailOnRateLimit: Boolean,
    request: GenerationRequestSnapshot?,
    fallbackResolved: ResolvedImageGeneration?,
    buildStandalone: suspend (ImageApiSettings, String, Boolean, Boolean) -> ResolvedImageGeneration,
    buildAssigned: suspend (ImageApiSettings, Boolean) -> ResolvedImageGeneration
): ResolvedImageGeneration {
    settingsStore.migrateCredentials(apiKeyStore)
    val original = fallbackResolved?.settings
        ?: if (presetId == null) settingsStore.current()
        else settingsStore.settingsForPreset(presetId) ?: throw AiClientException.NotConfigured("Image preset")
    val config = if (request == null) original else original.copy(
        positivePrompt = "", negativePrompt = "", userMessagePrefix = "", systemPrompt = "",
        size = request.recipe.size.orEmpty(), steps = request.steps, sampler = request.sampler,
        scale = request.scale, aspectRatio = request.aspectRatio, resolution = request.resolution
    )
    if (!config.configured) return fallbackResolved ?: buildAssigned(config, request != null)
    return buildStandalone(config, apiKeyOverride, request != null, fastFailOnRateLimit).copy(
        settings = original,
        configurationIdentity = fallbackResolved?.configurationIdentity.orEmpty(),
        keySlotHash = keySlotHash
    )
}

internal fun com.mozhi.reader.core.database.entity.ModelRole.requiredModelType(): com.mozhi.reader.core.database.entity.AiModelType = when (this) {
    com.mozhi.reader.core.database.entity.ModelRole.CHAT,
    com.mozhi.reader.core.database.entity.ModelRole.TRANSLATION,
    com.mozhi.reader.core.database.entity.ModelRole.IMAGE_PROMPT,
    com.mozhi.reader.core.database.entity.ModelRole.ST_MULTI_DIRECTOR,
    com.mozhi.reader.core.database.entity.ModelRole.CHEAP,
    com.mozhi.reader.core.database.entity.ModelRole.SUGGESTION,
    com.mozhi.reader.core.database.entity.ModelRole.PROACTIVE_ANNOTATION -> com.mozhi.reader.core.database.entity.AiModelType.CHAT
    com.mozhi.reader.core.database.entity.ModelRole.EMBEDDING -> com.mozhi.reader.core.database.entity.AiModelType.EMBEDDING
    com.mozhi.reader.core.database.entity.ModelRole.RERANK -> com.mozhi.reader.core.database.entity.AiModelType.RERANK
    com.mozhi.reader.core.database.entity.ModelRole.TTS -> com.mozhi.reader.core.database.entity.AiModelType.TTS
    com.mozhi.reader.core.database.entity.ModelRole.IMAGE -> com.mozhi.reader.core.database.entity.AiModelType.IMAGE
}

internal fun com.mozhi.reader.core.database.entity.ModelRole.displayRoleLabel(): String = when (this) {
    com.mozhi.reader.core.database.entity.ModelRole.CHAT -> "对话模型"
    com.mozhi.reader.core.database.entity.ModelRole.TRANSLATION -> "阅读翻译模型（或主对话模型）"
    com.mozhi.reader.core.database.entity.ModelRole.IMAGE_PROMPT -> "生图提示词模型（或 cheap / 主对话模型）"
    com.mozhi.reader.core.database.entity.ModelRole.ST_MULTI_DIRECTOR -> "整章多图导演模型（或生图提示词 / cheap / 主对话模型）"
    com.mozhi.reader.core.database.entity.ModelRole.CHEAP -> "廉价批量模型"
    com.mozhi.reader.core.database.entity.ModelRole.SUGGESTION -> "建议回复模型"
    com.mozhi.reader.core.database.entity.ModelRole.PROACTIVE_ANNOTATION -> "主动段评模型（或批量任务 cheap 模型）"
    com.mozhi.reader.core.database.entity.ModelRole.EMBEDDING -> "Embedding 模型"
    com.mozhi.reader.core.database.entity.ModelRole.RERANK -> "重排模型"
    com.mozhi.reader.core.database.entity.ModelRole.TTS -> "TTS 模型"
    com.mozhi.reader.core.database.entity.ModelRole.IMAGE -> "生图模型"
}
