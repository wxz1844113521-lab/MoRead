package com.mozhi.reader.ai.illustrationv2

data class SessionValidity(val input: GenerationSessionInput, val anchorValid: Boolean)

fun interface SessionEnvironment {
    suspend fun current(session: GenerationSession): SessionValidity
}

interface SessionGateway {
    suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): FrozenPrompt
    suspend fun validateReview(input: GenerationSessionInput, prompt: FrozenPrompt)
    suspend fun generate(input: GenerationSessionInput, shot: PlannedShot, prompt: FrozenPrompt,
        beforeSend: suspend () -> Unit, onSending: suspend () -> Unit): SessionAsset
    suspend fun adopt(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset, replaceAssetId: Long?): SessionAsset
    suspend fun assetExists(asset: SessionAsset): Boolean
    suspend fun confirmAdoption(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset): Boolean

    /** Splits selected passages into storyboard proposals. Default keeps one shot per passage. */
    suspend fun split(input: GenerationSessionInput, passages: List<SelectedPassage>): List<ProposedShot> =
        passages.map { ProposedShot(listOf(it.id), it.text.take(60)) }
}

enum class SessionAction { ANALYZE, REVIEW, APPROVE, GENERATE, ADOPT, REDRAW, RESUME, RETRY_UNKNOWN, RECONCILE_ADOPTION, RESELECT }

fun PlannedShot.actions(): Set<SessionAction> = if (adoptionPendingVersionId != null) {
    setOf(SessionAction.RECONCILE_ADOPTION)
} else when (status) {
    ShotStatus.UNANALYZED -> setOf(SessionAction.ANALYZE)
    ShotStatus.REVIEW -> setOf(SessionAction.REVIEW, SessionAction.APPROVE)
    ShotStatus.APPROVED -> setOf(SessionAction.GENERATE, SessionAction.REVIEW)
    ShotStatus.CANDIDATE -> setOf(SessionAction.ADOPT, SessionAction.REDRAW)
    ShotStatus.ADOPTED, ShotStatus.FAILED -> setOf(SessionAction.REDRAW)
    ShotStatus.PAUSED -> setOf(SessionAction.RESUME)
    ShotStatus.UNKNOWN -> setOf(SessionAction.RETRY_UNKNOWN)
    ShotStatus.ANCHOR_EXPIRED -> setOf(SessionAction.RESELECT)
    ShotStatus.QUEUED, ShotStatus.REQUESTING, ShotStatus.ADOPTING -> emptySet()
}

internal fun PlannedShot.activeVersion(): ShotVersion = versions.first { it.id == activeVersionId }

internal fun PlannedShot.replaceVersion(version: ShotVersion): PlannedShot = copy(
    status = if (activeVersionId == version.id) version.status else status,
    versions = versions.map { if (it.id == version.id) version else it }
)
