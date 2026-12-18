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
        return requireNotNull(dao.task(bookId, chapterIndex, sourceFingerprint)) {
            "Inserted automation task could not be read back"
        }.toDomain()
    }

    suspend fun task(id: String): IllustrationAutomationTask? = dao.task(id)?.toDomain()

    suspend fun pending(bookId: Long): List<IllustrationAutomationTask> =
        dao.pendingTasks(bookId).map(IllustrationAutomationTaskEntity::toDomain)
            .filter { it.status.isResumable() }

    fun observeTasks(bookId: Long): Flow<List<IllustrationAutomationTask>> =
        dao.observeTasks(bookId).map { tasks -> tasks.map(IllustrationAutomationTaskEntity::toDomain) }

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
        dao.saveTask(task.toEntity())
    }

    suspend fun disable(bookId: Long, now: Long): Int =
        dao.cancelQueued(
            bookId = bookId,
            reason = "Automation disabled before request dispatch",
            now = now
        )

    /** 取消单个排队/进行中的任务（用户主动取消，不计为失败）。 */
    suspend fun cancelTask(taskId: String, now: Long): Boolean =
        dao.cancelTask(taskId, now) > 0
}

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
