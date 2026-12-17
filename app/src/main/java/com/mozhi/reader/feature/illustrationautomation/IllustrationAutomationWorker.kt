package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mozhi.reader.ai.illustrationv2.SessionBudgetDeferredException
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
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
        val taskId = inputData.getString(INPUT_TASK_ID)?.takeIf(String::isNotBlank)
            ?: return Result.failure()
        val repository = dependencies.automationRepository()
        var task = repository.task(taskId) ?: return Result.success()

        when (task.status) {
            IllustrationAutomationTask.Status.ANALYZING,
            IllustrationAutomationTask.Status.GENERATING,
            IllustrationAutomationTask.Status.UNKNOWN_RESULT -> {
                task = task.copy(
                    status = if (task.sessionId.isBlank()) IllustrationAutomationTask.Status.QUEUED
                    else IllustrationAutomationTask.Status.PLANNED,
                    error = "Retrying as a new attempt; previous versions remain in session history",
                    updatedAt = System.currentTimeMillis()
                )
                repository.saveProgress(task)
            }
            IllustrationAutomationTask.Status.WAITING_FOR_READER,
            IllustrationAutomationTask.Status.COMPLETED,
            IllustrationAutomationTask.Status.CANCELLED,
            IllustrationAutomationTask.Status.FAILED -> return Result.success()
            else -> Unit
        }

        val policy = repository.policy(task.bookId)
        if (!policy.isEnabled()) {
            if (task.status == IllustrationAutomationTask.Status.QUEUED) {
                repository.disable(task.bookId, System.currentTimeMillis())
            }
            return Result.success()
        }
        val reporter = ProgressReporter(task, policy, repository, applicationContext)
        return try {
            val outcome = dependencies.automationProcessor().process(task, policy, reporter)
            reporter.finish(outcome)
            if (outcome == IllustrationAutomationOutcome.UNKNOWN_RESULT) Result.retry() else Result.success()
        } catch (stopped: AutomationStoppedException) {
            Result.success()
        } catch (budgetReached: SessionBudgetDeferredException) {
            dependencies.automationScheduler().scheduleTaskForNextLocalDay(taskId)
            Result.success()
        } catch (deferred: AutomationDeferredException) {
            Result.success()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { reporter.markUnknownIfRequestMayBeInFlight() }
            throw cancelled
        } catch (failure: Exception) {
            reporter.markUnknownIfRequestMayBeInFlight()
            Result.retry()
        }
    }

    private fun IllustrationAutomationPolicy.isEnabled(): Boolean =
        mode != IllustrationAutomationMode.MANUAL &&
            (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

    private class ProgressReporter(
        private val originalTask: IllustrationAutomationTask,
        private val initialPolicy: IllustrationAutomationPolicy,
        private val repository: IllustrationAutomationRepository,
        private val context: Context
    ) : IllustrationAutomationProgress {
        private var latest = originalTask
        private var currentPolicy = initialPolicy
        private var requestMayBeInFlight = false
        private var authorizedAdoptionPrepared = false

        override suspend fun beforeTextAnalysis(sessionId: String) {
            beforeRequest(IllustrationAutomationRequestStage.TEXT_ANALYSIS, sessionId)
        }

        override suspend fun analysisPrepared(sessionId: String, expectedImages: Int) {
            latest = requireNotNull(repository.task(latest.id))
            latest = latest.copy(
                status = IllustrationAutomationTask.Status.PLANNED,
                sessionId = sessionId,
                expectedImages = expectedImages.coerceAtLeast(0),
                error = "",
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            requestMayBeInFlight = false
        }

        override suspend fun beforeImageRequest(requestKey: String, count: Int) {
            require(requestKey.isNotBlank() && count > 0)
            beforeRequest(IllustrationAutomationRequestStage.IMAGE_GENERATION, latest.sessionId)
            val keys = (0 until count).map { index -> "$requestKey:image-$index" }
            val reserved = repository.reserveImageUsage(
                bookId = latest.bookId,
                localDate = LocalDate.now().toString(),
                generationKeys = keys,
                dailyLimit = currentPolicy.dailyImageLimit,
                now = System.currentTimeMillis()
            )
            if (!reserved) {
                deferUntilNextSchedule()
                throw SessionBudgetDeferredException()
            }
        }

        override suspend fun imageGenerated(
            sessionId: String,
            expectedImages: Int,
            generatedImages: Int
        ) {
            latest = requireNotNull(repository.task(latest.id))
            val resolvedSessionId = sessionId.ifBlank { latest.sessionId }
            require(resolvedSessionId.isNotBlank())
            require(generatedImages > 0)
            latest = latest.copy(
                status = IllustrationAutomationTask.Status.GENERATING,
                sessionId = resolvedSessionId,
                expectedImages = expectedImages.coerceAtLeast(latest.expectedImages),
                generatedImages = generatedImages.coerceAtLeast(latest.generatedImages),
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            requestMayBeInFlight = false
        }

        override suspend fun imagesAdopted(sessionId: String, adoptedImages: Int) {
            check(authorizedAdoptionPrepared)
            latest = requireNotNull(repository.task(latest.id))
            latest = latest.copy(
                sessionId = sessionId.ifBlank { latest.sessionId },
                adoptedImages = adoptedImages.coerceAtLeast(latest.adoptedImages),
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
            if (currentPolicy != initialPolicy ||
                currentPolicy.mode != IllustrationAutomationMode.IMMERSIVE ||
                !currentPolicy.immersiveAuthorized
            ) {
                throw AutomationStoppedException()
            }
            if (requestMayBeInFlight) {
                throw IllegalStateException("Cannot adopt before the active generation request is settled")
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
                (currentPolicy.mode != IllustrationAutomationMode.IMMERSIVE ||
                    !currentPolicy.immersiveAuthorized || !authorizedAdoptionPrepared)
            ) {
                throw IllegalStateException("Only explicitly authorized immersive mode may auto-adopt")
            }
            latest = latest.copy(status = finalStatus, updatedAt = System.currentTimeMillis())
            repository.saveProgress(latest)
            requestMayBeInFlight = finalStatus in ACTIVE_STATUSES
        }

        suspend fun markUnknownIfRequestMayBeInFlight(): Boolean {
            val stored = repository.task(latest.id) ?: return false
            if (stored.status !in ACTIVE_STATUSES && !requestMayBeInFlight) return false
            repository.saveProgress(stored.copy(
                status = IllustrationAutomationTask.Status.UNKNOWN_RESULT,
                error = "Request outcome is unknown; a retry will create another preserved session version",
                updatedAt = System.currentTimeMillis()
            ))
            latest = stored.copy(status = IllustrationAutomationTask.Status.UNKNOWN_RESULT)
            requestMayBeInFlight = false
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
                } else if (!requestMayBeInFlight && latest.status in ACTIVE_STATUSES) {
                    pauseBeforeRequest()
                }
                throw AutomationStoppedException()
            }
            if (currentPolicy != initialPolicy) {
                if (!requestMayBeInFlight && latest.status in ACTIVE_STATUSES) {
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
            requestMayBeInFlight = true
        }

        private suspend fun pauseBeforeRequest() {
            latest = latest.copy(
                status = IllustrationAutomationTask.Status.PAUSED,
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            requestMayBeInFlight = false
        }

        private suspend fun deferUntilNextSchedule() {
            latest = latest.copy(
                status = IllustrationAutomationTask.Status.PLANNED,
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProgress(latest)
            requestMayBeInFlight = false
        }

        private fun IllustrationAutomationPolicy.isEnabled() =
            mode != IllustrationAutomationMode.MANUAL &&
                (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

        private companion object {
            val ACTIVE_STATUSES = setOf(
                IllustrationAutomationTask.Status.ANALYZING,
                IllustrationAutomationTask.Status.GENERATING
            )
        }
    }

    private class AutomationStoppedException : Exception()
    private class AutomationDeferredException : Exception()
    companion object {
        const val INPUT_TASK_ID = "illustration-automation-task-id"
    }
}
