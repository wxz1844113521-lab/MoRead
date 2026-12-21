package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.illustrationv2.ChapterFloorSplitter
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.illustrationautomation.DEFAULT_IMAGE_COOLDOWN_MILLIS
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import com.mozhi.reader.feature.illustrationautomation.illustrationDensityLimit
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
        interShotCooldown: suspend (Long) -> Unit = { delay(it) }
    ): IllustrationAutomationOutcome? {
        if (task.sessionId.isNotBlank()) return null
        if (policy.mode !in setOf(IllustrationAutomationMode.AUTO_ILLUSTRATION, IllustrationAutomationMode.IMMERSIVE)) {
            return null
        }
        val chapter = runtime.context(task.bookId, task.chapterIndex, fullChapterAuthorized = true, includeSoftCharacters = true)
        require(hostFingerprint(chapter.body) == task.sourceFingerprint) { "CHAPTER_CHANGED" }
        val selections = chapter.characters.mapNotNull { ch ->
            ch.appearances.firstOrNull()?.let { HostCharacterSelection(ch.key, it.id) }
        }
        val schemeId = runtime.activeNovelAiSchemeId(chapter.schemes)
        val hasStPreset = runtime.activeStDirectorPreset() != null
        val builtinLimit = illustrationDensityLimit(policy, chapter.body.length)
        val channel = Channel<StreamedShotEnvelope>(Channel.UNLIMITED)
        var producerError: Exception? = null
        var emittedAny = false

        progress.beforeTextAnalysis()
        return coroutineScope {
            val producer = launch {
                try {
                    if (hasStPreset) {
                        throttle.plan {
                            StDirectorHostSupport.streamStDirectorChapter(
                                runtime = runtime,
                                bookId = task.bookId,
                                chapterIndex = task.chapterIndex,
                                selections = selections,
                                schemeId = schemeId,
                                instruction = "",
                                fullChapterAuthorized = true,
                                random = Random.Default,
                                flexibleAnchors = true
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
                                        expectedTotalHint = 4
                                    )
                                )
                            }
                        }
                    } else {
                        throttle.plan {
                            promptResolver.runWithContentFilterFallback(isNsfw = false, role = ModelRole.IMAGE_PROMPT) { chat ->
                                BuiltinMultiShotChapterRunner.runStreaming(
                                    runtime = runtime,
                                    chat = chat,
                                    bookId = task.bookId,
                                    chapterIndex = task.chapterIndex,
                                    selections = selections,
                                    schemeId = schemeId,
                                    instruction = "",
                                    fullChapterAuthorized = true,
                                    imageLimit = builtinLimit,
                                    maxFloorChars = ChapterFloorSplitter.DEFAULT_MAX_FLOOR_CHARS
                                ) { compiled, loreHits, totalLimit ->
                                    emittedAny = true
                                    val stImage = BuiltinMultiShotChapterRunner.toStDirectorImage(compiled)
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
                }
            }

            val first = channel.receiveCatching().getOrNull()
            if (first == null) {
                producer.join()
                if (hasStPreset && producerError != null) throw producerError!!
                if (!hasStPreset && producerError != null) {
                    // Let caller handle builtin fallback / transient error preservation.
                    throw producerError!!
                }
                return@coroutineScope null
            }

            val session = createInitialSession(
                bookId = task.bookId,
                chapterIndex = task.chapterIndex,
                body = chapter.body,
                readableEnd = chapter.readableEnd,
                selections = selections,
                schemeId = schemeId,
                first = first
            )
            progress.analysisPrepared(session.id, first.expectedTotalHint.coerceAtLeast(1))

            val immersive = policy.mode == IllustrationAutomationMode.IMMERSIVE
            val pendingShotIds = ArrayDeque<String>().apply { add(session.shots.first().id) }
            var processedShots = 0

            while (true) {
                if (pendingShotIds.isEmpty()) {
                    val next = channel.receiveCatching().getOrNull() ?: break
                    val batch = mutableListOf(next)
                    while (true) {
                        val extra = channel.tryReceive().getOrNull() ?: break
                        batch += extra
                    }
                    val appendedIds = appendStreamedShots(session.id, chapter.body, chapter.readableEnd, batch)
                    pendingShotIds.addAll(appendedIds)
                    continue
                }

                val shotId = pendingShotIds.removeFirst()
                if (processedShots > 0 && interShotCooldownMillis > 0L) {
                    interShotCooldown(interShotCooldownMillis)
                }
                processedShots++
                try {
                    runtime.service.analyze(session.id, shotId)
                    val afterAnalyze = runtime.sessions.get(session.id).shots.first { it.id == shotId }
                    val frozen = afterAnalyze.activeVersionOrNull()?.frozenPrompt
                    if (frozen != null && !frozen.draft) {
                        runtime.service.approve(session.id, shotId, frozen.fingerprint)
                        runtime.service.generateApproved(
                            session.id,
                            listOf(shotId),
                            candidatesPerShot = 1,
                            beforeImageRequest = progress::beforeImageRequest,
                            onImageGenerated = { expected, generated ->
                                progress.imageGenerated(session.id, expected, generated)
                            },
                            continueOnShotFailure = true,
                            onShotCandidateReady = { readyId ->
                                if (immersive) {
                                    progress.beforeAutomaticAdoption()
                                    val adoptResult = runtime.service.adoptSelected(session.id, listOf(readyId))
                                    if (adoptResult.failed.isEmpty()) {
                                        val adopted = runtime.sessions.get(session.id).shots.count { it.status == ShotStatus.ADOPTED }
                                        progress.imagesAdopted(session.id, adopted)
                                    } else {
                                        val reason = adoptResult.failed.firstOrNull()?.second.orEmpty()
                                        runtime.sessions.update(session.id) { cur ->
                                            cur.copy(shots = cur.shots.map { s ->
                                                if (s.id != readyId) s else s.copy(
                                                    status = ShotStatus.FAILED,
                                                    versions = s.versions.map { v ->
                                                        if (v.id == s.activeVersionId) v.copy(status = ShotStatus.FAILED, error = reason) else v
                                                    }
                                                )
                                            })
                                        }
                                    }
                                }
                            },
                            interShotCooldownMillis = 0L
                        )
                    }
                } catch (err: Exception) {
                    if (err is CancellationException) throw err
                    val detail = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
                    runCatching {
                        runtime.sessions.update(session.id) { cur ->
                            cur.copy(shots = cur.shots.map { s ->
                                if (s.id != shotId) s else {
                                    val activeId = s.activeVersionId
                                    val updatedVersions = if (activeId != null && s.versions.any { it.id == activeId }) {
                                        s.versions.map { v ->
                                            if (v.id == activeId) v.copy(status = ShotStatus.FAILED, error = detail) else v
                                        }
                                    } else {
                                        s.versions + ShotVersion(
                                            id = UUID.randomUUID().toString(),
                                            frozenPrompt = FrozenPrompt(
                                                recipe = cur.input.recipe,
                                                positive = s.summary,
                                                negative = "",
                                                character = emptyList(),
                                                loreFingerprint = cur.input.lore.fingerprint,
                                                configFingerprint = cur.input.configFingerprint,
                                                bodyHash = cur.input.bodyHash,
                                                fingerprint = "",
                                                approvedInputFingerprint = sessionFingerprint(cur.input),
                                                baseRecipe = cur.input.recipe
                                            ),
                                            status = ShotStatus.FAILED,
                                            createdAt = System.currentTimeMillis(),
                                            error = detail
                                        )
                                    }
                                    s.copy(
                                        status = ShotStatus.FAILED,
                                        versions = updatedVersions,
                                        activeVersionId = activeId ?: updatedVersions.last().id
                                    )
                                }
                            })
                        }
                    }
                }

                // Drain any shots that closed while this shot was drawing so UI & queue see them immediately.
                val arrived = mutableListOf<StreamedShotEnvelope>()
                while (true) {
                    val extra = channel.tryReceive().getOrNull() ?: break
                    arrived += extra
                }
                if (arrived.isNotEmpty()) {
                    val appendedIds = appendStreamedShots(session.id, chapter.body, chapter.readableEnd, arrived)
                    pendingShotIds.addAll(appendedIds)
                }
            }

            producer.join()
            val finalSession = runtime.sessions.get(session.id)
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
                throw producerError!!
            }
            if (!immersive) {
                return@coroutineScope IllustrationAutomationOutcome.NEEDS_ADOPTION
            }
            if (finalSession.shots.all { it.status == ShotStatus.ADOPTED }) {
                IllustrationAutomationOutcome.COMPLETED
            } else {
                IllustrationAutomationOutcome.NEEDS_ADOPTION
            }
        }
    }

    private suspend fun createInitialSession(
        bookId: Long,
        chapterIndex: Int,
        body: String,
        readableEnd: Int,
        selections: List<HostCharacterSelection>,
        schemeId: String,
        first: StreamedShotEnvelope
    ): GenerationSession {
        val normalizedPassage = first.passage.copy(id = "st-img-0")
        val normalizedImage = first.stImage.copy(order = 0)
        val normalizedProposal = first.proposal.copy(passageIds = listOf(normalizedPassage.id))
        val base = runtime.snapshot(
            bookId = bookId,
            chapterIndex = chapterIndex,
            passages = listOf(normalizedPassage),
            selections = selections,
            schemeId = schemeId,
            instruction = "",
            fullChapterAuthorized = true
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
        addedIds
    }

    private fun PlannedShot.activeVersionOrNull() = versions.firstOrNull { it.id == activeVersionId }

    private companion object {
        fun hostFingerprint(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
