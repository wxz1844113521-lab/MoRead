package com.mozhi.reader.ai.client

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-wide serial gate for background text-model calls (chapter planning, character analysis,
 * story-look tracking). Only one background LLM request may run at a time, and back-to-back calls
 * keep at least [baseCooldownMillis] between them so a relay is never stampeded into HTTP 503.
 * Transient upstream failures (429 / 502 / 503 / 504) escalate the next window exponentially
 * (5s -> 10s -> 20s -> 30s, capped at [maxBackoffMillis]); a successful call resets the backoff.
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
    private var nextAllowedAtMillis = 0L
    private var consecutiveTransientFailures = 0

    /** Diagnostic view of the current cooldown window. */
    internal val nextAllowedAt: Long
        @Synchronized get() = nextAllowedAtMillis

    internal val transientFailureCount: Int
        @Synchronized get() = consecutiveTransientFailures

    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock {
        val waitMillis = nextAllowedAtMillis - clock()
        if (waitMillis > 0L) sleeper(waitMillis)
        try {
            val result = block()
            consecutiveTransientFailures = 0
            nextAllowedAtMillis = clock() + baseCooldownMillis
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (isTransientPlanningError(error)) {
                consecutiveTransientFailures++
                nextAllowedAtMillis = clock() + transientBackoffMillis(consecutiveTransientFailures)
            } else {
                consecutiveTransientFailures = 0
                nextAllowedAtMillis = clock() + baseCooldownMillis
            }
            throw error
        }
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