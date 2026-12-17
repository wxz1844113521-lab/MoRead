package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.*
import java.io.File
import java.util.UUID

class IllustrationSessionRepository(val store: GenerationSessionStore) {
    /** Local ring audit log recording destructive/overwriting operations on the session store. */
    val auditLog: IllustrationAuditLog = IllustrationAuditLog(
        File(store.storageFile.absoluteFile.parentFile ?: File("."), "sessions-audit.jsonl")
    )

    /** Deletes a session record; adopted illustrations in the gallery stay untouched. */
    suspend fun delete(id: String) {
        val result = store.update { sessions -> sessions.filterNot { it.id == id } }
        auditLog.record(
            action = IllustrationAuditLog.ACTION_DELETE_SESSION,
            targetId = id,
            sourceTag = "IllustrationSessionRepository.delete",
            remainingCount = result.sessions.size
        )
    }

    suspend fun get(id: String): GenerationSession = store.load().sessions.first { it.id == id }

    suspend fun update(id: String, transform: (GenerationSession) -> GenerationSession): GenerationSession =
        updateInternal(id, "IllustrationSessionRepository.update", transform)

    private suspend fun updateInternal(
        id: String,
        sourceTag: String,
        transform: (GenerationSession) -> GenerationSession
    ): GenerationSession {
        val result = store.update { sessions ->
            require(sessions.any { it.id == id }) { "会话不存在。" }
            sessions.map { if (it.id == id) transform(it).copy(updatedAt = System.currentTimeMillis()) else it }
        }
        auditLog.record(
            action = IllustrationAuditLog.ACTION_OVERWRITE_STORE,
            targetId = id,
            sourceTag = sourceTag,
            remainingCount = result.sessions.size
        )
        return result.sessions.first { it.id == id }
    }

    suspend fun create(input: GenerationSessionInput, groups: List<List<String>>,
        proposals: List<ProposedShot>? = null, windows: List<String> = emptyList()): GenerationSession {
        require(!inputIssues(input).hasBlockingIssues()) { inputIssues(input).joinToString { it.message } }
        require(groups.isNotEmpty() && groups.all { group -> group.isNotEmpty() && group.all { id -> input.passages.any { it.id == id } } })
        require(groups.flatten().distinct().size == groups.sumOf { it.size }) { "请勿把同一选段重复分配到多个镜头。" }
        if (proposals != null) {
            require(proposals.size == groups.size) { "分镜提案与镜头数量不一致，请重新拆分。" }
            proposals.forEachIndexed { index, proposal ->
                require(proposal.passageIds.toSet() == groups[index].toSet()) { "分镜提案与镜头选段不一致，请重新拆分。" }
            }
        }
        val shots = groups.mapIndexed { order, ids ->
            val proposal = proposals?.getOrNull(order)
            PlannedShot(UUID.randomUUID().toString(), order, ids,
                proposal?.summary?.takeIf(String::isNotBlank)
                    ?: input.passages.filter { it.id in ids }.joinToString(" … ") { it.text }.take(160),
                suggestedFraming = proposal?.suggestedFraming.orEmpty(),
                characterKeys = proposal?.characterKeys.orEmpty(),
                loreWindow = windows.getOrElse(order) { "" })
        }
        val session = GenerationSession(UUID.randomUUID().toString(), input, shots, updatedAt = System.currentTimeMillis())
        val saved = store.update { it + session }
        auditLog.record(
            action = IllustrationAuditLog.ACTION_OVERWRITE_STORE,
            targetId = session.id,
            sourceTag = "IllustrationSessionRepository.create",
            remainingCount = saved.sessions.size
        )
        return session
    }

    suspend fun replaceInput(id: String, input: GenerationSessionInput): GenerationSession =
        updateInternal(id, "IllustrationSessionRepository.replaceInput") { session ->
            require(session.status != SessionStatus.RUNNING)
            require(session.shots.none { it.status in setOf(ShotStatus.REQUESTING, ShotStatus.QUEUED, ShotStatus.ADOPTING) }) {
                "当前请求尚未结束，请等待结果或先恢复核对。"
            }
            require(session.shots.none { it.adoptionPendingVersionId != null }) { "请先核对未完成的采用操作。" }
            require(session.shots.none { shot -> shot.versions.any { it.status == ShotStatus.UNKNOWN } }) { "请先人工核对结果未知的版本。" }
            require(!inputIssues(input).hasBlockingIssues())
            require(session.input.bookId == input.bookId && session.shots.all { shot -> shot.passageIds.all { passageId -> input.passages.any { it.id == passageId } } })
            require(session.shots.none { it.adoptedVersionId != null } ||
                (session.input.chapterIndex == input.chapterIndex && session.input.stableAnchor == input.stableAnchor &&
                    session.input.passages.map { Triple(it.id, it.startOffset, it.stableAnchor) } ==
                    input.passages.map { Triple(it.id, it.startOffset, it.stableAnchor) })) { "已采用镜头不可移至不同正文位置，请新建会话。" }
            session.copy(input = input, status = SessionStatus.READY, shots = session.shots.map {
                it.copy(status = ShotStatus.UNANALYZED, activeVersionId = null)
            })
        }
}