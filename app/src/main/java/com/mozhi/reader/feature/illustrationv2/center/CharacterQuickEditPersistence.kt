package com.mozhi.reader.feature.illustrationv2.center

import androidx.room.withTransaction
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.core.library.ImageConsistencyRepository
import java.util.UUID

/**
 * Persists [CharacterQuickEditDraft] changes (ZH appearance, EN Danbooru tags, and current outfit)
 * into Room character/look tables and [StoryLookStore] so storyboard & direct-gen pick them up at once.
 */
internal suspend fun persistCharacterQuickEdit(
    bookId: Long,
    chapterIndex: Int,
    draft: CharacterQuickEditDraft,
    workbench: NovelWorkbenchRepository,
    consistency: ImageConsistencyRepository,
    database: MoReadDatabase,
    storyLooks: StoryLookStore? = null
) {
    val cleanZh = draft.appearanceZh.trim()
    val cleanEn = draft.tagsEn.trim()
    val cleanOutfit = draft.outfit.trim()
    val effectiveAppearance = cleanZh.ifBlank { cleanEn }
    val now = System.currentTimeMillis()
    database.withTransaction {
        val existing = workbench.dao.characters(bookId).firstOrNull { it.characterKey == draft.characterKey }
        val person = (existing ?: NovelWorkbenchCharacterEntity(
            bookId = bookId,
            characterKey = draft.characterKey,
            name = draft.name.trim(),
            sinceChapter = chapterIndex.coerceAtLeast(0),
            updatedAt = now
        )).copy(
            name = draft.name.trim().ifBlank { existing?.name.orEmpty() },
            appearance = effectiveAppearance.ifBlank { existing?.appearance.orEmpty() },
            confirmed = true,
            appearanceLocked = draft.locked || effectiveAppearance.isNotBlank(),
            updatedAt = now
        )
        workbench.dao.saveCharacter(person)

        val looks = consistency.looks(bookId).filter { it.characterKey == draft.characterKey }
        val existingAtChapter = looks.firstOrNull { it.sinceChapter == chapterIndex && it.source == "manual" }
        val latestManual = looks.filter { it.sinceChapter <= chapterIndex && it.source == "manual" }
            .maxByOrNull { it.sinceChapter }
        val targetLook = existingAtChapter ?: latestManual ?: LookSpec(
            id = UUID.randomUUID().toString(),
            characterKey = draft.characterKey,
            name = person.name,
            sinceChapter = chapterIndex.coerceAtLeast(0),
            source = "manual"
        )
        consistency.saveLook(
            bookId,
            targetLook.copy(
                name = person.name,
                natural = cleanZh,
                tags = cleanEn,
                source = "manual"
            )
        )
    }
    if (storyLooks != null) {
        val outfitTags = cleanOutfit.split(',', '，', ';', '；')
            .map(String::trim)
            .filter(String::isNotBlank)
            .map { StoryLookTag(en = it, zh = it, kind = StoryLookKind.OUTFIT) }
        storyLooks.savePatch(
            bookId,
            StoryLookPatch(
                characterKey = draft.characterKey,
                add = outfitTags,
                updatedChapter = chapterIndex.coerceAtLeast(0)
            )
        )
    }
}
