package com.mozhi.reader.feature.illustrationautomation

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationAutomationCancelAndGuardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun task(
        id: String,
        status: IllustrationAutomationTask.Status,
        chapterIndex: Int = 1,
        sessionId: String = "s-$id",
        origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.CURRENT
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 7L,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp-$id",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = origin,
        status = status,
        sessionId = sessionId,
        expectedImages = 4,
        generatedImages = 1,
        createdAt = 1L,
        updatedAt = 2L
    )

    @Test fun cancelTaskDaoQueryCoversActiveFailedAndUnknownStatuses() {
        val daoSource = File("src/main/java/com/mozhi/reader/core/database/dao/IllustrationAutomationDao.kt")
            .readText(Charsets.UTF_8)
        val match = Regex("""@Query\("([^"]+)"\)\s*suspend fun cancelTask\(""").find(daoSource)
        val sql = checkNotNull(match?.groupValues?.get(1)) { "cancelTask @Query not found" }
        listOf(
            "QUEUED", "ANALYZING", "PLANNED", "GENERATING",
            "PAUSED", "WAITING_FOR_READER", "UNKNOWN_RESULT", "FAILED"
        ).forEach { status ->
            assertTrue("cancelTask SQL must include $status: $sql", sql.contains("'$status'"))
        }
    }

    @Test fun schedulerCancellingActiveTaskKeepsWorkerAliveWhenAnotherRunnableExistsEvenBehindFailed() = runTest {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val active = task("t-gen", IllustrationAutomationTask.Status.GENERATING, chapterIndex = 2)
        val failedHead = task(
            "t-failed",
            IllustrationAutomationTask.Status.FAILED,
            chapterIndex = 1,
            origin = IllustrationAutomationTask.Origin.CURRENT
        )
        val next = task(
            "t-next",
            IllustrationAutomationTask.Status.QUEUED,
            chapterIndex = 3,
            origin = IllustrationAutomationTask.Origin.PREGENERATE
        )
        coEvery { repo.task("t-gen") } returns active
        coEvery { repo.cancelTask("t-gen", 99L) } returns true
        coEvery { repo.scheduledTasks(7L) } returns listOf(failedHead, next)

        val scheduler = IllustrationAutomationScheduler(context, repo, runtime)
        val events = mutableListOf<String>()
        scheduler.workCanceller = { events += "cancel:$it" }
        scheduler.workEnqueuer = { events += "enqueue:$it" }

        assertTrue(scheduler.cancelTask("t-gen", 99L))
        assertEquals(listOf("enqueue:7"), events)
        coVerify(exactly = 1) { repo.cancelTask("t-gen", 99L) }
    }

    @Test fun schedulerCancellingLastActiveTaskCancelsWorker() = runTest {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val active = task("t-gen", IllustrationAutomationTask.Status.GENERATING, chapterIndex = 2)
        coEvery { repo.task("t-gen") } returns active
        coEvery { repo.cancelTask("t-gen", 100L) } returns true
        coEvery { repo.scheduledTasks(7L) } returns emptyList()

        val scheduler = IllustrationAutomationScheduler(context, repo, runtime)
        val events = mutableListOf<String>()
        scheduler.workCanceller = { events += "cancel:$it" }
        scheduler.workEnqueuer = { events += "enqueue:$it" }

        assertTrue(scheduler.cancelTask("t-gen", 100L))
        assertEquals(listOf("cancel:7"), events)
    }

    @Test fun schedulerCancelAllStopsFailedUnknownAndResumableAndAlwaysCancelsWorker() = runTest {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val items = listOf(
            task("t-an", IllustrationAutomationTask.Status.ANALYZING, chapterIndex = 1),
            task("t-fail", IllustrationAutomationTask.Status.FAILED, chapterIndex = 2),
            task("t-unk", IllustrationAutomationTask.Status.UNKNOWN_RESULT, chapterIndex = 3),
            task("t-done", IllustrationAutomationTask.Status.COMPLETED, chapterIndex = 4)
        )
        coEvery { repo.observeTasks(7L) } returns flowOf(items)
        items.forEach { coEvery { repo.task(it.id) } returns it }
        coEvery { repo.cancelTask(any(), any()) } returns true
        coEvery { repo.scheduledTasks(7L) } returns emptyList()

        val scheduler = IllustrationAutomationScheduler(context, repo, runtime)
        var cancelledWorker = 0
        scheduler.workCanceller = { cancelledWorker++ }
        scheduler.workEnqueuer = {}

        val count = scheduler.cancelAll(7L, 123L)
        assertEquals(3, count)
        assertTrue(cancelledWorker >= 1)
        coVerify(exactly = 1) { repo.cancelTask("t-an", 123L) }
        coVerify(exactly = 1) { repo.cancelTask("t-fail", 123L) }
        coVerify(exactly = 1) { repo.cancelTask("t-unk", 123L) }
        coVerify(exactly = 0) { repo.cancelTask("t-done", any()) }
    }

    @Test fun progressReporterNeverOverwritesCancelledTask() = runTest {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val original = task("t-gen", IllustrationAutomationTask.Status.GENERATING)
        val cancelled = original.copy(status = IllustrationAutomationTask.Status.CANCELLED, error = "用户已取消")
        coEvery { repo.task("t-gen") } returns cancelled

        val reporter = IllustrationAutomationWorker.ProgressReporter(
            originalTask = original,
            initialPolicy = IllustrationAutomationPolicy(
                mode = IllustrationAutomationMode.IMMERSIVE,
                immersiveAuthorized = true
            ),
            repository = repo,
            context = context,
            onForeground = {}
        )

        reporter.finish(IllustrationAutomationOutcome.FAILED)
        reporter.markFailed("boom")
        reporter.recordFailure("timeout")
        assertFalse(reporter.markUnknownIfRequestMayBeInFlight())

        val stoppedDuringImage = runCatching {
            reporter.imageGenerated("s-t-gen", expectedImages = 4, generatedImages = 2)
        }.exceptionOrNull()
        assertTrue(stoppedDuringImage is IllustrationAutomationWorker.AutomationStoppedException)

        val stoppedDuringAnalysis = runCatching {
            reporter.analysisPrepared("s-t-gen", expectedImages = 4)
        }.exceptionOrNull()
        assertTrue(stoppedDuringAnalysis is IllustrationAutomationWorker.AutomationStoppedException)

        coVerify(exactly = 0) { repo.saveProgress(any()) }
    }
}
