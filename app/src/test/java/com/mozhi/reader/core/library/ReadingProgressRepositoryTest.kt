package com.mozhi.reader.core.library

import android.app.Application
import androidx.room.Room
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReadingProgressRepositoryTest {
    private lateinit var db: MoReadDatabase
    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MoReadDatabase::class.java).build()
        db.bookDao().insertBook(BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 40,
            lastReadChapterIndex = 29, lastReadCharOffset = 300, maxReachedChapterIndex = 31, maxReachedCharOffset = 500))
        Unit
    }
    @After fun close() { db.close() }
    @Test fun vnChapterTwelveNeverMovesSharedChapterThirtyWatermarkOrFinishedFlag() = runBlocking {
        val repository = ReadingProgressRepository(db)
        val ordinary = db.bookDao().getBook(1)!!
        val vn = repository.begin(1, ReadingProgressType.VisualNovel)
        assertTrue(repository.saveVn(repository.event(vn), VnReadingProgressEntity(1, 11, 80, "anchor", "r1", 7, 1)))
        assertEquals(ordinary, db.bookDao().getBook(1))
        val theater = repository.begin(1, ReadingProgressType.Shared)
        repository.saveShared(repository.event(theater), "shared", 29, 340)
        assertEquals(11, repository.vn(1)!!.chapterIndex)
        assertEquals(29, db.bookDao().getBook(1)!!.lastReadChapterIndex)
        assertEquals(31, db.bookDao().getBook(1)!!.maxReachedChapterIndex)
        assertEquals(11, ReadingProgressRepository(db).vn(1)!!.chapterIndex)
    }
    @Test fun laterBacktrackingWinsAndLatePageEventsAreRejectedAcrossSessionHandover() = runBlocking {
        val repository = ReadingProgressRepository(db)
        val reader = repository.begin(1, ReadingProgressType.Shared)
        val old = repository.event(reader)
        val back = repository.event(reader)
        assertTrue(repository.saveShared(back, "back", 5, 20))
        assertFalse(repository.saveShared(old, "late", 30, 900))
        val delayed = repository.event(reader)
        val theater = repository.begin(1, ReadingProgressType.Shared)
        assertTrue(repository.saveShared(repository.event(theater), "theater", 8, 40))
        assertFalse(repository.saveShared(delayed, "old-page", 5, 20))
        assertEquals(8, db.bookDao().getBook(1)!!.lastReadChapterIndex)
        assertEquals(31, db.bookDao().getBook(1)!!.maxReachedChapterIndex)
    }
    @Test fun independentVnSessionDoesNotSupersedeSharedAndOldVnCannotOverwriteNewVn() = runBlocking {
        val repository = ReadingProgressRepository(db)
        val reader = repository.begin(1, ReadingProgressType.Shared)
        val vn = repository.begin(1, ReadingProgressType.VisualNovel)
        val stale = repository.event(vn)
        val next = repository.begin(1, ReadingProgressType.VisualNovel)
        repository.saveVn(repository.event(next), VnReadingProgressEntity(1, 4, 88, "", "r2", 5, 2))
        assertFalse(repository.saveVn(stale, VnReadingProgressEntity(1, 1, 0, "", "r1", 0, 1)))
        assertTrue(repository.saveShared(repository.event(reader), "reader", 29, 321))
        assertEquals(4, repository.vn(1)!!.chapterIndex)
    }
}
