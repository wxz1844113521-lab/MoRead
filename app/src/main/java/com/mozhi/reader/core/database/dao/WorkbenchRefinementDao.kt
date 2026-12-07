package com.mozhi.reader.core.database.dao

import androidx.room.*
import com.mozhi.reader.core.database.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkbenchRefinementDao {
    @Query("SELECT * FROM vn_reading_progress WHERE bookId = :bookId")
    suspend fun vnProgress(bookId: Long): VnReadingProgressEntity?
    @Upsert suspend fun saveVn(progress: VnReadingProgressEntity)
    @Query("SELECT * FROM illustration_uses WHERE bookId = :bookId ORDER BY chapterIndex, charOffset, updatedAt")
    fun observeUses(bookId: Long): Flow<List<IllustrationUseEntity>>
    @Query("SELECT * FROM illustration_uses WHERE bookId = :bookId")
    suspend fun uses(bookId: Long): List<IllustrationUseEntity>
    @Upsert suspend fun saveUse(use: IllustrationUseEntity)
    @Query("UPDATE illustration_uses SET current = 0 WHERE bookId = :bookId AND useKey = :useKey")
    suspend fun retireUse(bookId: Long, useKey: String)
    @Query("DELETE FROM illustration_uses WHERE bookId = :bookId AND useKey = :useKey AND illustrationId = :imageId")
    suspend fun unlink(bookId: Long, useKey: String, imageId: Long)
    @Query("SELECT * FROM generation_preferences WHERE bookId = :bookId AND assetType = :type")
    suspend fun preference(bookId: Long, type: String): GenerationPreferenceEntity?
    @Upsert suspend fun savePreference(preference: GenerationPreferenceEntity)
    @Query("SELECT paused FROM workbench_execution WHERE bookId = :bookId")
    suspend fun paused(bookId: Long): Boolean?
    @Upsert suspend fun saveExecution(execution: WorkbenchExecutionEntity)
}
