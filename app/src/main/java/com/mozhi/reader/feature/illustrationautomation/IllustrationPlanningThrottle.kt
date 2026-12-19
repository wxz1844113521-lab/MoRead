package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes background chapter text planning (whole-chapter director / built-in multi-shot /
 * scene picking / legacy per-shot director analysis) across every automation worker, and keeps a
 * cooldown window after each call. Only one chapter can run its planning LLM request at a time,
 * and back-to-back chapters wait at least [baseCooldownMillis] instead of firing in the same
 * second. Transient upstream failures (429 / 502 / 503 / 504) escalate the next window
 * exponentially (5s → 10s → 20s → 30s, capped at [maxBackoffMillis]) so multiple workers never
 * stampede a struggling relay.
 */
@Singleton
class IllustrationPlanningThrottle @Inject constructor() {
    /** Test seams: replace clock/sleeper before use. */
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

    suspend fun <T> plan(block: suspend () -> T): T = mutex.withLock {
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

    /** 5s → 10s → 20s → 30s (cap), for consecutive transient failures starting at 1. */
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

        internal fun forTest(
            nowMillis: () -> Long,
            sleeper: suspend (Long) -> Unit,
            baseCooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
            maxBackoffMillis: Long = MAX_BACKOFF_MILLIS
        ): IllustrationPlanningThrottle = IllustrationPlanningThrottle().apply {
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
    httpStatusCodeOf(error) in IllustrationPlanningThrottle.TRANSIENT_STATUS_CODES

/** Human-readable task failure reason persisted for the automation queue drawer. */
internal fun automationFailureReason(context: Context, error: Throwable): String {
    val mapped = when (httpStatusCodeOf(error)) {
        429 -> R.string.v134_engine_error_http_429
        502 -> R.string.v134_engine_error_http_502
        503 -> R.string.v134_engine_error_http_503
        504 -> R.string.v134_engine_error_http_504
        else -> null
    }
    if (mapped != null) return context.getString(mapped)
    val message = error.message.orEmpty().trim()
    return message.ifBlank { context.getString(R.string.v134_engine_error_unknown) }
}

private val HTTP_STATUS_REGEX = Regex("""\bHTTP\s*(\d{3})\b""")