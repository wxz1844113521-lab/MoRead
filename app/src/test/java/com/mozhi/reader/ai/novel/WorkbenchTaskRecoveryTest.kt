package com.mozhi.reader.ai.novel

import android.app.Application
import androidx.room.Room
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WorkbenchTaskRecoveryTest {
    private lateinit var db: MoReadDatabase
    private val dao get() = db.novelWorkbenchDao()
    private fun task(id: String = "image", status: String = "PENDING", snapshot: String = "") = NovelWorkbenchTaskEntity(
        id, 1, 0, "CG", id, id, sourceRevision = "r", status = status,
        requestSnapshotJson = snapshot, createdAt = 1, updatedAt = 1
    )

    @Before fun setup() {
        runBlocking {
            db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MoReadDatabase::class.java).build()
            db.bookDao().insertBook(BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 1))
        }
    }
    @After fun teardown() { db.close() }

    @Test fun recoveryMarksOnlyInFlightTasksUnknownWithoutInventingFinishTime() = runBlocking {
        val trace = ImageGenerationTrace().start(10).phase(ImageGenerationPhase.Preparing, 10)
            .phase(ImageGenerationPhase.Requesting, 20)
        dao.saveTask(task(status = "RUNNING").withGenerationTrace(trace))
        dao.saveTask(task("waiting"))
        dao.saveTask(task("legacy", "RUNNING"))

        recoverInterruptedWorkbenchTasks(db, 1, 100, "interrupted")

        val recovered = dao.task("image")!!
        assertEquals("UNKNOWN", recovered.status)
        assertEquals(100L, recovered.updatedAt)
        assertEquals("interrupted", recovered.generationTrace().current?.error)
        assertNull(recovered.generationTrace().current?.endedAt)
        assertEquals(trace.current?.phases, recovered.generationTrace().current?.phases)
        assertEquals("PENDING", dao.task("waiting")!!.status)
        assertEquals("", dao.task("legacy")!!.requestSnapshotJson)
    }

    @Test fun unreadableRouteCannotOverwritePauseMadeAfterQueueWasRead() = runBlocking {
        val queued = task(snapshot = "{broken")
        val paused = queued.copy(status = "PAUSED", prompt = "latest", updatedAt = 20)
        dao.saveTask(paused)
        blockUnreadableWorkbenchRequest(dao, queued, 30, "configuration changed")
        assertEquals(paused, dao.task(queued.id))
    }

    @Test fun unreadableRoutePreservesLatestFieldsWhenBlocking() = runBlocking {
        val queued = task(snapshot = "{broken")
        dao.saveTask(queued.copy(prompt = "latest", candidateJson = "keep", updatedAt = 20))
        blockUnreadableWorkbenchRequest(dao, queued, 30, "configuration changed")
        val result = dao.task(queued.id)!!
        assertEquals("BLOCKED", result.status)
        assertEquals("latest", result.prompt)
        assertEquals("keep", result.candidateJson)
        assertEquals("configuration changed", result.error)
    }

    @Test fun unreadableRouteCannotBlockAReplacedRequest() = runBlocking {
        val queued = task(snapshot = "{broken")
        val replaced = queued.copy(requestSnapshotJson = "{\"trace\":{\"attempts\":[]}}", updatedAt = 20)
        dao.saveTask(replaced)
        blockUnreadableWorkbenchRequest(dao, queued, 30, "configuration changed")
        assertEquals(replaced, dao.task(queued.id))
    }
}
