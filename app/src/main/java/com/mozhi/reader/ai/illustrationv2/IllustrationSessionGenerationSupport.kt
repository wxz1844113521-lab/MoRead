package com.mozhi.reader.ai.illustrationv2

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal data class ShotFailureDisposition(
    val versionStatus: ShotStatus,
    val abortSession: Boolean,
    val sessionStatus: SessionStatus?
)

/** Decides per-shot failure handling while preserving the legacy abort-on-first-error contract by default. */
internal fun shotFailureDisposition(
    error: Exception,
    persisted: ShotVersion,
    sending: Boolean,
    continueOnShotFailure: Boolean
): ShotFailureDisposition {
    val status = when {
        persisted.status == ShotStatus.CANDIDATE && persisted.candidateAssets().isNotEmpty() -> ShotStatus.CANDIDATE
        error is SessionInvalidException -> error.status
        error is SessionPausedException -> ShotStatus.PAUSED
        sending || persisted.status == ShotStatus.REQUESTING -> ShotStatus.UNKNOWN
        error is CancellationException -> ShotStatus.PAUSED
        else -> ShotStatus.FAILED
    }
    val abort = !continueOnShotFailure || error is SessionPausedException ||
        error is SessionInvalidException || error is CancellationException
    return ShotFailureDisposition(
        versionStatus = status,
        abortSession = abort,
        sessionStatus = when {
            !abort -> null
            error is SessionPausedException -> SessionStatus.PAUSED
            else -> SessionStatus.INTERRUPTED
        }
    )
}

/**
 * Drops the session execution lock around a callback (for example per-shot adoption) and always
 * reacquires it afterwards, even on cancellation. The caller must already hold [this] mutex.
 */
internal suspend fun Mutex.withTemporarilyUnlocked(block: suspend () -> Unit) {
    unlock()
    try {
        block()
    } finally {
        withContext(NonCancellable) { lock() }
    }
}