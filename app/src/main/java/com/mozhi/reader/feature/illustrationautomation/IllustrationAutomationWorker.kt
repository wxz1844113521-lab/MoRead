package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.PreGenStopReason
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate

@EntryPoint
@InstallIn(SingletonComponent::class)
interface IllustrationAutomationEntryPoint {
    fun automationRepository(): IllustrationAutomationRepository
    fun automationProcessor(): IllustrationAutomationProcessor
    fun automationScheduler(): IllustrationAutomationScheduler
    fun libraryRepository(): LibraryRepository
    fun executionSettingsStore(): IllustrationExecutionSettingsStore
    fun imageApiSettingsStore(): ImageApiSettingsStore
    fun aiClientFactory(): AiClientFactory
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
        runCatching { setForeground(getForegroundInfo()) }
        val repository = dependencies.automationRepository()
        val taskId = inputData.getString(INPUT_TASK_ID)?.takeIf(String::isNotBlank)
        val bookId = inputData.getLong(INPUT_BOOK_ID, 0L).takeIf { it > 0L }
            ?: taskId?.let { repository.task(it)?.bookId }
            ?: return Result.success()

        val preGenRegistry = BookPreGenSessionRegistry.shared
        val foregroundArbiter = AutomationForegroundArbiter()
        val bookTitle = resolveBookTitle(bookId)
        val currentChapterActive = java.util.concurrent.atomic.AtomicBoolean(false)
        val cachedLimits = DynamicPipelineLimitCache()
        val pipelineResult = runAutomationPipeline(
            bookId = bookId,
            planningConcurrency = 1,
            loadTasks = { repository.scheduledTasks(it) },
            isPolicyEnabled = { repository.policy(it).isEnabled() },
            prepareTask = { task -> prepareRunnableAutomationTask(task, repository) },
            disablePolicyIfQueued = { task ->
                if (task.status == IllustrationAutomationTask.Status.QUEUED) {
                    repository.disable(task.bookId, System.currentTimeMillis())
                }
            },
            runTask = { runnableTask, onPlanningCompleted ->
                executeAutomationPipelineTask(
                    context = applicationContext,
                    task = runnableTask,
                    repository = repository,
                    processor = dependencies.automationProcessor(),
                    runAttemptCount = runAttemptCount,
                    chapterTitle = resolveChapterTitle(runnableTask.bookId, runnableTask.chapterIndex),
                    bookTitle = bookTitle,
                    isPolicyEnabled = { repository.policy(it).isEnabled() },
                    onForeground = { state -> foregroundArbiter.report(state)?.let { refreshForeground(it) } },
                    onPlanningCompleted = onPlanningCompleted
                )
            },
            clearLiveProgress = { targetBookId, targetChapterIndex ->
                IllustrationLiveProgressStore.clear(targetBookId, targetChapterIndex)
            },
            taskUpdates = repository.observeTasks(bookId),
            loadPlanningConcurrency = {
                cachedLimits.resolve(
                    dependencies.executionSettingsStore(), dependencies.aiClientFactory(),
                    dependencies.imageApiSettingsStore(), preGenRegistry.activeConfig(bookId), currentChapterActive.get()
                ).planningLimit
            },
            loadMaxActiveChapters = { planningLimit ->
                cachedLimits.resolve(
                    dependencies.executionSettingsStore(), dependencies.aiClientFactory(),
                    dependencies.imageApiSettingsStore(), preGenRegistry.activeConfig(bookId), currentChapterActive.get()
                ).let { if (it.planningLimit == planningLimit) it.maxActiveChapters else resolveDynamicMaxActiveChapters(planningLimit, it.compatibleSchemes, it.totalImageConcurrency) }
            },
            priorityGate = ChapterImagePriorityGate.shared,
            onCurrentChapterChanged = { chapterIndex ->
                currentChapterActive.set(chapterIndex != null)
                foregroundArbiter.updateCurrentChapter(chapterIndex)?.let { refreshForeground(it) }
            },
            onChapterFinished = { chapterIndex ->
                foregroundArbiter.remove(chapterIndex)?.let { refreshForeground(it) }
            },
            concurrencyUpdates = dependencies.executionSettingsStore().settingsFlow
                .map { it.planningConcurrency to it.imageConcurrency }
                .distinctUntilChanged().map { it.first },
            isDailyLimitReached = { id ->
                val cfg = preGenRegistry.activeConfig(id)
                cfg != null && cfg.dailyImageLimit > 0 && isDailyLimitReached(
                    runCatching { repository.generatedToday(id, LocalDate.now().toString()) }.getOrDefault(0), cfg
                )
            },
            onDailyLimitReached = { id ->
                handlePreGenStopped(applicationContext, id, bookTitle, repository, PreGenStopReason.STOPPED_BY_DAILY_LIMIT)
            },
            circuitBreakerThreshold = { id ->
                preGenRegistry.activeConfig(id)?.takeIf { it.circuitBreakerEnabled }?.circuitBreakerThreshold
            },
            onCircuitBreakerTripped = { id, detail ->
                handlePreGenStopped(applicationContext, id, bookTitle, repository, PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER, detail)
            },
            onPipelineEnded = { preGenRegistry.finishIfActive(it) },
            isTaskFailed = { id ->
                runCatching { repository.task(id) }.getOrNull()
                    ?.takeIf { it.status == IllustrationAutomationTask.Status.FAILED }?.error
            }
        )
        return if (pipelineResult == PipelineRunResult.RETRY) Result.retry() else Result.success()
    }

    private fun IllustrationAutomationPolicy.isEnabled(): Boolean =
        mode != IllustrationAutomationMode.MANUAL &&
            (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

    override suspend fun getForegroundInfo(): ForegroundInfo =
        IllustrationAutomationNotification.buildWorkerForegroundInfo(
            context = applicationContext,
            inputBookId = inputData.getLong(INPUT_BOOK_ID, 0L),
            inputTaskId = inputData.getString(INPUT_TASK_ID),
            repository = dependencies.automationRepository(),
            resolveChapterTitle = ::resolveChapterTitle
        )

    private suspend fun resolveChapterTitle(bookId: Long, chapterIndex: Int): String =
        runCatching { dependencies.libraryRepository().getChapterTitle(bookId, chapterIndex)?.trim().orEmpty() }
            .getOrDefault("")

    private suspend fun resolveBookTitle(bookId: Long): String =
        runCatching { dependencies.libraryRepository().getBook(bookId)?.title?.trim().orEmpty() }
            .getOrDefault("")

    private suspend fun refreshForeground(state: AutomationForegroundState) {
        runCatching { setForeground(IllustrationAutomationNotification.buildForegroundInfo(applicationContext, state)) }
    }

    internal class ProgressReporter(
        private val originalTask: IllustrationAutomationTask,
        private val initialPolicy: IllustrationAutomationPolicy,
        private val repository: IllustrationAutomationRepository,
        private val context: Context,
        private val chapterTitle: String = "",
        private val onForeground: suspend (AutomationForegroundState) -> Unit,
        private val bookTitle: String = ""
    ) : IllustrationAutomationProgress {
        private var latest = originalTask
        private var currentPolicy = initialPolicy
        @Volatile private var activeRequests = 0
        private val activeRequestLock = Any()
        private val activeRequestCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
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
                latest = stored; activeRequests = 0; throw AutomationStoppedException()
            }
            latest = stored.copy(status = IllustrationAutomationTask.Status.PLANNED, sessionId = sessionId, expectedImages = expectedImages.coerceAtLeast(0), error = "", updatedAt = System.currentTimeMillis())
            repository.saveProgress(latest)
            activeRequests = (activeRequests - 1).coerceAtLeast(0)
        }

        override suspend fun beforeImageRequest(requestKey: String, count: Int) {
            require(requestKey.isNotBlank() && count > 0)
            val todayKey = LocalDate.now().toString()
            checkAndHandleDailyLimitBeforeImage(latest.bookId, repository, todayKey, latest.origin, context, bookTitle)?.let {
                if (activeRequests == 0 && latest.status in ACTIVE_STATUSES) pauseBeforeRequest()
                throw it
            }
            val expected = latest.expectedImages.coerceAtLeast(latest.generatedImages + count)
            beforeRequest(IllustrationAutomationRequestStage.IMAGE_GENERATION, latest.sessionId)
            val keys = (0 until count).map { "$requestKey:image-$it" }
            try {
                repository.recordImageUsage(latest.bookId, todayKey, keys, System.currentTimeMillis())
            } catch (error: Throwable) {
                synchronized(activeRequestLock) { activeRequests = (activeRequests - 1).coerceAtLeast(0) }
                throw error
            }
            activeRequestCounts[requestKey] = count
            IllustrationLiveProgressStore.imageRequestStarted(latest.bookId, latest.chapterIndex, count, expected, requestKey = requestKey)
            onForeground(AutomationForegroundState(latest.chapterIndex, AutomationForegroundStage.GENERATING, latest.generatedImages, expected, chapterTitle = chapterTitle))
        }

        override suspend fun imageGenerated(sessionId: String, expectedImages: Int, generatedImages: Int) {
            val stored = requireNotNull(repository.task(latest.id))
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) { latest = stored; activeRequests = 0; throw AutomationStoppedException() }
            val resolvedSessionId = sessionId.ifBlank { stored.sessionId }
            require(resolvedSessionId.isNotBlank()); require(generatedImages > 0)
            latest = stored.copy(status = IllustrationAutomationTask.Status.GENERATING, sessionId = resolvedSessionId, expectedImages = expectedImages.coerceAtLeast(stored.expectedImages), generatedImages = generatedImages.coerceAtLeast(stored.generatedImages), updatedAt = System.currentTimeMillis())
            repository.saveProgress(latest)
            onForeground(AutomationForegroundState(latest.chapterIndex, AutomationForegroundStage.GENERATING, latest.generatedImages, latest.expectedImages.coerceAtLeast(latest.generatedImages), chapterTitle = chapterTitle))
        }

        override suspend fun imageRequestFinished(requestKey: String) {
            if (requestKey.isNotBlank()) {
                val count = activeRequestCounts.remove(requestKey) ?: 1
                IllustrationLiveProgressStore.imageRequestFinished(latest.bookId, latest.chapterIndex, count, requestKey = requestKey)
                synchronized(activeRequestLock) { activeRequests = (activeRequests - 1).coerceAtLeast(0) }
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

        suspend fun markUnknownIfRequestMayBeInFlight(): Boolean = withContext(NonCancellable) {
            val stored = repository.task(latest.id) ?: return@withContext false
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = stored
                activeRequests = 0
                return@withContext false
            }
            if (stored.status !in ACTIVE_STATUSES && activeRequests == 0) return@withContext false
            val rechecked = repository.task(latest.id) ?: return@withContext false
            if (rechecked.status == IllustrationAutomationTask.Status.CANCELLED) {
                latest = rechecked
                activeRequests = 0
                return@withContext false
            }
            repository.saveProgress(rechecked.copy(
                status = IllustrationAutomationTask.Status.UNKNOWN_RESULT,
                error = "Request outcome is unknown; a retry will create another preserved session version",
                updatedAt = System.currentTimeMillis()
            ))
            latest = rechecked.copy(status = IllustrationAutomationTask.Status.UNKNOWN_RESULT)
            activeRequests = 0
            true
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
                    if (latest.status !in TEXT_ANALYSIS_ALLOWED_STATUSES) throw AutomationStoppedException()
                    IllustrationAutomationTask.Status.ANALYZING
                }
                IllustrationAutomationRequestStage.IMAGE_GENERATION -> {
                    if (latest.status !in IMAGE_GENERATION_ALLOWED_STATUSES) throw AutomationStoppedException()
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

        override suspend fun resetSessionForReplan() {
            val stored = repository.task(latest.id) ?: return
            if (stored.status == IllustrationAutomationTask.Status.CANCELLED) { latest = stored; activeRequests = 0; throw AutomationStoppedException() }
            latest = stored.copy(status = IllustrationAutomationTask.Status.QUEUED, sessionId = "", expectedImages = 0, generatedImages = 0, adoptedImages = 0, error = "", updatedAt = System.currentTimeMillis())
            repository.saveProgress(latest); activeRequests = 0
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
            val ACTIVE_STATUSES = setOf(IllustrationAutomationTask.Status.ANALYZING, IllustrationAutomationTask.Status.GENERATING)
            val TEXT_ANALYSIS_ALLOWED_STATUSES = setOf(IllustrationAutomationTask.Status.QUEUED, IllustrationAutomationTask.Status.PLANNED, IllustrationAutomationTask.Status.PAUSED, IllustrationAutomationTask.Status.ANALYZING)
            val IMAGE_GENERATION_ALLOWED_STATUSES = setOf(IllustrationAutomationTask.Status.PLANNED, IllustrationAutomationTask.Status.PAUSED, IllustrationAutomationTask.Status.GENERATING, IllustrationAutomationTask.Status.ANALYZING)
        }
    }

    internal class AutomationStoppedException : Exception()
    private class AutomationDeferredException : Exception()
    companion object {
        const val INPUT_TASK_ID = "illustration-automation-task-id"
        const val INPUT_BOOK_ID = "illustration-automation-book-id"
    }
}
