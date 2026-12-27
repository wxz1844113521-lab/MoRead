package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.isNovelAiDialectModel
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class KeyHealthState {
    READY,
    COOLDOWN,
    TRIPPED
}

data class KeyHealthSnapshot(
    val keyHash: String,
    val maskedKey: String,
    val state: KeyHealthState,
    val remainingCooldownSeconds: Int = 0,
    val tripCode: Int? = null
)

/** Process-wide shared coordinator so all image entry points obey the same per-key anti-ban state. */
internal object SharedImageKeyPoolCoordinator {
    val instance: ImageKeyPoolCoordinator = ImageKeyPoolCoordinator()
}

/**
 * Per-key anti-ban scheduler & failover coordinator:
 * - Strict round-robin selection across un-tripped keys (keyed by SHA-256 hash, never plaintext).
 * - NovelAI keys strictly capped at concurrency = 1 per `(provider, normalizedBaseUrl, keyHash)`.
 * - NovelAI key reuse enforces a `1500ms..3000ms` jittered cooldown after the previous request finished.
 * - HTTP 429 puts the offending key on cooldown (respecting Retry-After, defaulting to 60s) and fails over immediately.
 * - HTTP 401/402/403 trips the offending key for a recoverable cooldown window (`tripCooldownMs`, default 5 min)
 *   and fails over immediately; when every key is tripped, the oldest-tripped key is probed so the pool never deadlocks.
 */
class ImageKeyPoolCoordinator(
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val jitterMillis: () -> Long = {
        Random.nextLong(NOVELAI_COOLDOWN_MIN_MS, NOVELAI_COOLDOWN_MAX_MS + 1L)
    },
    private val tripCooldownMs: Long = DEFAULT_TRIP_COOLDOWN_MS
) {
    private data class SlotState(
        @Volatile var lastFinishedAtMs: Long = 0L,
        @Volatile var cooldownUntilMs: Long = 0L,
        @Volatile var tripped: Boolean = false,
        @Volatile var tripCode: Int? = null,
        @Volatile var trippedAtMs: Long = 0L,
        @Volatile var tripUntilMs: Long = 0L
    )

    private sealed interface PermitOutcome<out T> {
        data class Success<T>(val value: T) : PermitOutcome<T>
        data class Skipped(val error: Throwable? = null) : PermitOutcome<Nothing>
        data class Failed(val error: Throwable, val failover: Boolean) : PermitOutcome<Nothing>
    }

    private val stateGuard = Mutex()
    private val slotLock = Any()
    private val slots = ConcurrentHashMap<String, SlotState>()
    private val cursors = ConcurrentHashMap<String, AtomicInteger>()
    private val permitGuard = Mutex()
    private val permitPools = mutableMapOf<String, KeyPermitPool>()

    suspend fun <T> executeWithKeyPool(
        poolKey: String,
        keys: List<String>,
        provider: ImageApiProvider,
        baseUrl: String,
        model: String,
        globalConcurrency: Int = 1,
        block: suspend (apiKey: String, keyHash: String, attemptIndex: Int, poolSize: Int) -> T
    ): T {
        val cleanKeys = keys.map { it.trim() }.filter(String::isNotEmpty).distinct()
        require(cleanKeys.isNotEmpty()) { "API Key 池为空" }
        val isNovelAi = provider == ImageApiProvider.NOVELAI || isNovelAiDialectModel(model)
        val perKeyLimit = if (isNovelAi) 1 else globalConcurrency.coerceIn(1, 4)
        val normalizedBase = normalizeBaseUrl(baseUrl)
        val poolSize = cleanKeys.size
        val startIdx = Math.floorMod(
            cursors.getOrPut(poolKey) { AtomicInteger() }.getAndIncrement(),
            poolSize
        )
        val triedIndices = HashSet<Int>()
        var lastError: Throwable? = null

        while (triedIndices.size < poolSize) {
            val selection = pickNextCandidate(
                cleanKeys = cleanKeys,
                provider = provider,
                normalizedBase = normalizedBase,
                startIdx = startIdx,
                triedIndices = triedIndices
            ) ?: break

            val (idx, key, waitCooldownMs, isFallbackProbe) = selection
            triedIndices.add(idx)
            val keyHash = ImageApiKeyPoolStore.keySlotHash(key)
            val slotKey = slotIdentity(provider, normalizedBase, keyHash)
            if (waitCooldownMs > 0L) sleeper(waitCooldownMs)

            val permit = permitGuard.withLock {
                permitPools.getOrPut(slotKey) { KeyPermitPool(perKeyLimit) }.also {
                    it.updateLimit(perKeyLimit)
                }
            }

            val outcome: PermitOutcome<T> = permit.withPermit {
                if (!isFallbackProbe && isUnavailableNow(slotKey)) {
                    return@withPermit PermitOutcome.Skipped(unavailableError(slotKey))
                }
                if (isNovelAi) {
                    val remainingPacing = remainingNovelAiPacingMs(slotKey)
                    if (remainingPacing > 0L) sleeper(remainingPacing)
                    if (!isFallbackProbe && isUnavailableNow(slotKey)) {
                        return@withPermit PermitOutcome.Skipped(unavailableError(slotKey))
                    }
                }
                try {
                    val value = block(key, keyHash, triedIndices.size - 1, poolSize)
                    markHealthy(slotKey)
                    PermitOutcome.Success(value)
                } catch (cancelled: CancellationException) {
                    markFinished(slotKey)
                    throw cancelled
                } catch (error: Throwable) {
                    markFinished(slotKey)
                    val safeError = sanitizeThrowable(error, cleanKeys, isPixiv = provider == ImageApiProvider.PIXIV)
                    when {
                        isRateLimitError(error) -> {
                            val retryAfter = extractRetryAfterSeconds(error)
                            val cooldownMs = ((retryAfter ?: DEFAULT_RATE_LIMIT_COOLDOWN_SEC)
                                .coerceIn(1L, MAX_RATE_LIMIT_COOLDOWN_SEC)) * 1_000L
                            markCooldown(slotKey, cooldownMs)
                            PermitOutcome.Failed(safeError, failover = true)
                        }
                        isAuthOrQuotaTripError(error) -> {
                            markTripped(slotKey, extractHttpCode(error))
                            PermitOutcome.Failed(safeError, failover = true)
                        }
                        else -> PermitOutcome.Failed(safeError, failover = false)
                    }
                }
            }
            when (outcome) {
                is PermitOutcome.Success -> return outcome.value
                is PermitOutcome.Skipped -> if (lastError == null) lastError = outcome.error
                is PermitOutcome.Failed -> {
                    if (!outcome.failover) throw outcome.error
                    lastError = outcome.error
                }
            }
        }
        throw lastError ?: AiClientException.InvalidKey(401)
    }

    /** Clears cooldown/tripped health states when the user updates or replaces keys in a pool. */
    fun resetTrips(keys: Iterable<String>) {
        val hashes = keys.map(ImageApiKeyPoolStore::keySlotHash).toSet()
        if (hashes.isEmpty()) return
        slots.keys.filter { key -> hashes.any { key.endsWith(":$it") } }.forEach { slotKey ->
            slots[slotKey]?.apply {
                tripped = false
                tripCode = null
                trippedAtMs = 0L
                tripUntilMs = 0L
                cooldownUntilMs = 0L
            }
        }
    }

    fun healthSnapshot(
        keys: List<String>,
        provider: ImageApiProvider,
        baseUrl: String
    ): List<KeyHealthSnapshot> {
        val normalizedBase = normalizeBaseUrl(baseUrl)
        val now = clock()
        return synchronized(slotLock) {
            keys.map { it.trim() }.filter(String::isNotEmpty).distinct().map { key ->
                val keyHash = ImageApiKeyPoolStore.keySlotHash(key)
                val slot = slots[slotIdentity(provider, normalizedBase, keyHash)]
                if (slot != null && slot.tripped && slot.tripUntilMs <= now) {
                    slot.tripped = false
                    slot.tripCode = null
                    slot.tripUntilMs = 0L
                }
                when {
                    slot == null -> KeyHealthSnapshot(keyHash, ImageApiKeyPoolStore.maskApiKey(key), KeyHealthState.READY)
                    slot.tripped -> KeyHealthSnapshot(
                        keyHash = keyHash,
                        maskedKey = ImageApiKeyPoolStore.maskApiKey(key),
                        state = KeyHealthState.TRIPPED,
                        remainingCooldownSeconds = ((slot.tripUntilMs - now + 999L) / 1_000L).toInt().coerceAtLeast(1),
                        tripCode = slot.tripCode
                    )
                    slot.cooldownUntilMs > now -> {
                        val remaining = ((slot.cooldownUntilMs - now + 999L) / 1_000L).toInt().coerceAtLeast(1)
                        KeyHealthSnapshot(
                            keyHash = keyHash,
                            maskedKey = ImageApiKeyPoolStore.maskApiKey(key),
                            state = KeyHealthState.COOLDOWN,
                            remainingCooldownSeconds = remaining
                        )
                    }
                    else -> KeyHealthSnapshot(keyHash, ImageApiKeyPoolStore.maskApiKey(key), KeyHealthState.READY)
                }
            }
        }
    }

    internal fun resetForTests() {
        slots.clear()
        cursors.clear()
        permitPools.clear()
    }

    private data class CandidateSelection(
        val index: Int,
        val key: String,
        val waitMs: Long,
        val isFallbackProbe: Boolean = false
    )

    private suspend fun pickNextCandidate(
        cleanKeys: List<String>,
        provider: ImageApiProvider,
        normalizedBase: String,
        startIdx: Int,
        triedIndices: Set<Int>
    ): CandidateSelection? = stateGuard.withLock {
        synchronized(slotLock) {
            val now = clock()
            var bestCooling: CandidateSelection? = null
            var oldestTripped: CandidateSelection? = null
            var oldestTrippedAt = Long.MAX_VALUE
            for (offset in cleanKeys.indices) {
                val idx = (startIdx + offset) % cleanKeys.size
                if (idx in triedIndices) continue
                val key = cleanKeys[idx]
                val slot = slots[slotIdentity(provider, normalizedBase, ImageApiKeyPoolStore.keySlotHash(key))]
                if (slot != null && slot.tripped) {
                    if (slot.tripUntilMs <= now) {
                        slot.tripped = false
                        slot.tripCode = null
                        slot.tripUntilMs = 0L
                    } else {
                        if (slot.trippedAtMs < oldestTrippedAt) {
                            oldestTrippedAt = slot.trippedAtMs
                            oldestTripped = CandidateSelection(idx, key, 0L, isFallbackProbe = true)
                        }
                        continue
                    }
                }
                val cooldownUntil = slot?.cooldownUntilMs ?: 0L
                if (cooldownUntil <= now) {
                    return@withLock CandidateSelection(idx, key, 0L, isFallbackProbe = false)
                }
                val waitMs = cooldownUntil - now
                if (bestCooling == null || waitMs < bestCooling.waitMs) {
                    bestCooling = CandidateSelection(idx, key, waitMs, isFallbackProbe = true)
                }
            }
            bestCooling ?: oldestTripped
        }
    }

    private fun isUnavailableNow(slotKey: String): Boolean = synchronized(slotLock) {
        val slot = slots[slotKey] ?: return false
        val now = clock()
        if (slot.tripped) {
            if (slot.tripUntilMs <= now) {
                slot.tripped = false
                slot.tripCode = null
                slot.tripUntilMs = 0L
            } else {
                return true
            }
        }
        slot.cooldownUntilMs > now
    }

    private fun unavailableError(slotKey: String): Throwable? = synchronized(slotLock) {
        val slot = slots[slotKey] ?: return null
        if (slot.tripped) {
            AiClientException.InvalidKey(slot.tripCode ?: 401)
        } else {
            val rem = ((slot.cooldownUntilMs - clock() + 999L) / 1_000L).coerceAtLeast(1L)
            AiClientException.RateLimited(rem)
        }
    }

    private fun remainingNovelAiPacingMs(slotKey: String): Long = synchronized(slotLock) {
        val lastFinished = slots[slotKey]?.lastFinishedAtMs ?: return 0L
        if (lastFinished <= 0L) return 0L
        val targetGap = jitterMillis().coerceAtLeast(0L)
        val elapsed = (clock() - lastFinished).coerceAtLeast(0L)
        (targetGap - elapsed).coerceAtLeast(0L)
    }

    private fun markFinished(slotKey: String) = synchronized(slotLock) {
        slots.getOrPut(slotKey) { SlotState() }.lastFinishedAtMs = clock()
    }

    private fun markHealthy(slotKey: String) = synchronized(slotLock) {
        slots.getOrPut(slotKey) { SlotState() }.apply {
            lastFinishedAtMs = clock(); tripped = false; tripCode = null
            trippedAtMs = 0L; tripUntilMs = 0L; cooldownUntilMs = 0L
        }
    }

    private fun markCooldown(slotKey: String, durationMs: Long) = synchronized(slotLock) {
        val state = slots.getOrPut(slotKey) { SlotState() }
        val until = clock() + durationMs.coerceAtLeast(0L)
        if (until > state.cooldownUntilMs) state.cooldownUntilMs = until
    }

    private fun markTripped(slotKey: String, code: Int?) = synchronized(slotLock) {
        val now = clock()
        slots.getOrPut(slotKey) { SlotState() }.apply {
            tripped = true
            tripCode = code
            trippedAtMs = now
            tripUntilMs = now + tripCooldownMs.coerceAtLeast(0L)
        }
    }

    private fun slotIdentity(provider: ImageApiProvider, normalizedBase: String, keyHash: String): String =
        "${provider.name}|$normalizedBase:$keyHash"

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val parsed = trimmed.toHttpUrlOrNull() ?: return trimmed.trimEnd('/').lowercase()
        val path = parsed.encodedPath.trimEnd('/').removeSuffix("/images/generations")
        return parsed.newBuilder().encodedPath(path.ifBlank { "/" }).build().toString().trimEnd('/').lowercase()
    }

    companion object {
        const val NOVELAI_COOLDOWN_MIN_MS = 1_500L
        const val NOVELAI_COOLDOWN_MAX_MS = 3_000L
        const val DEFAULT_RATE_LIMIT_COOLDOWN_SEC = 60L
        const val MAX_RATE_LIMIT_COOLDOWN_SEC = 300L
        const val DEFAULT_TRIP_COOLDOWN_MS = 5L * 60_000L

        internal fun isRateLimitError(error: Throwable): Boolean =
            error is AiClientException.RateLimited ||
                (error is AiClientException.Http && error.code == 429)

        internal fun isAuthOrQuotaTripError(error: Throwable): Boolean =
            error is AiClientException.InvalidKey ||
                (error is AiClientException.Http && error.code in setOf(401, 402, 403))

        internal fun extractRetryAfterSeconds(error: Throwable): Long? =
            (error as? AiClientException.RateLimited)?.retryAfterSeconds

        internal fun extractHttpCode(error: Throwable): Int? = when (error) {
            is AiClientException.InvalidKey -> error.code
            is AiClientException.Http -> error.code
            else -> null
        }

        internal fun sanitizeText(text: String, keys: Iterable<String>, isPixiv: Boolean = false): String {
            var sanitized = text
            keys.forEach { raw ->
                val key = raw.trim()
                if (isPixiv) sanitized = com.mozhi.reader.core.media.PixivCompanionSettings.scrubCookieSecret(sanitized, key)
                else if (key.length >= 6 && key in sanitized) sanitized = sanitized.replace(key, ImageApiKeyPoolStore.maskApiKey(key))
            }
            return sanitized
        }

        internal fun sanitizeThrowable(error: Throwable, keys: Iterable<String>, isPixiv: Boolean = false): Throwable {
            return when (error) {
                is AiClientException.InvalidKey -> {
                    val detail = error.detail ?: return error
                    val clean = sanitizeText(detail, keys, isPixiv)
                    if (clean == detail) error else AiClientException.InvalidKey(error.code, clean)
                }
                is AiClientException.Http -> {
                    val detail = error.detail ?: return error
                    val clean = sanitizeText(detail, keys, isPixiv)
                    if (clean == detail) error else AiClientException.Http(error.code, clean)
                }
                is AiClientException.RateLimited -> error
                is AiClientException.ContentFiltered -> {
                    val raw = error.message ?: return error
                    val clean = sanitizeText(raw, keys, isPixiv)
                    if (clean == raw) error
                    else AiClientException.ContentFiltered(clean.removePrefix("内容触发上游安全拦截："))
                }
                is AiClientException.Unsupported -> {
                    val raw = error.message ?: return error
                    val clean = sanitizeText(raw, keys, isPixiv)
                    if (clean == raw) error else AiClientException.Unsupported(clean)
                }
                is AiClientException.Malformed -> {
                    val raw = error.message ?: return error
                    val clean = sanitizeText(raw, keys, isPixiv)
                    if (clean == raw) error
                    else AiClientException.Malformed(clean.removePrefix("服务响应格式异常："))
                }
                is AiClientException.FallbackExhausted -> {
                    val safeOrig = sanitizeThrowable(error.original, keys, isPixiv) as? AiClientException ?: error.original
                    val safeFallback = error.fallback?.let {
                        sanitizeThrowable(it, keys, isPixiv) as? AiClientException ?: it
                    }
                    if (safeOrig === error.original && safeFallback === error.fallback) error
                    else AiClientException.FallbackExhausted(safeOrig, safeFallback)
                }
                is AiClientException.PromptPreparation -> {
                    val cause = error.cause ?: return error
                    val safeCause = sanitizeThrowable(cause, keys, isPixiv)
                    if (safeCause === cause) error
                    else AiClientException.Malformed(sanitizeText(error.message.orEmpty(), keys, isPixiv))
                }
                is AiClientException -> error
                else -> {
                    val message = error.message ?: return error
                    val clean = sanitizeText(message, keys, isPixiv)
                    if (clean == message) error else when (error) {
                        is java.io.IOException -> java.io.IOException(clean)
                        is IllegalStateException -> IllegalStateException(clean)
                        is IllegalArgumentException -> IllegalArgumentException(clean)
                        else -> AiClientException.Malformed(clean)
                    }
                }
            }
        }
    }
}

private class KeyPermitPool(initialLimit: Int) {
    private val guard = Mutex()
    private var limit = initialLimit.coerceIn(1, 4)
    private var active = 0
    private val waiters = ArrayDeque<kotlinx.coroutines.CompletableDeferred<Unit>>()

    suspend fun updateLimit(value: Int) {
        guard.withLock {
            limit = value.coerceIn(1, 4)
            wakeWaiters()
        }
    }

    suspend fun <T> withPermit(block: suspend () -> T): T {
        val waiter = kotlinx.coroutines.CompletableDeferred<Unit>()
        val immediate = guard.withLock {
            if (active < limit) {
                active++
                true
            } else {
                waiters.addLast(waiter)
                false
            }
        }
        if (!immediate) {
            try {
                waiter.await()
            } catch (cancelled: CancellationException) {
                guard.withLock {
                    if (!waiters.remove(waiter)) {
                        active = (active - 1).coerceAtLeast(0)
                        wakeWaiters()
                    }
                }
                throw cancelled
            }
        }
        return try {
            block()
        } finally {
            guard.withLock {
                active = (active - 1).coerceAtLeast(0)
                wakeWaiters()
            }
        }
    }

    private fun wakeWaiters() {
        while (active < limit && waiters.isNotEmpty()) {
            val next = waiters.removeFirst()
            active++
            next.complete(Unit)
        }
    }
}
