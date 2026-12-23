package com.mozhi.reader.feature.illustrationautomation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.mozhi.reader.MainActivity
import com.mozhi.reader.R

internal enum class AutomationForegroundStage {
    PREPARING,
    ANALYZING,
    GENERATING
}

internal data class AutomationForegroundState(
    val chapterIndex: Int,
    val stage: AutomationForegroundStage,
    val generated: Int = 0,
    val expected: Int = 0,
    val chapterTitle: String = ""
)

internal object IllustrationAutomationNotification {
    private const val CHANNEL_ID = "illustration_automation"
    private const val NOTIFICATION_ID = 7400

    fun buildForegroundInfo(context: Context, state: AutomationForegroundState): ForegroundInfo {
        ensureNotificationChannel(context)
        val cleanTitle = state.chapterTitle.trim()
        val chapterNumber = state.chapterIndex + 1
        val message = when (state.stage) {
            AutomationForegroundStage.PREPARING -> if (cleanTitle.isNotEmpty()) {
                context.getString(R.string.illustration_automation_notification_preparing_titled, cleanTitle)
            } else {
                context.getString(R.string.illustration_automation_notification_preparing, chapterNumber)
            }
            AutomationForegroundStage.ANALYZING -> if (cleanTitle.isNotEmpty()) {
                context.getString(R.string.illustration_automation_notification_analyzing_titled, cleanTitle)
            } else {
                context.getString(R.string.illustration_automation_notification_analyzing, chapterNumber)
            }
            AutomationForegroundStage.GENERATING -> if (cleanTitle.isNotEmpty()) {
                context.getString(
                    R.string.illustration_automation_notification_generating_titled,
                    cleanTitle,
                    state.generated.coerceAtLeast(0),
                    state.expected.coerceAtLeast(0)
                )
            } else {
                context.getString(
                    R.string.illustration_automation_notification_generating,
                    chapterNumber,
                    state.generated.coerceAtLeast(0),
                    state.expected.coerceAtLeast(0)
                )
            }
        }
        val intent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.illustration_automation_notification_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(intent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (state.stage == AutomationForegroundStage.GENERATING && state.expected > 0) {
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

    private fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.illustration_automation_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(
                    R.string.illustration_automation_notification_channel_description
                )
                setShowBadge(false)
            }
        )
    }

    internal suspend fun buildWorkerForegroundInfo(
        context: Context,
        inputBookId: Long,
        inputTaskId: String?,
        repository: com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository,
        resolveChapterTitle: suspend (Long, Int) -> String
    ): ForegroundInfo {
        val task = runCatching {
            val bookId = inputBookId.takeIf { it > 0L }
            if (bookId != null) orderedAutomationTasks(repository.scheduledTasks(bookId)).firstOrNull()
            else inputTaskId?.takeIf(String::isNotBlank)?.let { repository.task(it) }
        }.getOrNull()
        val chapterIndex = task?.chapterIndex ?: 0
        val stage = when (task?.status) {
            com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.ANALYZING ->
                AutomationForegroundStage.ANALYZING
            com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.GENERATING ->
                AutomationForegroundStage.GENERATING
            else -> AutomationForegroundStage.PREPARING
        }
        val expected = (task?.let { it.expectedImages.coerceAtLeast(it.generatedImages) } ?: 0)
            .coerceAtLeast(if (stage == AutomationForegroundStage.GENERATING) 1 else 0)
        val chapterTitle = task?.let { resolveChapterTitle(it.bookId, chapterIndex) }.orEmpty()
        return buildForegroundInfo(
            context,
            AutomationForegroundState(
                chapterIndex = chapterIndex,
                stage = stage,
                generated = task?.generatedImages ?: 0,
                expected = expected,
                chapterTitle = chapterTitle
            )
        )
    }
}
