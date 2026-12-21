package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal suspend fun processStreamingShotBatch(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    shotIds: List<String>,
    progress: IllustrationAutomationProgress,
    immersive: Boolean,
    concurrency: Int,
    interShotCooldownMillis: Long,
    interShotCooldown: suspend (Long) -> Unit
) {
    val approvedIds = ArrayList<String>()
    for (shotId in shotIds) {
        try {
            runtime.service.analyze(sessionId, shotId)
            val afterAnalyze = runtime.sessions.get(sessionId).shots.first { it.id == shotId }
            val frozen = afterAnalyze.activeVersionOrNull()?.frozenPrompt
            if (frozen != null && !frozen.draft) {
                runtime.service.approve(sessionId, shotId, frozen.fingerprint)
                approvedIds += shotId
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            markShotFailed(runtime, sessionId, shotId, error)
        }
    }
    if (approvedIds.isEmpty()) return
    runtime.service.generateApproved(
        sessionId,
        approvedIds,
        candidatesPerShot = 1,
        beforeImageRequest = progress::beforeImageRequest,
        onImageRequestSettled = progress::imageRequestFinished,
        onImageGenerated = { expected, generated ->
            progress.imageGenerated(sessionId, expected, generated)
        },
        continueOnShotFailure = true,
        onShotCandidateReady = { readyId ->
            if (immersive) adoptStreamedShot(runtime, sessionId, readyId, progress)
        },
        interShotCooldownMillis = interShotCooldownMillis,
        interShotCooldown = interShotCooldown,
        concurrency = concurrency.coerceIn(1, 4)
    )
}

private suspend fun adoptStreamedShot(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    shotId: String,
    progress: IllustrationAutomationProgress
) {
    progress.beforeAutomaticAdoption()
    val result = runtime.service.adoptSelected(sessionId, listOf(shotId))
    if (result.failed.isEmpty()) {
        val adopted = runtime.sessions.get(sessionId).shots.count { it.status == ShotStatus.ADOPTED }
        progress.imagesAdopted(sessionId, adopted)
    } else {
        val reason = result.failed.firstOrNull()?.second.orEmpty()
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

private fun com.mozhi.reader.ai.illustrationv2.PlannedShot.activeVersionOrNull() =
    versions.firstOrNull { it.id == activeVersionId }
