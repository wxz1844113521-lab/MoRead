package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AdoptBatchResult(val adopted: List<String> = emptyList(), val failed: List<Pair<String, String>> = emptyList())

class IllustrationSessionService(
    val repository: IllustrationSessionRepository,
    private val gateway: SessionGateway,
    private val environment: SessionEnvironment
) {
    private val sessionMutexes = ConcurrentHashMap<String, Mutex>()
    private val activeGeneratingSessions = ConcurrentHashMap.newKeySet<String>()

    private fun sessionLock(sessionId: String): Mutex =
        sessionMutexes.computeIfAbsent(sessionId) { Mutex() }

    suspend fun preview(sessionId: String, shotId: String): GenerationPreview {
        val session = repository.get(sessionId)
        val shot = session.shots.first { it.id == shotId }
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId }
        val input = session.input
        return GenerationPreview(shot, version?.frozenPrompt, inputIssues(input), shot.status == ShotStatus.APPROVED,
            input.lore.warnings)
    }

    suspend fun split(input: GenerationSessionInput, passages: List<SelectedPassage>): List<ProposedShot> {
        require(!inputIssues(input).hasBlockingIssues()) { inputIssues(input).joinToString { it.message } }
        require(passages.isNotEmpty()) { "请先选择正文选段。" }
        return gateway.split(input, passages)
    }

    suspend fun analyze(sessionId: String, shotId: String): GenerationPreview {
        val (input, shot) = sessionLock(sessionId).withLock {
            val session = repository.get(sessionId)
            validate(session)
            val target = session.shots.first { it.id == shotId }
            require(target.status in ANALYZABLE_STATUSES)
            require(target.adoptionPendingVersionId == null)
            session.input to target
        }
        val frozen = gateway.analyze(input, shot)
        sessionLock(sessionId).withLock {
            val latest = repository.get(sessionId)
            validate(latest)
            val target = latest.shots.first { it.id == shotId }
            require(target.status in ANALYZABLE_STATUSES)
            require(target.adoptionPendingVersionId == null)
            val version = ShotVersion(UUID.randomUUID().toString(), target.activeVersionId, frozen,
                createdAt = System.currentTimeMillis(), error = draftPromptNotice(latest.input, frozen))
            repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
                if (it.id == shotId) it.copy(status = ShotStatus.REVIEW, versions = it.versions + version, activeVersionId = version.id) else it
            }) }
        }
        return preview(sessionId, shotId)
    }

    suspend fun approve(sessionId: String, shotId: String, fingerprint: String) = sessionLock(sessionId).withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        val input = session.input
        require(shot.status == ShotStatus.REVIEW)
        val version = shot.activeVersion()
        require(version.frozenPrompt.fingerprint == fingerprint) { "审核内容已变化，请重新审核。" }
        require(version.frozenPrompt.approvedInputFingerprint == sessionFingerprint(input) &&
            version.frozenPrompt.bodyHash == input.bodyHash &&
            version.frozenPrompt.loreFingerprint == input.lore.fingerprint &&
            version.frozenPrompt.configFingerprint == input.configFingerprint)
        gateway.validateReview(input, version.frozenPrompt)
        setVersion(sessionId, shotId, version.copy(status = ShotStatus.APPROVED))
    }

    /** Approves every non-draft shot whose frozen prompt still matches; stale and draft shots are skipped. */
    suspend fun approveAll(sessionId: String): List<String> = sessionLock(sessionId).withLock {
        val session = repository.get(sessionId)
        validate(session)
        val candidates = session.reviewApprovalCandidates()
        require(candidates.approvable.isNotEmpty() || candidates.drafts.isNotEmpty()) { "没有可批量通过的镜头。" }
        require(candidates.approvable.isNotEmpty()) { "当前镜头均为超预算草稿，请先编辑缩短提示词后再审核。" }
        candidates.approvable.forEach { shot -> gateway.validateReview(session.input, shot.activeVersion().frozenPrompt) }
        val ids = candidates.approvable.map { it.id }.toSet()
        repository.update(sessionId) { current -> current.copy(shots = current.shots.map { shot ->
            if (shot.id !in ids) shot else shot.replaceVersion(shot.activeVersion().copy(status = ShotStatus.APPROVED))
        }) }
        candidates.approvable.map { it.id }
    }

    suspend fun pause(sessionId: String) = repository.update(sessionId) { session ->
        session.copy(status = SessionStatus.PAUSED, shots = session.shots.map { shot ->
            if (shot.status == ShotStatus.QUEUED) shot.replaceVersion(shot.activeVersion().copy(status = ShotStatus.PAUSED)) else shot
        })
    }

    suspend fun generateApproved(
        sessionId: String,
        shotIds: List<String>,
        candidatesPerShot: Int = 1,
        beforeImageRequest: suspend (requestKey: String, count: Int) -> Unit = { _, _ -> },
        onImageGenerated: suspend (expectedImages: Int, generatedImages: Int) -> Unit = { _, _ -> },
        continueOnShotFailure: Boolean = false,
        onShotCandidateReady: suspend (shotId: String) -> Unit = {},
        interShotCooldownMillis: Long = 0L,
        interShotCooldown: suspend (Long) -> Unit = { delay(it) }
    ) {
        val orderedIds = sessionLock(sessionId).withLock {
            require(candidatesPerShot in 1..4) { "每镜候选数只支持 1 到 4 张。" }
            require(shotIds.isNotEmpty() && shotIds.distinct().size == shotIds.size)
            val session = repository.get(sessionId)
            validate(session)
            require(session.status != SessionStatus.RUNNING)
            require(shotIds.all { id -> session.shots.any { it.id == id && it.status in setOf(ShotStatus.APPROVED, ShotStatus.PAUSED) } })
            repository.update(sessionId) { applyApprovedGenerationStart(it, shotIds, candidatesPerShot) }
            session.shots.sortedBy { it.order }.filter { it.id in shotIds }.map { it.id }
        }
        activeGeneratingSessions.add(sessionId)
        try {
            shots@ for ((shotIndex, shotId) in orderedIds.withIndex()) {
                var candidateReady = false
                var shotSent = false
                while (true) {
                    val step = prepareNextCandidateStep(sessionId, shotId)
                    when (step) {
                        ShotCandidateStep.Paused -> break@shots
                        ShotCandidateStep.Ready -> {
                            candidateReady = true
                            break
                        }
                        is ShotCandidateStep.Send -> {
                            var sending = false
                            try {
                                val asset = gateway.generate(step.input, step.shot, step.version.frozenPrompt,
                                    beforeSend = {
                                        val latest = repository.get(sessionId)
                                        if (latest.status == SessionStatus.PAUSED) throw SessionPausedException()
                                        validate(latest)
                                        gateway.validateReview(latest.input, step.version.frozenPrompt)
                                        require(latest.shots.first { it.id == shotId }.activeVersion().status == ShotStatus.QUEUED)
                                    }, onSending = {
                                        beforeImageRequest(step.requestKey, 1)
                                        sessionLock(sessionId).withLock {
                                            val latest = repository.get(sessionId)
                                            if (latest.status == SessionStatus.PAUSED) throw SessionPausedException()
                                            validate(latest)
                                            gateway.validateReview(latest.input, step.version.frozenPrompt)
                                            require(latest.shots.first { it.id == shotId }.activeVersion().status == ShotStatus.QUEUED)
                                            repository.update(sessionId) { current ->
                                                if (current.status == SessionStatus.PAUSED) throw SessionPausedException()
                                                current.copy(currentShotId = shotId, shots = current.shots.map {
                                                    if (it.id == shotId) it.replaceVersion(step.version.copy(status = ShotStatus.REQUESTING)) else it
                                                })
                                            }
                                            sending = true
                                            shotSent = true
                                        }
                                    })
                                require(gateway.assetExists(asset)) { "生成结果文件不存在。" }
                                val updated = withContext(NonCancellable) {
                                    sessionLock(sessionId).withLock {
                                        val latest = repository.get(sessionId).shots.first { it.id == shotId }.activeVersion()
                                        val list = latest.candidateAssets() + asset
                                        val complete = list.size >= step.requested
                                        val index = latest.selectedCandidateIndex.coerceIn(0, list.lastIndex)
                                        setVersion(sessionId, shotId, latest.copy(candidates = list, asset = list[index],
                                            selectedCandidateIndex = index, status = if (complete) ShotStatus.CANDIDATE else ShotStatus.QUEUED))
                                        repository.get(sessionId)
                                    }
                                }
                                val generated = updated.shots.sumOf { s -> s.versions.sumOf { it.candidateAssets().size } }
                                onImageGenerated(updated.shots.size, generated)
                            } catch (error: Exception) {
                                val resolved = withContext(NonCancellable) {
                                    sessionLock(sessionId).withLock {
                                        val persisted = repository.get(sessionId).shots.first { it.id == shotId }.activeVersion()
                                        val disposition = shotFailureDisposition(error, persisted, sending, continueOnShotFailure)
                                        if (disposition.versionStatus != ShotStatus.CANDIDATE) {
                                            setVersion(sessionId, shotId, persisted.copy(status = disposition.versionStatus,
                                                error = error.message.orEmpty()))
                                        }
                                        if (disposition.abortSession) {
                                            repository.update(sessionId) { current -> current.copy(
                                                status = disposition.sessionStatus ?: SessionStatus.INTERRUPTED,
                                                currentShotId = null, shots = current.shots.map {
                                                    if (it.status == ShotStatus.QUEUED) it.replaceVersion(it.activeVersion().copy(status = ShotStatus.PAUSED)) else it
                                                }) }
                                        }
                                        disposition
                                    }
                                }
                                if (error is CancellationException) throw error
                                if (resolved.abortSession) break@shots
                                candidateReady = resolved.versionStatus == ShotStatus.CANDIDATE
                                break
                            }
                        }
                    }
                }
                if (candidateReady) onShotCandidateReady(shotId)
                if (shotSent && interShotCooldownMillis > 0L) {
                    val latest = repository.get(sessionId)
                    if (latest.status != SessionStatus.PAUSED &&
                        latest.hasPendingGenerationAfter(orderedIds, shotIndex)) {
                        interShotCooldown(interShotCooldownMillis)
                    }
                }
            }
            sessionLock(sessionId).withLock {
                repository.update(sessionId, ::applyCompletedGenerationSession)
            }
        } finally {
            activeGeneratingSessions.remove(sessionId)
            withContext(NonCancellable) {
                sessionLock(sessionId).withLock {
                    repository.update(sessionId, ::applyInterruptedGenerationCleanup)
                }
            }
        }
    }

    private suspend fun prepareNextCandidateStep(sessionId: String, shotId: String): ShotCandidateStep =
        sessionLock(sessionId).withLock {
            val session = repository.get(sessionId)
            if (session.status == SessionStatus.PAUSED) return@withLock ShotCandidateStep.Paused
            val shot = session.shots.first { it.id == shotId }
            var version = shot.activeVersion()
            val requested = version.requestedCandidates.coerceAtLeast(1)
            if (version.candidateAssets().size >= requested) {
                if (version.status != ShotStatus.CANDIDATE && version.status != ShotStatus.ADOPTED) {
                    setVersion(sessionId, shotId, version.copy(status = ShotStatus.CANDIDATE))
                }
                return@withLock ShotCandidateStep.Ready
            }
            if (version.status != ShotStatus.QUEUED) {
                version = version.copy(status = ShotStatus.QUEUED)
                setVersion(sessionId, shotId, version)
            }
            validate(session)
            val requestKey = "$sessionId:$shotId:${version.id}:candidate-${version.candidateAssets().size}"
            ShotCandidateStep.Send(session.input, shot, version, requested, requestKey)
        }

    suspend fun selectCandidate(sessionId: String, shotId: String, versionId: String, candidateIndex: Int): GenerationPreview =
        sessionLock(sessionId).withLock {
            val session = repository.get(sessionId)
            val shot = session.shots.first { it.id == shotId }
            val version = shot.versions.first { it.id == versionId }
            val assets = version.candidateAssets()
            require(candidateIndex in assets.indices) { "候选不存在。" }
            repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
                if (it.id != shotId) it else it.replaceVersion(version.copy(selectedCandidateIndex = candidateIndex,
                    asset = assets[candidateIndex]))
            }) }
            preview(sessionId, shotId)
        }

    suspend fun adopt(sessionId: String, shotId: String, versionId: String, candidateIndex: Int? = null): SessionAsset {
        val claim = sessionLock(sessionId).withLock {
            val session = repository.get(sessionId)
            validate(session)
            val shot = session.shots.first { it.id == shotId }
            val input = session.input
            require(shot.adoptionPendingVersionId == null) { "上次采用结果尚未核对，不能重复采用。" }
            val version = shot.versions.first { it.id == versionId }
            val index = candidateIndex ?: version.selectedCandidateIndex
            require(version.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.PAUSED)) { "当前版本没有可采用的候选。" }
            val asset = version.candidateAssets().getOrNull(index) ?: error("版本没有图片。")
            require(version.frozenPrompt.approvedInputFingerprint == sessionFingerprint(input)) { "候选来自旧快照，请重新分析审核并生成。" }
            require(gateway.assetExists(asset)) { "版本文件不存在。" }
            if (shot.adoptedVersionId == versionId && shot.adoptedCandidateIndex == index) {
                return@withLock AdoptClaim(input, shot, asset, index, null, alreadyAdopted = asset)
            }
            val previousAdoption = shot.versions.firstOrNull { it.id == shot.adoptedVersionId }
            val previousIndex = shot.adoptedCandidateIndex ?: previousAdoption?.selectedCandidateIndex ?: 0
            val replaceId = previousAdoption?.candidateAssets()?.getOrNull(previousIndex)?.assetId ?: previousAdoption?.asset?.assetId
            require(previousAdoption == null || replaceId != null) { "已采用版本缺少正式资产 ID。" }
            repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
                if (it.id == shotId) it.copy(adoptionPendingVersionId = versionId,
                    adoptionPendingCandidateIndex = index, adoptedCandidateIndex = index) else it
            }) }
            AdoptClaim(input, shot, asset, index, replaceId, alreadyAdopted = null)
        }
        claim.alreadyAdopted?.let { return it }
        val adopted = gateway.adopt(claim.input, claim.shot, claim.asset, claim.replaceId)
        require(adopted.assetId != null && gateway.assetExists(adopted))
        withContext(NonCancellable) {
            sessionLock(sessionId).withLock {
                repository.update(sessionId) { applyAdoptedShotVersion(it, shotId, versionId, claim.index, adopted) }
            }
        }
        return adopted
    }

    /** Adopts each shot's selected candidate; failures stay per shot and do not roll back successes. */
    suspend fun adoptSelected(sessionId: String, shotIds: List<String>): AdoptBatchResult {
        val adopted = mutableListOf<String>()
        val failed = mutableListOf<Pair<String, String>>()
        shotIds.distinct().forEach { shotId ->
            try {
                val shot = repository.get(sessionId).shots.first { it.id == shotId }
                require(shot.adoptionPendingVersionId == null) { "上次采用结果尚未核对，请先处理。" }
                val version = shot.activeVersion()
                adopt(sessionId, shotId, version.id, version.selectedCandidateIndex)
                adopted += shotId
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += shotId to (error.message ?: error.javaClass.simpleName)
            }
        }
        return AdoptBatchResult(adopted, failed)
    }

    /**
     * 一键把会话切换到新快照：[newSnapshot] 写入会话，尚未采用的镜头回到待分析状态，
     * 已采用（ADOPTED / 已记录采用版本）或采用中断待核对的镜头保持原样，绝不覆盖。
     */
    suspend fun refreshSessionSnapshot(sessionId: String, newSnapshot: GenerationSessionInput): GenerationSession =
        sessionLock(sessionId).withLock {
            val issues = inputIssues(newSnapshot)
            require(!issues.hasBlockingIssues()) { issues.joinToString { it.message } }
            repository.update(sessionId) { current ->
                require(current.input.bookId == newSnapshot.bookId) { "新快照与会话不属于同一本书。" }
                require(current.shots.all { shot ->
                    shot.passageIds.all { passageId -> newSnapshot.passages.any { it.id == passageId } }
                }) { "新快照缺少会话镜头引用的正文选段。" }
                var resetAny = false
                val shots = current.shots.map { shot ->
                    val protectedShot = shot.status == ShotStatus.ADOPTED || shot.adoptedVersionId != null ||
                        shot.adoptionPendingVersionId != null || shot.versions.any { it.status == ShotStatus.ADOPTED }
                    if (protectedShot) shot else {
                        resetAny = true
                        shot.copy(status = ShotStatus.UNANALYZED, activeVersionId = null)
                    }
                }
                val nextStatus = if (resetAny) SessionStatus.READY else current.status
                current.copy(input = newSnapshot, shots = shots, currentShotId = null, status = nextStatus)
            }
        }

    suspend fun recover(): List<String> {
        val loaded = repository.store.load()
        for (stored in loaded.sessions) {
            if (stored.id in activeGeneratingSessions) continue
            sessionLock(stored.id).withLock {
                if (stored.id in activeGeneratingSessions) return@withLock
                val session = runCatching { repository.get(stored.id) }.getOrNull() ?: return@withLock
                val validity = environment.current(session)
                val shots = recoverSessionShots(session, validity) { gateway.assetExists(it) }
                repository.update(session.id) { it.copy(shots = shots, currentShotId = null,
                    status = if (it.status == SessionStatus.RUNNING) SessionStatus.INTERRUPTED else it.status) }
            }
        }
        return loaded.warnings
    }

    suspend fun retryUnknownAsNewVersion(
        sessionId: String,
        shotId: String,
        newInput: GenerationSessionInput,
        beforeAnalysis: suspend () -> Unit = {},
        onAnalysisPrepared: suspend (sessionId: String, expectedImages: Int) -> Unit = { _, _ -> }
    ): GenerationPreview = redrawWithCheck(sessionId, shotId, newInput, beforeAnalysis, onAnalysisPrepared) { target ->
        require(target.status == ShotStatus.UNKNOWN || target.activeVersion().status == ShotStatus.UNKNOWN)
    }

    suspend fun redraw(
        sessionId: String,
        shotId: String,
        newInput: GenerationSessionInput,
        beforeAnalysis: suspend () -> Unit = {},
        onAnalysisPrepared: suspend (sessionId: String, expectedImages: Int) -> Unit = { _, _ -> }
    ): GenerationPreview = redrawWithCheck(sessionId, shotId, newInput, beforeAnalysis, onAnalysisPrepared) { target ->
        require(target.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.FAILED, ShotStatus.UNKNOWN))
    }

    private suspend fun redrawWithCheck(
        sessionId: String,
        shotId: String,
        newInput: GenerationSessionInput,
        beforeAnalysis: suspend () -> Unit,
        onAnalysisPrepared: suspend (sessionId: String, expectedImages: Int) -> Unit,
        checkStatus: (PlannedShot) -> Unit
    ): GenerationPreview {
        val (shot, previous) = sessionLock(sessionId).withLock {
            val session = repository.get(sessionId)
            val target = session.shots.first { it.id == shotId }
            checkStatus(target)
            require(target.adoptionPendingVersionId == null) { "这是采用中断，请核对正式资产。" }
            require(sessionFingerprint(newInput) == sessionFingerprint(session.input)) { "重画快照不同，请先更新会话并重新审核。" }
            validate(session)
            target to target.activeVersion()
        }
        return appendRedrawVersion(sessionId, shot, previous, newInput, beforeAnalysis, onAnalysisPrepared)
    }

    private suspend fun appendRedrawVersion(
        sessionId: String,
        shot: PlannedShot,
        previous: ShotVersion,
        newInput: GenerationSessionInput,
        beforeAnalysis: suspend () -> Unit,
        onAnalysisPrepared: suspend (sessionId: String, expectedImages: Int) -> Unit
    ): GenerationPreview {
        beforeAnalysis()
        val frozen = gateway.analyze(newInput, shot)
        val shotCount = sessionLock(sessionId).withLock {
            val current = repository.get(sessionId)
            validate(current)
            val next = ShotVersion(UUID.randomUUID().toString(), previous.id, frozen,
                createdAt = System.currentTimeMillis(), error = draftPromptNotice(newInput, frozen))
            repository.update(sessionId) { s -> s.copy(shots = s.shots.map {
                if (it.id == shot.id) it.copy(status = ShotStatus.REVIEW, versions = it.versions + next, activeVersionId = next.id) else it
            }) }
            current.shots.size
        }
        onAnalysisPrepared(sessionId, shotCount)
        return preview(sessionId, shot.id)
    }

    private suspend fun validate(session: GenerationSession) {
        val live = environment.current(session)
        val invalid = when {
            !live.anchorValid -> SessionInvalidException(ShotStatus.ANCHOR_EXPIRED, "正文锚点过期，请重新选段。")
            sessionFingerprint(live.input) != sessionFingerprint(session.input) || inputIssues(live.input).hasBlockingIssues() ->
                SessionInvalidException(ShotStatus.REVIEW, "正文、授权、规则、角色或方案已变化，请更新快照并重新分析审核。")
            else -> null
        }
        if (invalid != null) {
            repository.update(session.id) { current -> current.copy(shots = current.shots.map { shot ->
                if (shot.status in setOf(ShotStatus.REVIEW, ShotStatus.APPROVED, ShotStatus.QUEUED, ShotStatus.PAUSED))
                    shot.replaceVersion(shot.activeVersion().copy(status = invalid.status, error = invalid.message.orEmpty())) else shot
            }) }
            throw invalid
        }
    }

    suspend fun editPrompt(sessionId: String, shotId: String, positive: String, negative: String,
        characters: List<String>): GenerationPreview = sessionLock(sessionId).withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        val input = session.input
        require(shot.status == ShotStatus.REVIEW)
        val current = shot.activeVersion()
        val edited = normalizeEditedPromptFields(input, current.frozenPrompt, positive, negative, characters)
        val frozen = current.frozenPrompt.withEditedFields(input, edited)
        gateway.validateReview(input, frozen)
        setVersion(sessionId, shotId, current.copy(frozenPrompt = frozen, status = ShotStatus.REVIEW,
            manualPromptEdited = true, error = ""))
        preview(sessionId, shotId)
    }

    /** Survives as the visible version notice while a draft (over budget / non-English) awaits manual editing. */
    private suspend fun draftPromptNotice(input: GenerationSessionInput, frozen: FrozenPrompt): String {
        if (!frozen.draft) return ""
        val detail = runCatching { gateway.validateReview(input, frozen) }
            .exceptionOrNull()?.message?.trim().orEmpty()
        return detail.ifBlank { "当前提示词仍是草稿，请点击编辑修正后重新审核。" }
    }

    suspend fun resolvePendingAdoption(sessionId: String, shotId: String, formalAsset: SessionAsset) = sessionLock(sessionId).withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        val versionId = shot.adoptionPendingVersionId ?: error("没有待核对的采用操作。")
        val version = shot.versions.first { it.id == versionId }
        val index = shot.adoptionPendingCandidateIndex ?: shot.adoptedCandidateIndex ?: version.selectedCandidateIndex
        val pendingAsset = version.candidateAssets().getOrNull(index) ?: error("待核对的候选不存在。")
        require(formalAsset.recipeJson == pendingAsset.recipeJson) { "正式资产不属于待核对版本。" }
        require(formalAsset.assetId != null && gateway.assetExists(formalAsset))
        require(gateway.confirmAdoption(session.input, shot, formalAsset)) { "正式资产与正文引用未核对。" }
        repository.update(sessionId) { applyAdoptedShotVersion(it, shotId, versionId, index, formalAsset) }
    }

    private suspend fun setVersion(sessionId: String, shotId: String, version: ShotVersion) = repository.update(sessionId) { session ->
        session.copy(shots = session.shots.map { if (it.id == shotId) it.replaceVersion(version) else it })
    }

    private companion object {
        val ANALYZABLE_STATUSES = setOf(ShotStatus.UNANALYZED, ShotStatus.REVIEW, ShotStatus.ANCHOR_EXPIRED)
    }
}

class SessionInvalidException(val status: ShotStatus, message: String) : IllegalStateException(message)
internal class SessionPausedException : IllegalStateException("会话已暂停，尚未发送请求。")
