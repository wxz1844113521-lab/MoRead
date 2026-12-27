package com.mozhi.reader.ai.client

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-wide unified gate for background text-model calls (chapter planning, character analysis,
 * story-look tracking).
 *
 * [run] (and `runWithConcurrency(1)`) executes exclusively with no overlapping calls and keeps at
 * least [baseCooldownMillis] between calls. [runWithConcurrency] with `maxConcurrency == 2` shares
 * the exact same in-flight accounting so total active calls never exceed 2 across all callers,
 * staggers concurrent starts by [staggerMillis], and shares the exponential backoff window
 * (5s -> 10s -> 20s -> 30s on 429/502/503/504). Cancellation is always rethrown.
 */
@Singleton
class BackgroundLlmGate @Inject constructor() {
    internal var clock: () -> Long = System::currentTimeMillis
    internal var sleeper: suspend (Long) -> Unit = { delay(it) }
    internal var baseCooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS
    internal var staggerMillis: Long = DEFAULT_STAGGER_MILLIS
    internal var backoffBaseMillis: Long = TRANSIENT_BACKOFF_BASE_MILLIS
    internal var maxBackoffMillis: Long = MAX_BACKOFF_MILLIS

    private class Waiter(
        val exclusive: Boolean,
        val maxLimit: Int,
        val deferred: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private val stateLock = Any()
    private val pacingMutex = Mutex()
    private val waiters = mutableListOf<Waiter>()
    private var inFlight = 0
    private var exclusiveInFlight = false
    private var nextAllowedAtMillis = 0L
    private var nextStartAtMillis = 0L
    private var consecutiveTransientFailures = 0

    /** Diagnostic view of the current cooldown window. */
    internal val nextAllowedAt: Long
        get() = synchronized(stateLock) { nextAllowedAtMillis }

    internal val transientFailureCount: Int
        get() = synchronized(stateLock) { consecutiveTransientFailures }

    suspend fun <T> run(block: suspend () -> T): T = runInternal(maxConcurrency = 1, block = block)

    /**
     * Executes [block] with up to [maxConcurrency] (clamped to 1..4) parallel calls sharing the
     * unified process-wide permit pool, start stagger, cooldown and transient-failure backoff.
     */
    suspend fun <T> runWithConcurrency(maxConcurrency: Int, block: suspend () -> T): T =
        runInternal(maxConcurrency = maxConcurrency.coerceIn(1, MAX_CONCURRENCY), block = block)

    private suspend fun <T> runInternal(maxConcurrency: Int, block: suspend () -> T): T {
        val exclusive = maxConcurrency <= 1
        acquireSlot(exclusive, maxConcurrency.coerceIn(1, MAX_CONCURRENCY))
        try {
            pacingMutex.withLock {
                awaitPacingWindow(advanceStagger = !exclusive)
            }
            return executeWithBackoff(block)
        } finally {
            releaseSlot(exclusive)
        }
    }

    private suspend fun acquireSlot(exclusive: Boolean, maxLimit: Int) {
        val waiter = Waiter(exclusive, maxLimit)
        val mustWait = synchronized(stateLock) {
            if (waiters.isEmpty() && canEnterLocked(exclusive, maxLimit)) {
                inFlight++
                if (exclusive) exclusiveInFlight = true
                false
            } else {
                waiters.add(waiter)
                true
            }
        }
        if (mustWait) {
            try {
                waiter.deferred.await()
            } catch (cancelled: CancellationException) {
                val granted = synchronized(stateLock) {
                    val removed = waiters.remove(waiter)
                    if (!removed) {
                        inFlight = (inFlight - 1).coerceAtLeast(0)
                        if (exclusive) exclusiveInFlight = false
                    }
                    collectGrantedWaitersLocked()
                }
                granted.forEach { it.deferred.complete(Unit) }
                throw cancelled
            }
        }
    }

    private fun releaseSlot(exclusive: Boolean) {
        val granted = synchronized(stateLock) {
            inFlight = (inFlight - 1).coerceAtLeast(0)
            if (exclusive) exclusiveInFlight = false
            collectGrantedWaitersLocked()
        }
        granted.forEach { it.deferred.complete(Unit) }
    }

    private fun canEnterLocked(exclusive: Boolean, maxLimit: Int): Boolean =
        if (exclusive) inFlight == 0 else !exclusiveInFlight && inFlight < maxLimit.coerceIn(1, MAX_CONCURRENCY)

    private fun collectGrantedWaitersLocked(): List<Waiter> {
        val granted = mutableListOf<Waiter>()
        while (waiters.isNotEmpty()) {
            val head = waiters.first()
            if (!canEnterLocked(head.exclusive, head.maxLimit)) break
            waiters.removeAt(0)
            inFlight++
            if (head.exclusive) exclusiveInFlight = true
            granted += head
        }
        return granted
    }

    private suspend fun awaitPacingWindow(advanceStagger: Boolean) {
        val now = clock()
        val earliest = synchronized(stateLock) {
            if (advanceStagger) maxOf(nextAllowedAtMillis, nextStartAtMillis) else nextAllowedAtMillis
        }
        val waitMillis = earliest - now
        if (waitMillis > 0L) sleeper(waitMillis)
        if (advanceStagger && staggerMillis > 0L) {
            val startAt = clock()
            synchronized(stateLock) {
                nextStartAtMillis = maxOf(nextStartAtMillis, startAt + staggerMillis)
            }
        }
    }

    private suspend fun <T> executeWithBackoff(block: suspend () -> T): T = try {
        val result = block()
        synchronized(stateLock) {
            consecutiveTransientFailures = 0
            nextAllowedAtMillis = clock() + baseCooldownMillis
        }
        result
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        synchronized(stateLock) {
            if (isTransientPlanningError(error)) {
                consecutiveTransientFailures++
                nextAllowedAtMillis = clock() + transientBackoffMillis(consecutiveTransientFailures)
            } else {
                consecutiveTransientFailures = 0
                nextAllowedAtMillis = clock() + baseCooldownMillis
            }
        }
        throw error
    }

    /** 5s -> 10s -> 20s -> 30s (cap), for consecutive transient failures starting at 1. */
    internal fun transientBackoffMillis(failures: Int): Long {
        var value = backoffBaseMillis.coerceAtLeast(1L)
        repeat(failures.coerceAtLeast(1) - 1) {
            value = if (value >= maxBackoffMillis) maxBackoffMillis else (value * 2).coerceAtMost(maxBackoffMillis)
        }
        return value.coerceIn(1L, maxBackoffMillis)
    }

    companion object {
        const val DEFAULT_COOLDOWN_MILLIS = 2_500L
        const val DEFAULT_STAGGER_MILLIS = 800L
        const val TRANSIENT_BACKOFF_BASE_MILLIS = 5_000L
        const val MAX_BACKOFF_MILLIS = 30_000L
        private const val MAX_CONCURRENCY = 4
        internal val TRANSIENT_STATUS_CODES = setOf(429, 502, 503, 504)

        /** Shared gate used by every background LLM caller in the process. */
        val shared = BackgroundLlmGate()

        internal fun forTest(
            nowMillis: () -> Long,
            sleeper: suspend (Long) -> Unit,
            baseCooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
            maxBackoffMillis: Long = MAX_BACKOFF_MILLIS,
            staggerMillis: Long = DEFAULT_STAGGER_MILLIS
        ): BackgroundLlmGate = BackgroundLlmGate().apply {
            clock = nowMillis
            this.sleeper = sleeper
            this.baseCooldownMillis = baseCooldownMillis
            this.maxBackoffMillis = maxBackoffMillis
            this.staggerMillis = staggerMillis
            backoffBaseMillis = TRANSIENT_BACKOFF_BASE_MILLIS.coerceAtMost(maxBackoffMillis)
        }
    }
}

/** Resolves an HTTP status code from our typed AI exceptions or a nested "HTTP 503" message. */
internal fun httpStatusCodeOf(error: Throwable): Int? {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 6) {
        val code = when (current) {
            is AiClientException.Http -> current.code
            is AiClientException.RateLimited -> 429
            is AiClientException.InvalidKey -> current.code
            is AiClientException.FallbackExhausted ->
                httpStatusCodeOf(current.original) ?: current.fallback?.let(::httpStatusCodeOf)
            else -> null
        }
        if (code != null) return code
        val match = HTTP_STATUS_REGEX.find(current.message.orEmpty())
        if (match != null) return match.groupValues[1].toIntOrNull()
        current = current.cause
        depth++
    }
    return null
}

internal fun isTransientPlanningError(error: Throwable): Boolean =
    httpStatusCodeOf(error) in BackgroundLlmGate.TRANSIENT_STATUS_CODES

private val HTTP_STATUS_REGEX = Regex("""\bHTTP\s*(\d{3})\b""")
