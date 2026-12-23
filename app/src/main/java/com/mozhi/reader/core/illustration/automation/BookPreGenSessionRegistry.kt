package com.mozhi.reader.core.illustration.automation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Reason a batch pre-generation session was automatically halted. */
enum class PreGenStopReason {
    STOPPED_BY_DAILY_LIMIT,
    STOPPED_BY_CIRCUIT_BREAKER
}

/** Per-book runtime context for an active or recently stopped manual batch pre-generation run. */
data class BookPreGenRunState(
    val active: Boolean = false,
    val pacing: PreGenPacing = PreGenPacing.STEADY,
    val dailyImageLimit: Int = IllustrationPreGenSettings.DEFAULT_DAILY_IMAGE_LIMIT,
    val circuitBreakerEnabled: Boolean = true,
    val targetChapters: Int = 0,
    val startChapterIndex: Int = 0,
    val stopReason: PreGenStopReason? = null,
    val lastError: String = "",
    val stoppedAtMs: Long = 0L,
    val circuitBreakerThreshold: Int = DEFAULT_CIRCUIT_BREAKER_THRESHOLD
) {
    companion object {
        const val DEFAULT_CIRCUIT_BREAKER_THRESHOLD = 3
    }
}

/**
 * In-process registry of manual per-book batch pre-generation sessions.
 * Keeps Room schema untouched while letting the scheduler, worker, processor,
 * and book detail UI coordinate pacing, daily caps, and circuit-breaker notices.
 */
class BookPreGenSessionRegistry {
    private val mutableState = MutableStateFlow<Map<Long, BookPreGenRunState>>(emptyMap())
    val state: StateFlow<Map<Long, BookPreGenRunState>> = mutableState.asStateFlow()

    fun start(
        bookId: Long,
        pacing: PreGenPacing,
        dailyImageLimit: Int,
        circuitBreakerEnabled: Boolean,
        targetChapters: Int,
        startChapterIndex: Int
    ) {
        if (bookId <= 0L) return
        val normalizedLimit = if (dailyImageLimit <= 0) 0 else dailyImageLimit.coerceIn(1, 1000)
        mutableState.update { current ->
            current + (bookId to BookPreGenRunState(
                active = true,
                pacing = pacing,
                dailyImageLimit = normalizedLimit,
                circuitBreakerEnabled = circuitBreakerEnabled,
                targetChapters = targetChapters.coerceAtLeast(0),
                startChapterIndex = startChapterIndex.coerceAtLeast(0),
                stopReason = null,
                lastError = "",
                stoppedAtMs = 0L
            ))
        }
    }

    fun activeConfig(bookId: Long): BookPreGenRunState? =
        mutableState.value[bookId]?.takeIf { it.active }

    fun stateFor(bookId: Long): BookPreGenRunState? = mutableState.value[bookId]

    fun markStopped(
        bookId: Long,
        reason: PreGenStopReason,
        lastError: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) {
        markStoppedIfFirst(bookId, reason, lastError, nowMs)
    }

    /** Atomically marks the session stopped; returns true only on the first stop transition for [reason]. */
    fun markStoppedIfFirst(
        bookId: Long,
        reason: PreGenStopReason,
        lastError: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (bookId <= 0L) return false
        var transitioned = false
        mutableState.update { current ->
            val existing = current[bookId] ?: BookPreGenRunState()
            if (!existing.active && existing.stopReason == reason) {
                transitioned = false
                current
            } else {
                transitioned = true
                current + (bookId to existing.copy(
                    active = false,
                    stopReason = reason,
                    lastError = lastError.take(200),
                    stoppedAtMs = nowMs
                ))
            }
        }
        return transitioned
    }

    /** Clears active status once the worker finishes; retains any guardrail stop reason for UI display. */
    fun finishIfActive(bookId: Long) {
        if (bookId <= 0L) return
        mutableState.update { current ->
            val existing = current[bookId] ?: return@update current
            if (!existing.active) return@update current
            if (existing.stopReason != null) {
                current + (bookId to existing.copy(active = false))
            } else {
                current - bookId
            }
        }
    }

    fun clearNotice(bookId: Long) {
        if (bookId <= 0L) return
        mutableState.update { current ->
            val existing = current[bookId] ?: return@update current
            if (existing.active) {
                current + (bookId to existing.copy(stopReason = null, lastError = "", stoppedAtMs = 0L))
            } else {
                current - bookId
            }
        }
    }

    fun clear(bookId: Long) {
        mutableState.update { it - bookId }
    }

    fun clearAll() {
        mutableState.value = emptyMap()
    }

    companion object {
        val shared = BookPreGenSessionRegistry()
    }
}
