package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.mozhi.reader.core.database.entity.IllustrationUseEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface IllustrationDao {
    @Query("SELECT * FROM illustration_uses WHERE bookId = :bookId")
    fun observeUses(bookId: Long): Flow<List<com.mozhi.reader.core.database.entity.IllustrationUseEntity>>
    @Query("SELECT * FROM illustration_uses WHERE illustrationId = :imageId AND current = 1")
    suspend fun currentUses(imageId: Long): List<com.mozhi.reader.core.database.entity.IllustrationUseEntity>
    @Query("SELECT COUNT(*) FROM illustration_uses WHERE illustrationId = :imageId")
    suspend fun countUses(imageId: Long): Int
    @Upsert suspend fun saveUse(use: IllustrationUseEntity)
    @Query("UPDATE illustration_uses SET current = 0 WHERE illustrationId = :id AND bookId = :bookId AND chapterIndex = :chapter AND charOffset = :offset AND current = 1 AND purpose IN ('INLINE','CG')")
    suspend fun retireOccurrence(id: Long, bookId: Long, chapter: Int, offset: Int): Int

    @Query("UPDATE illustrations SET chapterIndex = NULL, charOffset = NULL WHERE id = :id AND bookId = :bookId AND chapterIndex = :chapter AND charOffset IS :offset AND NOT EXISTS (SELECT 1 FROM illustration_uses WHERE illustrationId = :id)")
    suspend fun detachLegacy(id: Long, bookId: Long, chapter: Int, offset: Int?): Int

    @Transaction suspend fun detachFromReader(image: IllustrationEntity) {
        val chapter = requireNotNull(image.chapterIndex)
        // Retain history: deleting the last use would enable the legacy anchor fallback.
        if (image.charOffset != null && retireOccurrence(image.id, image.bookId, chapter, image.charOffset) > 0) return
        check(detachLegacy(image.id, image.bookId, chapter, image.charOffset) == 1)
    }

    @Transaction suspend fun replaceInReader(previous: IllustrationEntity, replacement: IllustrationEntity): Long {
        require(previous.bookId == replacement.bookId)
        val chapter = requireNotNull(previous.chapterIndex)
        val offset = requireNotNull(previous.charOffset)
        val time = System.currentTimeMillis()
        val use = currentUses(previous.id).firstOrNull {
            it.chapterIndex == chapter && it.charOffset == offset && it.purpose in setOf("INLINE", "CG")
        }
        if (use != null) {
            saveUse(use.copy(current = false, updatedAt = time))
        } else {
            // Preserve the replaced illustration's chapterIndex & history link instead of wiping chapterIndex to NULL.
            saveUse(
                IllustrationUseEntity(
                    bookId = previous.bookId,
                    useKey = "inline:${previous.id}",
                    illustrationId = previous.id,
                    chapterIndex = chapter,
                    charOffset = offset,
                    anchorJson = previous.textAnchorJson,
                    purpose = "INLINE",
                    characterKey = "",
                    current = false,
                    updatedAt = time
                )
            )
        }
        val id = insert(replacement.copy(chapterIndex = chapter, charOffset = offset,
            textAnchorJson = previous.textAnchorJson, sourceText = previous.sourceText))
        val targetUseKey = use?.useKey ?: "inline:${previous.id}"
        saveUse(
            IllustrationUseEntity(
                bookId = previous.bookId,
                useKey = targetUseKey,
                illustrationId = id,
                chapterIndex = chapter,
                charOffset = offset,
                anchorJson = previous.textAnchorJson,
                purpose = use?.purpose ?: "INLINE",
                characterKey = use?.characterKey.orEmpty(),
                current = true,
                updatedAt = time
            )
        )
        return id
    }

    @Transaction suspend fun switchReaderReference(previous: IllustrationEntity, targetId: Long): IllustrationEntity {
        val source = get(previous.id) ?: error("原正式资产不存在。")
        val target = get(targetId) ?: error("历史正式资产不存在。")
        require(source.bookId == previous.bookId && target.bookId == previous.bookId)
        require(source.imagePath == previous.imagePath && source.recipeJson == previous.recipeJson)
        val chapter = requireNotNull(previous.chapterIndex)
        val offset = requireNotNull(previous.charOffset)
        val matchingUses = currentUses(source.id).filter {
            it.bookId == previous.bookId && it.chapterIndex == chapter && it.charOffset == offset &&
                it.anchorJson == previous.textAnchorJson && it.purpose in setOf("INLINE", "CG")
        }
        require(matchingUses.size <= 1) { "正文位置有多个引用，请先核对当前插图。" }
        val time = System.currentTimeMillis()
        val use = matchingUses.singleOrNull() ?: run {
            require(countUses(source.id) == 0 && source.chapterIndex == chapter && source.charOffset == offset &&
                source.textAnchorJson == previous.textAnchorJson) { "正文引用已变化，请重新核对。" }
            IllustrationUseEntity(previous.bookId, "inline:${source.id}", source.id, chapter, offset,
                previous.textAnchorJson, "INLINE", "", updatedAt = time)
        }
        if (source.id != targetId && countUses(targetId) == 0 && target.chapterIndex != null &&
            target.charOffset != null && (target.textAnchorJson.isNotBlank() || target.sourceText.isNotBlank())) {
            saveUse(IllustrationUseEntity(target.bookId, "inline:$targetId", targetId, target.chapterIndex,
                target.charOffset, target.textAnchorJson, "INLINE", "",
                current = target.chapterIndex != chapter || target.charOffset != offset, updatedAt = time))
        }
        if (source.id != targetId) saveUse(use.copy(current = false, updatedAt = time))
        saveUse(use.copy(illustrationId = targetId, current = true, updatedAt = time))
        return target.copy(chapterIndex = chapter, charOffset = offset,
            textAnchorJson = previous.textAnchorJson, sourceText = previous.sourceText)
    }

    @Query("DELETE FROM illustration_uses WHERE illustrationId = :imageId")
    suspend fun removeUses(imageId: Long)
    @Query("SELECT * FROM illustrations WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeForBook(bookId: Long): Flow<List<IllustrationEntity>>

    @Query("SELECT * FROM illustrations WHERE id = :id")
    suspend fun get(id: Long): IllustrationEntity?

    @Query("SELECT * FROM illustration_uses WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND charOffset = :charOffset AND anchorJson = :anchorJson")
    suspend fun usesForReaderAnchor(
        bookId: Long,
        chapterIndex: Int,
        charOffset: Int,
        anchorJson: String
    ): List<IllustrationUseEntity>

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
