package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.NoActiveImageSchemeException
import com.mozhi.reader.core.illustrationv2.host.UnsupportedImageSchemeException
import com.mozhi.reader.core.illustrationv2.host.hostHash
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IllustrationAutomationScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: IllustrationAutomationRepository,
    private val runtime: NovelAiIllustrationRuntime
) {
    /** 测试可替换；生产环境使用 WorkManager 入队。 */
    internal var workEnqueuer: (Long) -> Unit = { enqueueBook(it) }
    /** 测试可替换；生产环境取消 WorkManager 唯一任务。 */
    internal var workCanceller: (Long) -> Unit = { cancelBookWork(it) }

    internal suspend fun availabilityIssue(bookId: Long, chapterIndex: Int): AutomationConfigurationIssue? =
        runtime.automationAvailabilityIssue(bookId, chapterIndex)

    /**
     * Queues the reading position and, when appropriate, future chapters so fast page turns never wait
     * behind a nearly finished current chapter. Returns a configuration issue when nothing was queued.
     */
    suspend fun enqueueForPosition(
        bookId: Long,
        chapterIndex: Int,
        chapterProgress: Float = 0f,
        preferNextChapter: Boolean = false
    ): AutomationConfigurationIssue? {
        if (bookId <= 0L || chapterIndex < 0) return null
        val policy = repository.policy(bookId)
        if (!policy.isEnabled()) return null
        runtime.library.getChapter(bookId, chapterIndex) ?: return null
        val issue = availabilityIssue(bookId, chapterIndex)
        if (issue != null) return issue
        val chapterCount = runtime.library.getChapters(bookId).size
        if (chapterCount <= 0) return null
        val targets = automationQueuePlan(
            chapterIndex = chapterIndex,
            chapterCount = chapterCount,
            preGenerateChapters = policy.preGenerateChapters,
            chapterProgress = chapterProgress,
            preferNextChapter = preferNextChapter
        )
        var now = System.currentTimeMillis()
        var scheduled = false
        for (target in targets) {
            val chapter = runtime.library.getChapter(bookId, target.chapterIndex) ?: continue
            val body = runtime.library.readChapterTextStrict(bookId, chapter)
            val task = repository.enqueueIfAbsent(
                bookId = bookId,
                chapterIndex = target.chapterIndex,
                sourceFingerprint = hostHash(body),
                mode = policy.mode,
                origin = target.origin,
                now = now
            )
            now += 1
            scheduled = scheduled || task.status.isResumable()
        }
        if (scheduled) workEnqueuer(bookId)
        return null
    }

    /**
     * 阅读页「原地一键连画」：从 [startChapterIndex] 起连续入队 [chapterCount] 章（自动裁剪到全书总章数）。
     * 若本书策略为 MANUAL 且 [allowAutoImmersive] 为真，则保存为已授权的沉浸模式并让任务以 IMMERSIVE 运行，
     * 生成后自动采用到正文；目标章已有失败/暂停/结果待核对/已取消任务时原位重置并复用已有会话补画。
     */
    suspend fun enqueueChapterBatch(
        bookId: Long,
        startChapterIndex: Int,
        chapterCount: Int,
        allowAutoImmersive: Boolean = true,
        allPregenerate: Boolean = false,
        includeHistoricalUnfinished: Boolean = false
    ): BatchEnqueueResult {
        if (bookId <= 0L || startChapterIndex < 0 || chapterCount <= 0) return BatchEnqueueResult()
        val chapters = runtime.library.getChapters(bookId)
        if (chapters.isEmpty() || startChapterIndex >= chapters.size) return BatchEnqueueResult()
        val issue = availabilityIssue(bookId, startChapterIndex)
        if (issue != null) return BatchEnqueueResult(issue = issue)
        var policy = repository.policy(bookId)
        if (allowAutoImmersive && (policy.mode == IllustrationAutomationMode.MANUAL ||
                (policy.mode == IllustrationAutomationMode.IMMERSIVE && !policy.immersiveAuthorized))
        ) {
            policy = policy.copy(
                mode = IllustrationAutomationMode.IMMERSIVE,
                immersiveAuthorized = true,
                preGenerateChapters = policy.preGenerateChapters.coerceAtLeast(1)
            )
            repository.savePolicy(bookId, policy, System.currentTimeMillis())
        }
        if (!policy.isEnabled()) return BatchEnqueueResult()
        val rangeIndices = batchChapterRange(startChapterIndex, chapterCount, chapters.size).toList()
        val historicalUnfinished = if (includeHistoricalUnfinished) {
            collectHistoricalUnfinishedChapters(
                tasks = runCatching { repository.observeTasks(bookId).first() }.getOrDefault(emptyList()),
                totalChapters = chapters.size
            )
        } else {
            emptyList()
        }
        val targetIndices = (historicalUnfinished + rangeIndices).distinct().sorted()
        val queued = mutableListOf<Int>()
        val skipped = mutableListOf<Int>()
        var scheduled = false
        var now = System.currentTimeMillis()
        for (index in targetIndices) {
            val chapter = runtime.library.getChapter(bookId, index)
            val body = chapter?.let { runCatching { runtime.library.readChapterTextStrict(bookId, it) }.getOrNull() }
            if (body.isNullOrBlank()) {
                skipped += index
                continue
            }
            val task = repository.enqueueOrRequeue(
                bookId = bookId,
                chapterIndex = index,
                sourceFingerprint = hostHash(body),
                mode = policy.mode,
                origin = if (!allPregenerate && index == startChapterIndex) {
                    IllustrationAutomationTask.Origin.CURRENT
                } else {
                    IllustrationAutomationTask.Origin.PREGENERATE
                },
                now = now++,
                forceReplan = chapterCount == 1 && !includeHistoricalUnfinished,
                retryPartial = includeHistoricalUnfinished
            )
            if (task.status.isResumable()) {
                queued += index
                scheduled = true
            } else {
                skipped += index
            }
        }
        if (scheduled) workEnqueuer(bookId)
        return BatchEnqueueResult(queuedChapters = queued, skippedChapters = skipped)
    }

    /**
     * 补画指定章节未完成/失败的任务：保留已有 sessionId 与分镜，只重置状态并重新调度。
     * 若本书策略被关闭则按用户显式点击补画视为授权沉浸模式；没有可补画任务时返回 false。
     */
    suspend fun retryChapterUnfinished(bookId: Long, chapterIndex: Int): Boolean {
        if (bookId <= 0L || chapterIndex < 0) return false
        val chapter = runtime.library.getChapter(bookId, chapterIndex) ?: return false
        val issue = availabilityIssue(bookId, chapterIndex)
        if (issue != null) return false
        var policy = repository.policy(bookId)
        if (!policy.isEnabled()) {
            policy = policy.copy(
                mode = IllustrationAutomationMode.IMMERSIVE,
                immersiveAuthorized = true,
                preGenerateChapters = policy.preGenerateChapters.coerceAtLeast(1)
            )
            repository.savePolicy(bookId, policy, System.currentTimeMillis())
        }
        val fingerprint = hostHash(runtime.library.readChapterTextStrict(bookId, chapter))
        val latest = repository.tasksForChapter(bookId, chapterIndex)
            .filter { it.sourceFingerprint == fingerprint }
            .maxByOrNull { it.updatedAt }
        val latestSessionMissing = latest != null && latest.sessionId.isNotBlank() &&
            runCatching { runtime.sessions.get(latest.sessionId) }.getOrNull() == null
        val task = when {
            latest == null -> repository.enqueueOrRequeue(
                bookId = bookId,
                chapterIndex = chapterIndex,
                sourceFingerprint = fingerprint,
                mode = policy.mode,
                origin = IllustrationAutomationTask.Origin.CURRENT,
                now = System.currentTimeMillis()
            )
            latestSessionMissing && latest.status !in setOf(
                IllustrationAutomationTask.Status.ANALYZING,
                IllustrationAutomationTask.Status.GENERATING
            ) -> repository.requeue(latest, policy.mode, System.currentTimeMillis(), clearSession = true)
            latest.status.isRetryableForRetry() ->
                repository.requeue(latest, policy.mode, System.currentTimeMillis())
            latest.status.isResumable() -> latest
            else -> return false
        }
        if (!task.status.isResumable()) return false
        scheduleTask(task.id)
        return true
    }

    suspend fun scheduleBook(bookId: Long) {
        val policy = repository.policy(bookId)
        if (policy.mode == IllustrationAutomationMode.MANUAL ||
            (policy.mode == IllustrationAutomationMode.IMMERSIVE && !policy.immersiveAuthorized)
        ) {
            repository.disable(bookId, System.currentTimeMillis())
            workCanceller(bookId)
            return
        }
        val scheduled = orderedAutomationTasks(repository.scheduledTasks(bookId))
        val runnable = scheduled.firstOrNull {
            it.status.isResumable() && it.status !in AUTOMATION_BARRIER_STATUSES
        } ?: return
        val issue = availabilityIssue(bookId, runnable.chapterIndex)
        if (issue != null) {
            scheduled.filter { it.status.isResumable() }.forEach { pauseForConfiguration(it, issue) }
            workCanceller(bookId)
            return
        }
        workEnqueuer(bookId)
    }

    suspend fun scheduleTask(taskId: String) {
        val task = repository.task(taskId) ?: return
        val policy = repository.policy(task.bookId)
        if (policy.mode == IllustrationAutomationMode.MANUAL ||
            (policy.mode == IllustrationAutomationMode.IMMERSIVE && !policy.immersiveAuthorized)
        ) {
            repository.disable(task.bookId, System.currentTimeMillis())
            workCanceller(task.bookId)
            return
        }
        if (task.status.isResumable()) {
            val issue = availabilityIssue(task.bookId, task.chapterIndex)
            if (issue != null) {
                pauseForConfiguration(task, issue)
                return
            }
            workEnqueuer(task.bookId)
        }
    }

    private suspend fun pauseForConfiguration(
        task: com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask,
        issue: AutomationConfigurationIssue
    ) {
        repository.saveProgress(task.copy(
            status = com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PAUSED,
            error = issue.name,
            updatedAt = System.currentTimeMillis()
        ))
    }

    /** 取消单个自动化任务：落库标记 CANCELLED、暂停关联会话、必要时强停并接续 Worker。 */
    suspend fun cancelTask(taskId: String, now: Long = System.currentTimeMillis()): Boolean {
        val existing = repository.task(taskId)
        val wasActive = existing?.status in setOf(
            IllustrationAutomationTask.Status.ANALYZING,
            IllustrationAutomationTask.Status.GENERATING
        )
        val cancelled = repository.cancelTask(taskId, now)
        val sessionId = existing?.sessionId.orEmpty()
        if (sessionId.isNotBlank()) {
            runCatching { runtime.service.pause(sessionId) }
        }
        if (cancelled && existing != null) {
            val remaining = orderedAutomationTasks(repository.scheduledTasks(existing.bookId))
            val hasNextRunnable = remaining.any {
                it.status.isResumable() && it.status !in AUTOMATION_BARRIER_STATUSES
            }
            if (hasNextRunnable) {
                // Keep the Worker alive so sibling concurrent chapters are never killed;
                // the pipeline observer cancels only this chapter coroutine and frees its slot.
                if (wasActive) workEnqueuer(existing.bookId)
            } else {
                workCanceller(existing.bookId)
            }
        }
        return cancelled
    }

    /** 取消指定书籍下所有非终态、失败或待核对的自动化任务，并强制停止对应 Worker。 */
    suspend fun cancelAll(bookId: Long, now: Long = System.currentTimeMillis()): Int {
        if (bookId <= 0L) return 0
        val tasks = repository.observeTasks(bookId).first()
        var count = 0
        tasks.filter {
            it.status.isResumable() ||
                it.status == IllustrationAutomationTask.Status.FAILED ||
                it.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT
        }.forEach { task ->
            if (cancelTask(task.id, now)) count++
        }
        workCanceller(bookId)
        return count
    }

    private fun cancelBookWork(bookId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(bookId))
    }

    private fun enqueueBook(bookId: Long) {
        val request = OneTimeWorkRequestBuilder<IllustrationAutomationWorker>()
            .setInputData(workDataOf(IllustrationAutomationWorker.INPUT_BOOK_ID to bookId))
            .setConstraints(
                // 只要求有可用网络；不再限制 Wi-Fi 或低电量暂停。
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(bookId),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private companion object {
        /** 同一本书只有一个串行队列，章节之间绝不并发抢占通道。 */
        fun workName(bookId: Long): String = "illustration-automation-book-$bookId"
    }
}

data class BatchEnqueueResult(
    val queuedChapters: List<Int> = emptyList(),
    val skippedChapters: List<Int> = emptyList(),
    val issue: AutomationConfigurationIssue? = null
) {
    val queuedCount: Int get() = queuedChapters.size
}

enum class AutomationConfigurationIssue {
    NO_ACTIVE_SCHEME,
    MISSING_CREDENTIAL,
    NO_NOVELAI_CONFIGURATION,
    INVALID_CONFIGURATION
}

internal data class AutomationQueueTarget(
    val chapterIndex: Int,
    val origin: IllustrationAutomationTask.Origin
)

/** 当前章永远第一，后续章节只在当前章完成后按章号升序预生成。 */
internal fun automationQueuePlan(
    chapterIndex: Int,
    chapterCount: Int,
    preGenerateChapters: Int,
    chapterProgress: Float,
    preferNextChapter: Boolean
): List<AutomationQueueTarget> {
    if (chapterIndex < 0 || chapterCount <= 0 || chapterIndex >= chapterCount) return emptyList()
    val pregen = preGenerateChapters.coerceAtLeast(0)
    return buildList {
        add(AutomationQueueTarget(chapterIndex, IllustrationAutomationTask.Origin.CURRENT))
        for (ahead in 1..pregen) {
            val target = chapterIndex + ahead
            if (target >= chapterCount) break
            add(AutomationQueueTarget(target, IllustrationAutomationTask.Origin.PREGENERATE))
        }
    }
}

internal val AUTOMATION_BARRIER_STATUSES = setOf(
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.WAITING_FOR_READER
)

/**
 * Only one current reading position may lead a book. Older content versions for a chapter are
 * ignored, terminal chapters leave the queue, and blocked chapters remain as barriers.
 */
internal fun orderedAutomationTasks(
    tasks: List<IllustrationAutomationTask>
): List<IllustrationAutomationTask> {
    val latestByChapter = tasks.groupBy { it.chapterIndex }.values.mapNotNull { versions ->
        versions.maxWithOrNull(
            compareBy<IllustrationAutomationTask> { it.updatedAt }.thenBy { it.createdAt }
        )
    }
    return latestByChapter
        .filter { it.status != IllustrationAutomationTask.Status.COMPLETED &&
            it.status != IllustrationAutomationTask.Status.CANCELLED }
        .sortedWith(
            compareBy<IllustrationAutomationTask> {
                if (it.origin == IllustrationAutomationTask.Origin.CURRENT) 0 else 1
            }.thenBy { it.chapterIndex }
                .thenBy { it.createdAt }
                .thenBy { it.updatedAt }
        )
}

internal suspend fun NovelAiIllustrationRuntime.automationAvailabilityIssue(
    bookId: Long,
    chapterIndex: Int
): AutomationConfigurationIssue? = automationConfigurationIssue {
    val chapter = context(bookId, chapterIndex, fullChapterAuthorized = true)
    val schemeId = activeNovelAiSchemeId(chapter.schemes)
    gateway.configurationFingerprint(schemeId)
}

internal suspend fun automationConfigurationIssue(validate: suspend () -> Unit): AutomationConfigurationIssue? =
    try {
        validate()
        null
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: NoActiveImageSchemeException) {
        AutomationConfigurationIssue.NO_ACTIVE_SCHEME
    } catch (failure: UnsupportedImageSchemeException) {
        AutomationConfigurationIssue.INVALID_CONFIGURATION
    } catch (failure: com.mozhi.reader.ai.client.AiClientException.MissingKey) {
        AutomationConfigurationIssue.MISSING_CREDENTIAL
    } catch (failure: com.mozhi.reader.ai.client.AiClientException.NotConfigured) {
        AutomationConfigurationIssue.NO_NOVELAI_CONFIGURATION
    } catch (failure: IllegalArgumentException) {
        AutomationConfigurationIssue.INVALID_CONFIGURATION
    } catch (failure: Exception) {
        AutomationConfigurationIssue.INVALID_CONFIGURATION
    }

private fun IllustrationAutomationPolicy.isEnabled(): Boolean =
    mode != IllustrationAutomationMode.MANUAL &&
        (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

internal fun IllustrationAutomationTask.Status.isRetryableForRetry(): Boolean = this in setOf(
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT,
    IllustrationAutomationTask.Status.CANCELLED
)

/** 收集本书历史上处于失败、暂停、取消、待核对或已规划未完成态的章节索引。 */
internal fun collectHistoricalUnfinishedChapters(
    tasks: List<IllustrationAutomationTask>,
    totalChapters: Int
): List<Int> {
    if (tasks.isEmpty() || totalChapters <= 0) return emptyList()
    val latestByChapter = tasks.groupBy { it.chapterIndex }.mapValues { (_, list) ->
        list.maxWithOrNull(compareBy<IllustrationAutomationTask> { it.updatedAt }.thenBy { it.createdAt })
    }
    return latestByChapter.values.mapNotNull { task ->
        if (task == null || task.chapterIndex !in 0 until totalChapters) return@mapNotNull null
        val unfinished = task.status.isRetryableForRetry() ||
            task.status == IllustrationAutomationTask.Status.PLANNED
        if (unfinished) task.chapterIndex else null
    }.sorted()
}

internal fun batchChapterRange(startChapterIndex: Int, chapterCount: Int, totalChapters: Int): IntRange {
    if (startChapterIndex < 0 || chapterCount <= 0 || totalChapters <= 0 || startChapterIndex >= totalChapters) {
        return IntRange.EMPTY
    }
    return startChapterIndex until minOf(totalChapters, startChapterIndex + chapterCount)
}
