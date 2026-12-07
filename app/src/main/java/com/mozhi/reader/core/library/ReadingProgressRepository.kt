package com.mozhi.reader.core.library

import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.VnReadingProgressEntity
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ReadingProgressType { Shared, VisualNovel }
data class ProgressSession(val bookId: Long, val type: ReadingProgressType, val id: Long)
data class ProgressEvent(val session: ProgressSession, val order: Long)

/** Session ownership is per book AND mode. Event numbers are captured before asynchronous work. */
class ReadingProgressRepository(
    private val database: MoReadDatabase,
    private val sharedBookDao: com.mozhi.reader.core.database.dao.BookDao? = null
) {
    private val serial = Mutex()
    private val clock = AtomicLong()
    private val owners = mutableMapOf<Pair<Long, ReadingProgressType>, Long>()
    private val applied = mutableMapOf<Pair<Long, ReadingProgressType>, Long>()

    @Synchronized fun begin(bookId: Long, type: ReadingProgressType): ProgressSession {
        val session = ProgressSession(bookId, type, clock.incrementAndGet())
        owners[bookId to type] = session.id
        return session
    }
    fun event(session: ProgressSession) = ProgressEvent(session, clock.incrementAndGet())
    @Synchronized private fun accept(event: ProgressEvent): Boolean {
        val key = event.session.bookId to event.session.type
        if (owners[key] != event.session.id || event.order <= (applied[key] ?: 0)) return false
        applied[key] = event.order
        return true
    }
    suspend fun saveShared(event: ProgressEvent, locator: String, chapter: Int, offset: Int, end: Boolean = false): Boolean = serial.withLock {
        require(event.session.type == ReadingProgressType.Shared)
        if (!accept(event)) return@withLock false
        (sharedBookDao ?: database.bookDao()).updateProgress(event.session.bookId, locator, chapter, offset, System.currentTimeMillis(), end)
        true
    }
    suspend fun saveVn(event: ProgressEvent, progress: VnReadingProgressEntity): Boolean = serial.withLock {
        require(event.session.type == ReadingProgressType.VisualNovel && progress.bookId == event.session.bookId)
        if (!accept(event)) return@withLock false
        database.workbenchRefinementDao().saveVn(progress)
        true
    }
    suspend fun vn(bookId: Long) = database.workbenchRefinementDao().vnProgress(bookId)
}
