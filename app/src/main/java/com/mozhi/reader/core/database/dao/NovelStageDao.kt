package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NovelStageDao {
    @Query("SELECT * FROM chapter_stage_marks WHERE bookId = :bookId ORDER BY chapterIndex")
    fun observeMarks(bookId: Long): Flow<List<ChapterStageMarkEntity>>

    @Query("SELECT * FROM chapter_stage_marks WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun getMark(bookId: Long, chapterIndex: Int): ChapterStageMarkEntity?

    @Query("SELECT * FROM chapter_stage_marks WHERE bookId = :bookId AND chapterIndex < :beforeChapter AND status = 'DONE' ORDER BY chapterIndex")
    suspend fun getMarksBefore(bookId: Long, beforeChapter: Int): List<ChapterStageMarkEntity>

    @Upsert
    suspend fun saveMark(entry: ChapterStageMarkEntity)

    @Query("DELETE FROM chapter_stage_marks WHERE bookId = :bookId")
    suspend fun deleteMarks(bookId: Long)

    @Query("SELECT * FROM stage_art_assets WHERE bookId = :bookId ORDER BY createdAt")
    suspend fun getAssets(bookId: Long): List<StageArtAssetEntity>

    @Query("SELECT * FROM stage_art_assets WHERE bookId = :bookId ORDER BY createdAt")
    fun observeAssets(bookId: Long): Flow<List<StageArtAssetEntity>>

    @Query("SELECT * FROM stage_art_assets WHERE bookId = :bookId AND kind = :kind AND name = :name")
    suspend fun getAsset(bookId: Long, kind: String, name: String): StageArtAssetEntity?

    @Upsert
    suspend fun saveAsset(entry: StageArtAssetEntity)

    @Query("DELETE FROM stage_art_assets WHERE bookId = :bookId AND kind = :kind AND name = :name")
    suspend fun deleteAsset(bookId: Long, kind: String, name: String)

    @Query("DELETE FROM stage_art_assets WHERE bookId = :bookId")
    suspend fun deleteAssets(bookId: Long)
}
