package com.mozhi.reader.ai.novel

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.NovelStageDao
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.text.ChineseTextConverter
import com.mozhi.reader.feature.reader.novelvn.NovelVnViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NovelWorkbenchPreviewTest {
    private val library = mockk<LibraryRepository>()
    private val settings = mockk<ReaderSettingsRepository>()
    private val stage = mockk<NovelStageRepository>(relaxed = true)
    private val database = mockk<MoReadDatabase>()
    private val stageDao = mockk<NovelStageDao>()
    private val images = mockk<ImageApiSettingsStore>()
    private val progressDao = mockk<com.mozhi.reader.core.database.dao.WorkbenchRefinementDao>()
    private val savedProgress = MutableStateFlow<VnReadingProgressEntity?>(null)
    private val presentation = MutableStateFlow(StageSettings())
    private val chapters = (0..2).map { ChapterEntity(bookId = 1, chapterIndex = it, title = "Chapter $it", href = "", charCount = 16) }
    @Before fun setup() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { library.getBook(1) } returns BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1,
            totalChapters = 3, maxReachedChapterIndex = 1, maxReachedCharOffset = 6)
        coEvery { library.getChapters(1) } returns chapters
        coEvery { library.readChapterText(1, any()) } returns "First.\n\nUnread."
        coEvery { library.bookTextRevision(1) } returns "revision"
        every { settings.settings } returns flowOf(ReaderSettings())
        presentation.value = StageSettings()
        every { settings.stageSettings } returns presentation
        coEvery { settings.updateStageSettings(any()) } coAnswers {
            presentation.value = firstArg<(StageSettings) -> StageSettings>()(presentation.value)
        }
        every { images.settings } returns flowOf(ImageApiSettings())
        every { database.novelStageDao() } returns stageDao
        every { database.workbenchRefinementDao() } returns progressDao
        savedProgress.value = null
        coEvery { progressDao.vnProgress(1) } coAnswers { savedProgress.value }
        coEvery { progressDao.saveVn(any()) } coAnswers { savedProgress.value = firstArg() }
        every { library.readingProgress } returns com.mozhi.reader.core.library.ReadingProgressRepository(database, mockk(relaxed = true))
        coEvery { stageDao.getMark(1, 1) } returns null
        every { stage.observeVnChapterData(1, any()) } returns flowOf(null)
    }
    @After fun teardown() { Dispatchers.resetMain() }
    private fun preview() = NovelVnViewModel(SavedStateHandle(mapOf("bookId" to 1L, "chapter" to 1, "offset" to 0, "preview" to true)),
        library, settings, stage, database, ChineseTextConverter(), images)
    @Test fun firstVisualNovelEntryWaitsForChoiceWithoutOpeningOrdinaryFurthestPosition() = runBlocking {
        every { stage.observeVnChapterData(1, any()) } returns flowOf(null)
        val vm = NovelVnViewModel(SavedStateHandle(mapOf("bookId" to 1L)), library, settings, stage,
            database, ChineseTextConverter(), images)
        val store = ViewModelStore().apply { put("vn", vm) }
        try {
            withTimeout(10_000) { vm.uiState.first { !it.loading } }
            assertFalse(vm.uiState.value.failed)
            assertTrue(vm.uiState.value.needsStartChoice)
            assertTrue("First VN entry must wait for an explicit start choice", vm.uiState.value.beats.isEmpty())
            verify(exactly = 0) { stage.onChapterEntered(any(), any(), any()) }
        } finally { store.clear() }
        assertNull(savedProgress.value)
    }
    @Test fun previewCannotAdvanceReadingProgressOpenOtherChaptersOrSubmitGeneration() = runBlocking {
        val vm = preview()
        val store = ViewModelStore().apply { put("preview", vm) }
        try {
            val state = withTimeout(10_000) { vm.uiState.first { !it.loading } }
            assertFalse(state.failed)
            assertEquals("First.", state.beats.joinToString("") { it.text }.trim())
            assertTrue(state.readOnlyPreview)
            assertFalse(state.hasNextChapter)
            assertFalse(state.hasPrevChapter)
            vm.advance(); vm.previous(); vm.jumpToBeat(0)
            vm.openChapter(0); vm.openChapter(2)
            vm.retryMark(); vm.refreshArt(); vm.retryFailedArt(); vm.retrySingleArt("SPRITE", "Hero")
            vm.startBatchMark(0, 2, true); vm.cancelArt(); vm.setCgEnabled(true)
            assertNull(vm.locateRequest())
            assertEquals(1, vm.uiState.value.chapterIndex)
            coVerify(exactly = 0) { library.saveProgress(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { library.readChapterText(1, chapters[0]) }
            coVerify(exactly = 0) { library.readChapterText(1, chapters[2]) }
            verify(exactly = 0) { stage.onChapterEntered(any(), any(), any()) }
            coVerify(exactly = 0) { stage.refreshArt(any(), any(), any()) }
            coVerify(exactly = 0) { stage.remark(any(), any(), any()) }
        } finally { store.clear() }
        verify(exactly = 0) { stage.stop(any(), any()) }
    }
    private fun reader() = NovelVnViewModel(SavedStateHandle(mapOf("bookId" to 1L)), library, settings, stage,
        database, ChineseTextConverter(), images)

    @Test fun previewPresentationPreferencesChangeWithoutWritingProgressOrGenerating() = runBlocking {
        val vm = preview()
        val store = ViewModelStore().apply { put("preview", vm) }
        try {
            withTimeout(10_000) { vm.uiState.first { !it.loading } }
            vm.setTypewriterEnabled(true); vm.setTypingSpeed(1.5f); vm.setAutoSpeed(.75f)
            vm.setFullscreen(false); vm.setMotion(false); vm.setEnsemble(false); vm.setTextSize(22f)
            val actual = withTimeout(10_000) { vm.stageSettings.first { it.novelTextSize == 22f } }
            assertTrue(actual.novelTypewriter)
            assertEquals(1.5f, actual.typingSpeed)
            assertEquals(.75f, actual.autoSpeed)
            assertFalse(actual.novelFullscreen); assertFalse(actual.novelMotion); assertFalse(actual.novelEnsemble)
            assertNull(savedProgress.value)
            verify(exactly = 0) { stage.onChapterEntered(any(), any(), any()) }
            coVerify(exactly = 0) { stage.refreshArt(any(), any(), any()) }
        } finally { store.clear() }
        assertNull(savedProgress.value)
    }

    @Test fun chooseCurrentUsesOrdinaryContinuationThenRestoresOwnBacktrackedPosition() = runBlocking {
        coEvery { library.getBook(1) } returns BookEntity(1,"Book","",null,"",BookSourceType.TXT,1,
            totalChapters = 3, lastReadChapterIndex = 2, lastReadCharOffset = 8,
            maxReachedChapterIndex = 2, maxReachedCharOffset = 14)
        val vm = reader()
        val store = ViewModelStore().apply { put("vn", vm) }
        try {
            withTimeout(10_000) { vm.uiState.first { it.needsStartChoice } }
            vm.chooseStart(true)
            val state = withTimeout(10_000) { vm.uiState.first { !it.loading && it.beats.isNotEmpty() } }
            assertEquals(2, state.chapterIndex)
            assertEquals(8, state.currentBeat!!.charStart)
            vm.previous()
            withTimeout(10_000) { savedProgress.first { it?.charOffset == 0 } }
            assertEquals(2, savedProgress.value!!.chapterIndex)
        } finally { store.clear() }
        val reopened = reader()
        val reopenedStore = ViewModelStore().apply { put("vn", reopened) }
        try {
            val state = withTimeout(10_000) { reopened.uiState.first { !it.loading && it.beats.isNotEmpty() } }
            assertFalse(state.needsStartChoice)
            assertEquals(2, state.chapterIndex)
            assertEquals(0, state.currentBeat!!.charStart)
            coVerify(exactly = 0) { library.saveProgress(any(), any(), any(), any(), any()) }
        } finally { reopenedStore.clear() }
    }
    @Test fun missingSavedChapterRequiresSelectionAndLeavesOldRecordUntouched() = runBlocking {
        val original = VnReadingProgressEntity(1, 12, 80, "", "old", 4, 1)
        savedProgress.value = original
        val vm = reader()
        val store = ViewModelStore().apply { put("vn", vm) }
        try {
            val state = withTimeout(10_000) { vm.uiState.first { !it.loading } }
            assertTrue(state.needsStartChoice)
            assertTrue(state.missingSavedChapter)
            assertTrue(state.beats.isEmpty())
        } finally { store.clear() }
        assertEquals(original, savedProgress.value)
    }
    @Test fun revisedBodyWithoutContextMatchRestoresBySavedRatioAndWarns() = runBlocking {
        val anchor = com.mozhi.reader.core.library.ReaderTextAnchors.create("Old first.\n\nLost sentence.", 12, 26, ChineseConversionMode.OFF)
        savedProgress.value = VnReadingProgressEntity(1, 1, 12,
            com.mozhi.reader.core.library.ReaderTextAnchorCodec.encode(anchor), "old-revision", 9, 1)
        val vm = reader()
        val store = ViewModelStore().apply { put("vn", vm) }
        try {
            val state = withTimeout(10_000) { vm.uiState.first { !it.loading && it.beats.isNotEmpty() } }
            assertTrue(state.positionEstimated)
            assertEquals(1, state.chapterIndex)
            assertEquals(8, state.currentBeat!!.charStart)
        } finally { store.clear() }
    }

}
