package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V13910ReviewFixesTest {

    private fun task(
        id: String,
        chapterIndex: Int,
        origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.CURRENT,
        status: IllustrationAutomationTask.Status = IllustrationAutomationTask.Status.QUEUED,
        updatedAt: Long = 10L
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 7L,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp-$chapterIndex",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = origin,
        status = status,
        createdAt = chapterIndex.toLong(),
        updatedAt = updatedAt
    )

    @Test
    fun schedulerDoesNotBusyLoopWhenNoCandidateIsAvailable() = runBlocking {
        val tasks = listOf(task("t1", 10))
        val loadCount = AtomicInteger(0)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        val runner = launch(Dispatchers.Default) {
            runAutomationPipeline(
                bookId = 7L,
                planningConcurrency = 1,
                loadTasks = {
                    loadCount.incrementAndGet()
                    tasks
                },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { _, onPlanningCompleted ->
                    onPlanningCompleted()
                    entered.complete(Unit)
                    release.await()
                    PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
                },
                clearLiveProgress = { _, _ -> }
            )
        }

        withTimeout(3_000L) { entered.await() }
        delay(80)
        val callsWhileIdle = loadCount.get()
        assertTrue("Expected no busy loop (<= 5 loadTasks calls), got $callsWhileIdle", callsWhileIdle <= 5)
        release.complete(Unit)
        withTimeout(3_000L) { runner.join() }
    }

    @Test
    fun singleChapterTerminalPausedAndPlannedDoNotRestartUntilResetToQueued() = runBlocking {
        val tasks = mutableListOf(
            task("t-paused", 10, IllustrationAutomationTask.Origin.CURRENT, updatedAt = 10L),
            task("t-planned", 11, IllustrationAutomationTask.Origin.PREGENERATE, updatedAt = 10L),
            task("t-ok", 12, IllustrationAutomationTask.Origin.PREGENERATE, updatedAt = 10L)
        )
        val runCounts = Collections.synchronizedMap(mutableMapOf<String, Int>())
        val tasksFlow = MutableStateFlow(tasks.toList())
        val firstRunDone = CompletableDeferred<Unit>()

        val runner = launch(Dispatchers.Default) {
            val res = runAutomationPipeline(
                bookId = 7L,
                planningConcurrency = 1,
                loadTasks = { synchronized(tasks) { tasks.toList() } },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { item, onPlanningCompleted ->
                    synchronized(runCounts) { runCounts[item.id] = (runCounts[item.id] ?: 0) + 1 }
                    onPlanningCompleted()
                    when (item.id) {
                        "t-paused" -> {
                            synchronized(tasks) { tasks[0] = tasks[0].copy(status = IllustrationAutomationTask.Status.PAUSED, updatedAt = 20L) }
                            PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
                        }
                        "t-planned" -> {
                            synchronized(tasks) { tasks[1] = tasks[1].copy(status = IllustrationAutomationTask.Status.PLANNED, updatedAt = 25L) }
                            PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
                        }
                        else -> {
                            synchronized(tasks) { tasks[2] = tasks[2].copy(status = IllustrationAutomationTask.Status.COMPLETED, updatedAt = 30L) }
                            firstRunDone.complete(Unit)
                            PipelineTaskAction.COMPLETED
                        }
                    }
                },
                clearLiveProgress = { _, _ -> },
                taskUpdates = tasksFlow
            )
            assertEquals(PipelineRunResult.SUCCESS, res)
        }

        withTimeout(3_000L) { firstRunDone.await() }
        delay(60)
        assertEquals(1, synchronized(runCounts) { runCounts["t-paused"] })
        assertEquals(1, synchronized(runCounts) { runCounts["t-planned"] })
        assertEquals(1, synchronized(runCounts) { runCounts["t-ok"] })
        withTimeout(3_000L) { runner.join() }

        // External reset to QUEUED clears settled stamp and allows rescheduling.
        val retryTasks = mutableListOf(task("t-retry", 20, IllustrationAutomationTask.Origin.CURRENT, updatedAt = 10L))
        val retryRuns = AtomicInteger(0)
        val retryFlow = MutableStateFlow(retryTasks.toList())
        val firstHold = CompletableDeferred<Unit>()
        val secondRunDone = CompletableDeferred<Unit>()
        val holdSecond = CompletableDeferred<Unit>()
        val retryRunner = launch(Dispatchers.Default) {
            runAutomationPipeline(
                bookId = 7L,
                planningConcurrency = 1,
                loadTasks = { synchronized(retryTasks) { retryTasks.toList() } },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { item, onPlanningCompleted ->
                    onPlanningCompleted()
                    val n = retryRuns.incrementAndGet()
                    when {
                        n == 1 && item.id == "t-retry" -> {
                            synchronized(retryTasks) {
                                retryTasks[0] = retryTasks[0].copy(status = IllustrationAutomationTask.Status.PAUSED, updatedAt = 15L)
                                retryTasks += task("t-keepalive", 21, IllustrationAutomationTask.Origin.PREGENERATE, updatedAt = 10L)
                            }
                            firstHold.complete(Unit)
                            PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
                        }
                        item.id == "t-keepalive" -> {
                            holdSecond.await()
                            synchronized(retryTasks) { retryTasks[1] = retryTasks[1].copy(status = IllustrationAutomationTask.Status.COMPLETED, updatedAt = 30L) }
                            PipelineTaskAction.COMPLETED
                        }
                        else -> {
                            synchronized(retryTasks) { retryTasks[0] = retryTasks[0].copy(status = IllustrationAutomationTask.Status.COMPLETED, updatedAt = 40L) }
                            secondRunDone.complete(Unit)
                            PipelineTaskAction.COMPLETED
                        }
                    }
                },
                clearLiveProgress = { _, _ -> },
                taskUpdates = retryFlow
            )
        }
        withTimeout(3_000L) { firstHold.await() }
        delay(40)
        assertEquals(2, retryRuns.get())
        synchronized(retryTasks) { retryTasks[0] = retryTasks[0].copy(status = IllustrationAutomationTask.Status.QUEUED, updatedAt = 35L) }
        retryFlow.value = synchronized(retryTasks) { retryTasks.toList() }
        withTimeout(3_000L) { secondRunDone.await() }
        holdSecond.complete(Unit)
        withTimeout(3_000L) { retryRunner.join() }
        assertEquals(3, retryRuns.get())
    }

    @Test
    fun backgroundLlmGateWakesTrailingDualWaiterWhenExclusiveHeadIsCancelled() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest({ now }, { now += it }, baseCooldownMillis = 0L, staggerMillis = 0L)
        val dualAIn = CompletableDeferred<Unit>()
        val releaseDualA = CompletableDeferred<Unit>()
        val dualCEntered = CompletableDeferred<Unit>()

        val dualA = launch(Dispatchers.Default) {
            gate.runWithConcurrency(2) {
                dualAIn.complete(Unit)
                releaseDualA.await()
            }
        }
        withTimeout(3_000L) { dualAIn.await() }

        val exclusiveB = launch(Dispatchers.Default) {
            try {
                gate.run { }
            } catch (_: CancellationException) {
                // Expected
            }
        }
        delay(30)
        val dualC = launch(Dispatchers.Default) {
            gate.runWithConcurrency(2) {
                dualCEntered.complete(Unit)
            }
        }
        delay(30)
        assertTrue("Dual C must wait behind exclusive B", !dualCEntered.isCompleted)

        exclusiveB.cancel()
        exclusiveB.join()
        withTimeout(3_000L) { dualCEntered.await() }
        releaseDualA.complete(Unit)
        listOf(dualA, dualC).joinAll()
    }

    @Test
    fun priorityGateNullCurrentDoesNotFallbackToStaleIsCurrentOriginAndClearBookResets() = runBlocking {
        val gate = ChapterImagePriorityGate()
        gate.setCurrentChapter(bookId = 7L, chapterIndex = null)

        val holderIn = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()
        val order = Collections.synchronizedList(mutableListOf<Int>())

        val holder = launch(Dispatchers.Default) {
            gate.withPermit(1, ImagePriorityRequest(false, 150, bookId = 7L)) {
                holderIn.complete(Unit)
                releaseHolder.await()
            }
        }
        withTimeout(3_000L) { holderIn.await() }

        val ch148Stale = launch(Dispatchers.Default) {
            gate.withPermit(1, ImagePriorityRequest(true, 148, bookId = 7L)) { order += 148 }
        }
        val ch147Pregen = launch(Dispatchers.Default) {
            gate.withPermit(1, ImagePriorityRequest(false, 147, bookId = 7L)) { order += 147 }
        }
        delay(30)
        releaseHolder.complete(Unit)
        listOf(holder, ch148Stale, ch147Pregen).joinAll()
        assertEquals(listOf(147, 148), order)

        gate.registerCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        val woke = CompletableDeferred<Unit>()
        val blocked = launch(Dispatchers.Default) {
            gate.withPermit(1, ImagePriorityRequest(false, 149, bookId = 7L)) { woke.complete(Unit) }
        }
        delay(30)
        assertTrue(!woke.isCompleted)
        gate.clearBook(7L)
        withTimeout(3_000L) { woke.await() }
        blocked.join()
        assertEquals(0, gate.activePermits)
    }

    @Test
    fun concurrencyUpdatesFlowWakesSuspendedSchedulerToStartSecondChapter() = runBlocking {
        val tasks = mutableListOf(
            task("t148", 147, IllustrationAutomationTask.Origin.CURRENT),
            task("t149", 148, IllustrationAutomationTask.Origin.PREGENERATE)
        )
        val concurrency = AtomicInteger(1)
        val concurrencyFlow = MutableStateFlow(1)
        val ch148In = CompletableDeferred<Unit>()
        val ch149In = CompletableDeferred<Unit>()
        val releaseBoth = CompletableDeferred<Unit>()

        val runner = launch(Dispatchers.Default) {
            runAutomationPipeline(
                bookId = 7L,
                planningConcurrency = 1,
                loadTasks = { synchronized(tasks) { tasks.toList() } },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { item, onPlanningCompleted ->
                    if (item.chapterIndex == 147) ch148In.complete(Unit)
                    if (item.chapterIndex == 148) ch149In.complete(Unit)
                    releaseBoth.await()
                    onPlanningCompleted()
                    synchronized(tasks) {
                        val idx = tasks.indexOfFirst { it.id == item.id }
                        if (idx >= 0) tasks[idx] = tasks[idx].copy(status = IllustrationAutomationTask.Status.COMPLETED)
                    }
                    PipelineTaskAction.COMPLETED
                },
                clearLiveProgress = { _, _ -> },
                loadPlanningConcurrency = { concurrency.get() },
                concurrencyUpdates = concurrencyFlow
            )
        }

        withTimeout(3_000L) { ch148In.await() }
        delay(40)
        assertTrue("149 must wait while planningConcurrency == 1", !ch149In.isCompleted)
        concurrency.set(2)
        concurrencyFlow.value = 2
        withTimeout(3_000L) { ch149In.await() }
        releaseBoth.complete(Unit)
        withTimeout(3_000L) { runner.join() }
    }

    @Test
    fun singleChapterCancelledDuringPlanningIsPreciselyCancelledWithoutStoppingSibling() = runBlocking {
        val tasks = mutableListOf(
            task("t148", 147, IllustrationAutomationTask.Origin.CURRENT),
            task("t149", 148, IllustrationAutomationTask.Origin.PREGENERATE)
        )
        val tasksFlow = MutableStateFlow(tasks.toList())
        val ch148Planning = CompletableDeferred<Unit>()
        val ch148Cancelled = CompletableDeferred<Unit>()
        val ch149Completed = CompletableDeferred<Unit>()

        val runner = launch(Dispatchers.Default) {
            val result = runAutomationPipeline(
                bookId = 7L,
                planningConcurrency = 1,
                loadTasks = { synchronized(tasks) { tasks.toList() } },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { item, onPlanningCompleted ->
                    if (item.chapterIndex == 147) {
                        ch148Planning.complete(Unit)
                        try {
                            CompletableDeferred<Unit>().await()
                        } catch (cancelled: CancellationException) {
                            ch148Cancelled.complete(Unit)
                            throw cancelled
                        }
                    }
                    onPlanningCompleted()
                    synchronized(tasks) {
                        val idx = tasks.indexOfFirst { it.id == item.id }
                        if (idx >= 0) tasks[idx] = tasks[idx].copy(status = IllustrationAutomationTask.Status.COMPLETED)
                    }
                    ch149Completed.complete(Unit)
                    PipelineTaskAction.COMPLETED
                },
                clearLiveProgress = { _, _ -> },
                taskUpdates = tasksFlow
            )
            assertEquals(PipelineRunResult.SUCCESS, result)
        }

        withTimeout(3_000L) { ch148Planning.await() }
        delay(30)
        tasksFlow.value = synchronized(tasks) {
            tasks[0] = tasks[0].copy(status = IllustrationAutomationTask.Status.CANCELLED, updatedAt = 99L)
            tasks.toList()
        }
        withTimeout(3_000L) { ch148Cancelled.await() }
        withTimeout(3_000L) { ch149Completed.await() }
        withTimeout(3_000L) { runner.join() }
    }
}
