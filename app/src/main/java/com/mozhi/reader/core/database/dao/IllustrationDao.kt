package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.mozhi.reader.core.database.entity.IllustrationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface IllustrationDao {
    @Query("SELECT * FROM illustration_uses WHERE bookId = :bookId")
    fun observeUses(bookId: Long): Flow<List<com.mozhi.reader.core.database.entity.IllustrationUseEntity>>
    @Query("SELECT * FROM illustration_uses WHERE illustrationId = :imageId AND current = 1")
    suspend fun currentUses(imageId: Long): List<com.mozhi.reader.core.database.entity.IllustrationUseEntity>
    @Query("DELETE FROM illustration_uses WHERE illustrationId = :imageId")
    suspend fun removeUses(imageId: Long)
    @Query("SELECT * FROM illustrations WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeForBook(bookId: Long): Flow<List<IllustrationEntity>>

    @Query("SELECT * FROM illustrations WHERE id = :id")
    suspend fun get(id: Long): IllustrationEntity?

    @Query("SELECT * FROM illustrations WHERE bookId = :bookId")
    suspend fun getForBook(bookId: Long): List<IllustrationEntity>

    @Insert
    suspend fun insert(illustration: IllustrationEntity): Long

    @Query("DELETE FROM illustrations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM stage_art_assets WHERE illustrationId = :id")
    suspend fun removeStageAssets(id: Long)
    @Query("UPDATE chapter_stage_marks SET cgIllustrationId = NULL WHERE cgIllustrationId = :id")
    suspend fun removeCgPointers(id: Long)
    @Transaction suspend fun deleteWithUses(id: Long) {
        removeStageAssets(id)
        removeCgPointers(id)
        removeUses(id)
        delete(id)
    }

    @Query("UPDATE illustrations SET displayName = :name WHERE id = :id AND bookId = :bookId")
    suspend fun rename(id: Long, bookId: Long, name: String)

    @Query("UPDATE illustrations SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)
}
