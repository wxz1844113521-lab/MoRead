package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus

/**
 * 温和的会话自动归档/清理策略（修 E6-10）：
 * - 永远保留所有未完成、正在运行、中断、待人工核对（UNKNOWN / adoptionPending）或含未采用镜头的会话；
 * - 仅对「全部镜头已正式 ADOPTED 且会话状态 COMPLETE」的旧会话做超龄或超量淘汰，
 *   防止单文件 `sessions-v2.json` 随使用无限膨胀到 32MB 上限。
 */
internal object GenerationSessionPruner {
    const val DEFAULT_MAX_SESSIONS = 60
    const val DEFAULT_COMPLETED_MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000L

    fun isFullyAdoptedComplete(session: GenerationSession): Boolean {
        if (session.status != SessionStatus.COMPLETE) return false
        if (session.shots.isEmpty()) return true
        return session.shots.all { shot ->
            shot.adoptionPendingVersionId == null &&
                shot.adoptedVersionId != null &&
                shot.status == ShotStatus.ADOPTED &&
                shot.versions.none { it.status == ShotStatus.UNKNOWN }
        }
    }

    fun prune(
        sessions: List<GenerationSession>,
        now: Long = System.currentTimeMillis(),
        maxSessions: Int = DEFAULT_MAX_SESSIONS,
        completedMaxAgeMs: Long = DEFAULT_COMPLETED_MAX_AGE_MS
    ): List<GenerationSession> {
        if (sessions.isEmpty()) return sessions
        val prunableIds = HashSet<String>()
        val completed = sessions.filter(::isFullyAdoptedComplete)
        for (session in completed) {
            if (now - session.updatedAt > completedMaxAgeMs) {
                prunableIds += session.id
            }
        }
        val remainingCount = sessions.size - prunableIds.size
        if (remainingCount > maxSessions) {
            val overflow = remainingCount - maxSessions
            completed
                .filter { it.id !in prunableIds }
                .sortedBy { it.updatedAt }
                .take(overflow)
                .forEach { prunableIds += it.id }
        }
        if (prunableIds.isEmpty()) return sessions
        return sessions.filterNot { it.id in prunableIds }
    }
}
