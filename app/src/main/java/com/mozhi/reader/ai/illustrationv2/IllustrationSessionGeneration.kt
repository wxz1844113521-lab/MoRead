package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private data class ShotRunResult(
    val candidateReady: Boolean = false,
    val sent: Boolean = false,
    val aborted: Boolean = false
)

internal suspend fun IllustrationSessionService.runGenerateApproved(
    sessionId: String,
    shotIds: List<String>,
    candidatesPerShot: Int = 1,
    beforeImageRequest: suspend (requestKey: String, count: Int) -> Unit = { _, _ -> },
    onImageRequestSettled: suspend (requestKey: String) -> Unit = {},
    onImageGenerated: suspend (expectedImages: Int, generatedImages: Int) -> Unit = { _, _ -> },
    continueOnShotFailure: Boolean = false,
    onShotCandidateReady: suspend (shotId: String) -> Unit = {},
    interShotCooldownMillis: Long = 0L,
    interShotCooldown: suspend (Long) -> Unit = { delay(it) },
    concurrency: Int = 1,
    imagePriority: ImagePriorityRequest? = null,
    priorityGate: ChapterImagePriorityGate = ChapterImagePriorityGate.shared
) {
    val limit = concurrency.coerceIn(1, 4)
    val orderedIds = sessionLock(sessionId).withLock {
        require(candidatesPerShot in 1..4) { "每镜候选数只支持 1 到 4 张。" }
        require(shotIds.isNotEmpty() && shotIds.distinct().size == shotIds.size)
        val session = repository.get(sessionId)
        validate(session)
        require(session.status != SessionStatus.RUNNING)
        require(shotIds.all { id -> session.shots.any { it.id == id && it.status in setOf(ShotStatus.APPROVED, ShotStatus.PAUSED) } })
        repository.update(sessionId) { applyApprovedGenerationStart(it, shotIds, candidatesPerShot) }
        val offsets = session.input.passages.associate { it.id to it.startOffset }
        session.shots.filter { it.id in shotIds }.sortedWith(
            compareBy<PlannedShot> { shot ->
                shot.passageIds.minOfOrNull { offsets[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE
            }.thenBy { it.order }
        ).map { it.id }
    }
    withActiveGeneratingSession(sessionId) {
        try {
            val callbackMutex = Mutex()
        val guardedBeforeRequest: suspend (String, Int) -> Unit = { key, count ->
            callbackMutex.withLock { beforeImageRequest(key, count) }
        }
        val guardedImageGenerated: suspend (Int, Int) -> Unit = { expected, generated ->
            callbackMutex.withLock { onImageGenerated(expected, generated) }
        }
        val guardedRequestSettled: suspend (String) -> Unit = { key ->
            callbackMutex.withLock { onImageRequestSettled(key) }
        }
        val guardedCandidateReady: suspend (String) -> Unit = { readyId ->
            callbackMutex.withLock { onShotCandidateReady(readyId) }
        }
        if (limit == 1) {
            var aborted = false
            orderedIds.forEachIndexed { index, shotId ->
                if (!aborted) {
                    val result = if (imagePriority != null) {
                        priorityGate.withPermit(limit, imagePriority) {
                            generateApprovedShot(
                                sessionId, shotId, continueOnShotFailure,
                                guardedBeforeRequest, guardedImageGenerated, guardedCandidateReady,
                                guardedRequestSettled
                            )
                        }
                    } else {
                        generateApprovedShot(
                            sessionId, shotId, continueOnShotFailure,
                            guardedBeforeRequest, guardedImageGenerated, guardedCandidateReady,
                            guardedRequestSettled
                        )
                    }
                    if (result.aborted) aborted = true
                    if (!aborted && result.sent && interShotCooldownMillis > 0L) {
                        val latest = repository.get(sessionId)
                        if (latest.status != SessionStatus.PAUSED &&
                            latest.hasPendingGenerationAfter(orderedIds, index)) {
                            interShotCooldown(interShotCooldownMillis)
                        }
                    }
                }
            }
        } else {
            val permits = Semaphore(limit)
            val aborted = AtomicBoolean(false)
            coroutineScope {
                orderedIds.forEach { shotId ->
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        val runShot: suspend () -> Unit = {
                            if (!aborted.get()) {
                                val result = generateApprovedShot(
                                    sessionId, shotId, continueOnShotFailure,
                                    guardedBeforeRequest, guardedImageGenerated, guardedCandidateReady,
                                    guardedRequestSettled
                                )
                                if (result.aborted) aborted.set(true)
                            }
                        }
                        if (imagePriority != null) {
                            priorityGate.withPermit(limit, imagePriority) { runShot() }
                        } else {
                            permits.withPermit { runShot() }
                        }
                    }
                }
            }
        }
        sessionLock(sessionId).withLock {
            repository.update(sessionId, ::applyCompletedGenerationSession)
        }
        } finally {
            withContext(NonCancellable) {
                sessionLock(sessionId).withLock {
                    repository.update(sessionId, ::applyInterruptedGenerationCleanup)
                }
            }
        }
    }
}

/**
 * Concurrent streaming helper: generates and optionally reports a single approved shot inside an
 * active streaming session without requiring the whole session to exit [SessionStatus.RUNNING].
 * Callers must pass mutex-guarded progress callbacks and bound concurrency with a [Semaphore].
 */
internal suspend fun IllustrationSessionService.generateSingleApprovedShot(
    sessionId: String,
    shotId: String,
    continueOnShotFailure: Boolean = true,
    beforeImageRequest: suspend (requestKey: String, count: Int) -> Unit = { _, _ -> },
    onImageRequestSettled: suspend (requestKey: String) -> Unit = {},
    onImageGenerated: suspend (expectedImages: Int, generatedImages: Int) -> Unit = { _, _ -> },
    onShotCandidateReady: suspend (shotId: String) -> Unit = {}
): Boolean = withActiveGeneratingSession(sessionId) {
    generateApprovedShot(
        sessionId = sessionId,
        shotId = shotId,
        continueOnShotFailure = continueOnShotFailure,
        beforeImageRequest = beforeImageRequest,
        onImageGenerated = onImageGenerated,
        onShotCandidateReady = onShotCandidateReady,
        onImageRequestSettled = onImageRequestSettled
    ).candidateReady
}

private suspend fun IllustrationSessionService.generateApprovedShot(
    sessionId: String,
    shotId: String,
    continueOnShotFailure: Boolean,
    beforeImageRequest: suspend (String, Int) -> Unit,
    onImageGenerated: suspend (Int, Int) -> Unit,
    onShotCandidateReady: suspend (String) -> Unit,
    onImageRequestSettled: suspend (String) -> Unit,
    transientRetryDelayMillis: Long = TRANSIENT_SHOT_RETRY_DELAY_MILLIS,
    transientRetrySleeper: (suspend (Long) -> Unit)? = null
): ShotRunResult {
    var candidateReady = false
    var shotSent = false
    var transientRetried = false
    while (true) {
        val step = prepareNextCandidateStep(sessionId, shotId)
        when (step) {
            ShotCandidateStep.Paused -> return ShotRunResult(sent = shotSent, aborted = true)
            ShotCandidateStep.Ready -> {
                candidateReady = true
                break
            }
            is ShotCandidateStep.Send -> {
                var sending = false
                var requestStarted = false
                try {
                    val asset = gateway.generate(
                        step.input,
                        step.shot,
                        step.version.frozenPrompt,
                        beforeSend = {
                            val latest = repository.get(sessionId)
                            if (latest.status == SessionStatus.PAUSED) throw SessionPausedException()
                            validate(latest)
                            val latestVersion = latest.shots.first { it.id == shotId }.activeVersion()
                            require(
                                latestVersion.status == ShotStatus.QUEUED ||
                                    (sending && latestVersion.status == ShotStatus.REQUESTING)
                            )
                            val checkPrompt = latestVersion.frozenPrompt
                            require(checkPrompt.recipe.encode() == step.version.frozenPrompt.recipe.encode()) {
                                "审核内容已变化，请重新审核。"
                            }
                            gateway.validateReview(latest.input, checkPrompt)
                        },
                        onSending = {
                            val firstAttemptInShot = !requestStarted
                            if (firstAttemptInShot) {
                                beforeImageRequest(step.requestKey, 1)
                                requestStarted = true
                            }
                            sessionLock(sessionId).withLock {
                                val latest = repository.get(sessionId)
                                if (latest.status == SessionStatus.PAUSED) throw SessionPausedException()
                                validate(latest)
                                val latestVersion = latest.shots.first { it.id == shotId }.activeVersion()
                                require(
                                    latestVersion.status == ShotStatus.QUEUED ||
                                        (sending && latestVersion.status == ShotStatus.REQUESTING)
                                )
                                val checkPrompt = latestVersion.frozenPrompt
                                require(checkPrompt.recipe.encode() == step.version.frozenPrompt.recipe.encode()) {
                                    "审核内容已变化，请重新审核。"
                                }
                                gateway.validateReview(latest.input, checkPrompt)
                                if (!sending) {
                                    repository.update(sessionId) { current ->
                                        if (current.status == SessionStatus.PAUSED) throw SessionPausedException()
                                        current.copy(currentShotId = shotId, shots = current.shots.map {
                                            if (it.id == shotId) it.replaceVersion(latestVersion.copy(status = ShotStatus.REQUESTING)) else it
                                        })
                                    }
                                    sending = true
                                    shotSent = true
                                }
                            }
                        }
                    )
                    require(gateway.assetExists(asset)) { "生成结果文件不存在。" }
                    val updated = withContext(NonCancellable) {
                        sessionLock(sessionId).withLock {
                            val latest = repository.get(sessionId).shots.first { it.id == shotId }.activeVersion()
                            val list = latest.candidateAssets() + asset
                            val complete = list.size >= step.requested
                            val index = latest.selectedCandidateIndex.coerceIn(0, list.lastIndex)
                            setVersion(sessionId, shotId, latest.copy(
                                candidates = list,
                                asset = list[index],
                                selectedCandidateIndex = index,
                                status = if (complete) ShotStatus.CANDIDATE else ShotStatus.QUEUED
                            ))
                            repository.get(sessionId)
                        }
                    }
                    val generated = updated.shots.sumOf { shot ->
                        shot.versions.sumOf { it.candidateAssets().size }
                    }
                    onImageGenerated(updated.shots.size, generated)
                } catch (error: Exception) {
                    val canRetryTransient = !transientRetried && shouldRetryTransientShotError(error)
                    if (canRetryTransient) {
                        transientRetried = true
                        val resetToQueued = withContext(NonCancellable) {
                            sessionLock(sessionId).withLock {
                                val latest = repository.get(sessionId)
                                val persisted = latest.shots.first { it.id == shotId }.activeVersion()
                                if (latest.status == SessionStatus.PAUSED || persisted.status == ShotStatus.CANDIDATE) {
                                    false
                                } else {
                                    setVersion(sessionId, shotId, persisted.copy(status = ShotStatus.QUEUED))
                                    true
                                }
                            }
                        }
                        if (resetToQueued) {
                            if (transientRetryDelayMillis > 0L) {
                                if (transientRetrySleeper != null) transientRetrySleeper(transientRetryDelayMillis)
                                else delay(transientRetryDelayMillis)
                            }
                            continue
                        }
                    }
                    val resolved = withContext(NonCancellable) {
                        sessionLock(sessionId).withLock {
                            val persisted = repository.get(sessionId).shots.first { it.id == shotId }.activeVersion()
                            val disposition = shotFailureDisposition(error, persisted, sending, continueOnShotFailure)
                            if (disposition.versionStatus != ShotStatus.CANDIDATE) {
                                setVersion(sessionId, shotId, persisted.copy(
                                    status = disposition.versionStatus,
                                    error = error.message.orEmpty()
                                ))
                            }
                            if (disposition.abortSession) {
                                repository.update(sessionId) { current ->
                                    current.copy(
                                        status = disposition.sessionStatus ?: SessionStatus.INTERRUPTED,
                                        currentShotId = null,
                                        shots = current.shots.map {
                                            if (it.status == ShotStatus.QUEUED) {
                                                it.replaceVersion(it.activeVersion().copy(status = ShotStatus.PAUSED))
                                            } else it
                                        }
                                    )
                                }
                            }
                            disposition
                        }
                    }
                    if (error is CancellationException) throw error
                    if (resolved.abortSession) return ShotRunResult(sent = shotSent, aborted = true)
                    candidateReady = resolved.versionStatus == ShotStatus.CANDIDATE
                    break
                } finally {
                    if (requestStarted) {
                        withContext(NonCancellable) { onImageRequestSettled(step.requestKey) }
                    }
                }
            }
        }
    }
    if (candidateReady) onShotCandidateReady(shotId)
    return ShotRunResult(candidateReady = candidateReady, sent = shotSent)
}

internal const val TRANSIENT_SHOT_RETRY_DELAY_MILLIS = 1_200L
