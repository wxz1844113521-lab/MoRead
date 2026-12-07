package com.mozhi.reader.ai.novel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.mozhi.reader.MainActivity
import com.mozhi.reader.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

@EntryPoint
@InstallIn(SingletonComponent::class)
interface NovelWorkbenchEntryPoint { fun workbench(): NovelWorkbenchRepository }

class NovelWorkbenchWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val repository by lazy {
        EntryPointAccessors.fromApplication(applicationContext, NovelWorkbenchEntryPoint::class.java).workbench()
    }
    override suspend fun doWork(): Result {
        val bookId = inputData.getLong("bookId", 0)
        if (bookId <= 0) return Result.failure()
        return try {
            setForeground(info(WorkbenchCounts(0, 0, 0, 0, 0)))
            repository.run(bookId) { setForeground(info(it)) }
            Result.success()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { Result.failure() }
    }
    override suspend fun getForegroundInfo(): ForegroundInfo = info(WorkbenchCounts(0, 0, 0, 0, 0))
    private fun info(counts: WorkbenchCounts): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, applicationContext.getString(R.string.wb_title), NotificationManager.IMPORTANCE_LOW))
        val intent = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.wb_notification))
            .setContentText(applicationContext.getString(R.string.wb_counts, counts.done, counts.review, counts.failed, counts.waiting))
            .setContentIntent(intent).setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(counts.total, counts.done + counts.review + counts.failed, counts.total == 0).build()
        return ForegroundInfo(7300 + (inputData.getLong("bookId", 0) % 1000).toInt(), notification,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
    }
    companion object {
        private const val CHANNEL = "novel_workbench"
        fun enqueue(context: Context, bookId: Long) {
            val work = OneTimeWorkRequestBuilder<NovelWorkbenchWorker>().setInputData(workDataOf("bookId" to bookId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            // Append a wake-up even when the previous worker is just finishing; pending rows cannot be stranded.
            WorkManager.getInstance(context).enqueueUniqueWork("novel-workbench-$bookId", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }
}
