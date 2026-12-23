package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.illustrationv2.NovelAiSessionGateway
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.NoActiveImageSchemeException
import com.mozhi.reader.core.illustrationv2.host.UnsupportedImageSchemeException
import com.mozhi.reader.core.illustrationv2.host.hostHash
import com.mozhi.reader.core.library.LibraryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationAutomationAvailabilityTest {
    @Test fun missingActivePresetIsReportedBeforeTaskScheduling() = runBlocking {
        val issue = automationConfigurationIssue {
            throw NoActiveImageSchemeException("请先将已保存的生图方案设为当前生图方案。")
        }

        assertEquals(AutomationConfigurationIssue.NO_ACTIVE_SCHEME, issue)
    }

    @Test fun unsupportedSchemeIsReportedAsInvalidConfiguration() = runBlocking {
        val issue = automationConfigurationIssue {
            throw UnsupportedImageSchemeException("ST 多图导演仅支持 NovelAI tags 方案。")
        }

        assertEquals(AutomationConfigurationIssue.INVALID_CONFIGURATION, issue)
    }

    @Test fun genericValidationFailureIsReportedAsInvalidConfiguration() = runBlocking {
        val issue = automationConfigurationIssue {
            throw IllegalArgumentException("invalid local configuration")
        }

        assertEquals(AutomationConfigurationIssue.INVALID_CONFIGURATION, issue)
    }

    @Test fun missingCredentialIsReportedSpecifically() = runBlocking {
        val issue = automationConfigurationIssue { throw AiClientException.MissingKey("NovelAI") }

        assertEquals(AutomationConfigurationIssue.MISSING_CREDENTIAL, issue)
    }

    @Test fun noSavedNovelAiConfigurationIsReportedSpecifically() = runBlocking {
        val issue = automationConfigurationIssue { throw AiClientException.NotConfigured("NovelAI 原生生图方案") }

        assertEquals(AutomationConfigurationIssue.NO_NOVELAI_CONFIGURATION, issue)
    }

    @Test fun locallyValidNovelAiConfigurationAllowsScheduling() = runBlocking {
        var validated = false
        val issue = automationConfigurationIssue { validated = true }

        assertNull(issue)
        assertEquals(true, validated)
    }

    @Test fun cancellationIsNotConvertedIntoConfigurationFailure() = runBlocking {
        val cancellation = kotlinx.coroutines.CancellationException("cancelled")
        val observed = runCatching {
            automationConfigurationIssue { throw cancellation }
        }.exceptionOrNull()

        assertEquals(cancellation, observed)
    }

    @Test fun queuePlanPutsCurrentFirstDuringNormalReading() {
        val plan = automationQueuePlan(
            chapterIndex = 2,
            chapterCount = 10,
            preGenerateChapters = 2,
            chapterProgress = 0.1f,
            preferNextChapter = false
        )

        assertEquals(listOf(
            AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT),
            AutomationQueueTarget(3, IllustrationAutomationTask.Origin.PREGENERATE),
            AutomationQueueTarget(4, IllustrationAutomationTask.Origin.PREGENERATE)
        ), plan)
    }

    @Test fun queuePlanAlwaysKeepsCurrentFirstPastMidpoint() {
        val plan = automationQueuePlan(
            chapterIndex = 2,
            chapterCount = 10,
            preGenerateChapters = 2,
            chapterProgress = 0.6f,
            preferNextChapter = false
        )

        assertEquals(listOf(
            AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT),
            AutomationQueueTarget(3, IllustrationAutomationTask.Origin.PREGENERATE),
            AutomationQueueTarget(4, IllustrationAutomationTask.Origin.PREGENERATE)
        ), plan)
    }

    @Test fun queuePlanAlwaysKeepsCurrentFirstEvenWhenNextChapterRequested() {
        val plan = automationQueuePlan(
            chapterIndex = 2,
            chapterCount = 10,
            preGenerateChapters = 1,
            chapterProgress = 0f,
            preferNextChapter = true
        )

        assertEquals(listOf(
            AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT),
            AutomationQueueTarget(3, IllustrationAutomationTask.Origin.PREGENERATE)
        ), plan)
    }

    @Test fun orderedAutomationTasksPrioritizesCurrentThenAscendingChapterIndex() {
        val ch4PregenEarly = task("t4", chapterIndex = 4, status = IllustrationAutomationTask.Status.QUEUED)
            .copy(origin = IllustrationAutomationTask.Origin.PREGENERATE, createdAt = 1L, updatedAt = 1L)
        val ch2CurrentLate = task("t2", chapterIndex = 2, status = IllustrationAutomationTask.Status.QUEUED)
            .copy(origin = IllustrationAutomationTask.Origin.CURRENT, createdAt = 10L, updatedAt = 10L)
        val ch3Pregen = task("t3", chapterIndex = 3, status = IllustrationAutomationTask.Status.QUEUED)
            .copy(origin = IllustrationAutomationTask.Origin.PREGENERATE, createdAt = 5L, updatedAt = 5L)
        val ch1Done = task("t1", chapterIndex = 1, status = IllustrationAutomationTask.Status.COMPLETED)
        val ch0Cancelled = task("t0", chapterIndex = 0, status = IllustrationAutomationTask.Status.CANCELLED)

        val ordered = orderedAutomationTasks(listOf(ch4PregenEarly, ch3Pregen, ch2CurrentLate, ch1Done, ch0Cancelled))
        assertEquals(listOf(2, 3, 4), ordered.map { it.chapterIndex })

        // Even when both are PREGENERATE, chapter 4 created earlier must NOT jump ahead of chapter 2.
        val ch2PregenLate = ch2CurrentLate.copy(origin = IllustrationAutomationTask.Origin.PREGENERATE)
        val pregenOrdered = orderedAutomationTasks(listOf(ch4PregenEarly, ch2PregenLate))
        assertEquals(listOf(2, 4), pregenOrdered.map { it.chapterIndex })
    }

    @Test fun queuePlanStillHandlesLastChapterAndDisabledPreGeneration() {
        assertEquals(
            listOf(AutomationQueueTarget(9, IllustrationAutomationTask.Origin.CURRENT)),
            automationQueuePlan(
                chapterIndex = 9,
                chapterCount = 10,
                preGenerateChapters = 2,
                chapterProgress = 0.2f,
                preferNextChapter = true
            )
        )
        assertEquals(
            listOf(AutomationQueueTarget(2, IllustrationAutomationTask.Origin.CURRENT)),
            automationQueuePlan(
                chapterIndex = 2,
                chapterCount = 10,
                preGenerateChapters = 0,
                chapterProgress = 0.9f,
                preferNextChapter = false
            )
        )
    }

    @Test fun batchRangeClampsToBookChaptersAndRejectsOutOfRangeStarts() {
        assertEquals(listOf(1, 2, 3), batchChapterRange(1, 5, 4).toList())
        assertEquals(listOf(2), batchChapterRange(2, 5, 3).toList())
        assertEquals(listOf(1, 2, 3), batchChapterRange(1, 3, 10).toList())
        assertEquals(emptyList<Int>(), batchChapterRange(3, 1, 3).toList())
        assertEquals(emptyList<Int>(), batchChapterRange(0, 0, 3).toList())
    }

    @Test fun enqueueChapterBatchUpgradesManualPolicyAndQueuesClampedChapters() = runBlocking {
        val fixture = SchedulerFixture(chapterCount = 3)
        val result = fixture.scheduler.enqueueChapterBatch(12L, 1, 5)

        assertEquals(listOf(1, 2), result.queuedChapters)
        assertEquals(emptyList<Int>(), result.skippedChapters)
        assertNull(result.issue)
        assertEquals(IllustrationAutomationMode.IMMERSIVE, fixture.savedPolicy.mode)
        assertTrue(fixture.savedPolicy.immersiveAuthorized)
        assertEquals(
            listOf(
                Triple(1, IllustrationAutomationMode.IMMERSIVE, IllustrationAutomationTask.Origin.CURRENT),
                Triple(2, IllustrationAutomationMode.IMMERSIVE, IllustrationAutomationTask.Origin.PREGENERATE)
            ),
            fixture.enqueueCalls
        )
        assertEquals(listOf(12L), fixture.enqueuedWork)
    }

    @Test fun retryChapterUnfinishedRequeuesFailedTaskAndKeepsExistingSession() = runBlocking {
        val fixture = SchedulerFixture(chapterCount = 3)
        val fingerprint = hostHash("body-0")
        val failed = task(
            id = "failed-0",
            chapterIndex = 0,
            status = IllustrationAutomationTask.Status.FAILED,
            fingerprint = fingerprint,
            sessionId = "session-9"
        )
        fixture.failedTasks[0] = failed
        coEvery { fixture.repository.requeue(any(), any(), any(), any()) } answers {
            firstArg<IllustrationAutomationTask>().copy(
                mode = secondArg(),
                status = IllustrationAutomationTask.Status.QUEUED,
                error = ""
            ).also { fixture.taskById[it.id] = it }
        }

        assertTrue(fixture.scheduler.retryChapterUnfinished(12L, 0))
        coVerify(exactly = 1) {
            fixture.repository.requeue(match { it.id == "failed-0" && it.sessionId == "session-9" }, any(), any(), false)
        }
        assertEquals(listOf(12L), fixture.enqueuedWork)
    }

    @Test fun retryChapterUnfinishedReturnsFalseWhenLatestTaskAlreadyCompleted() = runBlocking {
        val fixture = SchedulerFixture(chapterCount = 2)
        fixture.failedTasks[0] = task(
            id = "done-0",
            chapterIndex = 0,
            status = IllustrationAutomationTask.Status.COMPLETED,
            fingerprint = hostHash("body-0")
        )

        assertEquals(false, fixture.scheduler.retryChapterUnfinished(12L, 0))
        assertTrue(fixture.enqueuedWork.isEmpty())
    }

    @Test fun scheduleBookSkipsFailedHeadAndEnqueuesSubsequentQueuedChapter() = runBlocking {
        val fixture = SchedulerFixture(chapterCount = 4)
        fixture.savedPolicy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.IMMERSIVE,
            immersiveAuthorized = true,
            preGenerateChapters = 2
        )
        val failedHead = task(
            id = "failed-1",
            chapterIndex = 1,
            status = IllustrationAutomationTask.Status.FAILED
        )
        val queuedNext = task(
            id = "queued-2",
            chapterIndex = 2,
            status = IllustrationAutomationTask.Status.QUEUED
        ).copy(origin = IllustrationAutomationTask.Origin.PREGENERATE)
        coEvery { fixture.repository.scheduledTasks(12L) } returns listOf(failedHead, queuedNext)

        fixture.scheduler.scheduleBook(12L)

        assertEquals(listOf(12L), fixture.enqueuedWork)
        coVerify(exactly = 1) { fixture.runtime.context(12L, 2, true) }
    }

    private inner class SchedulerFixture(chapterCount: Int) {
        val library = mockk<LibraryRepository>(relaxed = true)
        val repository = mockk<IllustrationAutomationRepository>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val gateway = mockk<NovelAiSessionGateway>(relaxed = true)
        var savedPolicy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.MANUAL)
        val enqueueCalls = mutableListOf<Triple<Int, IllustrationAutomationMode, IllustrationAutomationTask.Origin>>()
        val enqueuedWork = mutableListOf<Long>()
        val failedTasks = mutableMapOf<Int, IllustrationAutomationTask>()
        val taskById = mutableMapOf<String, IllustrationAutomationTask>()
        val chapters = (0 until chapterCount).map {
            ChapterEntity(bookId = 12L, chapterIndex = it, title = "ch$it", href = "", charCount = 10)
        }
        val scheduler = IllustrationAutomationScheduler(mockk<Context>(relaxed = true), repository, runtime)

        init {
            every { runtime.library } returns library
            every { runtime.gateway } returns gateway
            coEvery { gateway.configurationFingerprint(any()) } returns "fingerprint"
            coEvery { runtime.context(any(), any(), any()) } returns HostChapterContext(
                chapterTitle = "", body = "", readableEnd = 0, characters = emptyList(),
                outfits = emptyList(), schemes = emptyList(), notices = emptyList()
            )
            coEvery { runtime.activeNovelAiSchemeId(any()) } returns "scheme-1"
            coEvery { library.getChapters(12L) } returns chapters
            coEvery { library.getChapter(12L, any()) } answers { chapters.getOrNull(secondArg()) }
            coEvery { library.readChapterTextStrict(12L, any()) } answers { "body-${secondArg<ChapterEntity>().chapterIndex}" }
            coEvery { repository.policy(12L) } answers { savedPolicy }
            coEvery { repository.savePolicy(12L, any(), any()) } answers {
                savedPolicy = secondArg()
                Unit
            }
            coEvery { repository.tasksForChapter(12L, any()) } answers {
                listOfNotNull(failedTasks[secondArg()])
            }
            coEvery { repository.enqueueOrRequeue(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
                val chapterIndex = secondArg<Int>()
                val mode = arg<IllustrationAutomationMode>(3)
                val origin = arg<IllustrationAutomationTask.Origin>(4)
                enqueueCalls += Triple(chapterIndex, mode, origin)
                val created = task("task-$chapterIndex", chapterIndex, IllustrationAutomationTask.Status.QUEUED, thirdArg())
                taskById[created.id] = created
                created
            }
            coEvery { repository.task(any()) } answers { taskById[firstArg()] }
            scheduler.workEnqueuer = { enqueuedWork += it }
        }
    }

    private fun task(
        id: String,
        chapterIndex: Int,
        status: IllustrationAutomationTask.Status,
        fingerprint: String = "fp",
        sessionId: String = ""
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 12L,
        chapterIndex = chapterIndex,
        sourceFingerprint = if (fingerprint.isBlank()) "fp" else fingerprint,
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = status,
        sessionId = sessionId,
        createdAt = 1L,
        updatedAt = 2L
    )
}