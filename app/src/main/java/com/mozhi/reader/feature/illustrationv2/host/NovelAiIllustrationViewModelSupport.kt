package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.core.illustrationv2.host.HostCharacterSelection
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime

internal sealed interface ChapterPlanDispatchResult {
    data class SessionCreated(val sessionId: String) : ChapterPlanDispatchResult
    data class LegacyPicked(val passages: List<SelectedPassage>) : ChapterPlanDispatchResult
}

/**
 * Unified manual chapter planning dispatch (E2-2 / E6-1):
 * 1. If an ST multi-image preset is active, runs [NovelAiIllustrationRuntime.startStDirectorChapter]
 *    with `flexibleAnchors = true` through [BackgroundLlmGate] and freezes shots locally.
 * 2. Otherwise runs [NovelAiIllustrationRuntime.startBuiltinMultiShotChapter] through
 *    [BackgroundLlmGate], falling back to [NovelAiIllustrationRuntime.pickChapter] only when null/empty.
 */
internal suspend fun dispatchChapterPlan(
    runtime: NovelAiIllustrationRuntime,
    gate: BackgroundLlmGate,
    bookId: Long,
    chapterIndex: Int,
    selections: List<HostCharacterSelection>,
    schemeId: String,
    instruction: String,
    limit: Int
): ChapterPlanDispatchResult {
    if (runtime.activeStDirectorPreset() != null) {
        val session = runStDirectorAndFreeze(
            runtime, gate, bookId, chapterIndex, selections, schemeId, instruction
        )
        return ChapterPlanDispatchResult.SessionCreated(session.id)
    }
    val builtinSession = gate.run {
        runtime.startBuiltinMultiShotChapter(
            bookId = bookId,
            chapterIndex = chapterIndex,
            selections = selections,
            schemeId = schemeId,
            instruction = instruction,
            imageLimit = limit
        )
    }
    if (builtinSession != null && builtinSession.shots.isNotEmpty()) {
        for (shot in builtinSession.shots) {
            runtime.service.analyze(builtinSession.id, shot.id)
        }
        return ChapterPlanDispatchResult.SessionCreated(builtinSession.id)
    }
    val passages = gate.run { runtime.pickChapter(bookId, chapterIndex, limit) }
    return ChapterPlanDispatchResult.LegacyPicked(passages)
}

internal suspend fun runStDirectorAndFreeze(
    runtime: NovelAiIllustrationRuntime,
    gate: BackgroundLlmGate,
    bookId: Long,
    chapterIndex: Int,
    selections: List<HostCharacterSelection>,
    schemeId: String,
    instruction: String
): GenerationSession {
    val session = gate.run {
        runtime.startStDirectorChapter(
            bookId = bookId,
            chapterIndex = chapterIndex,
            selections = selections,
            schemeId = schemeId,
            instruction = instruction,
            flexibleAnchors = true
        )
    }
    for (shot in session.shots) {
        runtime.service.analyze(session.id, shot.id)
    }
    return session
}

internal fun collectAdoptableShotIds(session: com.mozhi.reader.ai.illustrationv2.GenerationSession): List<String> =
    session.shots.filter { shot ->
        if (shot.adoptionPendingVersionId != null) return@filter false
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@filter false
        if (version.status !in setOf(
                com.mozhi.reader.ai.illustrationv2.ShotStatus.CANDIDATE,
                com.mozhi.reader.ai.illustrationv2.ShotStatus.ADOPTED,
                com.mozhi.reader.ai.illustrationv2.ShotStatus.PAUSED
            )
        ) return@filter false
        val candidate = version.selectedCandidate() ?: return@filter false
        val alreadyAdopted = shot.adoptedVersionId == version.id &&
            (shot.adoptedCandidateIndex ?: 0) == version.selectedCandidateIndex
        !alreadyAdopted && java.io.File(candidate.path).isFile
    }.map { it.id }

internal fun duplicateDirectorPresetCopy(
    file: com.mozhi.reader.core.director.DirectorPresetFile,
    preset: com.mozhi.reader.ai.director.DirectorPreset,
    copySuffix: String
): com.mozhi.reader.ai.director.DirectorPreset {
    val base = preset.name.substringBefore(copySuffix).trim() + copySuffix
    var name = base
    var index = 2
    while (file.presets.any { it.name == name }) {
        name = "$base $index"
        index++
    }
    return preset.copy(id = "custom-${java.util.UUID.randomUUID()}", name = name, builtIn = false)
}

internal fun splitRemoveAt(
    proposals: List<com.mozhi.reader.ai.illustrationv2.ProposedShot>,
    index: Int,
    currentInput: com.mozhi.reader.ai.illustrationv2.GenerationSessionInput?
): Pair<List<com.mozhi.reader.ai.illustrationv2.ProposedShot>, com.mozhi.reader.ai.illustrationv2.GenerationSessionInput?> {
    val next = proposals.toMutableList()
    if (index in next.indices) {
        next.removeAt(index)
        return next to next.takeIf { it.isNotEmpty() }?.let { currentInput }
    }
    return proposals to currentInput
}

internal fun splitMoveUpAt(
    proposals: List<com.mozhi.reader.ai.illustrationv2.ProposedShot>,
    index: Int
): List<com.mozhi.reader.ai.illustrationv2.ProposedShot> {
    if (index !in 1 until proposals.size) return proposals
    val next = proposals.toMutableList()
    next.add(index - 1, next.removeAt(index))
    return next
}

internal suspend fun approveAndGenerateShots(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    ids: List<String>,
    candidateCount: Int
) {
    val distinctIds = ids.distinct()
    if (distinctIds.isEmpty()) return
    val session = runtime.sessions.get(sessionId)
    for (id in distinctIds) {
        val shot = session.shots.firstOrNull { it.id == id } ?: continue
        if (shot.status == com.mozhi.reader.ai.illustrationv2.ShotStatus.REVIEW) {
            val active = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: continue
            if (!active.frozenPrompt.draft) {
                runtime.service.approve(sessionId, id, active.frozenPrompt.fingerprint)
            }
        }
    }
    runtime.service.generateApproved(
        sessionId = sessionId,
        shotIds = distinctIds,
        candidatesPerShot = candidateCount,
        continueOnShotFailure = true,
        interShotCooldownMillis = 1_200L
    )
}

internal fun splitMergePreviousAt(
    proposals: List<com.mozhi.reader.ai.illustrationv2.ProposedShot>,
    index: Int
): List<com.mozhi.reader.ai.illustrationv2.ProposedShot> {
    if (index !in 1 until proposals.size) return proposals
    val next = proposals.toMutableList()
    val previous = next[index - 1]
    val current = next[index]
    next[index - 1] = previous.copy(
        passageIds = (previous.passageIds + current.passageIds).distinct(),
        summary = listOf(previous.summary, current.summary).filter(String::isNotBlank).joinToString(" / ").take(200),
        characterKeys = (previous.characterKeys + current.characterKeys).distinct()
    )
    next.removeAt(index)
    return next
}

internal suspend fun approveAndGenerateShots(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    ids: List<String>,
    candidateCount: Int
) {
    val distinctIds = ids.distinct()
    if (distinctIds.isEmpty()) return
    val session = runtime.sessions.get(sessionId)
    for (id in distinctIds) {
        val shot = session.shots.firstOrNull { it.id == id } ?: continue
        if (shot.status == com.mozhi.reader.ai.illustrationv2.ShotStatus.REVIEW) {
            val active = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: continue
            if (!active.frozenPrompt.draft) {
                runtime.service.approve(sessionId, id, active.frozenPrompt.fingerprint)
            }
        }
    }
    runtime.service.generateApproved(
        sessionId = sessionId,
        shotIds = distinctIds,
        candidatesPerShot = candidateCount,
        continueOnShotFailure = true,
        interShotCooldownMillis = 1_200L
    )
}
