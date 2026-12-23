package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.mozhi.reader.core.database.entity.IllustrationAutomationPolicyEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationTaskEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationImageUsageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface IllustrationAutomationDao {
    @Query("SELECT * FROM illustration_automation_policies WHERE bookId = :bookId")
    fun observePolicy(bookId: Long): Flow<IllustrationAutomationPolicyEntity?>

    @Query("SELECT * FROM illustration_automation_policies WHERE bookId = :bookId")
    suspend fun policy(bookId: Long): IllustrationAutomationPolicyEntity?

    @Upsert
    suspend fun savePolicy(policy: IllustrationAutomationPolicyEntity)

    @Query("SELECT * FROM illustration_automation_tasks WHERE bookId = :bookId ORDER BY createdAt, chapterIndex")
    fun observeTasks(bookId: Long): Flow<List<IllustrationAutomationTaskEntity>>

    @Query("SELECT * FROM illustration_automation_tasks WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND sourceFingerprint = :fingerprint LIMIT 1")
    suspend fun task(bookId: Long, chapterIndex: Int, fingerprint: String): IllustrationAutomationTaskEntity?

    @Query("UPDATE illustration_automation_tasks SET origin = 'CURRENT', mode = :mode, status = CASE WHEN status = 'WAITING_FOR_READER' THEN 'QUEUED' ELSE status END, updatedAt = :now WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND sourceFingerprint = :fingerprint AND origin = 'PREGENERATE'")
    suspend fun promotePregeneratedTask(bookId: Long, chapterIndex: Int, fingerprint: String, mode: String, now: Long): Int

    @Query("UPDATE illustration_automation_tasks SET origin = 'PREGENERATE' WHERE bookId = :bookId AND origin = 'CURRENT' AND NOT (chapterIndex = :chapterIndex AND sourceFingerprint = :fingerprint)")
    suspend fun demoteOtherCurrentTasks(bookId: Long, chapterIndex: Int, fingerprint: String)

    @Query("SELECT * FROM illustration_automation_tasks WHERE id = :id")
    suspend fun task(id: String): IllustrationAutomationTaskEntity?

    @Query("SELECT * FROM illustration_automation_tasks WHERE bookId = :bookId AND chapterIndex = :chapterIndex ORDER BY createdAt, updatedAt")
    suspend fun tasksForChapter(bookId: Long, chapterIndex: Int): List<IllustrationAutomationTaskEntity>

    @Query("SELECT * FROM illustration_automation_tasks WHERE bookId = :bookId ORDER BY createdAt, updatedAt")
    suspend fun scheduledTasks(bookId: Long): List<IllustrationAutomationTaskEntity>

    @Query("SELECT * FROM illustration_automation_tasks WHERE bookId = :bookId AND status IN ('QUEUED','ANALYZING','PLANNED','GENERATING','PAUSED','WAITING_FOR_READER','UNKNOWN_RESULT') ORDER BY createdAt, chapterIndex")
    suspend fun pendingTasks(bookId: Long): List<IllustrationAutomationTaskEntity>

    @Query("SELECT COUNT(*) FROM illustration_automation_image_usage WHERE bookId = :bookId AND localDate = :localDate")
    suspend fun generatedToday(bookId: Long, localDate: String): Int

    @androidx.room.Transaction
    suspend fun recordImageUsage(
        usages: List<IllustrationAutomationImageUsageEntity>
    ) {
        require(usages.isNotEmpty())
        val uniqueUsages = usages.distinctBy { it.bookId to (it.localDate to it.generationKey) }
        require(uniqueUsages.all { it.bookId == uniqueUsages.first().bookId && it.localDate == uniqueUsages.first().localDate })
        uniqueUsages.forEach { insertImageUsage(it) }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImageUsage(usage: IllustrationAutomationImageUsageEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTask(task: IllustrationAutomationTaskEntity): Long

    @Upsert
    suspend fun saveTask(task: IllustrationAutomationTaskEntity)

    @Query("UPDATE illustration_automation_tasks SET status = 'CANCELLED', error = :reason, updatedAt = :now WHERE bookId = :bookId AND status = 'QUEUED'")
    suspend fun cancelQueued(bookId: Long, reason: String, now: Long): Int

    @Query("UPDATE illustration_automation_tasks SET status = 'CANCELLED', error = :reason, updatedAt = :now WHERE bookId = :bookId AND origin = 'PREGENERATE' AND status = 'QUEUED'")
    suspend fun cancelQueuedPregenerate(bookId: Long, reason: String, now: Long): Int

    @Query("UPDATE illustration_automation_tasks SET status = 'CANCELLED', error = '用户已取消', updatedAt = :now WHERE id = :id AND status IN ('QUEUED','ANALYZING','PLANNED','GENERATING','PAUSED','WAITING_FOR_READER','UNKNOWN_RESULT','FAILED')")
    suspend fun cancelTask(id: String, now: Long): Int

    @Query("UPDATE illustration_automation_tasks SET status = CASE WHEN status IN ('QUEUED','ANALYZING','PLANNED','GENERATING','PAUSED','WAITING_FOR_READER','UNKNOWN_RESULT') THEN 'CANCELLED' ELSE status END, sessionId = '', expectedImages = 0, generatedImages = 0, adoptedImages = 0, error = CASE WHEN status IN ('QUEUED','ANALYZING','PLANNED','GENERATING','PAUSED','WAITING_FOR_READER','UNKNOWN_RESULT') THEN :reason ELSE error END, updatedAt = :now WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun clearChapterTaskSessions(bookId: Long, chapterIndex: Int, reason: String, now: Long): Int
}
