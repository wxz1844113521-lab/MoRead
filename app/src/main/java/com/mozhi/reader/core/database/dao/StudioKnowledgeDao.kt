package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mozhi.reader.core.database.entity.ChapterAnalysisEntity
import com.mozhi.reader.core.database.entity.CharacterProfileEntity
import com.mozhi.reader.core.database.entity.IllustrationCandidateEntity
import com.mozhi.reader.core.database.entity.ImagePromptEntity
import com.mozhi.reader.core.database.entity.SceneProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudioKnowledgeDao {
    @Query(
        "SELECT * FROM image_prompts WHERE bookId IS NULL OR bookId = :bookId " +
            "ORDER BY useCount DESC, updatedAt DESC"
    )
    fun observePrompts(bookId: Long): Flow<List<ImagePromptEntity>>

    @Query("SELECT * FROM image_prompts ORDER BY createdAt")
    suspend fun allPrompts(): List<ImagePromptEntity>

    @Query(
        "SELECT * FROM image_prompts WHERE (bookId IS NULL OR bookId = :bookId) " +
            "AND (title LIKE :query OR positive LIKE :query OR negative LIKE :query) " +
            "ORDER BY updatedAt DESC"
    )
    suspend fun searchPrompts(bookId: Long, query: String): List<ImagePromptEntity>

    @Query("SELECT * FROM image_prompts WHERE id = :id")
    suspend fun getPrompt(id: String): ImagePromptEntity?

    @Upsert
    suspend fun savePrompt(prompt: ImagePromptEntity)

    @Query("UPDATE image_prompts SET useCount = useCount + 1, updatedAt = :now WHERE id = :id")
    suspend fun touchPrompt(id: String, now: Long)

    @Query("DELETE FROM image_prompts WHERE id = :id")
    suspend fun deletePrompt(id: String)

    @Query("SELECT * FROM chapter_analyses WHERE bookId = :bookId ORDER BY chapterIndex")
    fun observeAnalyses(bookId: Long): Flow<List<ChapterAnalysisEntity>>

    @Query("SELECT * FROM chapter_analyses WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun getAnalysis(bookId: Long, chapterIndex: Int): ChapterAnalysisEntity?

    @Upsert
    suspend fun saveAnalysis(analysis: ChapterAnalysisEntity)

    @Query("DELETE FROM chapter_analyses WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun deleteAnalysis(bookId: Long, chapterIndex: Int)

    @Query(
        "SELECT * FROM illustration_candidates WHERE bookId = :bookId " +
            "ORDER BY chapterIndex, startCharOffset"
    )
    fun observeCandidates(bookId: Long): Flow<List<IllustrationCandidateEntity>>

    @Query(
        "SELECT * FROM illustration_candidates WHERE bookId = :bookId AND chapterIndex = :chapterIndex " +
            "ORDER BY startCharOffset"
    )
    suspend fun getChapterCandidates(bookId: Long, chapterIndex: Int): List<IllustrationCandidateEntity>

    @Query("SELECT * FROM illustration_candidates WHERE id = :id")
    suspend fun getCandidate(id: String): IllustrationCandidateEntity?

    @Upsert
    suspend fun saveCandidate(candidate: IllustrationCandidateEntity)

    @Query("UPDATE illustration_candidates SET status = :status, error = :error, updatedAt = :now WHERE id = :id")
    suspend fun setCandidateStatus(id: String, status: String, error: String, now: Long)

    @Query("UPDATE illustration_candidates SET status = 'DONE', illustrationId = :illustrationId, error = '', updatedAt = :now WHERE id = :id")
    suspend fun completeCandidate(id: String, illustrationId: Long, now: Long)

    @Query("DELETE FROM illustration_candidates WHERE id = :id")
    suspend fun deleteCandidate(id: String)

    @Query("DELETE FROM illustration_candidates WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND status = 'PENDING'")
    suspend fun clearPendingCandidates(bookId: Long, chapterIndex: Int)

    @Query("SELECT * FROM scene_profiles WHERE bookId = :bookId ORDER BY updatedAt DESC")
    fun observeScenes(bookId: Long): Flow<List<SceneProfileEntity>>

    @Query("SELECT * FROM scene_profiles WHERE bookId = :bookId AND name = :name LIMIT 1")
    suspend fun findScene(bookId: Long, name: String): SceneProfileEntity?

    @Query("SELECT * FROM scene_profiles WHERE bookId = :bookId AND id = :id")
    suspend fun getScene(bookId: Long, id: String): SceneProfileEntity?

    @Upsert
    suspend fun saveScene(scene: SceneProfileEntity)

    @Query("DELETE FROM scene_profiles WHERE id = :id")
    suspend fun deleteScene(id: String)

    @Query("SELECT * FROM character_profiles WHERE bookId = :bookId ORDER BY displayName")
    fun observeCharacters(bookId: Long): Flow<List<CharacterProfileEntity>>

    @Query("SELECT * FROM character_profiles WHERE bookId = :bookId AND characterKey = :key")
    suspend fun getCharacter(bookId: Long, key: String): CharacterProfileEntity?

    @Upsert
    suspend fun saveCharacter(character: CharacterProfileEntity)

    @Query("UPDATE character_profiles SET mergedInto = :target, updatedAt = :now WHERE bookId = :bookId AND characterKey = :key")
    suspend fun markCharacterMerged(bookId: Long, key: String, target: String, now: Long)

    @Query("DELETE FROM character_profiles WHERE id = :id")
    suspend fun deleteCharacter(id: String)
}
