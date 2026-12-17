package com.mozhi.reader.feature.illustrationautomation

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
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

    suspend fun scheduleTaskForNextLocalDay(taskId: String) {
        val task = repository.task(taskId) ?: return
        if (task.status != com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PLANNED) return
        val policy = repository.policy(task.bookId)
        if (!policy.isEnabled()) return
        val issue = availabilityIssue(task.bookId, task.chapterIndex)
        if (issue != null) {
            pauseForConfiguration(task, issue)
            return
        }
        val delay = delayUntilNextLocalDay(Instant.now(), ZoneId.systemDefault())
        enqueue(task.id, delay)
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

    private fun enqueue(
        taskId: String,
        initialDelay: Duration = Duration.ZERO
    ) {
        val request = OneTimeWorkRequestBuilder<IllustrationAutomationWorker>()
            .setInputData(workDataOf(IllustrationAutomationWorker.INPUT_TASK_ID to taskId))
            .setInitialDelay(initialDelay.toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setConstraints(
                // 只要求有可用网络；不再限制 Wi-Fi 或低电量暂停。
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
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

internal enum class AutomationConfigurationIssue {
    NO_ACTIVE_SCHEME,
    MISSING_CREDENTIAL,
    NO_NOVELAI_CONFIGURATION,
    INVALID_CONFIGURATION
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
    } catch (failure: com.mozhi.reader.ai.client.AiClientException.MissingKey) {
        AutomationConfigurationIssue.MISSING_CREDENTIAL
    } catch (failure: com.mozhi.reader.ai.client.AiClientException.NotConfigured) {
        AutomationConfigurationIssue.NO_NOVELAI_CONFIGURATION
    } catch (failure: IllegalArgumentException) {
        val message = failure.message.orEmpty()
        when {
            message.contains("已保存的 NovelAI", ignoreCase = true) -> AutomationConfigurationIssue.NO_ACTIVE_SCHEME
            message.contains("仅支持 NovelAI", ignoreCase = true) -> AutomationConfigurationIssue.INVALID_CONFIGURATION
            else -> AutomationConfigurationIssue.NO_NOVELAI_CONFIGURATION
        }
    } catch (failure: Exception) {
        AutomationConfigurationIssue.INVALID_CONFIGURATION
    }

internal fun delayUntilNextLocalDay(now: Instant, zoneId: ZoneId): Duration {
    val nextStart = now.atZone(zoneId).toLocalDate().plusDays(1).atStartOfDay(zoneId).toInstant()
    return Duration.between(now, nextStart).coerceAtLeast(Duration.ZERO)
}

private fun IllustrationAutomationPolicy.isEnabled(): Boolean =
    mode != IllustrationAutomationMode.MANUAL &&
        (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)
