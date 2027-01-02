package com.mozhi.reader.core.illustration.automation

import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.database.entity.IllustrationAutomationPolicyEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationTaskEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationImageUsageEntity
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class IllustrationAutomationRepository @Inject constructor(
    private val dao: IllustrationAutomationDao,
    private val defaultsStore: IllustrationAutomationDefaultsStore
) {
    /** Compatibility constructor for callers that only exercise per-book rows. */
    constructor(dao: IllustrationAutomationDao) : this(
        dao,
        IllustrationAutomationDefaultsStore.defaultsOnly()
    )

    suspend fun policy(bookId: Long): IllustrationAutomationPolicy =
        dao.policy(bookId)?.toDomain() ?: defaultsStore.defaultPolicy()

    suspend fun savePolicy(
        bookId: Long,
        policy: IllustrationAutomationPolicy,
        now: Long
    ) {
        require(bookId > 0)
        policy.validate()
        dao.savePolicy(policy.toEntity(bookId, now))
        if (policy.mode == IllustrationAutomationMode.MANUAL) {
            disable(bookId, now)
        }
    }

    suspend fun enqueueIfAbsent(
        bookId: Long,
        chapterIndex: Int,
        sourceFingerprint: String,
        mode: IllustrationAutomationMode,
        origin: IllustrationAutomationTask.Origin,
        now: Long,
        id: String = UUID.randomUUID().toString()
    ): IllustrationAutomationTask {
        require(bookId > 0)
        require(chapterIndex >= 0)
        require(sourceFingerprint.isNotBlank())
        if (origin == IllustrationAutomationTask.Origin.CURRENT) {
            dao.promotePregeneratedTask(bookId, chapterIndex, sourceFingerprint, mode.name, now)
        }
        dao.insertTask(
            IllustrationAutomationTaskEntity(
                id = id,
                bookId = bookId,
                chapterIndex = chapterIndex,
                sourceFingerprint = sourceFingerprint,
                mode = mode.name,
                origin = origin.name,
                status = IllustrationAutomationTask.Status.QUEUED.name,
                createdAt = now,
                updatedAt = now
            )
        )
        if (origin == IllustrationAutomationTask.Origin.CURRENT) {
            dao.demoteOtherCurrentTasks(bookId, chapterIndex, sourceFingerprint)
        }
        return requireNotNull(dao.task(bookId, chapterIndex, sourceFingerprint)) {
            "Inserted automation task could not be read back"
        }.toDomain()
    }

    /**
     * 批量连画/一键补画用：不存在则入队；
     * - [forceReplan] = false（默认/多章连画）：仅重置失败/暂停/待核对/已取消任务并保留进度，跳过已完成/已规划/进行中任务；
     * - [forceReplan] = true（单章显式「画本章」）：非活跃进行中（ANALYZING/GENERATING）的历史任务统一重置回 QUEUED 并清空旧 sessionId 与计数，确保按新版流水线重规划。
     */
    suspend fun enqueueOrRequeue(
        bookId: Long,
        chapterIndex: Int,
        sourceFingerprint: String,
        mode: IllustrationAutomationMode,
        origin: IllustrationAutomationTask.Origin,
        now: Long,
        id: String = UUID.randomUUID().toString(),
        forceReplan: Boolean = false
    ): IllustrationAutomationTask {
        require(bookId > 0)
        require(chapterIndex >= 0)
        require(sourceFingerprint.isNotBlank())
        if (origin == IllustrationAutomationTask.Origin.CURRENT) {
            dao.promotePregeneratedTask(bookId, chapterIndex, sourceFingerprint, mode.name, now)
        }
        dao.insertTask(
            IllustrationAutomationTaskEntity(
                id = id,
                bookId = bookId,
                chapterIndex = chapterIndex,
                sourceFingerprint = sourceFingerprint,
                mode = mode.name,
                origin = origin.name,
                status = IllustrationAutomationTask.Status.QUEUED.name,
                createdAt = now,
                updatedAt = now
            )
        )
        if (origin == IllustrationAutomationTask.Origin.CURRENT) {
            dao.demoteOtherCurrentTasks(bookId, chapterIndex, sourceFingerprint)
        }
        val stored = requireNotNull(dao.task(bookId, chapterIndex, sourceFingerprint)) {
            "Inserted automation task could not be read back"
        }
        val isActivelyRunning = stored.status in ACTIVE_RUNNING_STATUS_NAMES
        if (forceReplan && !isActivelyRunning) {
            val reset = stored.copy(
                mode = mode.name,
                origin = origin.name,
                status = IllustrationAutomationTask.Status.QUEUED.name,
                sessionId = "",
                expectedImages = 0,
                generatedImages = 0,
                adoptedImages = 0,
                error = "",
                updatedAt = maxOf(now, stored.updatedAt)
            )
            dao.saveTask(reset)
            return reset.toDomain()
        }
        val resettable = stored.status in RETRYABLE_STATUS_NAMES
        val syncQueuedMode = stored.status == IllustrationAutomationTask.Status.QUEUED.name
        if (!resettable && !syncQueuedMode) return stored.toDomain()
        val updated = stored.copy(
            mode = mode.name,
            origin = origin.name,
            status = if (resettable) IllustrationAutomationTask.Status.QUEUED.name else stored.status,
            error = if (resettable) "" else stored.error,
            updatedAt = maxOf(now, stored.updatedAt)
        )
        dao.saveTask(updated)
        return updated.toDomain()
    }

    suspend fun tasksForChapter(bookId: Long, chapterIndex: Int): List<IllustrationAutomationTask> =
        dao.tasksForChapter(bookId, chapterIndex).map(IllustrationAutomationTaskEntity::toDomain)

    /** 把可重试的未完成任务重置回 QUEUED；当原会话缺失时传 [clearSession] = true 一并清理孤儿 sessionId 与计数。 */
    suspend fun requeue(
        task: IllustrationAutomationTask,
        mode: IllustrationAutomationMode,
        now: Long,
        clearSession: Boolean = false
    ): IllustrationAutomationTask {
        require(clearSession || task.status.name in RETRYABLE_STATUS_NAMES) { "Only unfinished tasks can be requeued" }
        val reset = task.copy(
            mode = mode,
            status = IllustrationAutomationTask.Status.QUEUED,
            sessionId = if (clearSession) "" else task.sessionId,
            expectedImages = if (clearSession) 0 else task.expectedImages,
            generatedImages = if (clearSession) 0 else task.generatedImages,
            adoptedImages = if (clearSession) 0 else task.adoptedImages,
            error = "",
            updatedAt = maxOf(now, task.updatedAt)
        )
        dao.saveTask(reset.toEntity())
        return reset
    }

    /** 清空某章节会话后同步解除自动化任务对已删会话的引用，避免下次重画命中孤儿 sessionId。 */
    suspend fun clearChapterTaskSessions(
        bookId: Long,
        chapterIndex: Int,
        now: Long,
        reason: String = "Chapter session cleared"
    ): Int = dao.clearChapterTaskSessions(bookId, chapterIndex, reason, now)

    suspend fun task(id: String): IllustrationAutomationTask? = dao.task(id)?.toDomain()

    suspend fun pending(bookId: Long): List<IllustrationAutomationTask> =
        dao.pendingTasks(bookId).map(IllustrationAutomationTaskEntity::toDomain)
            .filter { it.status.isResumable() }

    suspend fun scheduledTasks(bookId: Long): List<IllustrationAutomationTask> =
        dao.scheduledTasks(bookId).map(IllustrationAutomationTaskEntity::toDomain)

    fun observeTasks(bookId: Long): Flow<List<IllustrationAutomationTask>> =
        dao.observeTasks(bookId).map { tasks -> tasks.map(IllustrationAutomationTaskEntity::toDomain) }

    suspend fun generatedToday(bookId: Long, localDate: String): Int =
        dao.generatedToday(bookId, localDate)

    suspend fun recordImageUsage(
        bookId: Long,
        localDate: String,
        generationKeys: List<String>,
        now: Long
    ) {
        require(bookId > 0 && localDate.isNotBlank() && generationKeys.isNotEmpty())
        require(generationKeys.all(String::isNotBlank))
        dao.recordImageUsage(
            generationKeys.distinct().map { generationKey ->
                IllustrationAutomationImageUsageEntity(bookId, localDate, generationKey, now)
            }
        )
    }

    suspend fun saveProgress(task: IllustrationAutomationTask) {
        if (task.status != IllustrationAutomationTask.Status.CANCELLED) {
            val current = dao.task(task.id)
            if (current?.status == IllustrationAutomationTask.Status.CANCELLED.name) {
                throw kotlinx.coroutines.CancellationException("Illustration automation task was cancelled")
            }
        }
        dao.saveTask(task.toEntity())
    }

    suspend fun disable(bookId: Long, now: Long): Int =
        dao.cancelQueued(
            bookId = bookId,
            reason = "Automation disabled before request dispatch",
            now = now
        )

    /** 仅取消排队中的批量预画任务（PREGENERATE），不影响本书策略或当前在读（CURRENT）任务。 */
    suspend fun cancelQueuedPregenerate(bookId: Long, reason: String, now: Long): Int =
        dao.cancelQueuedPregenerate(bookId = bookId, reason = reason, now = now)

    /** 取消单个排队/进行中的任务（用户主动取消，不计为失败）。 */
    suspend fun cancelTask(taskId: String, now: Long): Boolean =
        dao.cancelTask(taskId, now) > 0

    private companion object {
        val ACTIVE_RUNNING_STATUS_NAMES = setOf(
            IllustrationAutomationTask.Status.ANALYZING.name,
            IllustrationAutomationTask.Status.GENERATING.name
        )
        val RETRYABLE_STATUS_NAMES = setOf(
            IllustrationAutomationTask.Status.FAILED.name,
            IllustrationAutomationTask.Status.PAUSED.name,
            IllustrationAutomationTask.Status.UNKNOWN_RESULT.name,
            IllustrationAutomationTask.Status.CANCELLED.name
        )
    }
}

fun IllustrationAutomationPolicyEntity.toDomainPolicy(): IllustrationAutomationPolicy = toDomain()

private fun IllustrationAutomationPolicyEntity.toDomain(): IllustrationAutomationPolicy {
    val storedCustomCount = density.substringAfter("CUSTOM:", missingDelimiterValue = "")
        .toIntOrNull()
        ?.takeIf { it in 1..20 }
    return IllustrationAutomationPolicy(
        mode = IllustrationAutomationMode.valueOf(mode),
        density = if (density.startsWith("CUSTOM:")) IllustrationDensity.CUSTOM else IllustrationDensity.valueOf(density),
        customImageCount = storedCustomCount ?: 4,
        preGenerateChapters = preGenerateChapters,
        immersiveAuthorized = immersiveAuthorized
    )
}

private fun IllustrationAutomationPolicy.toEntity(bookId: Long, now: Long) =
    IllustrationAutomationPolicyEntity(
        bookId = bookId,
        mode = mode.name,
        density = if (density == IllustrationDensity.CUSTOM) "CUSTOM:$customImageCount" else density.name,
        // 每日图片上限已取消；数据库列保留为 0 以兼容旧安装。
        dailyImageLimit = 0,
        preGenerateChapters = preGenerateChapters,
        // 省电/Wi-Fi 限制已取消；数据库列保留为 false 以兼容旧安装。
        wifiOnly = false,
        pauseOnLowBattery = false,
        immersiveAuthorized = immersiveAuthorized,
        updatedAt = now
    )

private fun IllustrationAutomationTaskEntity.toDomain() = IllustrationAutomationTask(
    id = id,
    bookId = bookId,
    chapterIndex = chapterIndex,
    sourceFingerprint = sourceFingerprint,
    mode = IllustrationAutomationMode.valueOf(mode),
    origin = IllustrationAutomationTask.Origin.valueOf(origin),
    status = IllustrationAutomationTask.Status.valueOf(status),
    sessionId = sessionId,
    expectedImages = expectedImages,
    generatedImages = generatedImages,
    adoptedImages = adoptedImages,
    error = error,
    createdAt = createdAt,
    updatedAt = updatedAt
)

private fun IllustrationAutomationTask.toEntity() = IllustrationAutomationTaskEntity(
    id = id,
    bookId = bookId,
    chapterIndex = chapterIndex,
    sourceFingerprint = sourceFingerprint,
    mode = mode.name,
    origin = origin.name,
    status = status.name,
    sessionId = sessionId,
    expectedImages = expectedImages,
    generatedImages = generatedImages,
    adoptedImages = adoptedImages,
    error = error,
    createdAt = createdAt,
    updatedAt = updatedAt
)
