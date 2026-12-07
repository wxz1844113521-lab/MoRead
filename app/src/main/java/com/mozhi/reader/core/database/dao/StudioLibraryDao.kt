package com.mozhi.reader.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.mozhi.reader.core.database.entity.StudioLexiconEntryEntity
import com.mozhi.reader.core.database.entity.StudioLexiconPackEntity
import com.mozhi.reader.core.database.entity.StudioMacroRuleEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.database.entity.StudioPromptChannelEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudioLibraryDao {
    @Query(
        "SELECT * FROM studio_materials WHERE bookId IS NULL OR bookId = :bookId " +
            "ORDER BY favorite DESC, useCount DESC, updatedAt DESC"
    )
    fun observeMaterials(bookId: Long): Flow<List<StudioMaterialEntity>>

    @Query("SELECT * FROM studio_materials ORDER BY createdAt")
    suspend fun allMaterials(): List<StudioMaterialEntity>

    @Query("SELECT * FROM studio_materials WHERE id = :id")
    suspend fun getMaterial(id: String): StudioMaterialEntity?

    @Upsert
    suspend fun saveMaterial(material: StudioMaterialEntity)

    @Query("UPDATE studio_materials SET useCount = useCount + 1, updatedAt = :now WHERE id = :id")
    suspend fun touchMaterial(id: String, now: Long)

    @Query("DELETE FROM studio_materials WHERE id = :id")
    suspend fun deleteMaterial(id: String)

    @Query("SELECT referenceIds FROM studio_materials WHERE instr(referenceIds, :quotedId) > 0")
    suspend fun materialsReferencing(quotedId: String): List<String>

    @Query("SELECT * FROM studio_lexicon_packs ORDER BY createdAt DESC")
    fun observeLexiconPacks(): Flow<List<StudioLexiconPackEntity>>

    @Query("SELECT * FROM studio_lexicon_packs ORDER BY createdAt DESC")
    suspend fun listLexiconPacks(): List<StudioLexiconPackEntity>

    @Query("SELECT * FROM studio_lexicon_packs WHERE id = :id")
    suspend fun getLexiconPack(id: String): StudioLexiconPackEntity?

    @Query(
        "SELECT * FROM studio_lexicon_entries WHERE packId = :packId " +
            "AND (tag LIKE :prefix OR label LIKE :prefix OR aliases LIKE :prefix) " +
            "ORDER BY weight DESC, length(tag), tag LIMIT :limit"
    )
    suspend fun searchEntriesInPack(packId: String, prefix: String, limit: Int): List<StudioLexiconEntryEntity>

    @Query(
        "SELECT e.* FROM studio_lexicon_entries e " +
            "INNER JOIN studio_lexicon_packs p ON p.id = e.packId " +
            "WHERE p.enabled = 1 AND (e.tag LIKE :prefix OR e.label LIKE :prefix OR e.aliases LIKE :prefix) " +
            "ORDER BY e.weight DESC, length(e.tag), e.tag LIMIT :limit"
    )
    suspend fun suggestEnabledEntries(prefix: String, limit: Int): List<StudioLexiconEntryEntity>

    @Query("SELECT COUNT(*) FROM studio_lexicon_entries WHERE packId = :packId")
    suspend fun countEntries(packId: String): Int

    @Upsert
    suspend fun saveLexiconPack(pack: StudioLexiconPackEntity)

    @Query("UPDATE studio_lexicon_packs SET enabled = :enabled, updatedAt = :now WHERE id = :id")
    suspend fun setLexiconPackEnabled(id: String, enabled: Boolean, now: Long)

    @Query("DELETE FROM studio_lexicon_packs WHERE id = :id")
    suspend fun deleteLexiconPack(id: String)

    @Query("DELETE FROM studio_lexicon_entries WHERE packId = :packId")
    suspend fun clearEntries(packId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<StudioLexiconEntryEntity>)

    @Query("SELECT * FROM studio_lexicon_entries WHERE packId = :packId AND tag = :tag LIMIT 1")
    suspend fun findEntry(packId: String, tag: String): StudioLexiconEntryEntity?

    @Query("SELECT * FROM studio_lexicon_entries WHERE packId = :packId ORDER BY weight DESC, tag LIMIT :limit")
    suspend fun listEntries(packId: String, limit: Int): List<StudioLexiconEntryEntity>

    @Query("SELECT * FROM studio_lexicon_entries WHERE packId = :packId ORDER BY weight DESC, tag")
    suspend fun allEntries(packId: String): List<StudioLexiconEntryEntity>

    @Query("UPDATE studio_lexicon_entries SET tag = :tag, label = :label, aliases = :aliases, weight = :weight WHERE id = :id")
    suspend fun updateEntry(id: Long, tag: String, label: String, aliases: String, weight: Int)

    @Query("DELETE FROM studio_lexicon_entries WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Query("SELECT * FROM studio_macro_rules ORDER BY kind, sortOrder, name")
    fun observeMacroRules(): Flow<List<StudioMacroRuleEntity>>

    @Query("SELECT * FROM studio_macro_rules WHERE kind = :kind ORDER BY sortOrder, name")
    suspend fun listMacroRules(kind: String): List<StudioMacroRuleEntity>

    @Query("SELECT * FROM studio_macro_rules")
    suspend fun allMacroRules(): List<StudioMacroRuleEntity>

    @Upsert
    suspend fun saveMacroRule(rule: StudioMacroRuleEntity)

    @Query("DELETE FROM studio_macro_rules WHERE id = :id")
    suspend fun deleteMacroRule(id: String)

    @Query("DELETE FROM studio_macro_rules")
    suspend fun clearMacroRules()

    @Query("SELECT * FROM studio_prompt_channels ORDER BY kind, sortOrder, name")
    fun observePromptChannels(): Flow<List<StudioPromptChannelEntity>>

    @Query("SELECT * FROM studio_prompt_channels ORDER BY kind, sortOrder, name")
    suspend fun listPromptChannels(): List<StudioPromptChannelEntity>

    @Upsert
    suspend fun savePromptChannel(channel: StudioPromptChannelEntity)

    @Query("DELETE FROM studio_prompt_channels WHERE id = :id")
    suspend fun deletePromptChannel(id: String)

    @Query("DELETE FROM studio_prompt_channels")
    suspend fun clearPromptChannels()
}
