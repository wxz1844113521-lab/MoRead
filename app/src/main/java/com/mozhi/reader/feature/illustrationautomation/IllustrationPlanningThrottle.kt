package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.BackgroundLlmGate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serializes background chapter text planning (whole-chapter director / built-in multi-shot /
 * scene picking / legacy per-shot director analysis) across every automation worker, and keeps a
 * cooldown window after each call. Delegates to the process-wide [BackgroundLlmGate.shared], so
 * chapter planning, character analysis and story-look tracking never stampede the same relay.
 * Back-to-back calls wait at least [baseCooldownMillis] and transient upstream failures
 * (429 / 502 / 503 / 504) escalate the next window exponentially (5s → 10s → 20s → 30s, capped at
 * [maxBackoffMillis]).
 */
@Singleton
class IllustrationPlanningThrottle internal constructor(
    private val gate: BackgroundLlmGate
) {
    @Inject constructor() : this(BackgroundLlmGate.shared)

    /** Test seams: delegate to the underlying gate; replace before use via [forTest]. */
    internal var clock: () -> Long
        get() = gate.clock
        set(value) { gate.clock = value }

    internal var sleeper: suspend (Long) -> Unit
        get() = gate.sleeper
        set(value) { gate.sleeper = value }

    internal var baseCooldownMillis: Long
        get() = gate.baseCooldownMillis
        set(value) { gate.baseCooldownMillis = value }

    internal var backoffBaseMillis: Long
        get() = gate.backoffBaseMillis
        set(value) { gate.backoffBaseMillis = value }

    internal var maxBackoffMillis: Long
        get() = gate.maxBackoffMillis
        set(value) { gate.maxBackoffMillis = value }

    /** Diagnostic view of the current cooldown window. */
    internal val nextAllowedAt: Long get() = gate.nextAllowedAt

    internal val transientFailureCount: Int get() = gate.transientFailureCount

    suspend fun <T> plan(block: suspend () -> T): T = gate.run(block)

    suspend fun <T> plan(maxConcurrency: Int, block: suspend () -> T): T =
        gate.runWithConcurrency(maxConcurrency, block)

    /** 5s → 10s → 20s → 30s (cap), for consecutive transient failures starting at 1. */
    internal fun transientBackoffMillis(failures: Int): Long = gate.transientBackoffMillis(failures)

    companion object {
        const val DEFAULT_COOLDOWN_MILLIS = BackgroundLlmGate.DEFAULT_COOLDOWN_MILLIS
        const val TRANSIENT_BACKOFF_BASE_MILLIS = BackgroundLlmGate.TRANSIENT_BACKOFF_BASE_MILLIS
        const val MAX_BACKOFF_MILLIS = BackgroundLlmGate.MAX_BACKOFF_MILLIS
        internal val TRANSIENT_STATUS_CODES = BackgroundLlmGate.TRANSIENT_STATUS_CODES

        internal fun forTest(
            nowMillis: () -> Long,
            sleeper: suspend (Long) -> Unit,
            baseCooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
            maxBackoffMillis: Long = MAX_BACKOFF_MILLIS
        ): IllustrationPlanningThrottle = IllustrationPlanningThrottle(
            BackgroundLlmGate.forTest(nowMillis, sleeper, baseCooldownMillis, maxBackoffMillis)
        )
    }
}

/** Compatibility wrappers: the status helpers now live in [com.mozhi.reader.ai.client]. */
internal fun httpStatusCodeOf(error: Throwable): Int? =
    com.mozhi.reader.ai.client.httpStatusCodeOf(error)

internal fun isTransientPlanningError(error: Throwable): Boolean =
    com.mozhi.reader.ai.client.isTransientPlanningError(error)

/** Localized notice when every review shot is an over-budget draft waiting for manual editing. */
internal fun draftOnlyReviewMessage(context: Context): String =
    context.getString(R.string.v135_resilience_draft_only_review)

/** Localized notice when over-budget draft shots were skipped while the rest of the chapter continued. */
internal fun draftSkippedNotice(context: Context): String =
    context.getString(R.string.v135_resilience_draft_skipped_notice)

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