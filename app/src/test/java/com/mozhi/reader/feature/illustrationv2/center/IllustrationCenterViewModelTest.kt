package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationDefaultsStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationCenterViewModelTest {
    private val library = mockk<LibraryRepository>(relaxed = true)
    private val illustrations = mockk<IllustrationRepository>(relaxed = true)
    private val automation = mockk<IllustrationAutomationRepository>(relaxed = true)
    private val scheduler = mockk<IllustrationAutomationScheduler>(relaxed = true)
    private val defaultsStore = mockk<IllustrationAutomationDefaultsStore>(relaxed = true)
    private val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
    private val directorPresets = mockk<DirectorPresetStore>(relaxed = true)
    private val media = mockk<AiMediaGenerationService>(relaxed = true)
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { runtime.directorPresets } returns directorPresets
        every { directorPresets.load() } returns DirectorPresetFile()
        every { automation.observeTasks(any()) } returns flowOf(emptyList())
    }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun viewModel() = IllustrationCenterViewModel(
        library, illustrations, automation, scheduler, defaultsStore, runtime, media, context
    )

    private fun book(id: Long, chapter: Int = 0) = BookEntity(
        id = id,
        title = "Book",
        author = "Author",
        coverPath = null,
        epubPath = "",
        sourceType = BookSourceType.TXT,
        importedAt = 1L,
        totalChapters = 10,
        lastReadChapterIndex = chapter,
        maxReachedChapterIndex = chapter
    )

    private suspend fun awaitState(
        vm: IllustrationCenterViewModel,
        predicate: (IllustrationCenterState) -> Boolean
    ) {
        withContext(Dispatchers.Default) {
            val deadline = System.currentTimeMillis() + 3000
            while (!predicate(vm.state.value) && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
        }
        assertTrue(predicate(vm.state.value))
    }

    @Test fun sectionRouteRoundTripsAndDefaultsToCreate() {
        IllustrationCenterSection.entries.forEach { section ->
            assertEquals(section, IllustrationCenterSection.fromRoute(section.routeArg))
        }
        assertEquals(IllustrationCenterSection.CREATE, IllustrationCenterSection.fromRoute(null))
        assertEquals(IllustrationCenterSection.CREATE, IllustrationCenterSection.fromRoute("unknown"))
    }

    @Test fun openWithoutBookIsReadyAndHasNoBook() = runTest {
        val vm = viewModel()
        vm.open(0L, -1)
        val state = vm.state.value
        assertTrue(state.ready)
        assertFalse(state.hasBook)
        assertNull(state.error)
    }

    @Test fun missingOrRemovedBookReportsError() = runTest {
        coEvery { library.getBook(42L) } returns null
        val vm = viewModel()
        vm.open(42L, -1)
        val state = vm.state.value
        assertTrue(state.ready)
        assertFalse(state.hasBook)
        assertEquals(context.getString(R.string.iv2_center_book_missing), state.error)
    }

    @Test fun setupWizardStaysClosedUntilManuallyReopenedAndDismissRestoresDone() = runTest {
        val vm = viewModel()
        assertTrue(vm.state.value.visionSetupDone)
        vm.reopenVisionSetup()
        assertFalse(vm.state.value.visionSetupDone)
        vm.dismissVisionSetup()
        assertTrue(vm.state.value.visionSetupDone)
    }

    @Test fun savingVisionSetupImmediatelyEnqueuesCurrentChapter() = runTest {
        coEvery { library.getBook(7L) } returns book(7L, chapter = 4)
        coEvery { library.getChapter(7L, 4) } returns null
        coEvery { library.getChapters(7L) } returns emptyList()
        coEvery { illustrations.observeForBook(7L) } returns flowOf(emptyList())
        val vm = viewModel()
        vm.open(7L, 4)
        val policy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.IMMERSIVE,
            immersiveAuthorized = true,
            preGenerateChapters = 2
        )

        vm.saveVisionSetup(policy, directorPresetId = null, followModel = true)

        coVerify(timeout = 3000, exactly = 1) { scheduler.enqueueForPosition(7L, 4) }
        coVerify(exactly = 0) { scheduler.scheduleBook(7L) }
    }

    @Test fun savingManualVisionSetupCleansQueuedTasksInsteadOfEnqueueing() = runTest {
        coEvery { library.getBook(8L) } returns book(8L, chapter = 2)
        coEvery { library.getChapter(8L, 2) } returns null
        coEvery { library.getChapters(8L) } returns emptyList()
        coEvery { illustrations.observeForBook(8L) } returns flowOf(emptyList())
        val vm = viewModel()
        vm.open(8L, 2)

        vm.saveVisionSetup(IllustrationAutomationPolicy(), directorPresetId = null, followModel = true)

        coVerify(timeout = 3000, exactly = 1) { scheduler.scheduleBook(8L) }
        coVerify(exactly = 0) { scheduler.enqueueForPosition(any(), any(), any(), any()) }
    }

    @Test fun savingCurrentPolicyAsDefaultPersistsPolicyAndShowsNotice() = runTest {
        coEvery { library.getBook(9L) } returns book(9L, chapter = 1)
        coEvery { library.getChapter(9L, 1) } returns null
        coEvery { library.getChapters(9L) } returns emptyList()
        coEvery { illustrations.observeForBook(9L) } returns flowOf(emptyList())
        val policy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
            preGenerateChapters = 3
        )
        coEvery { automation.policy(9L) } returns policy
        val vm = viewModel()
        vm.open(9L, 1)

        vm.saveCurrentPolicyAsDefault()

        coVerify(timeout = 3000, exactly = 1) { defaultsStore.saveDefaultPolicy(policy) }
        awaitState(vm) { it.newBookDefaultPolicy == policy }
        assertEquals(policy, vm.state.value.newBookDefaultPolicy)
        assertEquals(context.getString(R.string.vision_settings_default_saved), vm.state.value.defaultPolicyNotice)
        assertFalse(vm.state.value.defaultPolicyNoticeIsError)
    }

    private fun queueTask(id: String, chapter: Int, status: IllustrationAutomationTask.Status) =
        IllustrationAutomationTask(
            id = id, bookId = 10L, chapterIndex = chapter, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = status, createdAt = 1L, updatedAt = 1L
        )

    @Test fun queueRetriesAllFailedDistinctChaptersAndShowsNotice() = runTest {
        coEvery { library.getBook(10L) } returns book(10L, chapter = 1)
        coEvery { library.getChapter(10L, 1) } returns null
        coEvery { library.getChapters(10L) } returns emptyList()
        coEvery { illustrations.observeForBook(10L) } returns flowOf(emptyList())
        val tasks = listOf(
            queueTask("f1", 2, IllustrationAutomationTask.Status.FAILED),
            queueTask("p2", 2, IllustrationAutomationTask.Status.PAUSED),
            queueTask("u5", 5, IllustrationAutomationTask.Status.UNKNOWN_RESULT),
            queueTask("g3", 3, IllustrationAutomationTask.Status.GENERATING),
            queueTask("c7", 7, IllustrationAutomationTask.Status.COMPLETED)
        )
        every { automation.observeTasks(10L) } returns flowOf(tasks)
        coEvery { scheduler.retryChapterUnfinished(10L, any()) } returns true
        val vm = viewModel()
        vm.open(10L, 1)
        awaitState(vm) { it.automationTasks.size == 5 }

        vm.retryAllFailedAutomationTasks()

        coVerify(timeout = 3000, exactly = 1) { scheduler.retryChapterUnfinished(10L, 2) }
        coVerify(timeout = 3000, exactly = 1) { scheduler.retryChapterUnfinished(10L, 5) }
        coVerify(exactly = 0) { scheduler.retryChapterUnfinished(10L, 3) }
        awaitState(vm) { it.galleryNotice == context.getString(R.string.v132_queue_retry_all_done, 2) }
        assertFalse(vm.state.value.galleryNoticeIsError)
    }

    @Test fun stopAllQueueCancelsResumableAndFailedTasksOnly() = runTest {
        coEvery { library.getBook(11L) } returns book(11L, chapter = 1)
        coEvery { library.getChapter(11L, 1) } returns null
        coEvery { library.getChapters(11L) } returns emptyList()
        coEvery { illustrations.observeForBook(11L) } returns flowOf(emptyList())
        val tasks = listOf(
            queueTask("queued", 2, IllustrationAutomationTask.Status.QUEUED),
            queueTask("failed", 3, IllustrationAutomationTask.Status.FAILED),
            queueTask("done", 4, IllustrationAutomationTask.Status.COMPLETED)
        )
        every { automation.observeTasks(11L) } returns flowOf(tasks)
        val vm = viewModel()
        vm.open(11L, 1)
        awaitState(vm) { it.automationTasks.size == 3 }

        vm.stopAllAutomationTasks()

        coVerify(timeout = 3000, exactly = 1) { automation.cancelTask("queued", any()) }
        coVerify(timeout = 3000, exactly = 1) { automation.cancelTask("failed", any()) }
        coVerify(exactly = 0) { automation.cancelTask("done", any()) }
        awaitState(vm) { it.galleryNotice == context.getString(R.string.v132_queue_stopped) }
    }

    @Test fun singleQueueTaskRetryAndCancelDelegateToRepository() = runTest {
        coEvery { library.getBook(12L) } returns book(12L, chapter = 1)
        coEvery { library.getChapter(12L, 1) } returns null
        coEvery { library.getChapters(12L) } returns emptyList()
        coEvery { illustrations.observeForBook(12L) } returns flowOf(emptyList())
        coEvery { scheduler.retryChapterUnfinished(12L, 3) } returns true
        val vm = viewModel()
        vm.open(12L, 1)

        vm.retryAutomationChapter(3)
        coVerify(timeout = 3000, exactly = 1) { scheduler.retryChapterUnfinished(12L, 3) }
        awaitState(vm) { it.galleryNotice == context.getString(R.string.v132_queue_retry_all_done, 1) }

        vm.cancelAutomationTask("t1")
        coVerify(timeout = 3000, exactly = 1) { automation.cancelTask("t1", any()) }
    }

    @Test fun retryingWhenNothingFailedShowsEmptyNotice() = runTest {
        coEvery { library.getBook(13L) } returns book(13L, chapter = 1)
        coEvery { library.getChapter(13L, 1) } returns null
        coEvery { library.getChapters(13L) } returns emptyList()
        coEvery { illustrations.observeForBook(13L) } returns flowOf(emptyList())
        val vm = viewModel()
        vm.open(13L, 1)

        vm.retryAllFailedAutomationTasks()

        awaitState(vm) { it.galleryNotice == context.getString(R.string.v132_queue_retry_all_none) }
        coVerify(exactly = 0) { scheduler.retryChapterUnfinished(any(), any()) }
    }
}
