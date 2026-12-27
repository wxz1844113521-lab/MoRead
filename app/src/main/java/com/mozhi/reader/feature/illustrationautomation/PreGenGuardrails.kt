package com.mozhi.reader.feature.illustrationautomation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.mozhi.reader.MainActivity
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.PreGenStopReason

internal const val PRE_GEN_STOP_NOTIFICATION_CHANNEL = "illustration_automation"
private const val PRE_GEN_STOP_NOTIFICATION_BASE_ID = 7420
private const val PRE_GEN_STOP_REASON_DAILY_FALLBACK = "Daily pre-draw limit reached"

internal class PreGenDailyLimitReachedException(
    val usedToday: Int,
    val dailyLimit: Int
) : Exception("Daily pre-generation limit reached: $usedToday/$dailyLimit")

internal fun effectivePreGenPlanningConcurrency(
    userPlanningConcurrency: Int,
    config: BookPreGenRunState?,
    origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.PREGENERATE
): Int = if (origin != IllustrationAutomationTask.Origin.CURRENT && config != null && config.active) {
    config.pacing.effectivePlanningConcurrency()
} else {
    userPlanningConcurrency.coerceIn(1, 2)
}

internal fun effectivePreGenImageConcurrency(
    userImageConcurrency: Int,
    config: BookPreGenRunState?,
    origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.PREGENERATE,
    compatibleSchemeCount: Int = 1
): Int {
    val perScheme = if (origin != IllustrationAutomationTask.Origin.CURRENT && config != null && config.active) {
        config.pacing.effectiveImageConcurrency(userImageConcurrency)
    } else {
        userImageConcurrency.coerceIn(1, 4)
    }
    return com.mozhi.reader.ai.media.ImageDispatchExecutor.resolveEffectiveTotalConcurrency(
        singleSchemeConcurrency = perScheme,
        compatibleSchemeCount = compatibleSchemeCount
    )
}

internal fun effectivePreGenCooldownMillis(
    defaultCooldownMillis: Long,
    config: BookPreGenRunState?,
    origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.PREGENERATE
): Long = if (origin != IllustrationAutomationTask.Origin.CURRENT && config != null && config.active) {
    config.pacing.effectiveCooldownMillis(defaultCooldownMillis)
} else {
    defaultCooldownMillis.coerceAtLeast(0L)
}

internal fun isDailyLimitReached(
    generatedToday: Int,
    config: BookPreGenRunState?
): Boolean {
    if (config == null || !config.active || config.dailyImageLimit <= 0) return false
    return generatedToday >= config.dailyImageLimit
}

internal class ConsecutiveFailureTracker(
    private val threshold: Int = BookPreGenRunState.DEFAULT_CIRCUIT_BREAKER_THRESHOLD
) {
    var consecutiveFailures: Int = 0
        private set

    fun onCompleted() {
        consecutiveFailures = 0
    }

    /** Returns true on the failure that reaches or exceeds [overrideThreshold] (or initial threshold). */
    fun onFailed(overrideThreshold: Int? = null): Boolean {
        consecutiveFailures += 1
        val effective = overrideThreshold ?: threshold
        return effective > 0 && consecutiveFailures >= effective
    }
}

internal suspend fun checkAndHandleDailyLimitBeforeImage(
    bookId: Long,
    repository: IllustrationAutomationRepository,
    todayKey: String,
    origin: IllustrationAutomationTask.Origin = IllustrationAutomationTask.Origin.PREGENERATE,
    context: Context? = null,
    bookTitle: String = ""
): PreGenDailyLimitReachedException? {
    if (origin != IllustrationAutomationTask.Origin.PREGENERATE) return null
    val config = BookPreGenSessionRegistry.shared.activeConfig(bookId) ?: return null
    if (config.dailyImageLimit <= 0) return null
    val usedToday = runCatching { repository.generatedToday(bookId, todayKey) }.getOrDefault(0)
    if (!isDailyLimitReached(usedToday, config)) return null
    if (context != null) {
        handlePreGenStopped(context, bookId, bookTitle, repository, PreGenStopReason.STOPPED_BY_DAILY_LIMIT)
    } else {
        BookPreGenSessionRegistry.shared.markStopped(bookId, PreGenStopReason.STOPPED_BY_DAILY_LIMIT)
        runCatching { repository.cancelQueuedPregenerate(bookId, PRE_GEN_STOP_REASON_DAILY_FALLBACK, System.currentTimeMillis()) }
    }
    return PreGenDailyLimitReachedException(usedToday, config.dailyImageLimit)
}

internal suspend fun handlePreGenStopped(
    context: Context,
    bookId: Long,
    bookTitle: String,
    repository: IllustrationAutomationRepository,
    reason: PreGenStopReason,
    detail: String = ""
) {
    val firstStop = BookPreGenSessionRegistry.shared.markStoppedIfFirst(bookId, reason, detail)
    val stopMessage = when (reason) {
        PreGenStopReason.STOPPED_BY_DAILY_LIMIT -> context.getString(R.string.v13911_pregen_stop_reason_daily)
        PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER -> context.getString(R.string.v13911_pregen_stop_reason_circuit)
    }
    runCatching { repository.cancelQueuedPregenerate(bookId, stopMessage, System.currentTimeMillis()) }
    if (firstStop) {
        notifyPreGenStopped(context, bookId, bookTitle, reason, detail)
    }
}

internal fun notifyPreGenStopped(
    context: Context,
    bookId: Long,
    bookTitle: String,
    reason: PreGenStopReason,
    detail: String = ""
) {
    runCatching {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                PRE_GEN_STOP_NOTIFICATION_CHANNEL,
                context.getString(R.string.illustration_automation_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(
                    R.string.illustration_automation_notification_channel_description
                )
                setShowBadge(false)
            }
        )
        val displayTitle = bookTitle.trim().ifBlank { "#$bookId" }
        val (title, body) = when (reason) {
            PreGenStopReason.STOPPED_BY_DAILY_LIMIT -> {
                context.getString(R.string.v13911_pregen_notif_daily_title) to
                    context.getString(R.string.v13911_pregen_notif_daily_body, displayTitle)
            }
            PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER -> {
                context.getString(R.string.v13911_pregen_notif_circuit_title) to
                    context.getString(R.string.v13911_pregen_notif_circuit_body, displayTitle, detail.trim())
            }
        }
        val intent = PendingIntent.getActivity(
            context,
            (bookId and 0x7FFF).toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, PRE_GEN_STOP_NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = PRE_GEN_STOP_NOTIFICATION_BASE_ID + ((bookId and 0xFF).toInt())
        manager.notify(id, notification)
    }
}
