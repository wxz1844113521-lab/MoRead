package com.mozhi.reader.core.database

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.IllustrationUseEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationVersionSwitchTest {
    @Test fun switchingAnExistingVersionRetainsSharedUsesAndHistoricalAssets() = runBlocking {
        val db = database()
        try {
            val bookId = book(db)
            val dao = db.illustrationDao()
            val oldId = dao.insert(image(bookId, "old.png"))
            val currentId = dao.insert(image(bookId, "current.png"))
            val oldUse = use(bookId, "slot", oldId, 0, 20, false)
            val currentUse = use(bookId, "slot", currentId, 0, 20, true)
            val sharedUse = use(bookId, "shared", currentId, 1, 40, true)
            val oldOtherUse = use(bookId, "old-shared", oldId, 2, 60, true)
            listOf(oldUse, currentUse, sharedUse, oldOtherUse).forEach { dao.saveUse(it) }
            val current = dao.get(currentId)!!.copy(chapterIndex = 0, charOffset = 20, textAnchorJson = "anchor-0-20")

            val switched = dao.switchReaderReference(current, oldId)

            assertEquals(oldId, switched.id)
            assertEquals(0, switched.chapterIndex)
            assertEquals(20, switched.charOffset)
            assertEquals(2, dao.getForBook(bookId).size)
            assertEquals(listOf(sharedUse), dao.currentUses(currentId))
            assertEquals(setOf("slot", "old-shared"), dao.currentUses(oldId).map { it.useKey }.toSet())
            val uses = dao.observeUses(bookId).first()
            assertFalse(uses.first { it.illustrationId == currentId && it.useKey == "slot" }.current)

            dao.switchReaderReference(switched, currentId)
            assertEquals(setOf("slot", "shared"), dao.currentUses(currentId).map { it.useKey }.toSet())
            assertEquals(listOf(oldOtherUse), dao.currentUses(oldId))
            assertEquals(2, dao.getForBook(bookId).size)
        } finally { db.close() }
    }

    @Test fun firstLegacySwitchRecordsHistoryAndRejectsAStaleOccurrence() = runBlocking {
        val db = database()
        try {
            val bookId = book(db)
            val dao = db.illustrationDao()
            val previousId = dao.insert(image(bookId, "previous.png").copy(chapterIndex = 0,
                charOffset = 20, textAnchorJson = "anchor-0-20", sourceText = "selected passage"))
            val targetId = dao.insert(image(bookId, "target.png"))
            val previous = dao.get(previousId)!!

            val switched = dao.switchReaderReference(previous, targetId)

            assertEquals("selected passage", switched.sourceText)
            val history = dao.observeUses(bookId).first()
            assertEquals(2, history.size)
            assertFalse(history.single { it.illustrationId == previousId }.current)
            assertTrue(history.single { it.illustrationId == targetId }.current)
            assertTrue(runCatching { dao.switchReaderReference(previous, targetId) }.isFailure)
            assertEquals(2, dao.getForBook(bookId).size)
            assertEquals(1, dao.currentUses(targetId).size)
        } finally { db.close() }
    }

    @Test fun crossBookTargetIsRejectedWithoutChangingCurrentReference() = runBlocking {
        val db = database()
        try {
            val bookId = book(db)
            val otherId = book(db)
            val dao = db.illustrationDao()
            val currentId = dao.insert(image(bookId, "current.png").copy(chapterIndex = 0,
                charOffset = 20, textAnchorJson = "anchor-0-20"))
            val targetId = dao.insert(image(otherId, "other.png"))
            val current = dao.get(currentId)!!

            assertTrue(runCatching { dao.switchReaderReference(current, targetId) }.isFailure)

            assertTrue(dao.observeUses(bookId).first().isEmpty())
            assertEquals(current, dao.get(currentId))
        } finally { db.close() }
    }

    @Test fun attachingALegacyTargetPreservesItsExistingOccurrenceElsewhere() = runBlocking {
        val db = database()
        try {
            val bookId = book(db)
            val dao = db.illustrationDao()
            val currentId = dao.insert(image(bookId, "current.png").copy(chapterIndex = 0,
                charOffset = 20, textAnchorJson = "anchor-0-20"))
            val targetId = dao.insert(image(bookId, "old.png").copy(chapterIndex = 2,
                charOffset = 60, textAnchorJson = "anchor-2-60"))

            dao.switchReaderReference(dao.get(currentId)!!, targetId)

            assertEquals(setOf(0 to 20, 2 to 60), dao.currentUses(targetId).map {
                it.chapterIndex to it.charOffset
            }.toSet())
            assertTrue(dao.currentUses(currentId).isEmpty())
            assertEquals(2, dao.getForBook(bookId).size)
        } finally { db.close() }
    }

    private fun database() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),
        MoReadDatabase::class.java).build()

    private suspend fun book(db: MoReadDatabase) = db.bookDao().insertBook(BookEntity(
        title = "Test book", author = "", coverPath = null, epubPath = "", sourceType = BookSourceType.TXT,
        importedAt = 1, totalChapters = 3))

    private fun image(bookId: Long, path: String) = IllustrationEntity(bookId = bookId,
        imagePath = path, prompt = "", recipeJson = "{}", createdAt = 1)

    private fun use(bookId: Long, key: String, imageId: Long, chapter: Int, offset: Int, current: Boolean) =
        IllustrationUseEntity(bookId, key, imageId, chapter, offset, "anchor-$chapter-$offset", "INLINE", "",
            current = current, updatedAt = 1)
}
