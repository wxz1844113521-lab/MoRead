package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PipelineTaskAction {
    COMPLETED,
    SINGLE_CHAPTER_TERMINAL,
    STOP_QUEUE,
    DEFERRED,
    RETRY,
    TERMINAL_SUCCESS
}

internal enum class PipelineRunResult {
    SUCCESS,
    RETRY
}

private data class PipelineTaskFinished(
    val taskId: String,
    val chapterIndex: Int,
    val action: PipelineTaskAction,
    val origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.PREGENERATE,
    val failed: Boolean = false,
    val errorMessage: String = ""
)

/**
 * Chapter-level pipelined scheduler with live queue/concurrency observation and safe single-chapter
 * cancellation and terminal handling.
 *
 * - Listens to [taskUpdates] to wake on new/promoted chapters and to cancel only the specific
 *   active chapter coroutine when that task turns `CANCELLED` in storage.
 * - Listens to [concurrencyUpdates] (and re-reads [loadPlanningConcurrency]) so runtime changes
 *   between 1 and 2 planning slots wake the scheduler immediately.
 * - Single-chapter terminal outcomes ([PipelineTaskAction.SINGLE_CHAPTER_TERMINAL]) record the
 *   persisted `(status, updatedAt)` stamp so `PAUSED` / `PLANNED` tasks never busy-restart until
 *   externally reset to `QUEUED` or updated.
 */
internal suspend fun runAutomationPipeline(
    bookId: Long,
    planningConcurrency: Int,
    loadTasks: suspend (Long) -> List<IllustrationAutomationTask>,
    isPolicyEnabled: suspend (Long) -> Boolean,
    prepareTask: suspend (IllustrationAutomationTask) -> IllustrationAutomationTask,
    disablePolicyIfQueued: suspend (IllustrationAutomationTask) -> Unit,
    runTask: suspend (task: IllustrationAutomationTask, onPlanningCompleted: () -> Unit) -> PipelineTaskAction,
    clearLiveProgress: (Long, Int) -> Unit,
    taskUpdates: Flow<List<IllustrationAutomationTask>>? = null,
    loadPlanningConcurrency: suspend () -> Int = { planningConcurrency },
    loadMaxActiveChapters: suspend (Int) -> Int = { it + 1 },
    priorityGate: ChapterImagePriorityGate? = null,
    onCurrentChapterChanged: suspend (Int?) -> Unit = {},
    onChapterFinished: suspend (Int) -> Unit = {},
    concurrencyUpdates: Flow<Int>? = null,
    isDailyLimitReached: suspend (Long) -> Boolean = { false },
    onDailyLimitReached: suspend (Long) -> Unit = {},
    circuitBreakerThreshold: (Long) -> Int? = { null },
    onCircuitBreakerTripped: suspend (Long, String) -> Unit = { _, _ -> },
    onPipelineEnded: suspend (Long) -> Unit = {},
    isTaskFailed: suspend (String) -> String? = { null }
): PipelineRunResult = coroutineScope {
    val activeJobsLock = Any()
    val activeJobs = LinkedHashMap<String, Job>()
    val singleCancelledTaskIds = mutableSetOf<String>()
    val inFlightChapters = mutableSetOf<Int>()
    val pendingSettledIds = mutableSetOf<String>()
    val settledTaskStamps = mutableMapOf<String, Pair<IllustrationAutomationTask.Status, Long>>()
    val events = Channel<PipelineTaskFinished>(Channel.UNLIMITED)
    val wake = Channel<Unit>(Channel.CONFLATED)
    val planningLock = Any()
    var inPlanningCount = 0

    var stopLaunching = false
    var stopPregenerate = false
    var shouldRetry = false
    var cancelActiveForPolicyOff = false
    var dailyLimitNotified = false
    var circuitBreakerNotified = false
    val failureTracker = ConsecutiveFailureTracker(
        threshold = circuitBreakerThreshold(bookId) ?: 0
    )

    suspend fun syncCurrentChapterFrom(tasks: List<IllustrationAutomationTask>) {
        val ordered = orderedAutomationTasks(tasks)
        val current = ordered.firstOrNull {
            it.origin == IllustrationAutomationTask.Origin.CURRENT &&
                it.status !in AUTOMATION_BARRIER_STATUSES
        }
        val currentIdx = current?.chapterIndex
        priorityGate?.setCurrentChapter(bookId, currentIdx)
        onCurrentChapterChanged(currentIdx)
    }

    fun tryReservePlanningSlot(limit: Int): Boolean = synchronized(planningLock) {
        if (inPlanningCount < limit) {
            inPlanningCount++
            true
        } else {
            false
        }
    }

    fun releasePlanningSlot(notifyWake: Boolean = true) {
        synchronized(planningLock) {
            inPlanningCount = (inPlanningCount - 1).coerceAtLeast(0)
        }
        if (notifyWake) wake.trySend(Unit)
    }

    fun activeJobCount(): Int = synchronized(activeJobsLock) { activeJobs.size }

    fun activeJobsSnapshot(): List<Job> = synchronized(activeJobsLock) { activeJobs.values.toList() }

    suspend fun drainFinishedEvents() {
        while (true) {
            val event = events.tryReceive().getOrNull() ?: break
            synchronized(activeJobsLock) {
                activeJobs.remove(event.taskId)
                singleCancelledTaskIds.remove(event.taskId)
            }
            inFlightChapters.remove(event.chapterIndex)
            when (event.action) {
                PipelineTaskAction.COMPLETED -> {
                    settledTaskStamps.remove(event.taskId)
                    pendingSettledIds.remove(event.taskId)
                    failureTracker.onCompleted()
                }
                PipelineTaskAction.SINGLE_CHAPTER_TERMINAL -> {
                    pendingSettledIds += event.taskId
                    val failureReason = if (event.failed) event.errorMessage
                        else isTaskFailed(event.taskId)
                    if (failureReason != null && event.origin == IllustrationAutomationTask.Origin.PREGENERATE) {
                        val threshold = circuitBreakerThreshold(bookId)
                        if (threshold != null && threshold > 0 && failureTracker.onFailed(threshold)) {
                            stopPregenerate = true
                            if (!circuitBreakerNotified) {
                                circuitBreakerNotified = true
                                onCircuitBreakerTripped(bookId, failureReason)
                            }
                        }
                    }
                }
                PipelineTaskAction.STOP_QUEUE,
                PipelineTaskAction.DEFERRED,
                PipelineTaskAction.TERMINAL_SUCCESS -> {
                    stopLaunching = true
                }
                PipelineTaskAction.RETRY -> {
                    stopLaunching = true
                    shouldRetry = true
                }
            }
        }
    }

    fun refreshSettledStamps(tasks: List<IllustrationAutomationTask>) {
        val byId = tasks.associateBy { it.id }
        if (pendingSettledIds.isNotEmpty()) {
            val iterator = pendingSettledIds.iterator()
            while (iterator.hasNext()) {
                val id = iterator.next()
                val stored = byId[id]
                if (stored != null &&
                    stored.status != IllustrationAutomationTask.Status.COMPLETED &&
                    stored.status != IllustrationAutomationTask.Status.CANCELLED &&
                    stored.status != IllustrationAutomationTask.Status.QUEUED
                ) {
                    settledTaskStamps[id] = stored.status to stored.updatedAt
                }
                iterator.remove()
            }
        }
        val stale = settledTaskStamps.entries.filter { (id, stamp) ->
            val stored = byId[id]
            stored == null ||
                stored.status == IllustrationAutomationTask.Status.QUEUED ||
                stored.updatedAt > stamp.second
        }.map { it.key }
        stale.forEach { settledTaskStamps.remove(it) }
    }

    val observerJob = taskUpdates?.let { updates ->
        launch {
            updates.collect { snapshot ->
                val toCancel = synchronized(activeJobsLock) {
                    snapshot.mapNotNull { task ->
                        if (task.status == IllustrationAutomationTask.Status.CANCELLED && task.id in activeJobs) {
                            singleCancelledTaskIds += task.id
                            activeJobs[task.id]
                        } else null
                    }
                }
                toCancel.forEach { it.cancel() }
                syncCurrentChapterFrom(snapshot)
                wake.trySend(Unit)
            }
        }
    }

    val concurrencyObserverJob = concurrencyUpdates?.let { updates ->
        launch {
            updates.collect {
                wake.trySend(Unit)
            }
        }
    }

    try {
        while (true) {
            drainFinishedEvents()

            if (cancelActiveForPolicyOff) {
                activeJobsSnapshot().forEach { it.cancel() }
            }

            if (!stopLaunching && !stopPregenerate && !cancelActiveForPolicyOff) {
                if (isDailyLimitReached(bookId)) {
                    stopPregenerate = true
                    if (!dailyLimitNotified) {
                        dailyLimitNotified = true
                        onDailyLimitReached(bookId)
                    }
                }
            }

            if (!stopLaunching && !cancelActiveForPolicyOff) {
                val planningLimit = loadPlanningConcurrency().coerceIn(1, 4)
                val maxActiveChapters = loadMaxActiveChapters(planningLimit).coerceIn(planningLimit, 6)
                val latestTasks = loadTasks(bookId)
                refreshSettledStamps(latestTasks)
                syncCurrentChapterFrom(latestTasks)
                val ordered = orderedAutomationTasks(latestTasks)

                while (!stopLaunching && activeJobCount() < maxActiveChapters) {
                    if (!stopPregenerate && isDailyLimitReached(bookId)) {
                        stopPregenerate = true
                        if (!dailyLimitNotified) {
                            dailyLimitNotified = true
                            onDailyLimitReached(bookId)
                        }
                    }
                    val candidate = ordered.firstOrNull { task ->
                        task.chapterIndex !in inFlightChapters &&
                            task.status !in AUTOMATION_BARRIER_STATUSES &&
                            task.id !in settledTaskStamps &&
                            (!stopPregenerate || task.origin == IllustrationAutomationTask.Origin.CURRENT)
                    } ?: break
                    if (!tryReservePlanningSlot(planningLimit)) break
                    val (runnable, enabled) = try {
                        val prepared = prepareTask(candidate)
                        prepared to isPolicyEnabled(prepared.bookId)
                    } catch (error: Throwable) {
                        releasePlanningSlot(notifyWake = false)
                        throw error
                    }
                    if (!enabled) {
                        releasePlanningSlot(notifyWake = false)
                        if (runnable.status == IllustrationAutomationTask.Status.QUEUED) {
                            disablePolicyIfQueued(runnable)
                        }
                        stopLaunching = true
                        cancelActiveForPolicyOff = true
                        activeJobsSnapshot().forEach { it.cancel() }
                        break
                    }
                    inFlightChapters += runnable.chapterIndex
                    priorityGate?.registerActiveChapter(runnable.bookId, runnable.chapterIndex)
                    val permitReleased = AtomicBoolean(false)
                    val releasePermit: () -> Unit = {
                        if (permitReleased.compareAndSet(false, true)) {
                            releasePlanningSlot(notifyWake = true)
                        }
                    }
                    val entered = AtomicBoolean(false)
                    val preStartCleaned = AtomicBoolean(false)
                    val job = launch(start = CoroutineStart.LAZY) {
                        entered.set(true)
                        try {
                            val action = runTask(runnable, releasePermit)
                            events.trySend(PipelineTaskFinished(runnable.id, runnable.chapterIndex, action, runnable.origin))
                        } catch (cancelled: CancellationException) {
                            val singleCancelled = synchronized(activeJobsLock) {
                                runnable.id in singleCancelledTaskIds
                            }
                            if (singleCancelled) {
                                events.trySend(
                                    PipelineTaskFinished(
                                        runnable.id,
                                        runnable.chapterIndex,
                                        PipelineTaskAction.SINGLE_CHAPTER_TERMINAL,
                                        runnable.origin
                                    )
                                )
                            } else {
                                events.trySend(
                                    PipelineTaskFinished(runnable.id, runnable.chapterIndex, PipelineTaskAction.STOP_QUEUE, runnable.origin)
                                )
                                throw cancelled
                            }
                        } finally {
                            releasePermit()
                            priorityGate?.unregisterActiveChapter(runnable.bookId, runnable.chapterIndex)
                            clearLiveProgress(runnable.bookId, runnable.chapterIndex)
                            withContext(NonCancellable) { onChapterFinished(runnable.chapterIndex) }
                            wake.trySend(Unit)
                        }
                    }
                    synchronized(activeJobsLock) {
                        activeJobs[runnable.id] = job
                    }
                    job.invokeOnCompletion { cause ->
                        if (cause != null && !entered.get() && preStartCleaned.compareAndSet(false, true)) {
                            releasePermit()
                            priorityGate?.unregisterActiveChapter(runnable.bookId, runnable.chapterIndex)
                            clearLiveProgress(runnable.bookId, runnable.chapterIndex)
                            val singleCancelled = synchronized(activeJobsLock) {
                                runnable.id in singleCancelledTaskIds
                            }
                            events.trySend(
                                PipelineTaskFinished(
                                    runnable.id,
                                    runnable.chapterIndex,
                                    if (singleCancelled) PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
                                    else PipelineTaskAction.STOP_QUEUE,
                                    runnable.origin
                                )
                            )
                            wake.trySend(Unit)
                        }
                    }
                    if (!job.isCancelled && !job.isCompleted) {
                        job.start()
                    }
                }
            }

            drainFinishedEvents()
            if (activeJobCount() == 0) {
                return@coroutineScope if (shouldRetry) PipelineRunResult.RETRY else PipelineRunResult.SUCCESS
            }
            wake.receive()
        }
        @Suppress("UNREACHABLE_CODE")
        PipelineRunResult.SUCCESS
    } finally {
        observerJob?.cancel()
        concurrencyObserverJob?.cancel()
        priorityGate?.clearBook(bookId)
        withContext(NonCancellable) { onPipelineEnded(bookId) }
    }
}

/** Resets interrupted/unknown task statuses to a runnable attempt while preserving session history. */
internal suspend fun prepareRunnableAutomationTask(
    task: IllustrationAutomationTask,
    repository: IllustrationAutomationRepository
): IllustrationAutomationTask {
    val needsReset = task.status in setOf(
        IllustrationAutomationTask.Status.ANALYZING,
        IllustrationAutomationTask.Status.GENERATING,
        IllustrationAutomationTask.Status.UNKNOWN_RESULT
    )
    if (!needsReset) return task
    val reset = task.copy(
        status = if (task.sessionId.isBlank()) IllustrationAutomationTask.Status.QUEUED
        else IllustrationAutomationTask.Status.PLANNED,
        error = "",
        updatedAt = System.currentTimeMillis()
    )
    repository.saveProgress(
        reset.copy(error = "Retrying as a new attempt; previous versions remain in session history")
    )
    return reset
}

/** Executes one pipeline chapter task and maps outcome/exception into the next scheduler action. */
internal suspend fun executeAutomationPipelineTask(
    context: Context,
    task: IllustrationAutomationTask,
    repository: IllustrationAutomationRepository,
    processor: IllustrationAutomationProcessor,
    runAttemptCount: Int,
    chapterTitle: String,
    isPolicyEnabled: suspend (Long) -> Boolean,
    onForeground: suspend (AutomationForegroundState) -> Unit,
    onPlanningCompleted: () -> Unit,
    bookTitle: String = ""
): PipelineTaskAction {
    val policy = repository.policy(task.bookId)
    onForeground(AutomationForegroundState(task.chapterIndex, AutomationForegroundStage.PREPARING, chapterTitle = chapterTitle))
    val reporter = IllustrationAutomationWorker.ProgressReporter(
        task, policy, repository, context, chapterTitle = chapterTitle, onForeground = onForeground, bookTitle = bookTitle
    )
    val outcome = try {
        val result = processor.process(task, policy, reporter, onPlanningCompleted)
        reporter.finish(result)
        result
    } catch (_: PreGenDailyLimitReachedException) {
        withContext(NonCancellable) { reporter.ensureStoppedOutOfActiveState() }
        return PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
    } catch (_: IllustrationAutomationWorker.AutomationStoppedException) {
        withContext(NonCancellable) { reporter.ensureStoppedOutOfActiveState() }
        val policyStillOn = runCatching { isPolicyEnabled(task.bookId) }.getOrDefault(false)
        val taskCancelled = runCatching {
            repository.task(task.id)?.status == IllustrationAutomationTask.Status.CANCELLED
        }.getOrDefault(false)
        return when {
            !policyStillOn -> PipelineTaskAction.STOP_QUEUE
            taskCancelled -> PipelineTaskAction.COMPLETED
            else -> PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
        }
    } catch (cancelled: CancellationException) {
        withContext(NonCancellable) { reporter.markUnknownIfRequestMayBeInFlight() }
        throw cancelled
    } catch (failure: Exception) {
        val reason = automationFailureReason(context, failure)
        return if (shouldRetryAutomationFailure(failure, runAttemptCount)) {
            reporter.markUnknownIfRequestMayBeInFlight()
            reporter.recordFailure(reason)
            PipelineTaskAction.RETRY
        } else {
            reporter.markFailed(reason)
            PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
        }
    }
    return when {
        outcome == IllustrationAutomationOutcome.COMPLETED -> PipelineTaskAction.COMPLETED
        outcome != IllustrationAutomationOutcome.UNKNOWN_RESULT -> PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
        runAttemptCount < AUTOMATION_MAX_RETRY_ATTEMPTS -> PipelineTaskAction.RETRY
        else -> {
            reporter.markFailed(reporter.lastError().ifBlank {
                context.getString(R.string.v134_engine_error_unknown)
            })
            PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
        }
    }
}
