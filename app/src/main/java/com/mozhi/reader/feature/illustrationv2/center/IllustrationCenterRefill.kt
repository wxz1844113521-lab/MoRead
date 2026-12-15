package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi

internal data class CenterGenerationItem(
    val shotId: String,
    val versionId: String,
    val fingerprint: String,
    val remaining: Int
)

internal data class CenterGenerationPlan(
    val sessionId: String,
    val items: List<CenterGenerationItem>,
    val refill: Boolean
) {
    val ids = items.map { it.shotId }
    val total = items.sumOf { it.remaining }

    fun selected(selection: Set<String>) = copy(items = items.filter { it.shotId in selection })
}

internal fun centerGenerationPlan(
    session: GenerationSession?,
    shots: List<IllustrationShotUi>,
    candidateCount: Int
): CenterGenerationPlan? {
    if (session == null || session.status == SessionStatus.RUNNING || candidateCount !in listOf(1, 2, 4)) return null
    val byId = shots.associateBy { it.id }
    val items = session.shots.sortedBy { it.order }.mapNotNull { shot ->
        val ui = byId[shot.id] ?: return@mapNotNull null
        if (!ui.canGenerate || ui.pendingAdoption || shot.adoptionPendingVersionId != null ||
            shot.adoptionPendingCandidateIndex != null || shot.activeVersionId != ui.selectedVersionId) return@mapNotNull null
        val active = shot.versions.singleOrNull { it.id == shot.activeVersionId } ?: return@mapNotNull null
        if (active.status != shot.status) return@mapNotNull null
        val target = when (shot.status) {
            ShotStatus.APPROVED -> candidateCount
            ShotStatus.PAUSED -> active.requestedCandidates.coerceIn(1, 4)
            else -> return@mapNotNull null
        }
        val remaining = target - active.candidateAssets().size
        if (remaining <= 0) return@mapNotNull null
        CenterGenerationItem(shot.id, active.id, active.frozenPrompt.fingerprint, remaining)
    }
    if (items.isEmpty() || items.distinctBy { it.shotId }.size != items.size) return null
    val refill = session.status in setOf(SessionStatus.INTERRUPTED, SessionStatus.PAUSED) ||
        session.shots.any { it.status in setOf(ShotStatus.PAUSED, ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.UNKNOWN) }
    return CenterGenerationPlan(session.id, items, refill)
}
