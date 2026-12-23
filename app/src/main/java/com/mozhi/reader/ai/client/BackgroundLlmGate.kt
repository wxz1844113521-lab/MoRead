package com.mozhi.reader.ai.client

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Process-wide gate for background text-model calls (chapter planning, character analysis,
 * story-look tracking). [run] keeps strict serial execution with at least [baseCooldownMillis]
 * between calls; [runWithConcurrency] optionally allows up to 2 concurrent calls while sharing
 * the same cooldown and exponential backoff window (5s -> 10s -> 20s -> 30s on 429/502/503/504).
 * Cancellation is always rethrown and never swallowed.
 */
@Singleton
class BackgroundLlmGate @Inject constructor() {
    internal var clock: () -> Long = System::currentTimeMillis
    internal var sleeper: suspend (Long) -> Unit = { delay(it) }
    internal var baseCooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS
    internal var backoffBaseMillis: Long = TRANSIENT_BACKOFF_BASE_MILLIS
    internal var maxBackoffMillis: Long = MAX_BACKOFF_MILLIS

    private val mutex = Mutex()
    private val pacingMutex = Mutex()
    private val dualPermits = Semaphore(2)
    private val stateLock = Any()
    private var nextAllowedAtMillis = 0L
    private var consecutiveTransientFailures = 0

    /** Diagnostic view of the current cooldown window. */
    internal val nextAllowedAt: Long
        get() = synchronized(stateLock) { nextAllowedAtMillis }

    internal val transientFailureCount: Int
        get() = synchronized(stateLock) { consecutiveTransientFailures }

    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock {
        awaitCooldownWindow()
        executeWithBackoff(block)
    }

    /**
     * Executes [block] with up to [maxConcurrency] (clamped to 1..2) parallel calls sharing the
     * process-wide cooldown and transient-failure backoff window.
     */
    suspend fun <T> runWithConcurrency(maxConcurrency: Int, block: suspend () -> T): T {
        if (maxConcurrency <= 1) return run(block)
        return dualPermits.withPermit {
            pacingMutex.withLock {
                awaitCooldownWindow()
            }
            executeWithBackoff(block)
        }
    }

    private suspend fun awaitCooldownWindow() {
        val waitMillis = synchronized(stateLock) { nextAllowedAtMillis - clock() }
        if (waitMillis > 0L) sleeper(waitMillis)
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
        const val TRANSIENT_BACKOFF_BASE_MILLIS = 5_000L
        const val MAX_BACKOFF_MILLIS = 30_000L
        internal val TRANSIENT_STATUS_CODES = setOf(429, 502, 503, 504)

        /** Shared gate used by every background LLM caller in the process. */
        val shared = BackgroundLlmGate()

        internal fun forTest(
            nowMillis: () -> Long,
            sleeper: suspend (Long) -> Unit,
            baseCooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
            maxBackoffMillis: Long = MAX_BACKOFF_MILLIS
        ): BackgroundLlmGate = BackgroundLlmGate().apply {
            clock = nowMillis
            this.sleeper = sleeper
            this.baseCooldownMillis = baseCooldownMillis
            this.maxBackoffMillis = maxBackoffMillis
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