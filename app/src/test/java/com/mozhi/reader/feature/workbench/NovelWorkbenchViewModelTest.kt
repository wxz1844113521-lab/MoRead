package com.mozhi.reader.feature.workbench

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.novel.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.NovelWorkbenchDao
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.core.speech.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NovelWorkbenchViewModelTest {
    private fun model(repository: NovelWorkbenchRepository): NovelWorkbenchViewModel {
        val library = mockk<LibraryRepository>()
        every { library.observeBooks() } returns flowOf(listOf(BookEntity(1, "book", "", null, "", BookSourceType.TXT, 1, totalChapters = 3)))
        val settings = mockk<ImageApiSettingsStore>(relaxed = true)
        every { settings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        every { settings.presets } returns flowOf(emptyList())
        every { settings.settings } returns flowOf(ImageApiSettings())
        val voices = mockk<TtsVoiceRepository>()
        every { voices.voices } returns flowOf(emptyList())
        val tts = mockk<TtsSettingsStore>(relaxed = true)
        every { tts.settings } returns flowOf(TtsSettings())
        coEvery { tts.current() } returns TtsSettings()
        val speaker = mockk<SystemTtsSpeaker>()
        coEvery { speaker.voices(any()) } returns emptyList()
        every { repository.dao } returns mockk<NovelWorkbenchDao>(relaxed = true)
        return NovelWorkbenchViewModel(RuntimeEnvironment.getApplication(), SavedStateHandle(mapOf("workbenchBook" to 1L)),
            library, mockk<MoReadDatabase>(relaxed = true), mockk(relaxed = true), settings, repository,
            mockk(relaxed = true), voices, tts, speaker, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))
    }

    @Test fun planningAdoptedChaptersOpensDraftsWithoutNavigatingAndNeverSubmitsOrResumesUnknownWork() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = mockk<NovelWorkbenchRepository>(relaxed = true)
        coEvery { repository.planChapterBatch(1, 0, 2, true, true) } returns ChapterPlanResult(existing = 1, unknown = 1, outsideScope = 1, adoptedChapters = listOf(0))
        val item = NovelWorkbenchTaskEntity("draft", 1, 0, "BACKGROUND", "room", "room", sourceRevision = "r", createdAt = 1, updatedAt = 1)
        val drafts = listOf(GenerationPlanItem(item, GenerationDraft(item.id, "room")))
        coEvery { repository.proposeAdoptedArt(1, listOf(0), true) } returns listOf(item)
        coEvery { repository.drafts(listOf(item)) } returns drafts
        val vm = model(repository)
        try {
            runCurrent()
            vm.plan(0, 2, true, true)
            assertTrue(vm.busy.value)
            runCurrent()
            assertEquals(drafts, vm.generationPlan.value)
            assertEquals(0, vm.tab.value)
            assertTrue(vm.notice.value!!.contains("1"))
            assertFalse(vm.busy.value)
            coVerify(exactly = 0) { repository.resume(any()) }
            coVerify(exactly = 0) { repository.submit(any(), any()) }
        } finally { vm.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun manualStartAuthorizesOnlySubmittedBatchAndClosesDraftsAfterSuccess() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = mockk<NovelWorkbenchRepository>(relaxed = true)
        val vm = model(repository)
        val task = NovelWorkbenchTaskEntity("manual", 1, 0, "BACKGROUND", "room", "room", sourceRevision = "r", createdAt = 1, updatedAt = 1)
        val drafts = listOf(GenerationPlanItem(task, GenerationDraft(task.id, "sunlit room")))
        var completed = false
        try {
            runCurrent()
            vm.selectTab(1)
            vm.generationPlan.value = drafts
            coVerify(exactly = 0) { repository.submit(any(), any()) }
            vm.submitGeneration { completed = true }
            runCurrent()
            coVerify(exactly = 1) { repository.submit(drafts, billingConfirmed = true) }
            assertTrue(completed)
            assertTrue(vm.generationPlan.value.isEmpty())
            assertEquals(1, vm.tab.value)
        } finally { vm.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun planningDoesNotResumePausedQueueAndAdoptUsesAuthoritativePrepareIntent() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = mockk<NovelWorkbenchRepository>(relaxed = true)
        coEvery { repository.planChapterBatch(1, 0, 0, true, false) } returns ChapterPlanResult(queued = 1, runnable = 1)
        val item = NovelWorkbenchTaskEntity("mark", 1, 0, "MARK", "0", "chapter", prompt = "PREPARE_ART", sourceRevision = "r", status = "REVIEW", createdAt = 1, updatedAt = 1)
        coEvery { repository.adopt("mark") } returns item
        coEvery { repository.proposeArt(1, 0, 0, authorizedScope = ReadingScope.upto(0, item.scopeEnd)) } returns mutableListOf()
        val vm = model(repository)
        try {
            runCurrent()
            vm.plan(0, 0, true, false); vm.plan(0, 0, true, false)
            runCurrent()
            coVerify(exactly = 1) { repository.planChapterBatch(1, 0, 0, true, false) }
            coVerify(exactly = 0) { repository.resume(any()) }
            vm.adopt("mark"); runCurrent()
            coVerify(exactly = 1) { repository.proposeArt(1, 0, 0, authorizedScope = ReadingScope.upto(0, item.scopeEnd)) }
            coVerify(exactly = 0) { repository.submit(any(), any()) }
        } finally { vm.viewModelScope.cancel(); Dispatchers.resetMain() }
    }
}
