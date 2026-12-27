package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.illustrationv2.ChapterFloorSplitter
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.media.ImageDispatchExecutor
import com.mozhi.reader.ai.media.ImageSchemePacingContext
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import com.mozhi.reader.core.illustration.automation.resolveChapterShotLimit
import com.mozhi.reader.core.illustration.automation.resolveEffectiveStChapterShotLimit
import com.mozhi.reader.feature.illustrationautomation.DEFAULT_IMAGE_COOLDOWN_MILLIS
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import com.mozhi.reader.feature.illustrationautomation.illustrationDensityLimit
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Streaming "plan -> generate -> embed per shot" coordinator.
 * Connects streaming chapter planners (ST multi-image or Builtin multi-shot) to an async
 * single-shot consumer via a Kotlin [Channel], so shot #1 begins generating and embeds into the
 * reader as soon as its block closes rather than waiting for all remaining floors/shots.
 */
@Singleton
class StreamingChapterIllustrationPipeline @Inject constructor(
    private val runtime: NovelAiIllustrationRuntime,
    private val throttle: IllustrationPlanningThrottle,
    private val promptResolver: IllustrationPromptClientResolver
) {
    private data class StreamedShotEnvelope(
        val presetId: String,
        val presetName: String,
        val stImage: StDirectorImage,
        val passage: SelectedPassage,
        val proposal: ProposedShot,
        val loreHits: List<FrozenLoreHit>,
        val expectedTotalHint: Int
    )

    /**
     * Runs the streaming pipeline for [task] when [policy] generates immediately (AUTO/IMMERSIVE).
     * Returns `null` if streaming produced zero shots before failing so the caller can fall back to
     * the legacy batch/pickChapter path.
     */
    suspend fun processChapter(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        interShotCooldownMillis: Long = DEFAULT_IMAGE_COOLDOWN_MILLIS,
        interShotCooldown: (suspend (Long) -> Unit)? = null,
        onPlanningCompleted: () -> Unit = {},
        planningConcurrency: Int = 1,
        priorityGate: ChapterImagePriorityGate = ChapterImagePriorityGate.shared
    ): IllustrationAutomationOutcome? {
        if (task.sessionId.isNotBlank()) return null
        if (policy.mode !in setOf(IllustrationAutomationMode.AUTO_ILLUSTRATION, IllustrationAutomationMode.IMMERSIVE)) {
            return null
        }
        val chapter = runtime.context(task.bookId, task.chapterIndex, fullChapterAuthorized = true, includeSoftCharacters = true)
        require(hostFingerprint(chapter.body) == task.sourceFingerprint) { "CHAPTER_CHANGED" }
        val chapterNsfw = ChapterNsfwRoutingSupport.resolveChapterNsfw(runtime, chapter.body, chapter.chapterTitle)
        val effectiveChapter = if (chapterNsfw) {
            runtime.context(task.bookId, task.chapterIndex, fullChapterAuthorized = true, includeSoftCharacters = true, isNsfw = true)
        } else chapter
        val selections = effectiveChapter.characters.mapNotNull { ch ->
            ch.appearances.firstOrNull()?.let { HostCharacterSelection(ch.key, it.id) }
        }
        val preferredSchemeId = runtime.activeNovelAiSchemeId(effectiveChapter.schemes)
        val schemeId = ChapterNsfwRoutingSupport.resolveChapterSchemeId(runtime, preferredSchemeId, chapterNsfw)
        val activeStPreset = runtime.activeStDirectorPreset()
        val hasStPreset = activeStPreset != null
        val configuredLimit = resolveChapterShotLimit(runtime.executionSettings.current().maxShotsPerChapter, effectiveChapter.body.length, policy)
        val stHardLimit = if (hasStPreset) {
            resolveEffectiveStChapterShotLimit(runtime.executionSettings.current().maxShotsPerChapter, effectiveChapter.body.length, policy, activeStPreset)
        } else null
        val builtinLimit = configuredLimit ?: illustrationDensityLimit(policy, effectiveChapter.body.length)
        val expectedStHint = stHardLimit ?: 4
        val chapterHardCap = if (hasStPreset) stHardLimit else builtinLimit
        val channel = Channel<StreamedShotEnvelope>(Channel.UNLIMITED)
        var producerError: Exception? = null
        var emittedAny = false
        val planningNotified = AtomicBoolean(false)
        fun notifyPlanningCompleted() {
            if (planningNotified.compareAndSet(false, true)) onPlanningCompleted()
        }
        val isCurrentOrigin = task.origin == IllustrationAutomationTask.Origin.CURRENT
        val preGenConfig = if (isCurrentOrigin) null else BookPreGenSessionRegistry.shared.activeConfig(task.bookId)
        val effectivePlanningConcurrency = if (preGenConfig != null) {
            maxOf(preGenConfig.pacing.effectivePlanningConcurrency(), planningConcurrency.coerceIn(1, 4))
        } else {
            planningConcurrency.coerceIn(1, 4)
        }
        val effectiveCooldownMillis = if (preGenConfig != null) {
            preGenConfig.pacing.effectiveCooldownMillis(interShotCooldownMillis)
        } else {
            interShotCooldownMillis.coerceAtLeast(0L)
        }
        val imagePriority = ImagePriorityRequest(
            isCurrentOrigin = isCurrentOrigin,
            chapterIndex = task.chapterIndex,
            bookId = task.bookId
        )

        progress.beforeTextAnalysis()
        IllustrationLiveProgressStore.beginStage(
            task.bookId, task.chapterIndex, ChapterLiveStage.PLANNING, nsfwRouted = chapterNsfw
        )
        return try {
            coroutineScope {
            val producer = launch {
                try {
                    if (hasStPreset) {
                        throttle.plan(effectivePlanningConcurrency) {
                            StDirectorHostSupport.streamStDirectorChapter(
                                runtime = runtime,
                                bookId = task.bookId,
                                chapterIndex = task.chapterIndex,
                                selections = selections,
                                schemeId = schemeId,
                                instruction = "",
                                fullChapterAuthorized = true,
                                random = Random.Default,
                                flexibleAnchors = true,
                                isNsfw = chapterNsfw,
                                policy = policy
                            ) { shot ->
                                emittedAny = true
                                channel.trySend(
                                    StreamedShotEnvelope(
                                        presetId = shot.presetId,
                                        presetName = shot.presetName,
                                        stImage = shot.image,
                                        passage = shot.passage,
                                        proposal = shot.proposal,
                                        loreHits = shot.loreHits,
                                        expectedTotalHint = expectedStHint
                                    )
                                )
                            }
                        }
                    } else {
                        val streamCaps = runCatching { runtime.clients.imageGeneration(schemeId).client.capabilities }
                            .getOrElse { com.mozhi.reader.ai.media.ImageCapabilities(tags = true, perCharacterPrompt = true) }
                        throttle.plan(effectivePlanningConcurrency) {
                            promptResolver.runWithContentFilterFallback(isNsfw = chapterNsfw, role = ModelRole.IMAGE_PROMPT) { chat ->
                                BuiltinMultiShotChapterRunner.runStreaming(
                                    runtime = runtime, chat = chat, bookId = task.bookId, chapterIndex = task.chapterIndex,
                                    selections = selections, schemeId = schemeId, instruction = "",
                                    fullChapterAuthorized = true, imageLimit = builtinLimit,
                                    maxFloorChars = ChapterFloorSplitter.DEFAULT_MAX_FLOOR_CHARS, isNsfw = chapterNsfw
                                ) { compiled, loreHits, totalLimit ->
                                    emittedAny = true
                                    val stImage = BuiltinMultiShotChapterRunner.toStDirectorImage(
                                        compiled, streamCaps.perCharacterPrompt, streamCaps.tags, streamCaps.multilingual
                                    )
                                    val proposal = ProposedShot(
                                        passageIds = listOf(compiled.passage.id),
                                        summary = compiled.summary,
                                        suggestedFraming = compiled.size,
                                        characterKeys = compiled.characterKeys
                                    )
                                    channel.trySend(
                                        StreamedShotEnvelope(
                                            presetId = "builtin-multi-shot",
                                            presetName = "内置单次多镜规划",
                                            stImage = stImage,
                                            passage = compiled.passage,
                                            proposal = proposal,
                                            loreHits = loreHits,
                                            expectedTotalHint = totalLimit
                                        )
                                    )
                                }
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    producerError = error
                } finally {
                    channel.close()
                    if (emittedAny) notifyPlanningCompleted()
                }
            }

            val first = channel.receiveCatching().getOrNull()
            if (first == null) {
                producer.join()
                if (hasStPreset && producerError != null) throw producerError
                if (!hasStPreset && producerError != null) {
                    // Let caller handle builtin fallback / transient error preservation.
                    throw producerError
                }
                return@coroutineScope null
            }

            val session = createInitialSession(
                bookId = task.bookId,
                chapterIndex = task.chapterIndex,
                body = effectiveChapter.body,
                readableEnd = effectiveChapter.readableEnd,
                selections = selections,
                schemeId = schemeId,
                first = first,
                isNsfw = chapterNsfw
            )
            // Register before marking RUNNING so a concurrent chapter's recover() never flags this session INTERRUPTED.
            runtime.service.activeGeneratingSessions.add(session.id)
            val autoAdopt = policy.mode == IllustrationAutomationMode.IMMERSIVE ||
                policy.mode == IllustrationAutomationMode.AUTO_ILLUSTRATION
            var pipelineCompletedNormally = false
            val finalSession = try {
                runtime.service.sessionLock(session.id).withLock {
                    runtime.sessions.update(session.id) { current ->
                        current.copy(status = SessionStatus.RUNNING)
                    }
                }
                progress.analysisPrepared(session.id, first.expectedTotalHint.coerceAtLeast(1))

                val userConcurrency = runtime.executionSettings.current().imageConcurrency.coerceIn(1, 4)
                val perSchemeConcurrency = preGenConfig?.pacing?.effectiveImageConcurrency(userConcurrency) ?: userConcurrency
                val compatibleSchemes = ImageDispatchExecutor.countCompatibleRotationChannels(runtime.clients, runtime.apiSettings, schemeId, chapterNsfw)
                val concurrency = ImageDispatchExecutor.resolveEffectiveTotalConcurrency(perSchemeConcurrency, compatibleSchemes)
                val workerCooldown = if (compatibleSchemes >= 2 && interShotCooldown == null) 0L else effectiveCooldownMillis
                val pacingContext = ImageSchemePacingContext(perSchemeConcurrency, effectiveCooldownMillis)
                val permits = Semaphore(concurrency)
                val callbackMutex = Mutex()
                val workerJobs = ArrayList<Job>()
                var knownTotalHint = first.expectedTotalHint.coerceAtLeast(1)

                fun launchShotWorker(shotId: String) {
                    workerJobs += launch(pacingContext) {
                        processSingleStreamingShot(
                            runtime = runtime, sessionId = session.id, shotId = shotId, progress = progress,
                            callbackMutex = callbackMutex, permits = permits, autoAdopt = autoAdopt,
                            priorityGate = priorityGate, imagePriority = imagePriority, maxConcurrency = concurrency,
                            interShotCooldownMillis = workerCooldown, interShotCooldown = interShotCooldown
                        )
                    }
                }

                // Shot #1 starts generating immediately without waiting for shot #2..N from the LLM stream.
                launchShotWorker(session.shots.first().id)
                IllustrationLiveProgressStore.updateCounts(
                    task.bookId, task.chapterIndex, totalImages = knownTotalHint, stage = ChapterLiveStage.DRAWING
                )

                var acceptedShots = 1
                while (true) {
                    val next = channel.receiveCatching().getOrNull() ?: break
                    val batch = mutableListOf(next)
                    while (true) {
                        val extra = channel.tryReceive().getOrNull() ?: break
                        batch += extra
                    }
                    val remainingCap = chapterHardCap?.let { (it - acceptedShots).coerceAtLeast(0) }
                    if (remainingCap == 0) continue
                    val ordered = batch.sortedBy { it.passage.startOffset }.let { list ->
                        if (remainingCap != null) list.take(remainingCap) else list
                    }
                    if (ordered.isEmpty()) continue
                    val addedIds = appendStreamedShots(session.id, effectiveChapter.body, effectiveChapter.readableEnd, ordered)
                    acceptedShots += addedIds.size
                    val currentShotCount = runtime.service.sessionLock(session.id).withLock {
                        runtime.sessions.get(session.id).shots.size
                    }
                    if (currentShotCount > knownTotalHint) {
                        knownTotalHint = currentShotCount
                        IllustrationLiveProgressStore.updateCounts(
                            task.bookId, task.chapterIndex, totalImages = knownTotalHint
                        )
                        callbackMutex.withLock {
                            progress.analysisPrepared(session.id, knownTotalHint)
                        }
                    }
                    addedIds.forEach(::launchShotWorker)
                }

                producer.join()
                workerJobs.joinAll()
                pipelineCompletedNormally = true
                runtime.service.sessionLock(session.id).withLock {
                    runtime.sessions.update(session.id) { current ->
                        com.mozhi.reader.ai.illustrationv2.applyCompletedGenerationSession(current)
                    }
                }
            } finally {
                runtime.service.activeGeneratingSessions.remove(session.id)
                if (!pipelineCompletedNormally) {
                    withContext(NonCancellable) {
                        runCatching {
                            runtime.service.sessionLock(session.id).withLock {
                                runtime.sessions.update(session.id) { current ->
                                    if (current.status == SessionStatus.RUNNING) {
                                        current.copy(status = SessionStatus.INTERRUPTED, currentShotId = null)
                                    } else current
                                }
                            }
                        }
                    }
                }
            }
            if (finalSession.shots.any { it.status == ShotStatus.UNKNOWN || it.activeVersionOrNull()?.status == ShotStatus.UNKNOWN }) {
                return@coroutineScope IllustrationAutomationOutcome.UNKNOWN_RESULT
            }
            if (finalSession.shots.any { it.status == ShotStatus.PAUSED || it.activeVersionOrNull()?.status == ShotStatus.PAUSED }) {
                return@coroutineScope IllustrationAutomationOutcome.PAUSED
            }
            if (finalSession.shots.any { it.status == ShotStatus.FAILED || it.activeVersionOrNull()?.status == ShotStatus.FAILED }) {
                return@coroutineScope IllustrationAutomationOutcome.FAILED
            }
            if (finalSession.shots.any { it.status == ShotStatus.REVIEW && it.activeVersionOrNull()?.frozenPrompt?.draft == true }) {
                return@coroutineScope IllustrationAutomationOutcome.NEEDS_APPROVAL
            }
            if (producerError != null && !emittedAny) {
                throw producerError
            }
            if (!autoAdopt) {
                return@coroutineScope IllustrationAutomationOutcome.NEEDS_ADOPTION
            }
            if (finalSession.shots.all { it.status == ShotStatus.ADOPTED }) {
                IllustrationAutomationOutcome.COMPLETED
            } else {
                IllustrationAutomationOutcome.NEEDS_ADOPTION
            }
            }
        } finally {
            IllustrationLiveProgressStore.clear(task.bookId, task.chapterIndex)
        }
    }

    private suspend fun createInitialSession(
        bookId: Long,
        chapterIndex: Int,
        body: String,
        readableEnd: Int,
        selections: List<HostCharacterSelection>,
        schemeId: String,
        first: StreamedShotEnvelope,
        isNsfw: Boolean = false
    ): GenerationSession {
        val normalizedPassage = first.passage.copy(id = "st-img-0")
        val normalizedImage = first.stImage.copy(order = 0)
        val normalizedProposal = first.proposal.copy(passageIds = listOf(normalizedPassage.id))
        val base = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
            runtime.snapshot(
                bookId = bookId,
                chapterIndex = chapterIndex,
                passages = listOf(normalizedPassage),
                selections = selections,
                schemeId = schemeId,
                instruction = "",
                fullChapterAuthorized = true
            ),
            isNsfw
        )
        val input = base.copy(
            stDirector = StDirectorSnapshot(
                presetId = first.presetId,
                presetName = first.presetName,
                images = listOf(normalizedImage),
                loreHits = first.loreHits
            )
        )
        val window = LoreMatcher.windowBefore(body, normalizedPassage.startOffset, readableEnd)
        return runtime.sessions.create(
            input = input,
            groups = listOf(listOf(normalizedPassage.id)),
            proposals = listOf(normalizedProposal),
            windows = listOf(window)
        )
    }

    private suspend fun appendStreamedShots(
        sessionId: String,
        body: String,
        readableEnd: Int,
        batch: List<StreamedShotEnvelope>
    ): List<String> = withContext(NonCancellable) {
        val addedIds = ArrayList<String>(batch.size)
        runtime.service.sessionLock(sessionId).withLock {
            runtime.sessions.update(sessionId) { current ->
                val startOrder = current.shots.size
                val preparedPassages = batch.mapIndexed { idx, item ->
                    item.passage.copy(id = "st-img-${startOrder + idx}", stableAnchor = "")
                }
                val verifiedPassages = validateHostPassages(
                    body = body,
                    readableEnd = readableEnd,
                    chapterIndex = current.input.chapterIndex,
                    passages = preparedPassages
                )
                val newPassages = current.input.passages + verifiedPassages
                val existingSnap = current.input.stDirector
                val newSnap = existingSnap?.copy(
                    images = existingSnap.images + batch.mapIndexed { i, item ->
                        item.stImage.copy(order = startOrder + i)
                    }
                )
                val newInput = current.input.copy(passages = newPassages, stDirector = newSnap)
                val newFingerprint = sessionFingerprint(newInput)
                val updatedExistingShots = current.shots.map { shot ->
                    shot.copy(
                        versions = shot.versions.map { v ->
                            v.copy(
                                frozenPrompt = v.frozenPrompt.copy(
                                    approvedInputFingerprint = newFingerprint,
                                    fingerprint = fingerprint(newFingerprint + v.frozenPrompt.recipe.encode())
                                )
                            )
                        }
                    )
                }
                val newShots = batch.mapIndexed { idx, item ->
                    val id = UUID.randomUUID().toString()
                    addedIds += id
                    val passage = verifiedPassages[idx]
                    PlannedShot(
                        id = id,
                        order = startOrder + idx,
                        passageIds = listOf(passage.id),
                        summary = item.proposal.summary,
                        suggestedFraming = item.proposal.suggestedFraming,
                        characterKeys = item.proposal.characterKeys,
                        loreWindow = LoreMatcher.windowBefore(body, passage.startOffset, readableEnd)
                    )
                }
                current.copy(input = newInput, shots = updatedExistingShots + newShots)
            }
        }
        addedIds
    }

    private fun PlannedShot.activeVersionOrNull() = versions.firstOrNull { it.id == activeVersionId }

    private suspend fun sortShotIdsByStartOffset(
        runtime: NovelAiIllustrationRuntime,
        sessionId: String,
        shotIds: List<String>
    ): List<String> {
        val session = runtime.sessions.get(sessionId)
        val passages = session.input.passages.associateBy { it.id }
        val shots = session.shots.associateBy { it.id }
        return shotIds.sortedWith(
            compareBy<String> { id ->
                shots[id]?.passageIds?.firstNotNullOfOrNull { passages[it]?.startOffset } ?: Int.MAX_VALUE
            }.thenBy { id -> shots[id]?.order ?: Int.MAX_VALUE }
        )
    }

    private companion object {
        fun hostFingerprint(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
