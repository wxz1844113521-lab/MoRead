package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

data class AdoptBatchResult(val adopted: List<String> = emptyList(), val failed: List<Pair<String, String>> = emptyList())

class IllustrationSessionService(
    val repository: IllustrationSessionRepository,
    private val gateway: SessionGateway,
    private val environment: SessionEnvironment
) {
    suspend fun preview(sessionId: String, shotId: String): GenerationPreview {
        val session = repository.get(sessionId)
        val shot = session.shots.first { it.id == shotId }
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId }
        val input = session.input.forShot(shot)
        return GenerationPreview(shot, version?.frozenPrompt, inputIssues(input), shot.status == ShotStatus.APPROVED,
            input.ruleSnapshot.warnings)
    }

    suspend fun split(input: GenerationSessionInput, passages: List<SelectedPassage>): List<ProposedShot> = executionMutex.withLock {
        require(!inputIssues(input).hasBlockingIssues()) { inputIssues(input).joinToString { it.message } }
        require(passages.isNotEmpty()) { "请先选择正文选段。" }
        gateway.split(input, passages)
    }

    suspend fun analyze(sessionId: String, shotId: String): GenerationPreview = executionMutex.withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        require(shot.status in setOf(ShotStatus.UNANALYZED, ShotStatus.REVIEW, ShotStatus.ANCHOR_EXPIRED))
        require(shot.adoptionPendingVersionId == null)
        val frozen = gateway.analyze(session.input.forShot(shot), shot)
        validate(session)
        val version = ShotVersion(UUID.randomUUID().toString(), shot.activeVersionId, frozen, createdAt = System.currentTimeMillis())
        repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
            if (it.id == shotId) it.copy(status = ShotStatus.REVIEW, versions = it.versions + version, activeVersionId = version.id) else it
        }) }
        preview(sessionId, shotId)
    }

    suspend fun approve(sessionId: String, shotId: String, fingerprint: String) = executionMutex.withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        val input = session.input.forShot(shot)
        require(shot.status == ShotStatus.REVIEW)
        val version = shot.activeVersion()
        require(version.frozenPrompt.fingerprint == fingerprint) { "审核内容已变化，请重新审核。" }
        require(version.frozenPrompt.approvedInputFingerprint == sessionFingerprint(input) &&
            version.frozenPrompt.bodyHash == input.bodyHash &&
            version.frozenPrompt.rulesFingerprint == input.ruleSnapshot.fingerprint &&
            version.frozenPrompt.configFingerprint == input.configFingerprint)
        gateway.validateReview(input, version.frozenPrompt)
        setVersion(sessionId, shotId, version.copy(status = ShotStatus.APPROVED))
    }

    /** Approves every shot whose frozen prompt still matches the current snapshot; stale shots are skipped. */
    suspend fun approveAll(sessionId: String): List<String> = executionMutex.withLock {
        val session = repository.get(sessionId)
        validate(session)
        val eligible = session.shots.filter { shot ->
            shot.status == ShotStatus.REVIEW && shot.adoptionPendingVersionId == null && shot.versions.any { it.id == shot.activeVersionId }
        }.filter { shot ->
            val input = session.input.forShot(shot)
            val prompt = shot.activeVersion().frozenPrompt
            prompt.approvedInputFingerprint == sessionFingerprint(input) && prompt.bodyHash == input.bodyHash &&
                prompt.rulesFingerprint == input.ruleSnapshot.fingerprint && prompt.configFingerprint == input.configFingerprint
        }
        require(eligible.isNotEmpty()) { "没有可批量通过的镜头。" }
        eligible.forEach { shot -> gateway.validateReview(session.input.forShot(shot), shot.activeVersion().frozenPrompt) }
        val ids = eligible.map { it.id }.toSet()
        repository.update(sessionId) { current -> current.copy(shots = current.shots.map { shot ->
            if (shot.id !in ids) shot else shot.replaceVersion(shot.activeVersion().copy(status = ShotStatus.APPROVED))
        }) }
        eligible.map { it.id }
    }

    suspend fun updateControls(sessionId: String, shotId: String, controls: PromptControls): GenerationPreview = executionMutex.withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        require(shot.adoptionPendingVersionId == null) { "请先核对上次采用结果。" }
        require(shot.status in setOf(ShotStatus.REVIEW, ShotStatus.APPROVED, ShotStatus.PAUSED)) {
            "当前镜头状态不可调整画面控件。"
        }
        val version = shot.activeVersion()
        require(version.status in setOf(ShotStatus.REVIEW, ShotStatus.APPROVED, ShotStatus.PAUSED))
        val clean = controls.normalized()
        val frozen = gateway.applyControls(session.input.forShot(shot), version.frozenPrompt, clean)
        setVersion(sessionId, shotId, version.copy(frozenPrompt = frozen, controls = clean,
            manualPromptEdited = false, status = ShotStatus.REVIEW))
        preview(sessionId, shotId)
    }

    /** Changes worldbook overrides for one shot only; previous frozen prompts for it are invalidated. */
    suspend fun updateShotRuleOverride(sessionId: String, shotId: String, override: ShotRuleOverride): GenerationPreview =
        executionMutex.withLock {
            val session = repository.get(sessionId)
            validate(session)
            val shot = session.shots.first { it.id == shotId }
            require(shot.adoptionPendingVersionId == null) { "请先核对上次采用结果。" }
            require(shot.status in setOf(ShotStatus.UNANALYZED, ShotStatus.REVIEW, ShotStatus.APPROVED,
                ShotStatus.FAILED, ShotStatus.PAUSED)) { "当前镜头状态不可修改规则覆盖。" }
            require(shot.versions.none { it.status == ShotStatus.UNKNOWN }) { "请先核对结果未知的版本。" }
            repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
                if (it.id == shotId) it.copy(ruleOverride = override, status = ShotStatus.UNANALYZED,
                    activeVersionId = null) else it
            }) }
            preview(sessionId, shotId)
        }

    suspend fun pause(sessionId: String) = repository.update(sessionId) { session ->
        session.copy(status = SessionStatus.PAUSED, shots = session.shots.map { shot ->
            if (shot.status == ShotStatus.QUEUED) shot.replaceVersion(shot.activeVersion().copy(status = ShotStatus.PAUSED)) else shot
        })
    }

    suspend fun generateApproved(sessionId: String, shotIds: List<String>, candidatesPerShot: Int = 1) = executionMutex.withLock {
        require(candidatesPerShot in 1..4) { "每镜候选数只支持 1 到 4 张。" }
        require(shotIds.isNotEmpty() && shotIds.distinct().size == shotIds.size)
        var session = repository.get(sessionId)
        validate(session)
        require(session.status != SessionStatus.RUNNING)
        require(shotIds.all { id -> session.shots.any { it.id == id && it.status in setOf(ShotStatus.APPROVED, ShotStatus.PAUSED) } })
        try {
            repository.update(sessionId) { current -> current.copy(status = SessionStatus.RUNNING, shots = current.shots.map { shot ->
                if (shot.id !in shotIds) shot else {
                    val active = shot.activeVersion()
                    val existing = active.candidateAssets()
                    val requested = if (shot.status == ShotStatus.APPROVED) candidatesPerShot
                        else active.requestedCandidates.coerceIn(1, 4)
                    shot.replaceVersion(active.copy(status = ShotStatus.QUEUED, requestedCandidates = requested,
                        candidates = existing, selectedCandidateIndex = active.selectedCandidateIndex.coerceIn(0, maxOf(existing.lastIndex, 0))))
                }
            }) }
            shots@ for (shotId in session.shots.sortedBy { it.order }.filter { it.id in shotIds }.map { it.id }) {
                while (true) {
                    session = repository.get(sessionId)
                    if (session.status == SessionStatus.PAUSED) break@shots
                    val shot = session.shots.first { it.id == shotId }
                    var version = shot.activeVersion()
                    val requested = version.requestedCandidates.coerceAtLeast(1)
                    if (version.candidateAssets().size >= requested) {
                        if (version.status != ShotStatus.CANDIDATE && version.status != ShotStatus.ADOPTED) {
                            setVersion(sessionId, shotId, version.copy(status = ShotStatus.CANDIDATE))
                        }
                        break
                    }
                    if (version.status != ShotStatus.QUEUED) {
                        version = version.copy(status = ShotStatus.QUEUED)
                        setVersion(sessionId, shotId, version)
                    }
                    val input = session.input.forShot(shot)
                    var sending = false
                    try {
                        validate(session)
                        val asset = gateway.generate(input, shot, version.frozenPrompt,
                            beforeSend = {
                                val latest = repository.get(sessionId)
                                if (latest.status == SessionStatus.PAUSED) throw SessionPausedException()
                                validate(latest)
                                gateway.validateReview(latest.input.forShot(latest.shots.first { it.id == shotId }), version.frozenPrompt)
                                require(latest.shots.first { it.id == shotId }.activeVersion().status == ShotStatus.QUEUED)
                            }, onSending = {
                                val latest = repository.get(sessionId)
                                if (latest.status == SessionStatus.PAUSED) throw SessionPausedException()
                                validate(latest)
                                gateway.validateReview(latest.input.forShot(latest.shots.first { it.id == shotId }), version.frozenPrompt)
                                require(latest.shots.first { it.id == shotId }.activeVersion().status == ShotStatus.QUEUED)
                                repository.update(sessionId) { current ->
                                    if (current.status == SessionStatus.PAUSED) throw SessionPausedException()
                                    current.copy(currentShotId = shotId, shots = current.shots.map {
                                        if (it.id == shotId) it.replaceVersion(version.copy(status = ShotStatus.REQUESTING)) else it
                                    })
                                }
                                sending = true
                            })
                        require(gateway.assetExists(asset)) { "生成结果文件不存在。" }
                        withContext(NonCancellable) {
                            val latest = repository.get(sessionId).shots.first { it.id == shotId }.activeVersion()
                            val list = latest.candidateAssets() + asset
                            val complete = list.size >= requested
                            val index = latest.selectedCandidateIndex.coerceIn(0, list.lastIndex)
                            setVersion(sessionId, shotId, latest.copy(candidates = list, asset = list[index],
                                selectedCandidateIndex = index, status = if (complete) ShotStatus.CANDIDATE else ShotStatus.QUEUED))
                        }
                    } catch (error: Exception) {
                        withContext(NonCancellable) {
                            val persisted = repository.get(sessionId).shots.first { it.id == shotId }.activeVersion()
                            val status = when {
                                persisted.status == ShotStatus.CANDIDATE && persisted.candidateAssets().isNotEmpty() -> ShotStatus.CANDIDATE
                                error is SessionInvalidException -> error.status
                                error is SessionPausedException -> ShotStatus.PAUSED
                                sending || persisted.status == ShotStatus.REQUESTING -> ShotStatus.UNKNOWN
                                error is CancellationException -> ShotStatus.PAUSED
                                else -> ShotStatus.FAILED
                            }
                            if (status != ShotStatus.CANDIDATE) {
                                setVersion(sessionId, shotId, persisted.copy(status = status, error = error.message.orEmpty()))
                            }
                            repository.update(sessionId) { current -> current.copy(
                                status = if (error is SessionPausedException) SessionStatus.PAUSED else SessionStatus.INTERRUPTED,
                                currentShotId = null, shots = current.shots.map {
                                    if (it.status == ShotStatus.QUEUED) it.replaceVersion(it.activeVersion().copy(status = ShotStatus.PAUSED)) else it
                                }) }
                        }
                        if (error is CancellationException) throw error
                        break@shots
                    }
                }
            }
            repository.update(sessionId) { current -> current.copy(currentShotId = null,
                status = if (current.status != SessionStatus.RUNNING) current.status
                else if (current.shots.all { it.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED) }) SessionStatus.COMPLETE
                else SessionStatus.READY) }
        } finally {
            withContext(NonCancellable) {
                repository.update(sessionId) { current ->
                    val unfinished = current.shots.any { it.status == ShotStatus.QUEUED }
                    current.copy(currentShotId = null,
                        status = if (current.status == SessionStatus.RUNNING) SessionStatus.INTERRUPTED else current.status,
                        shots = if (!unfinished) current.shots else current.shots.map { shot ->
                            if (shot.status == ShotStatus.QUEUED) shot.replaceVersion(shot.activeVersion().copy(status = ShotStatus.PAUSED)) else shot
                        })
                }
            }
        }
    }

    suspend fun selectCandidate(sessionId: String, shotId: String, versionId: String, candidateIndex: Int): GenerationPreview =
        executionMutex.withLock {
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

    suspend fun adopt(sessionId: String, shotId: String, versionId: String, candidateIndex: Int? = null): SessionAsset =
        executionMutex.withLock {
            val session = repository.get(sessionId)
            validate(session)
            val shot = session.shots.first { it.id == shotId }
            val input = session.input.forShot(shot)
            require(shot.adoptionPendingVersionId == null) { "上次采用结果尚未核对，不能重复采用。" }
            val version = shot.versions.first { it.id == versionId }
            val index = candidateIndex ?: version.selectedCandidateIndex
            require(version.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.PAUSED)) { "当前版本没有可采用的候选。" }
            val asset = version.candidateAssets().getOrNull(index) ?: error("版本没有图片。")
            require(version.frozenPrompt.approvedInputFingerprint == sessionFingerprint(input)) { "候选来自旧快照，请重新分析审核并生成。" }
            require(gateway.assetExists(asset)) { "版本文件不存在。" }
            if (shot.adoptedVersionId == versionId && shot.adoptedCandidateIndex == index) return@withLock asset
            val previousAdoption = shot.versions.firstOrNull { it.id == shot.adoptedVersionId }
            val previousIndex = shot.adoptedCandidateIndex ?: previousAdoption?.selectedCandidateIndex ?: 0
            val replaceId = previousAdoption?.candidateAssets()?.getOrNull(previousIndex)?.assetId ?: previousAdoption?.asset?.assetId
            require(previousAdoption == null || replaceId != null) { "已采用版本缺少正式资产 ID。" }
            repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
                if (it.id == shotId) it.copy(adoptionPendingVersionId = versionId,
                    adoptionPendingCandidateIndex = index, adoptedCandidateIndex = index) else it
            }) }
            val adopted = gateway.adopt(input, shot, asset, replaceId)
            require(adopted.assetId != null && gateway.assetExists(adopted))
            withContext(NonCancellable) {
                repository.update(sessionId) { current -> current.copy(shots = current.shots.map { item ->
                    if (item.id != shotId) item else {
                        val currentVersion = item.versions.first { it.id == versionId }
                        val list = currentVersion.candidateAssets().mapIndexed { i, candidate ->
                            if (i == index) adopted else candidate
                        }
                        item.replaceVersion(currentVersion.copy(status = ShotStatus.ADOPTED, asset = adopted,
                            candidates = list, selectedCandidateIndex = index))
                            .copy(adoptedVersionId = versionId, adoptedCandidateIndex = index,
                                adoptionPendingVersionId = null, adoptionPendingCandidateIndex = null)
                    }
                }) }
            }
            adopted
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

    suspend fun recover(): List<String> = executionMutex.withLock {
        val loaded = repository.store.load()
        for (session in loaded.sessions) {
            val validity = environment.current(session)
            val changed = sessionFingerprint(validity.input) != sessionFingerprint(session.input)
            val shots = session.shots.map { shot ->
                val historicalAssetsLost = shot.versions.any { version -> version.candidateAssets().any { it.assetId != null && !gateway.assetExists(it) } }
                val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@map shot
                val status = when {
                    shot.adoptionPendingVersionId != null -> ShotStatus.UNKNOWN
                    historicalAssetsLost -> ShotStatus.UNKNOWN
                    version.status in setOf(ShotStatus.REQUESTING, ShotStatus.ADOPTING) -> ShotStatus.UNKNOWN
                    version.asset != null && !gateway.assetExists(version.asset) -> ShotStatus.UNKNOWN
                    !validity.anchorValid -> ShotStatus.ANCHOR_EXPIRED
                    changed && version.status !in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.UNKNOWN) -> ShotStatus.REVIEW
                    version.status == ShotStatus.QUEUED -> ShotStatus.PAUSED
                    else -> version.status
                }
                shot.replaceVersion(version.copy(status = status))
            }
            repository.update(session.id) { it.copy(shots = shots, currentShotId = null,
                status = if (it.status == SessionStatus.RUNNING) SessionStatus.INTERRUPTED else it.status) }
        }
        loaded.warnings
    }

    suspend fun confirmUnknownNotCompleted(sessionId: String, shotId: String, confirmed: Boolean) = executionMutex.withLock {
        require(confirmed) { "请人工确认服务端没有完成此请求；确认不等于自动重发。" }
        val session = repository.get(sessionId)
        val shot = session.shots.first { it.id == shotId }
        require(shot.status == ShotStatus.UNKNOWN)
        require(shot.adoptionPendingVersionId == null) { "这是采用中断，不是生成未完成，请核对正式资产。" }
        setVersion(sessionId, shotId, shot.activeVersion().copy(status = ShotStatus.FAILED,
            error = "用户已确认未完成；重画须新版本、重新审核并显式生成。"))
    }

    suspend fun redraw(sessionId: String, shotId: String, newInput: GenerationSessionInput): GenerationPreview = executionMutex.withLock {
        val session = repository.get(sessionId)
        val shot = session.shots.first { it.id == shotId }
        require(shot.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.FAILED))
        require(sessionFingerprint(newInput) == sessionFingerprint(session.input)) { "重画快照不同，请先更新会话并重新审核。" }
        validate(session)
        val previous = shot.activeVersion()
        require(previous.status != ShotStatus.UNKNOWN) { "结果未知不可自动重发，请先人工核对。" }
        val frozen = gateway.analyze(newInput.forShot(shot), shot)
        validate(repository.get(sessionId))
        val next = ShotVersion(UUID.randomUUID().toString(), previous.id, frozen, createdAt = System.currentTimeMillis())
        repository.update(sessionId) { current -> current.copy(shots = current.shots.map {
            if (it.id == shotId) it.copy(status = ShotStatus.REVIEW, versions = it.versions + next, activeVersionId = next.id) else it
        }) }
        preview(sessionId, shotId)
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
        characters: List<String>): GenerationPreview = executionMutex.withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        val input = session.input.forShot(shot)
        require(shot.status == ShotStatus.REVIEW)
        val current = shot.activeVersion()
        val recipe = current.frozenPrompt.recipe.copy(promptOverride = positive,
            style = current.frozenPrompt.recipe.style.copy(negative = negative),
            frozenCharacterPrompts = characters, exactRequest = true, savedAudit = null)
        val frozen = current.frozenPrompt.copy(recipe = recipe, positive = positive, negative = negative,
            character = characters, fingerprint = fingerprint(sessionFingerprint(input) + recipe.encode()),
            approvedInputFingerprint = sessionFingerprint(input))
        gateway.validateReview(input, frozen)
        setVersion(sessionId, shotId, current.copy(frozenPrompt = frozen, status = ShotStatus.REVIEW, manualPromptEdited = true))
        preview(sessionId, shotId)
    }

    suspend fun resolvePendingAdoption(sessionId: String, shotId: String, formalAsset: SessionAsset) = executionMutex.withLock {
        val session = repository.get(sessionId)
        validate(session)
        val shot = session.shots.first { it.id == shotId }
        val versionId = shot.adoptionPendingVersionId ?: error("没有待核对的采用操作。")
        val version = shot.versions.first { it.id == versionId }
        val index = shot.adoptionPendingCandidateIndex ?: shot.adoptedCandidateIndex ?: version.selectedCandidateIndex
        val pendingAsset = version.candidateAssets().getOrNull(index) ?: error("待核对的候选不存在。")
        require(formalAsset.recipeJson == pendingAsset.recipeJson) { "正式资产不属于待核对版本。" }
        require(formalAsset.assetId != null && gateway.assetExists(formalAsset))
        require(gateway.confirmAdoption(session.input.forShot(shot), shot, formalAsset)) { "正式资产与正文引用未核对。" }
        repository.update(sessionId) { current -> current.copy(shots = current.shots.map { item ->
            if (item.id != shotId) item else {
                val currentVersion = item.versions.first { it.id == versionId }
                val list = currentVersion.candidateAssets().mapIndexed { i, candidate -> if (i == index) formalAsset else candidate }
                item.replaceVersion(currentVersion.copy(status = ShotStatus.ADOPTED, asset = formalAsset,
                    candidates = list, selectedCandidateIndex = index))
                    .copy(adoptionPendingVersionId = null, adoptionPendingCandidateIndex = null,
                        adoptedVersionId = versionId, adoptedCandidateIndex = index)
            }
        }) }
    }

    private suspend fun setVersion(sessionId: String, shotId: String, version: ShotVersion) = repository.update(sessionId) { session ->
        session.copy(shots = session.shots.map { if (it.id == shotId) it.replaceVersion(version) else it })
    }

    private companion object { val executionMutex = Mutex() }
}

class SessionInvalidException(val status: ShotStatus, message: String) : IllegalStateException(message)
private class SessionPausedException : IllegalStateException("会话已暂停，尚未发送请求。")
