package com.mozhi.reader.ai.novel

import android.app.Application
import androidx.room.Room
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.core.speech.TtsSettingsStore
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WorkbenchPlanningTest {
    private lateinit var db: MoReadDatabase
    private lateinit var repository: NovelWorkbenchRepository
    private val library = mockk<LibraryRepository>()
    private val director = mockk<NovelMarkDirector>(relaxed = true)
    private val consistency = mockk<ImageConsistencyRepository>(relaxed = true)
    private val audiobook = mockk<AudiobookRepository>(relaxed = true)
    private val media = mockk<AiMediaGenerationService>(relaxed = true)
    private val settings = mockk<ImageApiSettingsStore>(relaxed = true)
    private val channels = mockk<ImageGenerationChannelResolver>(relaxed = true)
    private val tts = mockk<TtsSettingsStore>(relaxed = true)
    private val context get() = RuntimeEnvironment.getApplication()
    private val book = BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 3, maxReachedChapterIndex = 1, maxReachedCharOffset = 6)
    private val chapters = (0..2).map { ChapterEntity(bookId = 1, chapterIndex = it, title = "Chapter ${it + 1}", href = "", charCount = 12) }
    private val emptyMarks = NovelMarkResult(emptyMap(), emptyList(), emptyList(), null)

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MoReadDatabase::class.java).build()
        db.bookDao().insertBook(book)
        coEvery { library.getBook(1) } returns book
        coEvery { library.getChapters(1) } returns chapters
        coEvery { library.readChapterText(1, any()) } returns "readabletext"
        coEvery { library.bookTextRevision(1) } returns "revision"
        mockkObject(NovelWorkbenchWorker.Companion)
        every { NovelWorkbenchWorker.enqueue(any(), any()) } just Runs
        repository = NovelWorkbenchRepository(context, db, library, director,
            IllustrationRepository(context, db.illustrationDao(), mockk<ReaderSettingsRepository>(relaxed = true)),
            consistency, audiobook, media, settings, channels, tts)
    }
    @After fun teardown() { db.close(); unmockkObject(NovelWorkbenchWorker.Companion) }
    private fun task(id: String, status: String = "PENDING", chapter: Int = 1) =
        NovelWorkbenchTaskEntity(id, 1, chapter, "MARK", id, "scene", scopeEnd = 6, sourceRevision = "revision", status = status, createdAt = 1, updatedAt = 1)

    @Test fun planningClampsBoundaryAndDeduplicatesWithoutReadingUnreadChapters() = runBlocking {
        assertEquals(2, repository.planChapters(1, 0, 2, readBounded = true))
        assertEquals(listOf(12, 6), db.novelWorkbenchDao().tasks(1).sortedBy { it.chapterIndex }.map { it.scopeEnd })
        assertEquals(0, repository.planChapters(1, 0, 2, readBounded = true))
        coVerify(exactly = 0) { library.readChapterText(1, chapters[2]) }
        coVerify(exactly = 0) { director.analyzeChapter(any(), any(), any()) }
    }



}
