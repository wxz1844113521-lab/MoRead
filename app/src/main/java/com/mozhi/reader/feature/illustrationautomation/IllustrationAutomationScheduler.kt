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
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IllustrationAutomationScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: IllustrationAutomationRepository,
    private val runtime: NovelAiIllustrationRuntime
) {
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
            scheduleTask(task.id)
        }
        return null
    }

    suspend fun scheduleBook(bookId: Long) {
        val policy = repository.policy(bookId)
        if (policy.mode == IllustrationAutomationMode.MANUAL ||
            (policy.mode == IllustrationAutomationMode.IMMERSIVE && !policy.immersiveAuthorized)
        ) {
            repository.disable(bookId, System.currentTimeMillis())
            return
        }
        val pending = repository.pending(bookId)
        val firstChapter = pending.firstOrNull()?.chapterIndex ?: return
        val issue = availabilityIssue(bookId, firstChapter)
        if (issue != null) {
            pending.forEach { pauseForConfiguration(it, issue) }
            return
        }
        pending.forEach { enqueue(it.id) }
    }

    suspend fun scheduleTask(taskId: String) {
        val task = repository.task(taskId) ?: return
        val policy = repository.policy(task.bookId)
        if (policy.mode == IllustrationAutomationMode.MANUAL ||
            (policy.mode == IllustrationAutomationMode.IMMERSIVE && !policy.immersiveAuthorized)
        ) {
            repository.disable(task.bookId, System.currentTimeMillis())
            return
        }
        if (task.status.isResumable()) {
            val issue = availabilityIssue(task.bookId, task.chapterIndex)
            if (issue != null) {
                pauseForConfiguration(task, issue)
                return
            }
            enqueue(task.id)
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

    private fun enqueue(taskId: String) {
        val request = OneTimeWorkRequestBuilder<IllustrationAutomationWorker>()
            .setInputData(workDataOf(IllustrationAutomationWorker.INPUT_TASK_ID to taskId))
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
            SERIAL_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    private companion object {
        const val SERIAL_WORK_NAME = "illustration-automation-serial"
    }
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

/**
 * Pre-generates upcoming chapters before the current chapter when the reader is already past the
 * midpoint (or explicitly asked for next-chapter priority). A nearly finished current chapter is
 * skipped so fast page turns do not wait on it.
 */
internal fun automationQueuePlan(
    chapterIndex: Int,
    chapterCount: Int,
    preGenerateChapters: Int,
    chapterProgress: Float,
    preferNextChapter: Boolean
): List<AutomationQueueTarget> {
    if (chapterIndex < 0 || chapterCount <= 0 || chapterIndex >= chapterCount) return emptyList()
    val pregen = preGenerateChapters.coerceAtLeast(0)
    val prioritizeNext = preferNextChapter || (chapterProgress >= 0.5f && pregen > 0)
    val skipCurrent = chapterProgress >= 0.5f && pregen > 0
    val targets = mutableListOf<AutomationQueueTarget>()
    if (prioritizeNext) {
        for (ahead in 1..pregen) {
            val target = chapterIndex + ahead
            if (target >= chapterCount) break
            targets += AutomationQueueTarget(target, IllustrationAutomationTask.Origin.PREGENERATE)
        }
    }
    if (!skipCurrent) {
        targets += AutomationQueueTarget(chapterIndex, IllustrationAutomationTask.Origin.CURRENT)
    }
    if (!prioritizeNext) {
        for (ahead in 1..pregen) {
            val target = chapterIndex + ahead
            if (target >= chapterCount) break
            targets += AutomationQueueTarget(target, IllustrationAutomationTask.Origin.PREGENERATE)
        }
    }
    return targets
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
