package com.mozhi.reader.core.illustrationv2.host

import androidx.room.withTransaction
import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import com.mozhi.reader.core.characteranalysis.CharacterProfileGateway
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.CharacterCardStore
import com.mozhi.reader.core.library.LibraryRepository
import java.util.UUID

/** Bridges automatic character analysis to the existing workbench profiles and chapter text. */
class HostCharacterProfileGateway(
    private val library: LibraryRepository,
    private val database: MoReadDatabase,
    private val characterCards: CharacterCardStore? = null
) : CharacterProfileGateway {
    override suspend fun profiles(bookId: Long): List<CharacterProfile> =
        database.novelWorkbenchDao().characters(bookId).map {
            CharacterProfile(it.characterKey, it.name, it.description, it.appearance, it.appearanceLocked && it.confirmed)
        }

    override suspend fun chapter(bookId: Long, chapterIndex: Int): AnalysisChapter? {
        val chapter = library.getChapter(bookId, chapterIndex) ?: return null
        return AnalysisChapter(chapterIndex, chapter.title, library.readChapterTextStrict(bookId, chapter))
    }

    override suspend fun accept(bookId: Long, suggestion: CharacterSuggestion) {
        var acceptedAppearanceKey: String? = null
        database.withTransaction {
            val all = database.novelWorkbenchDao().characters(bookId)
            val existing = suggestion.characterKey?.let { key -> all.firstOrNull { it.characterKey == key } }
                ?: all.firstOrNull { it.name.trim() == suggestion.name.trim() }
            val now = System.currentTimeMillis()
            val updated = if (existing == null) {
                NovelWorkbenchCharacterEntity(
                    bookId = bookId,
                    characterKey = "auto-${UUID.randomUUID()}",
                    name = suggestion.name.trim(),
                    description = if (suggestion.field == SuggestionFields.DESCRIPTION) suggestion.newValue else "",
                    appearance = if (suggestion.field == SuggestionFields.APPEARANCE) suggestion.newValue else "",
                    sinceChapter = suggestion.sourceChapterStart.coerceAtLeast(0),
                    confirmed = true,
                    appearanceLocked = false,
                    updatedAt = now
                )
            } else when (suggestion.field) {
                SuggestionFields.APPEARANCE -> {
                    require(!(existing.appearanceLocked && existing.confirmed)) { "外貌已锁定，不能接受自动修改。" }
                    existing.copy(appearance = suggestion.newValue, confirmed = true, updatedAt = now)
                }
                else -> existing.copy(description = suggestion.newValue, updatedAt = now)
            }
            database.novelWorkbenchDao().saveCharacter(updated)
            if (suggestion.field == SuggestionFields.APPEARANCE) {
                acceptedAppearanceKey = updated.characterKey
            }
        }
        val key = acceptedAppearanceKey
        if (key != null && characterCards != null && suggestion.newValue.isNotBlank()) {
            characterCards.applyExtractedAppearance(bookId, key, suggestion.newValue)
        }
    }
}
