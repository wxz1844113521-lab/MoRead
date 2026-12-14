package com.mozhi.reader.ai.media

import android.app.Application
import androidx.room.Room
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationQueuePrepareTest {
    private lateinit var db: MoReadDatabase
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val library = mockk<LibraryRepository>()
    private val recipes = mockk<ImageConsistencyRepository>()
    private val imageApiSettings = mockk<ImageApiSettingsStore>()
    private lateinit var queue: IllustrationQueue

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MoReadDatabase::class.java).build()
        val book = BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1,
            totalChapters = 20, maxReachedChapterIndex = 19, maxReachedCharOffset = 100)
        db.bookDao().insertBook(book)
        coEvery { library.getBook(1) } returns book
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
        queue = IllustrationQueue(db, library, recipes, mockk(relaxed = true), imageApiSettings,
            mockk(relaxed = true), scope)
    }

    @After fun close() {
        scope.cancel()
        db.close()
    }

    @Test fun preparePassesFullOversizedChapterToPlannerWithoutPreTruncating() = runBlocking {
        val longText = "x".repeat(12_001)
        val chapter = ChapterEntity(bookId = 1, chapterIndex = 0, title = "chapter", href = "", charCount = 12_001)
        coEvery { library.getChapters(1) } returns listOf(chapter)
        coEvery { library.readChapterText(1, chapter) } returns longText
        coEvery { recipes.plan(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            ImageRecipe(shot = ShotSpec(action = "chunked beat"))

        val rows = queue.prepare(1, 0, 0)

        assertEquals(1, rows.size)
        assertEquals("pending", rows.single().status)
        assertEquals(longText, rows.single().sourceText)
        coVerify(exactly = 1) {
            recipes.plan(1, 0, longText, any(), true, any(), any(), any(), any(), any(), any())
        }
    }

    @Test fun prepareMarksScenePlanningFailureAsFailedInsteadOfPaidPendingWork() = runBlocking {
        val chapter = ChapterEntity(bookId = 1, chapterIndex = 0, title = "chapter", href = "", charCount = 6)
        coEvery { library.getChapters(1) } returns listOf(chapter)
        coEvery { library.readChapterText(1, chapter) } returns "source"
        coEvery { recipes.plan(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            ImageRecipe(planStatus = ImagePlanStatus.DEGRADED_FALLBACK, planFailureReason = "scene-planning-unavailable")

        val rows = queue.prepare(1, 0, 0)

        assertEquals(1, rows.size)
        assertEquals("failed", rows.single().status)
        assertTrue(rows.single().error.contains("尚未调用生图服务"))
    }
}
