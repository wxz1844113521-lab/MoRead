package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.requiresApiKey
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Carries per-scheme concurrency & cooldown budgets down the coroutine call chain so
 * multi-scheme rotation enforces pacing per scheme without cross-scheme blocking.
 */
internal data class ImageSchemePacingContext(
    val perSchemeConcurrency: Int,
    val perSchemeCooldownMillis: Long = 0L
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ImageSchemePacingContext>
}

/**
 * Per-scheme independent concurrency + cooldown gate keyed by [ImageGenerationChannel.identity].
 * A cooldown or concurrency cap on Scheme A never blocks Scheme B or Scheme C.
 */
internal class PerSchemePacingGate(
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) }
) {
    private class SchemeLane(initialLimit: Int) {
        private class Waiter {
            val ready = CompletableDeferred<Unit>()
            var granted = false
        }

        private val guard = Mutex()
        private var limit = initialLimit.coerceIn(1, 4)
        private var active = 0
        private var lastFinishedAtMs = 0L
        private val waiters = ArrayDeque<Waiter>()

        suspend fun <T> withSlot(
            maxConcurrency: Int,
            cooldownMillis: Long,
            clock: () -> Long,
            sleeper: suspend (Long) -> Unit,
            block: suspend () -> T
        ): T {
            val safeLimit = maxConcurrency.coerceIn(1, 4)
            val waiter = Waiter()
            guard.withLock {
                limit = safeLimit
                if (active < limit) {
                    active++
                    waiter.granted = true
                    waiter.ready.complete(Unit)
                } else {
                    waiters.addLast(waiter)
                }
            }
            try {
                waiter.ready.await()
            } catch (cancelled: CancellationException) {
                guard.withLock {
                    if (!waiters.remove(waiter) && waiter.granted) {
                        active = (active - 1).coerceAtLeast(0)
                        wakeWaitersLocked()
                    }
                }
                throw cancelled
            }
            return try {
                if (cooldownMillis > 0L) {
                    val waitMs = guard.withLock {
                        if (lastFinishedAtMs <= 0L) 0L
                        else (cooldownMillis - (clock() - lastFinishedAtMs).coerceAtLeast(0L)).coerceAtLeast(0L)
                    }
                    if (waitMs > 0L) sleeper(waitMs)
                }
                block()
            } finally {
                guard.withLock {
                    lastFinishedAtMs = clock()
                    active = (active - 1).coerceAtLeast(0)
                    wakeWaitersLocked()
                }
            }
        }

        private fun wakeWaitersLocked() {
            while (active < limit && waiters.isNotEmpty()) {
                val next = waiters.removeFirst()
                next.granted = true
                active++
                next.ready.complete(Unit)
            }
        }
    }

    private val lanes = ConcurrentHashMap<String, SchemeLane>()

    suspend fun <T> withSchemeSlot(
        schemeIdentity: String,
        perSchemeConcurrency: Int,
        perSchemeCooldownMillis: Long,
        block: suspend () -> T
    ): T {
        val lane = lanes.computeIfAbsent(schemeIdentity) { SchemeLane(perSchemeConcurrency) }
        return lane.withSlot(perSchemeConcurrency, perSchemeCooldownMillis, clock, sleeper, block)
    }

    internal fun resetForTests() {
        lanes.clear()
    }
}

internal object SharedPerSchemePacingGate {
    val instance: PerSchemePacingGate = PerSchemePacingGate()
}

/**
 * Unified execution engine for:
 * 1. Cross-scheme multi-channel rotation (when [dispatch].enabled is true).
 * 2. Per-scheme independent concurrency & cooldown isolation so K compatible schemes execute in parallel.
 * 3. Per-scheme encrypted Multi-Key Pool round-robin, per-key concurrency limits,
 *    jittered cooldowns, and instant 429/401/402/403 failover (always active when pool > 1).
 *
 * When [dispatch].enabled is false, execution strictly stays on the primary scheme
 * while still protecting and rotating keys inside that scheme's own pool.
 */
internal object ImageDispatchExecutor {

    const val MAX_ROTATED_TOTAL_CONCURRENCY = 12

    /**
     * Scales total concurrency by compatible rotated schemes (`K * perSchemeConcurrency`, capped at [maxTotal])
     * when multi-scheme rotation has `K >= 2` compatible schemes.
     */
    fun resolveEffectiveTotalConcurrency(
        singleSchemeConcurrency: Int,
        compatibleSchemeCount: Int,
        maxTotal: Int = MAX_ROTATED_TOTAL_CONCURRENCY
    ): Int {
        val perScheme = singleSchemeConcurrency.coerceIn(1, 4)
        if (compatibleSchemeCount <= 1) return perScheme
        return (perScheme * compatibleSchemeCount).coerceIn(perScheme, maxTotal.coerceAtLeast(perScheme))
    }

    /** Counts how many compatible channels are currently eligible for parallel rotation (at least 1). */
    suspend fun countCompatibleRotationChannels(
        clients: AiClientFactory,
        settingsStore: ImageApiSettingsStore,
        primaryPresetId: String?,
        nsfw: Boolean = false
    ): Int {
        val dispatch = runCatching { settingsStore.currentGenerationDispatchSettings() }.getOrNull()
            ?: return 1
        if (!dispatch.enabled) return 1
        val primaryResolved = runCatching {
            if (primaryPresetId != null) clients.imageGeneration(primaryPresetId) else clients.imageGeneration()
        }.getOrNull() ?: return 1
        val requirements = ImageGenerationChannelRequirements(
            backend = primaryResolved.label,
            preferredPresetId = primaryPresetId,
            nsfw = nsfw,
            automatic = true,
            promptDialectTags = primaryResolved.client.capabilities.tags
        )
        return runCatching {
            resolveCandidateChannels(
                clients = clients,
                settingsStore = settingsStore,
                dispatch = dispatch,
                primaryPresetId = primaryPresetId,
                primaryResolved = primaryResolved,
                requirements = requirements
            ).size.coerceAtLeast(1)
        }.getOrDefault(1)
    }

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
        perSchemeCooldownMillis: Long? = null,
        pacingGate: PerSchemePacingGate = SharedPerSchemePacingGate.instance,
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

        val pacingCtx = coroutineContext[ImageSchemePacingContext]
        val perSchemeConcurrency = (pacingCtx?.perSchemeConcurrency ?: globalConcurrency).coerceIn(1, 4)
        val effectiveCooldownMs = (perSchemeCooldownMillis ?: pacingCtx?.perSchemeCooldownMillis ?: 0L).coerceAtLeast(0L)
        val useSchemeGate = candidates.size > 1 || effectiveCooldownMs > 0L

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

            suspend fun runChannel(): T {
                if (keys.isEmpty()) {
                    if (requiresKey) throw AiClientException.MissingKey(channel.name)
                    return block(channel, channel.resolved, isRotated)
                }
                val fastFail = keys.size > 1 || ordered.size > 1
                val provider = channelSettings?.provider
                    ?: com.mozhi.reader.core.media.ImageApiProvider.NOVELAI
                val baseUrl = channelSettings?.baseUrl.orEmpty()
                val model = channelSettings?.model.orEmpty()
                val poolKey = channel.identity
                return keyPoolCoordinator.executeWithKeyPool(
                    poolKey = poolKey,
                    keys = keys,
                    provider = provider,
                    baseUrl = baseUrl,
                    model = model,
                    globalConcurrency = perSchemeConcurrency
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
            }

            try {
                return if (useSchemeGate) {
                    pacingGate.withSchemeSlot(
                        schemeIdentity = channel.identity,
                        perSchemeConcurrency = perSchemeConcurrency,
                        perSchemeCooldownMillis = effectiveCooldownMs
                    ) { runChannel() }
                } else {
                    runChannel()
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

    internal fun isSchemeFailoverError(error: Throwable): Boolean = when (error) {
        is CancellationException -> false
        is AiClientException.RateLimited -> true
        is AiClientException.InvalidKey -> true
        is AiClientException.MissingKey -> true
        is AiClientException.Timeout -> true
        is AiClientException.Network -> true
        is AiClientException.Http -> error.code in setOf(401, 402, 403, 429, 500, 502, 503, 504)
        else -> false
    }
}
