package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

internal enum class PipelineTaskAction {
    COMPLETED,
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
    val action: PipelineTaskAction
)

/**
 * Chapter-level pipelined scheduler.
 *
 * Keeps at most [planningConcurrency] (1..2) chapters simultaneously in the LLM planning stage
 * and at most `planningConcurrency + 1` chapters active overall. As soon as a chapter invokes
 * `onPlanningCompleted()` (or finishes/fails), its planning slot is released immediately so the
 * next queued chapter starts planning while the earlier chapter finishes drawing.
 *
 * Barriers ([AUTOMATION_BARRIER_STATUSES]) and policy-disabled checks stop launching new chapters
 * without discarding in-flight work from earlier chapters; policy-off cancels active jobs cleanly.
 */
internal suspend fun runAutomationPipeline(
    bookId: Long,
    planningConcurrency: Int,
    loadTasks: suspend (Long) -> List<IllustrationAutomationTask>,
    isPolicyEnabled: suspend (Long) -> Boolean,
    prepareTask: suspend (IllustrationAutomationTask) -> IllustrationAutomationTask,
    disablePolicyIfQueued: suspend (IllustrationAutomationTask) -> Unit,
    runTask: suspend (task: IllustrationAutomationTask, onPlanningCompleted: () -> Unit) -> PipelineTaskAction,
    clearLiveProgress: (Long, Int) -> Unit
): PipelineRunResult = coroutineScope {
    val planningLimit = planningConcurrency.coerceIn(1, 2)
    val maxActiveChapters = planningLimit + 1
    val planningPermits = Semaphore(planningLimit)
    val activeJobs = LinkedHashMap<String, Job>()
    val inFlightChapters = mutableSetOf<Int>()
    val events = Channel<PipelineTaskFinished>(Channel.UNLIMITED)
    val wake = Channel<Unit>(Channel.CONFLATED)

    var stopLaunching = false
    var shouldRetry = false
    var cancelActiveForPolicyOff = false

    fun drainFinishedEvents() {
        while (true) {
            val event = events.tryReceive().getOrNull() ?: break
            activeJobs.remove(event.taskId)
            inFlightChapters.remove(event.chapterIndex)
            when (event.action) {
                PipelineTaskAction.COMPLETED -> Unit
                PipelineTaskAction.STOP_QUEUE -> {
                    stopLaunching = true
                }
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

    while (true) {
        drainFinishedEvents()

        if (cancelActiveForPolicyOff) {
            activeJobs.values.toList().forEach { it.cancel() }
        }

        if (!stopLaunching && !cancelActiveForPolicyOff) {
            val ordered = orderedAutomationTasks(loadTasks(bookId))
            val head = ordered.firstOrNull()
            if (head != null && head.status in AUTOMATION_BARRIER_STATUSES) {
                stopLaunching = true
            } else {
                while (!stopLaunching && activeJobs.size < maxActiveChapters && planningPermits.tryAcquire()) {
                    val candidate = ordered.firstOrNull { task -> task.chapterIndex !in inFlightChapters }
                    if (candidate == null) {
                        planningPermits.release()
                        break
                    }
                    if (candidate.status in AUTOMATION_BARRIER_STATUSES) {
                        planningPermits.release()
                        stopLaunching = true
                        break
                    }
                    val runnable = prepareTask(candidate)
                    val enabled = isPolicyEnabled(runnable.bookId)
                    if (!enabled) {
                        planningPermits.release()
                        if (runnable.status == IllustrationAutomationTask.Status.QUEUED) {
                            disablePolicyIfQueued(runnable)
                        }
                        stopLaunching = true
                        cancelActiveForPolicyOff = true
                        activeJobs.values.toList().forEach { it.cancel() }
                        break
                    }
                    inFlightChapters += runnable.chapterIndex
                    val permitReleased = AtomicBoolean(false)
                    val releasePermit: () -> Unit = {
                        if (permitReleased.compareAndSet(false, true)) {
                            planningPermits.release()
                            wake.trySend(Unit)
                        }
                    }
                    val job = launch {
                        try {
                            val action = runTask(runnable, releasePermit)
                            events.trySend(PipelineTaskFinished(runnable.id, runnable.chapterIndex, action))
                        } catch (cancelled: CancellationException) {
                            events.trySend(
                                PipelineTaskFinished(runnable.id, runnable.chapterIndex, PipelineTaskAction.STOP_QUEUE)
                            )
                            throw cancelled
                        } finally {
                            releasePermit()
                            clearLiveProgress(runnable.bookId, runnable.chapterIndex)
                            wake.trySend(Unit)
                        }
                    }
                    activeJobs[runnable.id] = job
                }
            }
        }

        drainFinishedEvents()
        if (activeJobs.isEmpty()) {
            return@coroutineScope if (shouldRetry) PipelineRunResult.RETRY else PipelineRunResult.SUCCESS
        }
        wake.receive()
    }
    @Suppress("UNREACHABLE_CODE")
    PipelineRunResult.SUCCESS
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
    onPlanningCompleted: () -> Unit
): PipelineTaskAction {
    val policy = repository.policy(task.bookId)
    onForeground(AutomationForegroundState(task.chapterIndex, AutomationForegroundStage.PREPARING, chapterTitle = chapterTitle))
    val reporter = IllustrationAutomationWorker.ProgressReporter(
        task, policy, repository, context, chapterTitle = chapterTitle, onForeground = onForeground
    )
    val outcome = try {
        val result = processor.process(task, policy, reporter, onPlanningCompleted)
        reporter.finish(result)
        result
    } catch (_: IllustrationAutomationWorker.AutomationStoppedException) {
        withContext(NonCancellable) { reporter.ensureStoppedOutOfActiveState() }
        val policyStillOn = runCatching { isPolicyEnabled(task.bookId) }.getOrDefault(false)
        val taskCancelled = runCatching {
            repository.task(task.id)?.status == IllustrationAutomationTask.Status.CANCELLED
        }.getOrDefault(false)
        return if (policyStillOn && taskCancelled) PipelineTaskAction.COMPLETED else PipelineTaskAction.STOP_QUEUE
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
            PipelineTaskAction.TERMINAL_SUCCESS
        }
    }
    return when {
        outcome == IllustrationAutomationOutcome.COMPLETED -> PipelineTaskAction.COMPLETED
        outcome != IllustrationAutomationOutcome.UNKNOWN_RESULT -> PipelineTaskAction.TERMINAL_SUCCESS
        runAttemptCount < AUTOMATION_MAX_RETRY_ATTEMPTS -> PipelineTaskAction.RETRY
        else -> {
            reporter.markFailed(reporter.lastError().ifBlank {
                context.getString(R.string.v134_engine_error_unknown)
            })
            PipelineTaskAction.TERMINAL_SUCCESS
        }
    }
}
