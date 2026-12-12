package com.mozhi.reader.ai.novel

import androidx.room.withTransaction
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.NovelWorkbenchDao
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity

/** Call under the repository edit lock so a concurrent retry cannot lose its queue state. */
internal suspend fun recoverInterruptedWorkbenchTasks(
    database: MoReadDatabase, bookId: Long, observedAt: Long, error: String
) = database.withTransaction {
    val dao = database.novelWorkbenchDao()
    for (task in dao.tasks(bookId).filter { it.status == "RUNNING" }) {
        val recovered = if (task.kind == "MARK") task else task.interruptedGenerationTrace(error)
        dao.saveTask(recovered.copy(status = "UNKNOWN", updatedAt = observedAt))
    }
}

/** Routing can suspend: never overwrite a pause or a replacement made since the queue read. */
internal suspend fun blockUnreadableWorkbenchRequest(
    dao: NovelWorkbenchDao, queued: NovelWorkbenchTaskEntity, observedAt: Long, error: String
) {
    val latest = dao.task(queued.id) ?: return
    if (latest.status != "PENDING" || latest.requestSnapshotJson != queued.requestSnapshotJson) return
    dao.saveTask(latest.copy(status = "BLOCKED", error = error, updatedAt = observedAt))
}
