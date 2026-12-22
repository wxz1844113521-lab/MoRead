package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.library.LibraryRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.LocalDate

@EntryPoint
@InstallIn(SingletonComponent::class)
interface IllustrationAutomationEntryPoint {
    fun automationRepository(): IllustrationAutomationRepository
    fun automationProcessor(): IllustrationAutomationProcessor
    fun automationScheduler(): IllustrationAutomationScheduler
    fun libraryRepository(): LibraryRepository
}

class IllustrationAutomationWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {
    private val dependencies: IllustrationAutomationEntryPoint by lazy {
        EntryPointAccessors.fromApplication(
            applicationContext,
            IllustrationAutomationEntryPoint::class.java
        )
    }

    override suspend fun doWork(): Result {
        val repository = dependencies.automationRepository()
        val taskId = inputData.getString(INPUT_TASK_ID)?.takeIf(String::isNotBlank)
        val bookId = inputData.getLong(INPUT_BOOK_ID, 0L).takeIf { it > 0L }
            ?: taskId?.let { repository.task(it)?.bookId }
            ?: return Result.success()

        while (true) {
            val task = orderedAutomationTasks(repository.scheduledTasks(bookId)).firstOrNull()
                ?: return Result.success()
            if (task.status in AUTOMATION_BARRIER_STATUSES) return Result.success()
            val needsReset = task.status in setOf(
                IllustrationAutomationTask.Status.ANALYZING,
                IllustrationAutomationTask.Status.GENERATING,
                IllustrationAutomationTask.Status.UNKNOWN_RESULT
            )
            val runnableTask = if (needsReset) {
                task.copy(
                    status = if (task.sessionId.isBlank()) IllustrationAutomationTask.Status.QUEUED
                    else IllustrationAutomationTask.Status.PLANNED,
                    error = "",
                    updatedAt = System.currentTimeMillis()
                )
            } else task
            if (needsReset) {
                repository.saveProgress(runnableTask.copy(
                    error = "Retrying as a new attempt; previous versions remain in session history"
                ))
            }

            val policy = repository.policy(runnableTask.bookId)
            if (!policy.isEnabled()) {
                if (runnableTask.status == IllustrationAutomationTask.Status.QUEUED) {
                    repository.disable(runnableTask.bookId, System.currentTimeMillis())
                }
                return Result.success()
            }
            val chapterTitle = resolveChapterTitle(runnableTask.bookId, runnableTask.chapterIndex)
            refreshForeground(AutomationForegroundState(
                runnableTask.chapterIndex, AutomationForegroundStage.PREPARING, chapterTitle = chapterTitle
            ))
            val reporter = ProgressReporter(
                runnableTask, policy, repository, applicationContext, chapterTitle = chapterTitle
            ) { state ->
                refreshForeground(state)
            }
            val outcome = try {
                val outcome = dependencies.automationProcessor().process(runnableTask, policy, reporter)
                reporter.finish(outcome)
                outcome
            } catch (stopped: AutomationStoppedException) {
                withContext(NonCancellable) { reporter.ensureStoppedOutOfActiveState() }
                return Result.success()
            } catch (deferred: AutomationDeferredException) {
                return Result.success()
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { reporter.markUnknownIfRequestMayBeInFlight() }
                throw cancelled
            } catch (failure: Exception) {
                val reason = automationFailureReason(applicationContext, failure)
                if (shouldRetryAutomationFailure(failure, runAttemptCount)) {
                    reporter.markUnknownIfRequestMayBeInFlight()
                    reporter.recordFailure(reason)
                    return Result.retry()
                } else {
                    reporter.markFailed(reason)
                    return Result.success()
                }
            }
            when {
                outcome == IllustrationAutomationOutcome.COMPLETED -> continue
                outcome != IllustrationAutomationOutcome.UNKNOWN_RESULT -> return Result.success()
                runAttemptCount < AUTOMATION_MAX_RETRY_ATTEMPTS -> return Result.retry()
                else -> {
                    reporter.markFailed(reporter.lastError().ifBlank {
                        applicationContext.getString(R.string.v134_engine_error_unknown)
                    })
                    return Result.success()
                }
            }
        }
    }

    private fun IllustrationAutomationPolicy.isEnabled(): Boolean =
        mode != IllustrationAutomationMode.MANUAL &&
            (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val taskId = inputData.getString(INPUT_TASK_ID)?.takeIf(String::isNotBlank)
        val task = runCatching {
            val repository = dependencies.automationRepository()
            val bookId = inputData.getLong(INPUT_BOOK_ID, 0L).takeIf { it > 0L }
            if (bookId != null) {
                orderedAutomationTasks(repository.scheduledTasks(bookId)).firstOrNull()
            } else {
                taskId?.let { repository.task(it) }
            }
        }.getOrNull()
        val chapterIndex = task?.chapterIndex ?: 0
        val stage = when (task?.status) {
            IllustrationAutomationTask.Status.ANALYZING -> AutomationForegroundStage.ANALYZING
            IllustrationAutomationTask.Status.GENERATING -> AutomationForegroundStage.GENERATING
            else -> AutomationForegroundStage.PREPARING
        }
        val expected = task
            ?.let { it.expectedImages.coerceAtLeast(it.generatedImages) }
            .orZero()
            .coerceAtLeast(if (stage == AutomationForegroundStage.GENERATING) 1 else 0)
        val chapterTitle = task?.let { resolveChapterTitle(it.bookId, chapterIndex) }.orEmpty()
        return IllustrationAutomationNotification.buildForegroundInfo(
            applicationContext,
            AutomationForegroundState(
                chapterIndex = chapterIndex,
                stage = stage,
                generated = task?.generatedImages ?: 0,
                expected = expected,
                chapterTitle = chapterTitle
            )
        )
    }

    private suspend fun resolveChapterTitle(bookId: Long, chapterIndex: Int): String =
        runCatching { dependencies.libraryRepository().getChapterTitle(bookId, chapterIndex)?.trim().orEmpty() }
            .getOrDefault("")

    private suspend fun refreshForeground(state: AutomationForegroundState) {
        runCatching { setForeground(IllustrationAutomationNotification.buildForegroundInfo(applicationContext, state)) }
    }

    private fun Int?.orZero(): Int = this ?: 0

    internal class ProgressReporter(
        private val originalTask: IllustrationAutomationTask,
        private val initialPolicy: IllustrationAutomationPolicy,
        private val repository: IllustrationAutomationRepository,
        private val context: Context,
        private val chapterTitle: String = "",
        private val onForeground: suspend (AutomationForegroundState) -> Unit
    ) : IllustrationAutomationProgress {
        private var latest = originalTask
        private var currentPolicy = initialPolicy
        private var activeRequests = 0
        private var authorizedAdoptionPrepared = false

        override suspend fun beforeTextAnalysis(sessionId: String) {
            IllustrationLiveProgressStore.beginStage(latest.bookId, latest.chapterIndex, ChapterLiveStage.PLANNING)
            onForeground(AutomationForegroundState(
                latest.chapterIndex, AutomationForegroundStage.ANALYZING, chapterTitle = chapterTitle
            ))
            beforeRequest(IllustrationAutomationRequestStage.TEXT_ANALYSIS, sessionId)
        }

        override suspend fun analysisPrepared(sessionId: String, expectedImages: Int) {
            val stored = requireNotNull(repository.task(latest.id))
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                throw AutomationStoppedException()
            }
            latest = stored.copy(
                status = IllustrationAutomationTask.Status.PLANNED,
                sessionId = sessionId,
                expectedImages = expectedImages.coerceAtLeast(0),
                error = "",
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            activeRequests = (activeRequests - 1).coerceAtLeast(0)
        }

        override suspend fun beforeImageRequest(requestKey: String, count: Int) {
            require(requestKey.isNotBlank() && count > 0)
            val expected = latest.expectedImages.coerceAtLeast(latest.generatedImages + count)
            IllustrationLiveProgressStore.imageRequestStarted(latest.bookId, latest.chapterIndex, count, expected)
            onForeground(AutomationForegroundState(
                chapterIndex = latest.chapterIndex,
                stage = AutomationForegroundStage.GENERATING,
                generated = latest.generatedImages,
                expected = expected,
                chapterTitle = chapterTitle
            ))
            beforeRequest(IllustrationAutomationRequestStage.IMAGE_GENERATION, latest.sessionId)
            val keys = (0 until count).map { index -> "$requestKey:image-$index" }
            repository.recordImageUsage(
                bookId = latest.bookId,
                localDate = LocalDate.now().toString(),
                generationKeys = keys,
                now = System.currentTimeMillis()
            )
        }

        override suspend fun imageGenerated(
            sessionId: String,
            expectedImages: Int,
            generatedImages: Int
        ) {
            val stored = requireNotNull(repository.task(latest.id))
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                throw AutomationStoppedException()
            }
            val resolvedSessionId = sessionId.ifBlank { stored.sessionId }
            require(resolvedSessionId.isNotBlank())
            require(generatedImages > 0)
            latest = stored.copy(
                status = IllustrationAutomationTask.Status.GENERATING,
                sessionId = resolvedSessionId,
                expectedImages = expectedImages.coerceAtLeast(stored.expectedImages),
                generatedImages = generatedImages.coerceAtLeast(stored.generatedImages),
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            onForeground(AutomationForegroundState(
                chapterIndex = latest.chapterIndex,
                stage = AutomationForegroundStage.GENERATING,
                generated = latest.generatedImages,
                expected = latest.expectedImages.coerceAtLeast(latest.generatedImages),
                chapterTitle = chapterTitle
            ))
        }

        override suspend fun imageRequestFinished(requestKey: String) {
            if (requestKey.isNotBlank()) {
                IllustrationLiveProgressStore.imageRequestFinished(latest.bookId, latest.chapterIndex, 1)
                activeRequests = (activeRequests - 1).coerceAtLeast(0)
            }
        }

        override suspend fun imagesAdopted(sessionId: String, adoptedImages: Int) {
            check(authorizedAdoptionPrepared)
            val stored = requireNotNull(repository.task(latest.id))
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                throw AutomationStoppedException()
            }
            latest = stored.copy(
                sessionId = sessionId.ifBlank { stored.sessionId },
                adoptedImages = adoptedImages.coerceAtLeast(stored.adoptedImages),
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
        }

        override suspend fun beforeAutomaticAdoption() {
            latest = requireNotNull(repository.task(latest.id))
            if (latest.status == IllustrationAutomationTask.Status.CANCELLED) {
                throw AutomationStoppedException()
            }
            currentPolicy = repository.policy(latest.bookId)
            if (!currentPolicy.allowsAutoAdoption()) {
                if (activeRequests == 0 && latest.status in ACTIVE_STATUSES) {
                    pauseBeforeRequest()
                }
                throw AutomationStoppedException()
            }
            if (latest.status !in setOf(
                    IllustrationAutomationTask.Status.PLANNED,
                    IllustrationAutomationTask.Status.GENERATING
                )
            ) {
                throw AutomationStoppedException()
            }
            authorizedAdoptionPrepared = true
        }

        suspend fun finish(outcome: IllustrationAutomationOutcome) {
            latest = requireNotNull(repository.task(latest.id))
            if (latest.status == IllustrationAutomationTask.Status.CANCELLED) {
                activeRequests = 0
                return
            }
            currentPolicy = repository.policy(latest.bookId)
            val finalStatus = when (outcome) {
                IllustrationAutomationOutcome.NEEDS_APPROVAL,
                IllustrationAutomationOutcome.NEEDS_ADOPTION -> IllustrationAutomationTask.Status.PLANNED
                IllustrationAutomationOutcome.WAITING_FOR_READER -> IllustrationAutomationTask.Status.WAITING_FOR_READER
                IllustrationAutomationOutcome.COMPLETED -> IllustrationAutomationTask.Status.COMPLETED
                IllustrationAutomationOutcome.PAUSED -> IllustrationAutomationTask.Status.PAUSED
                IllustrationAutomationOutcome.UNKNOWN_RESULT -> IllustrationAutomationTask.Status.UNKNOWN_RESULT
                IllustrationAutomationOutcome.FAILED -> IllustrationAutomationTask.Status.FAILED
            }
            if (finalStatus == IllustrationAutomationTask.Status.COMPLETED &&
                !currentPolicy.allowsAutoAdoption()
            ) {
                throw IllegalStateException("Only auto-illustration or explicitly authorized immersive mode may auto-adopt")
            }
            val fallbackError = if (finalStatus == IllustrationAutomationTask.Status.FAILED &&
                latest.error.isBlank()
            ) context.getString(R.string.v134_engine_error_generation_failed) else latest.error
            latest = latest.copy(status = finalStatus, error = fallbackError, updatedAt = System.currentTimeMillis())
            repository.saveProgress(latest)
            IllustrationLiveProgressStore.clear(latest.bookId, latest.chapterIndex)
            activeRequests = 0
        }

        /** Persists a readable failure reason without changing the task's status. */
        suspend fun recordFailure(reason: String) {
            if (reason.isBlank()) return
            val stored = repository.task(latest.id) ?: return
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                return
            }
            val updated = stored.copy(error = reason.take(240), updatedAt = System.currentTimeMillis())
            repository.saveProgress(updated)
            latest = updated
        }

        fun lastError(): String = latest.error

        /** Terminal failure: stops automatic retries and leaves the task recoverable via manual redraw. */
        suspend fun markFailed(reason: String) {
            val stored = repository.task(latest.id) ?: return
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                return
            }
            val message = reason.take(240).ifBlank {
                context.getString(R.string.v134_engine_error_generation_failed)
            }
            val updated = stored.copy(
                status = IllustrationAutomationTask.Status.FAILED,
                error = message,
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(updated)
            latest = updated
            activeRequests = 0
        }

        suspend fun markUnknownIfRequestMayBeInFlight(): Boolean {
            val stored = repository.task(latest.id) ?: return false
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                return false
            }
            if (stored.status !in ACTIVE_STATUSES && activeRequests == 0) return false
            repository.saveProgress(stored.copy(
                status = IllustrationAutomationTask.Status.UNKNOWN_RESULT,
                error = "Request outcome is unknown; a retry will create another preserved session version",
                updatedAt = System.currentTimeMillis()
            ))
            latest = stored.copy(status = IllustrationAutomationTask.Status.UNKNOWN_RESULT)
            activeRequests = 0
            return true
        }

        private suspend fun beforeRequest(
            stage: IllustrationAutomationRequestStage,
            sessionId: String
        ) {
            latest = requireNotNull(repository.task(latest.id))
            if (latest.status == IllustrationAutomationTask.Status.CANCELLED) {
                throw AutomationStoppedException()
            }
            currentPolicy = repository.policy(latest.bookId)
            if (!currentPolicy.isEnabled()) {
                if (latest.status == IllustrationAutomationTask.Status.QUEUED) {
                    repository.disable(latest.bookId, System.currentTimeMillis())
                } else if (activeRequests == 0 && latest.status in ACTIVE_STATUSES) {
                    pauseBeforeRequest()
                }
                throw AutomationStoppedException()
            }
            if (currentPolicy.mode != initialPolicy.mode) {
                if (activeRequests == 0 && latest.status in ACTIVE_STATUSES) {
                    pauseBeforeRequest()
                }
                throw AutomationStoppedException()
            }
            val nextStatus = when (stage) {
                IllustrationAutomationRequestStage.TEXT_ANALYSIS -> {
                    if (latest.status !in setOf(
                            IllustrationAutomationTask.Status.QUEUED,
                            IllustrationAutomationTask.Status.PLANNED,
                            IllustrationAutomationTask.Status.PAUSED
                        )
                    ) throw AutomationStoppedException()
                    IllustrationAutomationTask.Status.ANALYZING
                }
                IllustrationAutomationRequestStage.IMAGE_GENERATION -> {
                    if (latest.status !in setOf(
                            IllustrationAutomationTask.Status.PLANNED,
                            IllustrationAutomationTask.Status.PAUSED,
                            IllustrationAutomationTask.Status.GENERATING
                        )
                    ) throw AutomationStoppedException()
                    IllustrationAutomationTask.Status.GENERATING
                }
            }
            latest = latest.copy(
                status = nextStatus,
                sessionId = sessionId.ifBlank { latest.sessionId },
                error = "",
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            activeRequests += 1
        }

        suspend fun ensureStoppedOutOfActiveState() {
            val stored = repository.task(latest.id) ?: return
            if (stored.status in ACTIVE_STATUSES) {
                repository.saveProgress(stored.copy(
                    status = IllustrationAutomationTask.Status.PAUSED,
                    updatedAt = System.currentTimeMillis()
                ))
            }
            activeRequests = 0
        }

        private suspend fun pauseBeforeRequest() {
            val stored = repository.task(latest.id)
            if (stored?.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                return
            }
            latest = (stored ?: latest).copy(
                status = IllustrationAutomationTask.Status.PAUSED,
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            activeRequests = 0
        }

        private fun IllustrationAutomationPolicy.isEnabled() =
            mode != IllustrationAutomationMode.MANUAL &&
                (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

        private fun IllustrationAutomationPolicy.allowsAutoAdoption() =
            mode == IllustrationAutomationMode.AUTO_ILLUSTRATION ||
                (mode == IllustrationAutomationMode.IMMERSIVE && immersiveAuthorized)

        private companion object {
            val ACTIVE_STATUSES = setOf(
                IllustrationAutomationTask.Status.ANALYZING,
                IllustrationAutomationTask.Status.GENERATING
            )
        }
    }

    internal class AutomationStoppedException : Exception()
    private class AutomationDeferredException : Exception()
    companion object {
        const val INPUT_TASK_ID = "illustration-automation-task-id"
        const val INPUT_BOOK_ID = "illustration-automation-book-id"
    }
}
