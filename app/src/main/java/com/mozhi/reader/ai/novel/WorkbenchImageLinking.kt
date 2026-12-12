package com.mozhi.reader.ai.novel

import androidx.room.withTransaction
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.IllustrationUseEntity
import com.mozhi.reader.core.library.LibraryRepository

/** Adds a use at the selected location; replacement retires that location, not other chapters. */
internal suspend fun linkWorkbenchImageAt(
    database: MoReadDatabase, library: LibraryRepository, imageId: Long, chapter: Int?, offset: Int, purpose: String
) {
    val image = database.illustrationDao().get(imageId) ?: return
    require(library.getBook(image.bookId)?.removedAt == 0L)
    require(purpose in setOf("INLINE", "CG") && chapter != null)
    val chapterEntity = library.getChapters(image.bookId).firstOrNull { it.chapterIndex == chapter }
    require(chapterEntity != null)
    val safeOffset = offset.coerceIn(0, library.readChapterText(image.bookId, chapterEntity).length)
    database.withTransaction {
        val currentMark = database.novelStageDao().getMark(image.bookId, chapter)
        val existing = database.workbenchRefinementDao().uses(image.bookId)
        val stageUse = existing.firstOrNull { it.illustrationId == image.id && it.current &&
            it.purpose in setOf("SPRITE", "SPRITE_OUTFIT", "BACKGROUND") }
        val actualPurpose = stageUse?.purpose ?: purpose
        require(actualPurpose != "CG" || currentMark?.status == "DONE")
        val key = stageUse?.useKey?.substringBefore(":chapter:")?.let { "$it:chapter:$chapter" }
            ?: if (purpose == "CG") "CG:$chapter" else "INLINE:$chapter:$safeOffset"
        database.workbenchRefinementDao().retireUse(image.bookId, key)
        database.workbenchRefinementDao().saveUse(IllustrationUseEntity(image.bookId, key, imageId, chapter, safeOffset,
            "", actualPurpose, stageUse?.characterKey.orEmpty(), true, System.currentTimeMillis()))
        if (actualPurpose == "CG") database.novelStageDao().saveMark(currentMark!!.copy(
            cgIllustrationId = imageId, updatedAt = System.currentTimeMillis()))
    }
}
