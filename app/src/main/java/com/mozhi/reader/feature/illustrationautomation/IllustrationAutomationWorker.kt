package com.mozhi.reader.feature.illustrationautomation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.mozhi.reader.MainActivity
import com.mozhi.reader.R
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
        refreshForeground(ForegroundState(task.chapterIndex, ForegroundStage.PREPARING))
        val reporter = ProgressReporter(task, policy, repository, applicationContext) { state ->
            refreshForeground(state)
        }
        return try {
            val outcome = dependencies.automationProcessor().process(task, policy, reporter)
            reporter.finish(outcome)
            when {
                outcome != IllustrationAutomationOutcome.UNKNOWN_RESULT -> Result.success()
                runAttemptCount < AUTOMATION_MAX_RETRY_ATTEMPTS -> Result.retry()
                else -> {
                    reporter.markFailed(reporter.lastError().ifBlank {
                        applicationContext.getString(R.string.v134_engine_error_unknown)
                    })
                    Result.success()
                }
            }
        } catch (stopped: AutomationStoppedException) {
            Result.success()
        } catch (deferred: AutomationDeferredException) {
            Result.success()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { reporter.markUnknownIfRequestMayBeInFlight() }
            throw cancelled
        } catch (failure: Exception) {
            val reason = automationFailureReason(applicationContext, failure)
            if (shouldRetryAutomationFailure(failure, runAttemptCount)) {
                reporter.markUnknownIfRequestMayBeInFlight()
                reporter.recordFailure(reason)
                Result.retry()
            } else {
                reporter.markFailed(reason)
                Result.success()
            }
        }
    }

    private fun IllustrationAutomationPolicy.isEnabled(): Boolean =
        mode != IllustrationAutomationMode.MANUAL &&
            (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val taskId = inputData.getString(INPUT_TASK_ID)?.takeIf(String::isNotBlank)
        val task = runCatching {
            taskId?.let { dependencies.automationRepository().task(it) }
        }.getOrNull()
        val chapterIndex = task?.chapterIndex ?: 0
        val stage = when (task?.status) {
            IllustrationAutomationTask.Status.ANALYZING -> ForegroundStage.ANALYZING
            IllustrationAutomationTask.Status.GENERATING -> ForegroundStage.GENERATING
            else -> ForegroundStage.PREPARING
        }
        val expected = task
            ?.let { it.expectedImages.coerceAtLeast(it.generatedImages) }
            .orZero()
            .coerceAtLeast(if (stage == ForegroundStage.GENERATING) 1 else 0)
        return foregroundInfo(ForegroundState(
            chapterIndex = chapterIndex,
            stage = stage,
            generated = task?.generatedImages ?: 0,
            expected = expected
        ))
    }

    private suspend fun refreshForeground(state: ForegroundState) {
        runCatching { setForeground(foregroundInfo(state)) }
    }

    private fun foregroundInfo(state: ForegroundState): ForegroundInfo {
        ensureNotificationChannel()
        val chapterNumber = state.chapterIndex + 1
        val message = when (state.stage) {
            ForegroundStage.PREPARING -> applicationContext.getString(
                R.string.illustration_automation_notification_preparing, chapterNumber
            )
            ForegroundStage.ANALYZING -> applicationContext.getString(
                R.string.illustration_automation_notification_analyzing, chapterNumber
            )
            ForegroundStage.GENERATING -> applicationContext.getString(
                R.string.illustration_automation_notification_generating,
                chapterNumber,
                state.generated.coerceAtLeast(0),
                state.expected.coerceAtLeast(0)
            )
        }
        val intent = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.illustration_automation_notification_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(intent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (state.stage == ForegroundStage.GENERATING && state.expected > 0) {
            builder.setProgress(state.expected, state.generated.coerceIn(0, state.expected), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return ForegroundInfo(
            NOTIFICATION_ID,
            builder.build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.illustration_automation_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = applicationContext.getString(
                    R.string.illustration_automation_notification_channel_description
                )
                setShowBadge(false)
            }
        )
    }

    private fun Int?.orZero(): Int = this ?: 0

    private enum class ForegroundStage {
        PREPARING,
        ANALYZING,
        GENERATING
    }

    private data class ForegroundState(
        val chapterIndex: Int,
        val stage: ForegroundStage,
        val generated: Int = 0,
        val expected: Int = 0
    )

    private class ProgressReporter(
        private val originalTask: IllustrationAutomationTask,
        private val initialPolicy: IllustrationAutomationPolicy,
        private val repository: IllustrationAutomationRepository,
        private val context: Context,
        private val onForeground: suspend (ForegroundState) -> Unit
    ) : IllustrationAutomationProgress {
        private var latest = originalTask
        private var currentPolicy = initialPolicy
        private var requestMayBeInFlight = false
        private var authorizedAdoptionPrepared = false

        override suspend fun beforeTextAnalysis(sessionId: String) {
            onForeground(ForegroundState(latest.chapterIndex, ForegroundStage.ANALYZING))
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
            val expected = latest.expectedImages.coerceAtLeast(latest.generatedImages + count)
            onForeground(ForegroundState(
                chapterIndex = latest.chapterIndex,
                stage = ForegroundStage.GENERATING,
                generated = latest.generatedImages,
                expected = expected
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
            onForeground(ForegroundState(
                chapterIndex = latest.chapterIndex,
                stage = ForegroundStage.GENERATING,
                generated = latest.generatedImages,
                expected = latest.expectedImages.coerceAtLeast(latest.generatedImages)
            ))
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
            val fallbackError = if (finalStatus == IllustrationAutomationTask.Status.FAILED &&
                latest.error.isBlank()
            ) context.getString(R.string.v134_engine_error_generation_failed) else latest.error
            latest = latest.copy(status = finalStatus, error = fallbackError, updatedAt = System.currentTimeMillis())
            repository.saveProgress(latest)
            requestMayBeInFlight = finalStatus in ACTIVE_STATUSES
        }

        /** Persists a readable failure reason without changing the task's status. */
        suspend fun recordFailure(reason: String) {
            if (reason.isBlank()) return
            val stored = repository.task(latest.id) ?: return
            val updated = stored.copy(error = reason.take(240), updatedAt = System.currentTimeMillis())
            repository.saveProgress(updated)
            latest = updated
        }

        fun lastError(): String = latest.error

        /** Terminal failure: stops automatic retries and leaves the task recoverable via manual redraw. */
        suspend fun markFailed(reason: String) {
            val stored = repository.task(latest.id) ?: return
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
            requestMayBeInFlight = false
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
        private const val CHANNEL_ID = "illustration_automation"
        private const val NOTIFICATION_ID = 7400
    }
}
