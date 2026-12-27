package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.UncensoredModelUnavailableException
import com.mozhi.reader.ai.media.ImageDispatchExecutor
import com.mozhi.reader.ai.media.ImageSchemePacingContext
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SessionInvalidException
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.reviewApprovalCandidates
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import com.mozhi.reader.core.illustration.automation.resolveChapterShotLimit
import com.mozhi.reader.core.illustrationv2.host.ChapterNsfwRoutingSupport
import com.mozhi.reader.core.illustrationv2.host.HostCharacterSelection
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.StreamingChapterIllustrationPipeline
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NovelAiIllustrationAutomationProcessor private constructor(
    private val runtime: NovelAiIllustrationRuntime,
    private val throttle: IllustrationPlanningThrottle,
    private val streamingPipeline: StreamingChapterIllustrationPipeline?,
    @Suppress("UNUSED_PARAMETER") marker: Boolean
) : IllustrationAutomationProcessor {
    @Inject
    constructor(
        runtime: NovelAiIllustrationRuntime,
        throttle: IllustrationPlanningThrottle,
        streamingPipeline: StreamingChapterIllustrationPipeline
    ) : this(runtime, throttle, streamingPipeline, false)

    constructor(
        runtime: NovelAiIllustrationRuntime,
        throttle: IllustrationPlanningThrottle
    ) : this(runtime, throttle, null, true)
    /** Test seam for the inter-shot image cooldown; production waits with [delay]. */
    internal var interShotCooldownSleeper: (suspend (Long) -> Unit)? = null

    override suspend fun process(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress
    ): IllustrationAutomationOutcome = process(task, policy, progress) {}

    override suspend fun process(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        onPlanningCompleted: () -> Unit
    ): IllustrationAutomationOutcome {
        require(policy.mode != IllustrationAutomationMode.MANUAL)
        if (policy.mode == IllustrationAutomationMode.IMMERSIVE) require(policy.immersiveAuthorized)
        val planningNotified = AtomicBoolean(false)
        val notifyPlanningCompleted: () -> Unit = {
            if (planningNotified.compareAndSet(false, true)) onPlanningCompleted()
        }
        if (runtime.automationAvailabilityIssue(task.bookId, task.chapterIndex) != null) {
            notifyPlanningCompleted()
            return FAILED
        }
        IllustrationLiveProgressStore.beginStage(task.bookId, task.chapterIndex, ChapterLiveStage.PREPARING)
        try {
            val preGenConfig = BookPreGenSessionRegistry.shared.activeConfig(task.bookId)
            val execSettings = runtime.executionSettings.current()
            val primaryPresetId = runCatching { runtime.apiSettings.current().activePresetId }.getOrNull()
            val compat = runCatching { ImageDispatchExecutor.countCompatibleRotationChannels(runtime.clients, runtime.apiSettings, primaryPresetId, false) }.getOrDefault(1)
            val planningConcurrency = resolveDynamicPipelineLimits(execSettings.planningConcurrency, execSettings.imageConcurrency, preGenConfig, compat, task.origin == IllustrationAutomationTask.Origin.CURRENT, task.origin).planningLimit
            return processInner(task, policy, progress, planningConcurrency, notifyPlanningCompleted)
        } finally {
            notifyPlanningCompleted()
            IllustrationLiveProgressStore.clear(task.bookId, task.chapterIndex)
        }
    }

    private suspend fun processInner(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        planningConcurrency: Int,
        onPlanningCompleted: () -> Unit
    ): IllustrationAutomationOutcome {

        if (task.sessionId.isNotBlank()) {
            val existing = runCatching { runtime.sessions.get(task.sessionId) }.getOrNull()
            val validExisting = existing != null &&
                existing.input.bookId == task.bookId &&
                existing.input.chapterIndex == task.chapterIndex &&
                existing.input.fullChapterAuthorized
            if (validExisting) {
                val allExpired = existing!!.shots.isNotEmpty() && existing.shots.all { it.status == ShotStatus.ANCHOR_EXPIRED }
                val activeSchemeId = runCatching { runtime.context(task.bookId, task.chapterIndex, fullChapterAuthorized = true).let { runtime.activeNovelAiSchemeId(it.schemes) } }.getOrNull().orEmpty()
                val schemeChanged = activeSchemeId.isNotBlank() && existing.input.schemeId.isNotBlank() && existing.input.schemeId != activeSchemeId
                if (allExpired || schemeChanged) {
                    progress.resetSessionForReplan()
                    return runFreshOrStreaming(task.copy(sessionId = ""), policy, progress, planningConcurrency, onPlanningCompleted)
                }
                try {
                    return processExistingSession(task, existing, policy, progress, planningConcurrency, onPlanningCompleted)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (missingUncensored: UncensoredModelUnavailableException) {
                    throw missingUncensored
                } catch (_: SessionInvalidException) {
                    // Cross-version rule/prompt/scheme change invalidated the old snapshot: clear & replan fresh once.
                    progress.resetSessionForReplan()
                    return runFreshOrStreaming(task.copy(sessionId = ""), policy, progress, planningConcurrency, onPlanningCompleted)
                }
            }
            // Orphan or mismatched sessionId (e.g. cleared session file): clear it and replan fresh.
            progress.resetSessionForReplan()
            return runFreshOrStreaming(task.copy(sessionId = ""), policy, progress, planningConcurrency, onPlanningCompleted)
        }
        return runFreshOrStreaming(task, policy, progress, planningConcurrency, onPlanningCompleted)
    }

    private suspend fun runFreshOrStreaming(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        planningConcurrency: Int,
        onPlanningCompleted: () -> Unit
    ): IllustrationAutomationOutcome {
        if (streamingPipeline != null && task.sessionId.isBlank() &&
            policy.mode in setOf(IllustrationAutomationMode.AUTO_ILLUSTRATION, IllustrationAutomationMode.IMMERSIVE)
        ) {
            val preGenConfig = BookPreGenSessionRegistry.shared.activeConfig(task.bookId)
            val effectiveCooldown = effectivePreGenCooldownMillis(DEFAULT_IMAGE_COOLDOWN_MILLIS, preGenConfig, task.origin)
            val streamingPlanningCompleted = AtomicBoolean(false)
            val notifyStreamingPlanningDone: () -> Unit = {
                streamingPlanningCompleted.set(true)
                onPlanningCompleted()
            }
            val streamedOutcome = try {
                streamingPipeline.processChapter(
                    task = task,
                    policy = policy,
                    progress = progress,
                    interShotCooldownMillis = effectiveCooldown,
                    interShotCooldown = interShotCooldownSleeper,
                    onPlanningCompleted = notifyStreamingPlanningDone,
                    planningConcurrency = planningConcurrency
                )
            } catch (error: Exception) {
                if (isNonFallbackAutomationError(error)) throw error
                if (runtime.activeStDirectorPreset() != null) throw error
                if (isTransientPlanningError(error)) throw error
                // Do not re-plan/duplicate illustrations if streaming already emitted shots.
                if (streamingPlanningCompleted.get()) throw error
                // Builtin streaming failed before emitting shots: fall back via pickChapter below.
                runCatching {
                    val chapter = runtime.context(task.bookId, task.chapterIndex, fullChapterAuthorized = true, includeSoftCharacters = true)
                    val chapterNsfw = ChapterNsfwRoutingSupport.resolveChapterNsfw(runtime, chapter.body, chapter.chapterTitle)
                    val builtinLimit = resolveChapterShotLimit(
                        runtime.executionSettings.current().maxShotsPerChapter,
                        chapter.body.length,
                        policy
                    ) ?: illustrationDensityLimit(policy, chapter.body.length)
                    val passages = throttle.plan(planningConcurrency) {
                        runtime.pickChapter(
                            task.bookId, task.chapterIndex, builtinLimit, fullChapterAuthorized = true,
                            beforeAnalysis = { progress.beforeTextAnalysis() },
                            afterAnalysis = { progress.analysisPrepared("", 0) }
                        )
                    }
                    if (passages.isEmpty()) throw error
                    val selectedCharacters = chapter.characters.mapNotNull { ch ->
                        ch.appearances.firstOrNull()?.let { HostCharacterSelection(ch.key, it.id) }
                    }
                    val schemeId = ChapterNsfwRoutingSupport.resolveChapterSchemeId(
                        runtime, runtime.activeNovelAiSchemeId(chapter.schemes), chapterNsfw
                    )
                    val input = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
                        runtime.snapshot(
                            task.bookId, task.chapterIndex, passages, selectedCharacters, schemeId,
                            fullChapterAuthorized = true
                        ),
                        chapterNsfw
                    )
                    val groups = passages.map { listOf(it.id) }
                    val proposals = passages.map { p ->
                        ProposedShot(listOf(p.id), summary = com.mozhi.reader.ai.stpreset.StShotAnchorMapper.truncateSummary(p.text, 160))
                    }
                    runtime.create(input, groups, selectedCharacters, proposals).also {
                        progress.analysisPrepared(it.id, it.shots.size)
                    }
                }.getOrElse { fallbackFailure ->
                    throw (error.takeIf(::isTransientPlanningError) ?: fallbackFailure)
                }.let { fallbackSession ->
                    return processExistingSession(task, fallbackSession, policy, progress, planningConcurrency, onPlanningCompleted)
                }
            }
            if (streamedOutcome != null) return streamedOutcome
        }

        val session = createSession(task, policy, progress, planningConcurrency)
        return processExistingSession(task, session, policy, progress, planningConcurrency, onPlanningCompleted)
    }

    private suspend fun processExistingSession(
        task: IllustrationAutomationTask,
        session: GenerationSession,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        planningConcurrency: Int = 1,
        onPlanningCompleted: () -> Unit = {}
    ): IllustrationAutomationOutcome {
        require(session.input.bookId == task.bookId && session.input.chapterIndex == task.chapterIndex)
        require(session.input.fullChapterAuthorized) { "CHAPTER_AUTHORIZATION_MISSING" }

        runtime.service.recover()
        var current = runtime.sessions.get(session.id)
        val unresolvedAdoptions = current.shots.filter { shot ->
            (shot.status == ShotStatus.UNKNOWN || shot.activeVersionOrNull()?.status == ShotStatus.UNKNOWN) &&
                shot.adoptionPendingVersionId != null
        }
        if (unresolvedAdoptions.isNotEmpty()) return PAUSED
        val unknownShots = current.shots.filter { shot ->
            (shot.status == ShotStatus.UNKNOWN || shot.activeVersionOrNull()?.status == ShotStatus.UNKNOWN) &&
                shot.adoptionPendingVersionId == null
        }
        for (shot in unknownShots) {
            val usesLlmPlanning = current.input.stDirector == null
            throttled(usesLlmPlanning, planningConcurrency) {
                runtime.service.retryUnknownAsNewVersion(
                    session.id,
                    shot.id,
                    current.input,
                    beforeAnalysis = { progress.beforeTextAnalysis(session.id) },
                    onAnalysisPrepared = progress::analysisPrepared
                )
            }
            current = runtime.sessions.get(session.id)
        }
        // 复用已有会话补画：上次失败或中途中断遗留的非完成态镜头生成新的重画版本（ST 预设本地冻结，不重跑分镜 LLM）。
        val retryableIncompleteShots = current.shots.filter { shot ->
            if (shot.adoptionPendingVersionId != null) return@filter false
            val activeStatus = shot.activeVersionOrNull()?.status
            val isFailed = shot.status == ShotStatus.FAILED || activeStatus == ShotStatus.FAILED
            val isStrandedInterrupted = shot.status in setOf(ShotStatus.QUEUED, ShotStatus.REQUESTING) ||
                (shot.status == ShotStatus.PAUSED && (activeStatus == null || activeStatus in setOf(ShotStatus.FAILED, ShotStatus.QUEUED, ShotStatus.REQUESTING)))
            isFailed || (isStrandedInterrupted && shot.versions.isNotEmpty())
        }
        for (shot in retryableIncompleteShots) {
            val usesLlmPlanning = current.input.stDirector == null
            throttled(usesLlmPlanning, planningConcurrency) {
                runtime.service.redraw(
                    session.id, shot.id, current.input,
                    beforeAnalysis = { progress.beforeTextAnalysis(session.id) },
                    onAnalysisPrepared = progress::analysisPrepared
                )
            }
            current = runtime.sessions.get(session.id)
        }
        val pendingAnalysis = current.shots.filter {
            (it.activeVersionOrNull()?.status ?: it.status) in ANALYSIS_STATUSES
        }
        for (shot in pendingAnalysis) {
            progress.beforeTextAnalysis(session.id)
            val usesLlmPlanning = current.input.stDirector == null
            throttled(usesLlmPlanning, planningConcurrency) { runtime.service.analyze(session.id, shot.id) }
            progress.analysisPrepared(session.id, current.shots.size)
            current = runtime.sessions.get(session.id)
        }
        onPlanningCompleted()
        current = runtime.sessions.get(session.id)
        if (policy.mode == IllustrationAutomationMode.SMART_ASSISTED) return NEEDS_APPROVAL
        val approval = current.reviewApprovalCandidates()
        val skippedDrafts = approval.drafts.isNotEmpty()
        if (approval.approvable.isNotEmpty()) runtime.service.approveAll(session.id)
        current = runtime.sessions.get(session.id)
        val sendableIds = current.shots.filter { shot ->
            shot.status in setOf(ShotStatus.APPROVED, ShotStatus.PAUSED)
        }.map { it.id }
        if (sendableIds.isEmpty() && skippedDrafts) return NEEDS_APPROVAL
        val autoAdopt = policy.mode == IllustrationAutomationMode.IMMERSIVE ||
            policy.mode == IllustrationAutomationMode.AUTO_ILLUSTRATION
        val continueOnShotFailure = autoAdopt
        if (sendableIds.isNotEmpty()) {
            val preGenConfig = BookPreGenSessionRegistry.shared.activeConfig(task.bookId)
            val effectiveCooldown = effectivePreGenCooldownMillis(DEFAULT_IMAGE_COOLDOWN_MILLIS, preGenConfig, task.origin)
            val userImgConcurrency = runtime.executionSettings.current().imageConcurrency
            val compatibleSchemes = ImageDispatchExecutor.countCompatibleRotationChannels(
                runtime.clients, runtime.apiSettings, current.input.schemeId, current.input.recipe.nsfw
            )
            val perSchemeConcurrency = effectivePreGenImageConcurrency(userImgConcurrency, preGenConfig, task.origin, 1)
            val effectiveConcurrency = effectivePreGenImageConcurrency(userImgConcurrency, preGenConfig, task.origin, compatibleSchemes)
            val sessionCooldown = if (compatibleSchemes >= 2 && interShotCooldownSleeper == null) 0L else effectiveCooldown
            withContext(ImageSchemePacingContext(perSchemeConcurrency, effectiveCooldown)) {
                runtime.service.generateApproved(
                    session.id, sendableIds, candidatesPerShot = 1,
                    beforeImageRequest = progress::beforeImageRequest,
                    onImageRequestSettled = progress::imageRequestFinished,
                    onImageGenerated = { expected, generated -> progress.imageGenerated(session.id, expected, generated) },
                    continueOnShotFailure = continueOnShotFailure,
                    onShotCandidateReady = { shotId ->
                        if (autoAdopt) {
                            progress.beforeAutomaticAdoption()
                            runtime.service.adoptSelected(session.id, listOf(shotId))
                            val adopted = runtime.sessions.get(session.id).shots.count { it.status == ShotStatus.ADOPTED }
                            progress.imagesAdopted(session.id, adopted)
                        }
                    },
                    interShotCooldownMillis = sessionCooldown,
                    interShotCooldown = { millis ->
                        val sleeper = interShotCooldownSleeper
                        if (sleeper != null) sleeper(millis) else delay(millis)
                    },
                    concurrency = effectiveConcurrency,
                    imagePriority = ImagePriorityRequest(
                        isCurrentOrigin = task.origin == IllustrationAutomationTask.Origin.CURRENT,
                        chapterIndex = task.chapterIndex,
                        bookId = task.bookId
                    )
                )
            }
        }
        current = runtime.sessions.get(session.id)
        if (current.shots.any { it.status == ShotStatus.UNKNOWN || it.activeVersionOrNull()?.status == ShotStatus.UNKNOWN }) {
            return UNKNOWN_RESULT
        }
        if (current.shots.any { it.status !in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED) }) {
            return incompleteOutcome(current)
        }
        if (!autoAdopt) return NEEDS_ADOPTION
        // 阅读前预生成同样允许沉浸阅读直接采用：读到该章时插图已经就位。
        val candidates = current.shots.filter { it.status == ShotStatus.CANDIDATE }.map { it.id }
        if (candidates.isNotEmpty()) {
            progress.beforeAutomaticAdoption()
            val result = runtime.service.adoptSelected(session.id, candidates)
            val adopted = runtime.sessions.get(session.id).shots.count { it.status == ShotStatus.ADOPTED }
            progress.imagesAdopted(session.id, adopted)
            if (result.failed.isNotEmpty()) return NEEDS_ADOPTION
        }
        current = runtime.sessions.get(session.id)
        return if (current.shots.all { it.status == ShotStatus.ADOPTED }) COMPLETED else NEEDS_ADOPTION
    }

    private suspend fun createSession(
        task: IllustrationAutomationTask,
        policy: IllustrationAutomationPolicy,
        progress: IllustrationAutomationProgress,
        planningConcurrency: Int = 1
    ): com.mozhi.reader.ai.illustrationv2.GenerationSession {
        val chapter = runtime.context(task.bookId, task.chapterIndex, fullChapterAuthorized = true, includeSoftCharacters = true)
        require(hostFingerprint(chapter.body) == task.sourceFingerprint) { "CHAPTER_CHANGED" }
        val selectedCharacters = chapter.characters.mapNotNull { character ->
            character.appearances.firstOrNull()?.let { HostCharacterSelection(character.key, it.id) }
        }
        val schemeId = runtime.activeNovelAiSchemeId(chapter.schemes)
        if (runtime.activeStDirectorPreset() != null) {
            // 单次 LLM 产出整章分镜与提示词；后续 analyze() 在本地冻结，不再二次调用模型。
            progress.beforeTextAnalysis()
            val session = throttle.plan(planningConcurrency) {
                runtime.startStDirectorChapter(
                    task.bookId,
                    task.chapterIndex,
                    selectedCharacters,
                    schemeId,
                    fullChapterAuthorized = true,
                    flexibleAnchors = true,
                    policy = policy
                )
            }
            progress.analysisPrepared(session.id, session.shots.size)
            return session
        }
        // 未导入 ST 预设的默认用户：优先走内置单次（流式）多镜规划；失败或无结果时安全回退旧链路。
        val builtinLimit = resolveChapterShotLimit(
            runtime.executionSettings.current().maxShotsPerChapter,
            chapter.body.length,
            policy
        ) ?: illustrationDensityLimit(policy, chapter.body.length)
        progress.beforeTextAnalysis()
        var builtinFailure: Exception? = null
        val chapterNsfw = ChapterNsfwRoutingSupport.resolveChapterNsfw(runtime, chapter.body, chapter.chapterTitle)
        val autoComicNote = com.mozhi.reader.core.illustrationv2.host.SelectionDirectComicSupport.buildAutoComicInstruction(
            runtime.executionSettings.current().autoComicStrategy, policy, chapter.body, chapterNsfw
        )
        val builtinSession = try {
            throttle.plan(planningConcurrency) {
                runtime.startBuiltinMultiShotChapter(
                    task.bookId, task.chapterIndex, selectedCharacters, schemeId,
                    instruction = autoComicNote, fullChapterAuthorized = true, imageLimit = builtinLimit
                )
            }
        } catch (failure: Exception) {
            if (isNonFallbackAutomationError(failure)) throw failure
            builtinFailure = failure
            null
        }
        if (builtinSession != null && builtinSession.shots.isNotEmpty()) {
            progress.analysisPrepared(builtinSession.id, builtinSession.shots.size)
            return builtinSession
        }
        val passages = try {
            throttle.plan(planningConcurrency) {
                runtime.pickChapter(
                    task.bookId,
                    task.chapterIndex,
                    builtinLimit,
                    fullChapterAuthorized = true,
                    beforeAnalysis = { progress.beforeTextAnalysis() },
                    afterAnalysis = { progress.analysisPrepared("", 0) }
                )
            }
        } catch (fallbackFailure: Exception) {
            // 内置规划因 429/5xx 失败时，优先把真正的上游原因带回队列抽屉。
            val primary = builtinFailure?.takeIf(::isTransientPlanningError)
            throw primary ?: fallbackFailure
        }
        if (passages.isEmpty()) {
            val primary = builtinFailure?.takeIf(::isTransientPlanningError)
            if (primary != null) throw primary
            require(passages.isNotEmpty()) { "NO_VISUAL_SCENES" }
        }
        val effectiveSchemeId = ChapterNsfwRoutingSupport.resolveChapterSchemeId(runtime, schemeId, chapterNsfw)
        val input = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
            runtime.snapshot(task.bookId, task.chapterIndex, passages, selectedCharacters,
                effectiveSchemeId, fullChapterAuthorized = true),
            chapterNsfw
        )
        val groups = passages.map { listOf(it.id) }
        val proposals = passages.map { passage ->
            ProposedShot(listOf(passage.id),
                summary = com.mozhi.reader.ai.stpreset.StShotAnchorMapper.truncateSummary(passage.text, 160))
        }
        val session = runtime.create(input, groups, selectedCharacters, proposals)
        progress.analysisPrepared(session.id, session.shots.size)
        return session
    }

    private suspend fun <T> throttled(usesLlm: Boolean, planningConcurrency: Int = 1, block: suspend () -> T): T =
        if (usesLlm) throttle.plan(planningConcurrency, block) else block()

    /** Keeps generated/adopted shots intact and reports the most actionable non-terminal outcome. */
    private fun incompleteOutcome(session: GenerationSession): IllustrationAutomationOutcome {
        if (session.shots.any { it.status == ShotStatus.PAUSED || it.activeVersionOrNull()?.status == ShotStatus.PAUSED }) {
            return PAUSED
        }
        if (session.shots.any { it.status == ShotStatus.FAILED || it.activeVersionOrNull()?.status == ShotStatus.FAILED }) {
            return FAILED
        }
        val pendingDraft = session.shots.any { shot ->
            shot.status == ShotStatus.REVIEW && shot.activeVersionOrNull()?.frozenPrompt?.draft == true
        }
        return if (pendingDraft) NEEDS_APPROVAL else FAILED
    }

    private fun PlannedShot.activeVersionOrNull() = versions.firstOrNull { it.id == activeVersionId }

    private companion object {
        val ANALYSIS_STATUSES = setOf(ShotStatus.UNANALYZED, ShotStatus.ANCHOR_EXPIRED)

        fun hostFingerprint(text: String): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

internal const val DEFAULT_IMAGE_COOLDOWN_MILLIS = 0L

internal fun isNonFallbackAutomationError(error: Throwable): Boolean =
    error is CancellationException ||
        error is IllustrationAutomationWorker.AutomationStoppedException ||
        error is PreGenDailyLimitReachedException ||
        error is UncensoredModelUnavailableException ||
        error is com.mozhi.reader.ai.client.AiClientException.InvalidKey ||
        error is com.mozhi.reader.ai.client.AiClientException.MissingKey ||
        error is com.mozhi.reader.ai.client.AiClientException.NotConfigured

internal fun illustrationDensityLimit(policy: IllustrationAutomationPolicy, chapterLength: Int): Int = when (policy.density) {
    com.mozhi.reader.core.illustration.automation.IllustrationDensity.MINIMAL -> 2
    com.mozhi.reader.core.illustration.automation.IllustrationDensity.STANDARD -> 4
    com.mozhi.reader.core.illustration.automation.IllustrationDensity.RICH -> 8
    com.mozhi.reader.core.illustration.automation.IllustrationDensity.COMIC -> 10
    com.mozhi.reader.core.illustration.automation.IllustrationDensity.ADAPTIVE ->
        (chapterLength / 1800).coerceIn(2, 8)
    com.mozhi.reader.core.illustration.automation.IllustrationDensity.CUSTOM -> policy.customImageCount
}
