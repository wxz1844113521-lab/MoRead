package com.mozhi.reader.core.database

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WorkbenchSummaryQueryTest {
    @Test fun summaryReadsActiveBatchesAndRetainsOnlyTheOpenedHistoricalBatch() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        try {
            val book = database.bookDao().insertBook(BookEntity(title = "fixture", author = "", coverPath = null,
                epubPath = "", sourceType = BookSourceType.TXT, importedAt = 1, totalChapters = 1))
            val otherBook = database.bookDao().insertBook(BookEntity(title = "other", author = "", coverPath = null,
                epubPath = "", sourceType = BookSourceType.TXT, importedAt = 1, totalChapters = 1))
            val dao = database.novelWorkbenchDao()
            fun task(id: String, batch: String, status: String, bookId: Long = book) = NovelWorkbenchTaskEntity(
                id, bookId, 0, "BACKGROUND", "scene", "scene", sourceRevision = "r", status = status,
                batchId = batch, createdAt = 1, updatedAt = 1)
            val active = task("running", "active", "RUNNING")
            dao.saveTask(active)
            dao.saveTask(task("done-slot", "active", "DONE"))
            repeat(60) { dao.saveTask(task("history-$it", "history-$it", "DONE")) }
            dao.saveTask(task("history-sibling", "history-2", "DISMISSED"))
            dao.saveTask(task("other", "active", "RUNNING", otherBook))
            assertEquals(setOf("running", "done-slot"), dao.observeSummaryTasks(book, null).first().map { it.id }.toSet())
            assertEquals(setOf("running", "done-slot", "history-2", "history-sibling"),
                dao.observeSummaryTasks(book, "history-2").first().map { it.id }.toSet())
            dao.saveTask(active.copy(status = "DONE"))
            assertTrue(dao.observeSummaryTasks(book, null).first().isEmpty())
            assertEquals(setOf("running", "done-slot"), dao.observeSummaryTasks(book, active.id).first().map { it.id }.toSet())
            assertEquals(30, dao.observeHistory(book, 30, 0).first().size)
        } finally { database.close() }
    }
}
