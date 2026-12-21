package com.mozhi.reader.ai.client

import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import javax.inject.Inject
import javax.inject.Singleton

class UncensoredModelUnavailableException(
    message: String = "当前未配置或无审查模型已失效，请先在生图设置中绑定无审查模型"
) : IllegalStateException(message)

/**
 * Shared prompt-model resolver for illustration planning (single-shot director, direct selection,
 * built-in multi-shot and ST director). Routes NSFW requests to the user's configured uncensored
 * model and optionally retries once with that model on [AiClientException.ContentFiltered].
 */
@Singleton
class IllustrationPromptClientResolver private constructor(
    private val clients: AiClientFactory,
    private val uncensoredSettings: UncensoredPromptSettingsStore,
    private val providerDao: AiProviderDao?,
    @Suppress("UNUSED_PARAMETER") testMarker: Boolean
) {
    @Inject
    constructor(
        clients: AiClientFactory,
        uncensoredSettings: UncensoredPromptSettingsStore,
        providerDao: AiProviderDao
    ) : this(clients, uncensoredSettings, providerDao, false)

    suspend fun currentSettings(): UncensoredPromptSettings = uncensoredSettings.current()

    /** Resolves the configured uncensored chat client, or null if unconfigured or deleted from DB. */
    suspend fun resolveUncensoredClientOrNull(): ResolvedChatClient? {
        val settings = uncensoredSettings.current()
        if (!settings.isConfigured) return null
        val providerId = settings.uncensoredProviderId ?: return null
        val dao = providerDao ?: return null
        val provider = dao.getProvider(providerId) ?: return null
        val model = dao.findModel(providerId, settings.uncensoredModelName, AiModelType.CHAT)
            ?: dao.getModels(providerId).firstOrNull { it.modelName == settings.uncensoredModelName }
            ?: return null
        return clients.forModel(provider, model)
    }

    /**
     * Resolves the prompt-planning client. When [isNsfw] and [preferUncensored] are true, strictly
     * requires a valid configured uncensored model and throws [UncensoredModelUnavailableException]
     * rather than silently falling back to a censored model.
     */
    suspend fun resolvePromptClient(
        isNsfw: Boolean,
        role: ModelRole = ModelRole.IMAGE_PROMPT,
        preferUncensored: Boolean = isNsfw
    ): ResolvedChatClient {
        if (isNsfw && preferUncensored) {
            return resolveUncensoredClientOrNull()
                ?: throw UncensoredModelUnavailableException()
        }
        if (preferUncensored) {
            resolveUncensoredClientOrNull()?.let { return it }
        }
        return clients.forRole(role)
    }

    /**
     * Executes [block] with the primary prompt client; if it raises [AiClientException.ContentFiltered]
     * and auto-fallback is enabled with a distinct configured uncensored model, retries once with
     * the uncensored client.
     */
    suspend fun <T> runWithContentFilterFallback(
        isNsfw: Boolean,
        role: ModelRole = ModelRole.IMAGE_PROMPT,
        preferUncensored: Boolean = isNsfw,
        block: suspend (ResolvedChatClient) -> T
    ): T {
        val primary = resolvePromptClient(isNsfw = isNsfw, role = role, preferUncensored = preferUncensored)
        return try {
            block(primary)
        } catch (filtered: AiClientException.ContentFiltered) {
            val settings = uncensoredSettings.current()
            if (!settings.autoFallbackOnContentFilter) throw filtered
            val fallback = resolveUncensoredClientOrNull() ?: throw filtered
            val sameModel = fallback.provider.id == primary.provider.id &&
                fallback.modelName.equals(primary.modelName, ignoreCase = true)
            if (sameModel) throw filtered
            block(fallback)
        }
    }

    companion object {
        fun forTesting(
            clients: AiClientFactory,
            uncensoredSettings: UncensoredPromptSettingsStore = UncensoredPromptSettingsStore.inMemory(),
            providerDao: AiProviderDao? = null
        ): IllustrationPromptClientResolver =
            IllustrationPromptClientResolver(clients, uncensoredSettings, providerDao, true)
    }
}
