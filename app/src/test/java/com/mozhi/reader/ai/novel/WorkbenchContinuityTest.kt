package com.mozhi.reader.ai.novel

import android.app.Application
import androidx.room.Room
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.core.speech.*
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
class WorkbenchContinuityTest {
    private lateinit var db: MoReadDatabase
    private lateinit var repository: NovelWorkbenchRepository
    private val library = mockk<LibraryRepository>()
    private val director = mockk<NovelMarkDirector>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val audiobook = mockk<AudiobookRepository>()
    private val media = mockk<AiMediaGenerationService>()
    private val settings = mockk<ImageApiSettingsStore>()
    private val channels = mockk<ImageGenerationChannelResolver>()
    private val tts = mockk<TtsSettingsStore>(relaxed = true)
    private val app get() = RuntimeEnvironment.getApplication()
    private val book = BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 2)
    private val chapters = (0..1).map { ChapterEntity(bookId = 1, chapterIndex = it, title = "Chapter ${it + 1}", href = "", charCount = 12) }
    private val emptyMarks = NovelMarkResult(emptyMap(), emptyList(), emptyList(), null)

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(app, MoReadDatabase::class.java).build()
        db.bookDao().insertBook(book)
        coEvery { library.getBook(1) } returns book
        coEvery { library.getChapters(1) } returns chapters
        coEvery { library.readChapterText(1, any()) } returns "readable text"
        coEvery { library.bookTextRevision(1) } returns "rev"
        coEvery { consistency.style(1) } returns StyleSpec()
        coEvery { consistency.looks(1) } returns emptyList()
        coEvery { tts.current() } returns TtsSettings()
        mockkObject(NovelWorkbenchWorker.Companion)
        every { NovelWorkbenchWorker.enqueue(any(), any()) } just Runs
        repository = NovelWorkbenchRepository(app, db, library, director,
            IllustrationRepository(app, db.illustrationDao(), mockk<ReaderSettingsRepository>(relaxed = true)),
            consistency, audiobook, media, settings, channels, tts)
    }

    @After fun teardown() { db.close(); unmockkObject(NovelWorkbenchWorker.Companion) }

    private fun markTask() = NovelWorkbenchTaskEntity("mark", 1, 0, "MARK", "0", "Chapter 1",
        sourceRevision = "rev", status = "REVIEW", candidateJson = NovelMarksCodec.encode(NovelMarkResult(
            emptyMap(), emptyList(), listOf(NovelCastMark("Hero", "", "girl", "long hair", "blue coat", "brave", "", "")), null)),
        createdAt = 1, updatedAt = 1)

    @Test fun reviewedAdoptionPreservesUnacceptedAndLockedAppearanceAndAddsChapterLookVersion() = runBlocking {
        val person = NovelWorkbenchCharacterEntity(1, "Hero", "Hero", description = "old profile", appearance = "black hair",
            sinceChapter = 0, confirmed = true, appearanceLocked = true, updatedAt = 1)
        db.novelWorkbenchDao().saveCharacter(person)
        db.novelWorkbenchDao().saveTask(markTask())
        repository.adoptReviewedChapter(ChapterReviewDecision(markTask(), listOf(ChapterCharacterChange("Hero", false, false, person))))
        assertEquals("old profile", db.novelWorkbenchDao().characters(1).single().description)
        assertEquals("black hair", db.novelWorkbenchDao().characters(1).single().appearance)
        coVerify(exactly = 0) { consistency.saveLook(any(), any()) }

        val fresh = markTask().copy(id = "mark-accepted", updatedAt = 2)
        db.novelWorkbenchDao().saveTask(fresh)
        val latest = db.novelWorkbenchDao().characters(1).single()
        repository.adoptReviewedChapter(ChapterReviewDecision(fresh, listOf(ChapterCharacterChange("Hero", true, true, latest))))
        assertEquals("black hair", db.novelWorkbenchDao().characters(1).single().appearance)
        coVerify(exactly = 0) { consistency.saveLook(any(), any()) }
    }

    @Test fun activeAdoptedAppearanceCreatesAChapterScopedLookWithoutDeletingOlderPortraits() = runBlocking {
        val person = NovelWorkbenchCharacterEntity(1, "Hero", "Hero", description = "old profile", appearance = "black hair",
            sinceChapter = 0, confirmed = true, updatedAt = 1)
        db.novelWorkbenchDao().saveCharacter(person)
        db.novelWorkbenchDao().saveTask(markTask())
        coEvery { consistency.looks(1) } returns emptyList()
        coEvery { consistency.saveLook(1, any()) } just Runs
        repository.adoptReviewedChapter(ChapterReviewDecision(markTask(), listOf(ChapterCharacterChange("Hero", true, true, person))))
        coVerify { consistency.saveLook(1, match { it.characterKey == "Hero" && it.sinceChapter == 0 && it.natural == "long hair, blue coat" }) }
        assertEquals("brave", db.novelWorkbenchDao().characters(1).single().description)
    }

    @Test fun linkImageAtReplacesOneCgSlotAndKeepsPriorImageAsHistory() = runBlocking {
        val first = db.illustrationDao().insert(IllustrationEntity(bookId = 1, prompt = "first", imagePath = "cg-1.png", createdAt = 1))
        val second = db.illustrationDao().insert(IllustrationEntity(bookId = 1, prompt = "second", imagePath = "cg-2.png", createdAt = 2))
        db.novelStageDao().saveMark(ChapterStageMarkEntity(1, 0, "rev", "DONE", marksJson = NovelMarksCodec.encode(emptyMarks), updatedAt = 1))
        repository.linkImageAt(first, 0, 4, "CG")
        repository.linkImageAt(second, 0, 8, "CG")
        val uses = db.workbenchRefinementDao().uses(1)
        assertEquals(1, uses.count { it.current && it.useKey == "CG:0" })
        assertFalse(uses.single { it.illustrationId == first }.current)
        assertTrue(uses.single { it.illustrationId == second }.current)
        assertEquals(second, db.novelStageDao().getMark(1, 0)!!.cgIllustrationId)
        repository.backfillUses(1)
        assertEquals(2, db.workbenchRefinementDao().uses(1).size)
    }

    @Test fun activePlanningEnqueuesButNeverUnpausesAnExplicitlyPausedQueue() = runBlocking {
        repository.planChapterBatch(1, 0, 0, readBounded = false)
        io.mockk.verify(exactly = 1) { NovelWorkbenchWorker.enqueue(app, 1) }
        repository.pause(1)
        repository.planChapterBatch(1, 1, 1, readBounded = false)
        io.mockk.verify(exactly = 1) { NovelWorkbenchWorker.enqueue(app, 1) }
        assertEquals("PAUSED", db.novelWorkbenchDao().tasks(1).single { it.chapterIndex == 1 }.status)
    }
}
