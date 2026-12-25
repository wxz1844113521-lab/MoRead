package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.director.MultiCharacterInteractionSupport
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.generateSingleApprovedShot
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Processes a single streamed shot asynchronously under [permits]:
 * analyze -> deterministic draft cleanup (or explicit FAILED with Chinese error) -> approve ->
 * generate -> auto-adopt (when [autoAdopt] is true).
 */
internal suspend fun processSingleStreamingShot(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    shotId: String,
    progress: IllustrationAutomationProgress,
    callbackMutex: Mutex,
    permits: Semaphore,
    autoAdopt: Boolean,
    priorityGate: ChapterImagePriorityGate? = null,
    imagePriority: ImagePriorityRequest? = null,
    maxConcurrency: Int = 1,
    interShotCooldownMillis: Long = 0L,
    interShotCooldown: (suspend (Long) -> Unit)? = null
) {
    val approved = try {
        runtime.service.analyze(sessionId, shotId)
        val approvedPrompt = runtime.service.sessionLock(sessionId).withLock {
            val session = runtime.sessions.get(sessionId)
            val shot = session.shots.first { it.id == shotId }
            val active = shot.activeVersionOrNull() ?: return@withLock null
            val frozen = active.frozenPrompt
            if (!frozen.draft && frozen.character.size < 2) return@withLock frozen
            val caps = runtime.clients.imageGeneration(session.input.schemeId).client.capabilities
            val repaired = if (frozen.draft) {
                StPresetFrozenPrompt.repairDraftPrompt(
                    positive = frozen.positive,
                    negative = frozen.negative,
                    characters = frozen.character,
                    characterNegatives = frozen.characterNegativePrompts,
                    caps = caps
                )
            } else {
                StPresetFrozenPrompt.RepairedStPrompt(
                    positive = frozen.positive,
                    negative = frozen.negative,
                    characters = frozen.character,
                    characterNegatives = frozen.characterNegativePrompts,
                    changed = false
                )
            }
            val refinedCandidate = MultiCharacterInteractionSupport.refineShot(
                positive = repaired.positive,
                characters = repaired.characters,
                centers = frozen.recipe.characterCenters.map { list ->
                    list.firstOrNull()?.let { "${it.x},${it.y}" }.orEmpty()
                },
                characterNegatives = repaired.characterNegatives,
                perCharacterPrompt = caps.perCharacterPrompt,
                useTags = caps.tags,
                multilingual = caps.multilingual,
                isNsfw = session.input.recipe.nsfw
            )
            val useRefined = StPresetFrozenPrompt.stPromptBudgetError(
                refinedCandidate.positive, repaired.negative, refinedCandidate.characters, caps
            ) == null
            val repairedPositive = if (useRefined) refinedCandidate.positive else repaired.positive
            val repairedChars = if (useRefined) refinedCandidate.characters else repaired.characters
            val repairedCharNegs = if (useRefined) refinedCandidate.characterNegatives else repaired.characterNegatives
            val refinedWarnings = if (useRefined) refinedCandidate.warnings else emptyList()
            val multiChanged = repairedPositive != frozen.positive ||
                repairedChars != frozen.character ||
                repairedCharNegs != frozen.characterNegativePrompts
            if (!frozen.draft && !multiChanged) return@withLock frozen
            if (repairedPositive.isBlank() || repairedChars.any { it.isBlank() }) {
                throw IllegalStateException("提示词清洗后为空，已停止该镜头并标记失败。")
            }
            StPresetFrozenPrompt.validate(
                repairedPositive, repaired.negative, repairedChars, caps, allowNonTag = true
            )
            val updatedCenters = if (!useRefined || refinedCandidate.centers.isEmpty()) emptyList()
            else StPresetFrozenPrompt.parseCenters(refinedCandidate.centers)
            val updatedRecipe = frozen.recipe.copy(
                promptOverride = repairedPositive,
                style = frozen.recipe.style.copy(negative = repaired.negative),
                frozenCharacterPrompts = repairedChars,
                characterCenters = if (updatedCenters.isNotEmpty()) updatedCenters else frozen.recipe.characterCenters,
                characterNegativePrompts = repairedCharNegs
            )
            val updatedFp = sessionFingerprint(session.input)
            val repairedFrozen = frozen.copy(
                recipe = updatedRecipe,
                baseRecipe = updatedRecipe,
                positive = repairedPositive,
                negative = repaired.negative,
                character = repairedChars,
                characterNegativePrompts = repairedCharNegs,
                warnings = (frozen.warnings + refinedWarnings).distinct(),
                draft = false,
                approvedInputFingerprint = updatedFp,
                fingerprint = fingerprint(updatedFp + updatedRecipe.encode())
            )
            runtime.service.gateway.validateReview(session.input, repairedFrozen)
            runtime.sessions.update(sessionId) { current ->
                current.copy(shots = current.shots.map { item ->
                    if (item.id != shotId) item else item.copy(
                        versions = item.versions.map { v ->
                            if (v.id == active.id) v.copy(frozenPrompt = repairedFrozen, error = "") else v
                        }
                    )
                })
            }
            repairedFrozen
        }
        if (approvedPrompt == null) {
            markShotFailed(runtime, sessionId, shotId, IllegalStateException("提示词分析结果为空，已标记失败。"))
            false
        } else {
            runtime.service.approve(sessionId, shotId, approvedPrompt.fingerprint)
            true
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        markShotFailed(runtime, sessionId, shotId, error)
        false
    }
    if (!approved) return
    val sessionInput = runtime.sessions.get(sessionId).input
    val liveBookId = sessionInput.bookId
    val liveChapterIndex = sessionInput.chapterIndex
    val runGenerate: suspend () -> Unit = {
        runtime.service.generateSingleApprovedShot(
            sessionId = sessionId,
            shotId = shotId,
            continueOnShotFailure = true,
            beforeImageRequest = { key, count ->
                callbackMutex.withLock { progress.beforeImageRequest(key, count) }
            },
            onImageRequestSettled = { key ->
                callbackMutex.withLock { progress.imageRequestFinished(key) }
            },
            onImageGenerated = { expected, generated ->
                callbackMutex.withLock {
                    IllustrationLiveProgressStore.updateCounts(
                        liveBookId, liveChapterIndex, completedImages = generated, totalImages = expected
                    )
                    progress.imageGenerated(sessionId, expected, generated)
                }
            },
            onShotCandidateReady = { readyId ->
                if (autoAdopt) {
                    callbackMutex.withLock { adoptStreamedShot(runtime, sessionId, readyId, progress, liveBookId, liveChapterIndex) }
                }
            }
        )
    }
    if (priorityGate != null && imagePriority != null) {
        priorityGate.withPermit(maxConcurrency, imagePriority) { runGenerate() }
    } else {
        permits.withPermit { runGenerate() }
    }
    if (interShotCooldownMillis > 0L) {
        if (interShotCooldown != null) interShotCooldown(interShotCooldownMillis)
        else delay(interShotCooldownMillis)
    }
}

private suspend fun adoptStreamedShot(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    shotId: String,
    progress: IllustrationAutomationProgress,
    bookId: Long,
    chapterIndex: Int
) {
    IllustrationLiveProgressStore.updateCounts(bookId, chapterIndex, stage = ChapterLiveStage.ADOPTING)
    progress.beforeAutomaticAdoption()
    val result = runtime.service.adoptSelected(sessionId, listOf(shotId))
    if (result.failed.isEmpty()) {
        val adopted = runtime.sessions.get(sessionId).shots.count { it.status == ShotStatus.ADOPTED }
        IllustrationLiveProgressStore.updateCounts(bookId, chapterIndex, adoptedImages = adopted, stage = ChapterLiveStage.DRAWING)
        progress.imagesAdopted(sessionId, adopted)
    } else {
        val reason = result.failed.firstOrNull()?.second.orEmpty().ifBlank { "自动采用插图失败。" }
        markShotFailed(runtime, sessionId, shotId, IllegalStateException(reason))
    }
}

private suspend fun markShotFailed(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    shotId: String,
    error: Exception
) = withContext(NonCancellable) {
    val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    runCatching {
        runtime.service.sessionLock(sessionId).withLock {
            runtime.sessions.update(sessionId) { current ->
                current.copy(shots = current.shots.map { shot ->
                    if (shot.id != shotId) shot else {
                        val active = shot.activeVersionOrNull()
                        val activeStatus = active?.status
                        if (activeStatus in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED)) return@map shot
                        val activeId = shot.activeVersionId
                        val versions = if (activeId != null && active != null) {
                            shot.versions.map { version ->
                                if (version.id == activeId) version.copy(status = ShotStatus.FAILED, error = detail) else version
                            }
                        } else {
                            shot.versions + ShotVersion(
                                id = UUID.randomUUID().toString(),
                                frozenPrompt = FrozenPrompt(
                                    recipe = current.input.recipe,
                                    positive = shot.summary,
                                    negative = "",
                                    character = emptyList(),
                                    loreFingerprint = current.input.lore.fingerprint,
                                    configFingerprint = current.input.configFingerprint,
                                    bodyHash = current.input.bodyHash,
                                    fingerprint = "",
                                    approvedInputFingerprint = sessionFingerprint(current.input),
                                    baseRecipe = current.input.recipe
                                ),
                                status = ShotStatus.FAILED,
                                createdAt = System.currentTimeMillis(),
                                error = detail
                            )
                        }
                        shot.copy(
                            status = ShotStatus.FAILED,
                            versions = versions,
                            activeVersionId = activeId ?: versions.last().id
                        )
                    }
                })
            }
        }
    }
}

private fun com.mozhi.reader.ai.illustrationv2.PlannedShot.activeVersionOrNull() =
    versions.firstOrNull { it.id == activeVersionId }
