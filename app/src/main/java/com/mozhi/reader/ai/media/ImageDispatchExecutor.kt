package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.requiresApiKey
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

/**
 * Unified execution engine for:
 * 1. Cross-scheme multi-channel rotation (when [dispatch].enabled is true).
 * 2. Per-scheme encrypted Multi-Key Pool round-robin, per-key concurrency limits,
 *    jittered cooldowns, and instant 429/401/402/403 failover (always active when pool > 1).
 *
 * When [dispatch].enabled is false, execution strictly stays on the primary scheme
 * while still protecting and rotating keys inside that scheme's own pool.
 */
internal object ImageDispatchExecutor {

    suspend fun resolveCandidateChannels(
        clients: AiClientFactory,
        settingsStore: ImageApiSettingsStore,
        dispatch: ImageGenerationDispatchSettings,
        primaryPresetId: String?,
        primaryResolved: ResolvedImageGeneration,
        requirements: ImageGenerationChannelRequirements
    ): List<ImageGenerationChannel> {
        val primaryChannel = ImageGenerationChannel(
            name = primaryResolved.label,
            presetId = primaryPresetId,
            resolved = primaryResolved
        )
        if (!dispatch.enabled) return listOf(primaryChannel)

        val resolvedCandidates = ImageGenerationChannelResolver(clients, settingsStore).resolve(
            dispatch = dispatch,
            requirements = requirements.copy(
                automatic = true,
                preferredPresetId = primaryPresetId
            )
        )
        if (resolvedCandidates.isEmpty()) {
            // Fall back to primary only if it is permitted for NSFW safety.
            val primarySettings = primaryResolved.settings
            val sfwBlocked = requirements.nsfw && primarySettings?.sfwOnly == true
            return if (sfwBlocked) emptyList() else listOf(primaryChannel)
        }
        return resolvedCandidates
    }

    suspend fun <T> executeAcrossSchemePool(
        clients: AiClientFactory,
        settingsStore: ImageApiSettingsStore,
        dispatch: ImageGenerationDispatchSettings,
        primaryPresetId: String?,
        primaryResolved: ResolvedImageGeneration,
        requirements: ImageGenerationChannelRequirements,
        globalConcurrency: Int,
        requestSnapshot: GenerationRequestSnapshot? = null,
        rotation: ImageChannelRotation = SharedImageChannelRotation.instance,
        keyPoolCoordinator: ImageKeyPoolCoordinator = SharedImageKeyPoolCoordinator.instance,
        block: suspend (channel: ImageGenerationChannel, keyResolved: ResolvedImageGeneration, isRotatedScheme: Boolean) -> T
    ): T {
        val candidates = resolveCandidateChannels(
            clients = clients,
            settingsStore = settingsStore,
            dispatch = dispatch,
            primaryPresetId = primaryPresetId,
            primaryResolved = primaryResolved,
            requirements = requirements
        )
        check(candidates.isNotEmpty()) { "没有兼容的可用生图方案（NSFW 请求已跳过仅限 SFW 方案）" }

        val startSlot = if (candidates.size > 1) rotation.nextSlot(candidates) else 0
        val ordered = (candidates.indices).map { offset ->
            candidates[(startSlot + offset) % candidates.size]
        }

        var lastError: Throwable? = null
        for (channel in ordered) {
            val isRotated = channel.presetId != primaryPresetId
            val channelSettings = channel.resolved.settings
            val keys = runCatching {
                clients.resolveKeyPool(channel.presetId)
            }.getOrDefault(emptyList())
            val requiresKey = channelSettings?.provider?.requiresApiKey() ?: true

            if (keys.isEmpty()) {
                if (requiresKey) {
                    val missing = AiClientException.MissingKey(channel.name)
                    if (ordered.size == 1) throw missing
                    lastError = missing
                    continue
                }
                try {
                    return block(channel, channel.resolved, isRotated)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    if (ordered.size > 1 && isSchemeFailoverError(error)) {
                        lastError = error
                        continue
                    }
                    throw error
                }
            }

            val fastFail = keys.size > 1 || ordered.size > 1
            val provider = channelSettings?.provider
                ?: com.mozhi.reader.core.media.ImageApiProvider.NOVELAI
            val baseUrl = channelSettings?.baseUrl.orEmpty()
            val model = channelSettings?.model.orEmpty()
            val poolKey = channel.identity

            try {
                return keyPoolCoordinator.executeWithKeyPool(
                    poolKey = poolKey,
                    keys = keys,
                    provider = provider,
                    baseUrl = baseUrl,
                    model = model,
                    globalConcurrency = globalConcurrency
                ) { apiKey, keyHash, _, _ ->
                    val keyResolved = clients.imageGenerationWithKey(
                        presetId = channel.presetId,
                        apiKeyOverride = apiKey,
                        keySlotHash = keyHash,
                        fastFailOnRateLimit = fastFail,
                        request = requestSnapshot,
                        fallbackResolved = channel.resolved
                    )
                    block(channel, keyResolved, isRotated)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (ordered.size > 1 && isSchemeFailoverError(error)) {
                    lastError = error
                    continue
                }
                throw error
            }
        }
        throw lastError ?: AiClientException.RateLimited()
    }

    /** Executes an image send through the key pool unless the current coroutine already holds a lease. */
    suspend fun <T> executeSend(
        clients: AiClientFactory,
        settingsStore: ImageApiSettingsStore,
        dispatch: ImageGenerationDispatchSettings,
        resolvedClient: ResolvedImageGeneration?,
        primaryPresetId: String?,
        primaryResolved: ResolvedImageGeneration,
        requirements: ImageGenerationChannelRequirements,
        globalConcurrency: Int,
        shouldRotateAtSend: Boolean,
        rotation: ImageChannelRotation,
        block: suspend (ResolvedImageGeneration) -> T
    ): T {
        val hasLease = coroutineContext[ActiveKeyPoolLease] != null
        if (resolvedClient != null && hasLease) return block(resolvedClient)
        if (resolvedClient != null) {
            val poolKeys = runCatching { clients.resolveKeyPool(primaryResolved.presetId) }.getOrDefault(emptyList())
            if (poolKeys.isEmpty()) return block(resolvedClient)
        }
        val allowRotate = resolvedClient == null && shouldRotateAtSend
        return executeAcrossSchemePool(
            clients = clients,
            settingsStore = settingsStore,
            dispatch = dispatch.copy(enabled = allowRotate),
            primaryPresetId = if (allowRotate) primaryPresetId else primaryResolved.presetId,
            primaryResolved = primaryResolved,
            requirements = requirements.copy(backend = if (allowRotate) "" else primaryResolved.label),
            globalConcurrency = globalConcurrency,
            rotation = rotation
        ) { _, keyResolved, _ -> block(keyResolved) }
    }

    internal fun isSchemeFailoverError(error: Throwable): Boolean {
        val chain = generateSequence(error) { it.cause }.take(6).toList()
        if (chain.any {
                it is CancellationException ||
                    it is AiClientException.Timeout ||
                    it is SocketTimeoutException ||
                    it is TimeoutException ||
                    it is TimeoutCancellationException
            }) return false
        return when (error) {
            is AiClientException.RateLimited -> true
            is AiClientException.InvalidKey -> true
            is AiClientException.MissingKey -> true
            is AiClientException.Network -> true
            is AiClientException.Http -> error.code in setOf(401, 402, 403, 429, 500, 502, 503)
            else -> false
        }
    }
}
