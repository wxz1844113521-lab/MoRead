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

/** REVIEW shots whose frozen prompt still matches the current snapshot, split into approvable and draft shots. */
internal data class ReviewApprovalCandidates(
    val approvable: List<PlannedShot>,
    val drafts: List<PlannedShot>
)

/**
 * Selects batch-approval candidates: stale shots (fingerprint mismatch, pending adoption, missing
 * active version) are ignored, and over-budget draft prompts stay in REVIEW so the user can edit
 * and shorten them instead of blocking the whole chapter.
 */
internal fun GenerationSession.reviewApprovalCandidates(): ReviewApprovalCandidates {
    val matched = shots.filter { shot ->
        shot.status == ShotStatus.REVIEW && shot.adoptionPendingVersionId == null &&
            shot.versions.any { it.id == shot.activeVersionId }
    }.filter { shot ->
        val prompt = shot.activeVersion().frozenPrompt
        prompt.approvedInputFingerprint == sessionFingerprint(input) && prompt.bodyHash == input.bodyHash &&
            prompt.loreFingerprint == input.lore.fingerprint && prompt.configFingerprint == input.configFingerprint
    }
    val (drafts, approvable) = matched.partition { it.activeVersion().frozenPrompt.draft }
    return ReviewApprovalCandidates(approvable = approvable, drafts = drafts)
}

/** True when a later shot in [orderedShotIds] still needs an actual image request (not cached/complete). */
internal fun GenerationSession.hasPendingGenerationAfter(orderedShotIds: List<String>, currentIndex: Int): Boolean {
    if (currentIndex >= orderedShotIds.lastIndex) return false
    val laterIds = orderedShotIds.subList(currentIndex + 1, orderedShotIds.size).toSet()
    return shots.any { shot ->
        if (shot.id !in laterIds) return@any false
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@any false
        version.status !in TERMINAL_GENERATION_STATUSES &&
            version.candidateAssets().size < version.requestedCandidates.coerceAtLeast(1)
    }
}

private val TERMINAL_GENERATION_STATUSES = setOf(
    ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.FAILED, ShotStatus.UNKNOWN
)