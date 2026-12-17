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

    @Query("SELECT * FROM illustration_automation_tasks WHERE id = :id")
    suspend fun task(id: String): IllustrationAutomationTaskEntity?

    @Query("SELECT * FROM illustration_automation_tasks WHERE bookId = :bookId AND status IN ('QUEUED','ANALYZING','PLANNED','GENERATING','PAUSED','WAITING_FOR_READER','UNKNOWN_RESULT') ORDER BY CASE origin WHEN 'CURRENT' THEN 0 ELSE 1 END, createdAt, chapterIndex")
    suspend fun pendingTasks(bookId: Long): List<IllustrationAutomationTaskEntity>

    @Query("SELECT COUNT(*) FROM illustration_automation_image_usage WHERE bookId = :bookId AND localDate = :localDate")
    suspend fun generatedToday(bookId: Long, localDate: String): Int

    @Query("SELECT COUNT(*) FROM illustration_automation_image_usage WHERE bookId = :bookId AND localDate = :localDate AND generationKey = :generationKey")
    suspend fun hasImageReservation(bookId: Long, localDate: String, generationKey: String): Int

    @androidx.room.Transaction
    suspend fun reserveImageUsage(
        usages: List<IllustrationAutomationImageUsageEntity>,
        dailyLimit: Int
    ): Boolean {
        require(usages.isNotEmpty())
        require(dailyLimit > 0)
        val uniqueUsages = usages.distinctBy { it.bookId to (it.localDate to it.generationKey) }
        require(uniqueUsages.all { it.bookId == uniqueUsages.first().bookId && it.localDate == uniqueUsages.first().localDate })
        val first = uniqueUsages.first()
        val newReservations = uniqueUsages.count {
            hasImageReservation(first.bookId, first.localDate, it.generationKey) == 0
        }
        if (generatedToday(first.bookId, first.localDate) + newReservations > dailyLimit) return false
        uniqueUsages.forEach { insertImageUsage(it) }
        return true
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImageUsage(usage: IllustrationAutomationImageUsageEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTask(task: IllustrationAutomationTaskEntity): Long

    @Upsert
    suspend fun saveTask(task: IllustrationAutomationTaskEntity)

    @Query("UPDATE illustration_automation_tasks SET status = 'CANCELLED', error = :reason, updatedAt = :now WHERE bookId = :bookId AND status = 'QUEUED'")
    suspend fun cancelQueued(bookId: Long, reason: String, now: Long): Int

    @Query("UPDATE illustration_automation_tasks SET status = 'CANCELLED', error = '用户已取消', updatedAt = :now WHERE id = :id AND status IN ('QUEUED','PLANNED','WAITING_FOR_READER','PAUSED')")
    suspend fun cancelTask(id: String, now: Long): Int
}
