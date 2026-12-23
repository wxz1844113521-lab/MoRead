package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.ChapterLiveProgressTracker
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V13910ConcurrencySchedulingTest {

    private fun task(
        id: String,
        chapterIndex: Int,
        origin: IllustrationAutomationTask.Origin,
        status: IllustrationAutomationTask.Status = IllustrationAutomationTask.Status.QUEUED,
        updatedAt: Long = chapterIndex.toLong()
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
    fun schedulerWakesImmediatelyOnTaskFlowUpdateAndHonorsDynamicConcurrencyChange() = runBlocking {
        val tasksFlow = MutableStateFlow(
            listOf(task("t148", 147, IllustrationAutomationTask.Origin.CURRENT))
        )
        val concurrency = AtomicInteger(1)
        val ch148Entered = CompletableDeferred<Unit>()
        val ch149Entered = CompletableDeferred<Unit>()
        val releaseAll = CompletableDeferred<Unit>()
        val started = CopyOnWriteArrayList<Int>()

        val runner = launch(Dispatchers.Default) {
            val result = runAutomationPipeline(
                bookId = 7L,
                planningConcurrency = 1,
                loadTasks = { tasksFlow.value },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { item, onPlanningCompleted ->
                    started += item.chapterIndex
                    if (item.chapterIndex == 147) ch148Entered.complete(Unit)
                    if (item.chapterIndex == 148) ch149Entered.complete(Unit)
                    releaseAll.await()
                    onPlanningCompleted()
                    tasksFlow.value = tasksFlow.value.map {
                        if (it.id == item.id) it.copy(status = IllustrationAutomationTask.Status.COMPLETED) else it
                    }
                    PipelineTaskAction.COMPLETED
                },
                clearLiveProgress = { _, _ -> },
                taskUpdates = tasksFlow,
                loadPlanningConcurrency = { concurrency.get() }
            )
            assertEquals(PipelineRunResult.SUCCESS, result)
        }

        withTimeout(3_000L) { ch148Entered.await() }
        // Raise concurrency dynamically from 1 -> 2 and insert a newly queued chapter 149.
        concurrency.set(2)
        tasksFlow.value = tasksFlow.value + task("t149", 148, IllustrationAutomationTask.Origin.PREGENERATE)
        // Chapter 149 must start planning immediately while chapter 148 is still holding its planning slot.
        withTimeout(3_000L) { ch149Entered.await() }
        assertTrue(started.containsAll(listOf(147, 148)))
        releaseAll.complete(Unit)
        withTimeout(3_000L) { runner.join() }
    }

    @Test
    fun singleChapterFailureDoesNotFreezeSubsequentQueuedChapters() = runBlocking {
        val tasks = mutableListOf(
            task("t1", 10, IllustrationAutomationTask.Origin.CURRENT),
            task("t2", 11, IllustrationAutomationTask.Origin.PREGENERATE),
            task("t3", 12, IllustrationAutomationTask.Origin.PREGENERATE)
        )
        val started = CopyOnWriteArrayList<Int>()
        val result = runAutomationPipeline(
            bookId = 7L,
            planningConcurrency = 1,
            loadTasks = { synchronized(tasks) { tasks.toList() } },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { item, onPlanningCompleted ->
                started += item.chapterIndex
                onPlanningCompleted()
                val failed = item.chapterIndex == 10
                synchronized(tasks) {
                    val idx = tasks.indexOfFirst { it.id == item.id }
                    if (idx >= 0) {
                        tasks[idx] = tasks[idx].copy(
                            status = if (failed) IllustrationAutomationTask.Status.FAILED
                            else IllustrationAutomationTask.Status.COMPLETED
                        )
                    }
                }
                if (failed) PipelineTaskAction.SINGLE_CHAPTER_TERMINAL else PipelineTaskAction.COMPLETED
            },
            clearLiveProgress = { _, _ -> }
        )
        assertEquals(PipelineRunResult.SUCCESS, result)
        assertEquals(listOf(10, 11, 12), started.toList())
    }

    @Test
    fun priorityGateDynamicallyReprioritizesOnPageTurnAndReservesFastLaneWithoutDeadlock() = runBlocking {
        // Part A: Page turn 148 -> 149 dynamically promotes 149 ahead of 148.
        val gate = ChapterImagePriorityGate()
        gate.setCurrentChapter(bookId = 7L, chapterIndex = 148)
        val holderIn = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()
        val order = Collections.synchronizedList(mutableListOf<Int>())

        val holder = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, ImagePriorityRequest(true, 148, bookId = 7L)) {
                holderIn.complete(Unit)
                releaseHolder.await()
            }
        }
        holderIn.await()

        val ch148Waiter = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, ImagePriorityRequest(true, 148, bookId = 7L)) {
                order += 148
            }
        }
        val ch149Waiter = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, ImagePriorityRequest(false, 149, bookId = 7L)) {
                order += 149
            }
        }
        delay(30)
        // Reader flips to chapter 149 while both are waiting.
        gate.setCurrentChapter(bookId = 7L, chapterIndex = 149)
        releaseHolder.complete(Unit)
        listOf(holder, ch148Waiter, ch149Waiter).joinAll()
        assertEquals(listOf(149, 148), order)

        // Part B: Fast lane with maxPermits = 2 reserves 1 slot for active CURRENT while PREGENERATE runs.
        val laneGate = ChapterImagePriorityGate()
        laneGate.registerCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        val pregen1Entered = CompletableDeferred<Unit>()
        val pregen2Entered = CompletableDeferred<Unit>()
        val currentEntered = CompletableDeferred<Unit>()
        val releasePregen1 = CompletableDeferred<Unit>()

        val p1 = launch(Dispatchers.Default) {
            laneGate.withPermit(2, ImagePriorityRequest(false, 149, bookId = 7L)) {
                pregen1Entered.complete(Unit)
                releasePregen1.await()
            }
        }
        withTimeout(3_000L) { pregen1Entered.await() }
        val p2 = launch(Dispatchers.Default) {
            laneGate.withPermit(2, ImagePriorityRequest(false, 149, bookId = 7L)) {
                pregen2Entered.complete(Unit)
            }
        }
        delay(40)
        assertTrue("Second PREGENERATE slot must stay reserved for CURRENT", !pregen2Entered.isCompleted)

        // CURRENT immediately takes the reserved 2nd slot.
        val c1 = launch(Dispatchers.Default) {
            laneGate.withPermit(2, ImagePriorityRequest(true, 148, bookId = 7L)) {
                currentEntered.complete(Unit)
            }
        }
        withTimeout(3_000L) { currentEntered.await() }
        c1.join()
        // Once CURRENT unregisters active, waiting PREGENERATE is woken cleanly with zero deadlock.
        laneGate.unregisterCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        withTimeout(3_000L) { pregen2Entered.await() }
        releasePregen1.complete(Unit)
        listOf(p1, p2).joinAll()
        assertEquals(0, laneGate.activePermits)

        // Part C: maxPermits = 1 blocks PREGENERATE while CURRENT is planning, wakes once unregistered.
        val singleGate = ChapterImagePriorityGate()
        singleGate.registerCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        val singlePregenEntered = CompletableDeferred<Unit>()
        val sp = launch(Dispatchers.Default) {
            singleGate.withPermit(1, ImagePriorityRequest(false, 149, bookId = 7L)) {
                singlePregenEntered.complete(Unit)
            }
        }
        delay(40)
        assertTrue("PREGENERATE must wait while CURRENT is active on single lane", !singlePregenEntered.isCompleted)
        singleGate.unregisterCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        withTimeout(3_000L) { singlePregenEntered.await() }
        sp.join()
        assertEquals(0, singleGate.activePermits)
    }

    @Test
    fun backgroundLlmGateUnifiesExclusiveAndDualPermitsAndStaggersDualStarts() = runBlocking {
        var now = 0L
        val sleeps = Collections.synchronizedList(mutableListOf<Long>())
        val startTimes = Collections.synchronizedList(mutableListOf<Long>())
        val firstStartRecorded = CompletableDeferred<Unit>()
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { ms ->
                sleeps += ms
                firstStartRecorded.await()
                now += ms
            },
            baseCooldownMillis = 0L,
            staggerMillis = 800L
        )
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val dual1In = CompletableDeferred<Unit>()
        val dual2In = CompletableDeferred<Unit>()
        val releaseDual = CompletableDeferred<Unit>()

        val dualJobs = List(2) { idx ->
            launch(Dispatchers.Default) {
                gate.runWithConcurrency(2) {
                    val recorded = now
                    startTimes += recorded
                    firstStartRecorded.complete(Unit)
                    val cur = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, cur) }
                    if (idx == 0) dual1In.complete(Unit) else dual2In.complete(Unit)
                    releaseDual.await()
                    active.decrementAndGet()
                }
            }
        }
        val exclusiveEntered = CompletableDeferred<Unit>()
        withTimeout(3_000L) { dual1In.await(); dual2In.await() }
        val exclusiveJob = launch(Dispatchers.Default) {
            gate.run {
                val cur = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, cur) }
                exclusiveEntered.complete(Unit)
                delay(10)
                active.decrementAndGet()
            }
        }
        delay(40)
        assertTrue("Exclusive run() must wait while dual calls are in flight", !exclusiveEntered.isCompleted)
        assertEquals(2, maxActive.get())
        assertTrue("Dual starts must be staggered by 800ms, got $sleeps / $startTimes", sleeps.contains(800L))
        assertEquals(800L, startTimes[1] - startTimes[0])

        releaseDual.complete(Unit)
        withTimeout(3_000L) { exclusiveEntered.await() }
        (dualJobs + exclusiveJob).joinAll()
        assertEquals(2, maxActive.get())
    }

    @Test
    fun liveProgressTrackerDeduplicatesRepeatedRequestKeyUpdates() {
        val tracker = ChapterLiveProgressTracker()
        tracker.imageRequestStarted(7L, 148, count = 1, totalHint = 4, nowMs = 100L, requestKey = "req-1")
        tracker.imageRequestStarted(7L, 148, count = 1, totalHint = 4, nowMs = 110L, requestKey = "req-1")
        assertEquals(1, tracker.progressFor(7L, 148)?.inFlightImages)

        tracker.imageRequestStarted(7L, 148, count = 1, totalHint = 4, nowMs = 120L, requestKey = "req-2")
        assertEquals(2, tracker.progressFor(7L, 148)?.inFlightImages)

        tracker.imageRequestFinished(7L, 148, count = 1, nowMs = 200L, requestKey = "req-1")
        tracker.imageRequestFinished(7L, 148, count = 1, nowMs = 210L, requestKey = "req-1")
        assertEquals(1, tracker.progressFor(7L, 148)?.inFlightImages)

        tracker.imageRequestFinished(7L, 148, count = 1, nowMs = 220L, requestKey = "req-2")
        assertEquals(0, tracker.progressFor(7L, 148)?.inFlightImages)
    }

    @Test
    fun foregroundArbiterLocksDisplayOnCurrentChapterAndFallsBackWhenFinished() {
        val arbiter = AutomationForegroundArbiter()
        arbiter.updateCurrentChapter(148)

        val currentDrawing = AutomationForegroundState(148, AutomationForegroundStage.GENERATING, generated = 2, expected = 4)
        assertEquals(currentDrawing, arbiter.report(currentDrawing))

        // Pregenerate chapter preparing/analyzing must NOT overwrite CURRENT chapter notification.
        val pregenAnalyzing = AutomationForegroundState(149, AutomationForegroundStage.ANALYZING)
        assertNull(arbiter.report(pregenAnalyzing))
        val pregenPreparing = AutomationForegroundState(149, AutomationForegroundStage.PREPARING)
        assertNull(arbiter.report(pregenPreparing))

        // Duplicate state emission is suppressed.
        assertNull(arbiter.report(currentDrawing))

        // Flipping CURRENT to 149 immediately promotes 149's state.
        assertEquals(pregenPreparing, arbiter.updateCurrentChapter(149))

        // Removing 149 falls back cleanly to 148.
        assertEquals(currentDrawing, arbiter.remove(149))
        assertNull(arbiter.remove(148))
    }

    @Test
    fun priorityGateCapsPregenerateToSingleSlotWhenMaxPermitsIsFourAndCurrentIsActive() = runBlocking {
        val gate = ChapterImagePriorityGate()
        gate.registerCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        val pregen1In = CompletableDeferred<Unit>()
        val pregen2In = CompletableDeferred<Unit>()
        val pregen3In = CompletableDeferred<Unit>()
        val releasePregen1 = CompletableDeferred<Unit>()
        val currentEntered = AtomicInteger(0)
        val releaseCurrent = CompletableDeferred<Unit>()
        val allThreeCurrentIn = CompletableDeferred<Unit>()

        val p1 = launch(Dispatchers.Default) {
            gate.withPermit(4, ImagePriorityRequest(false, 149, bookId = 7L)) {
                pregen1In.complete(Unit)
                releasePregen1.await()
            }
        }
        withTimeout(3_000L) { pregen1In.await() }
        val p2 = launch(Dispatchers.Default) {
            gate.withPermit(4, ImagePriorityRequest(false, 149, bookId = 7L)) {
                pregen2In.complete(Unit)
            }
        }
        val p3 = launch(Dispatchers.Default) {
            gate.withPermit(4, ImagePriorityRequest(false, 150, bookId = 7L)) {
                pregen3In.complete(Unit)
            }
        }
        delay(40)
        assertTrue("Second PREGENERATE must wait when CURRENT is active (maxPermits=4)", !pregen2In.isCompleted)
        assertTrue("Third PREGENERATE must wait when CURRENT is active (maxPermits=4)", !pregen3In.isCompleted)
        assertEquals(1, gate.activePermits)

        // All 3 remaining slots must be immediately usable by CURRENT concurrently.
        val currentJobs = List(3) {
            launch(Dispatchers.Default) {
                gate.withPermit(4, ImagePriorityRequest(true, 148, bookId = 7L)) {
                    if (currentEntered.incrementAndGet() == 3) allThreeCurrentIn.complete(Unit)
                    releaseCurrent.await()
                }
            }
        }
        withTimeout(3_000L) { allThreeCurrentIn.await() }
        assertEquals(4, gate.activePermits)
        releaseCurrent.complete(Unit)
        currentJobs.joinAll()

        // Once CURRENT finishes, waiting PREGENERATE tasks immediately unlock full concurrency.
        gate.unregisterCurrentChapterActive(bookId = 7L, chapterIndex = 148)
        withTimeout(3_000L) {
            pregen2In.await()
            pregen3In.await()
        }
        releasePregen1.complete(Unit)
        listOf(p1, p2, p3).joinAll()
        assertEquals(0, gate.activePermits)
    }
}
