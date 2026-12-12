package com.mozhi.reader.feature.workbench

import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.novel.withGenerationTrace
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.feature.illustration.GenerationSlotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkbenchTaskProgressTest {
    private fun task(id: String, batch: String, status: String, kind: String = "CG") = NovelWorkbenchTaskEntity(
        id, 1, 0, kind, id, id, sourceRevision = "r", status = status,
        batchId = batch, createdAt = 1, updatedAt = 1
    )

    @Test fun openBatchDetailsKeepCompletedTasksAndReceiveLatestStatus() {
        val active = listOf(task("first", "a", "DONE"), task("second", "a", "REVIEW"), task("other", "b", "DONE"))
        assertEquals(listOf("first", "second"), workbenchImageTasks(active, setOf("a")).map { it.id })
        val finished = active.map { if (it.id == "second") it.copy(status = "DISMISSED") else it }
        assertTrue(workbenchImageTasks(finished, emptySet()).isEmpty())
        val detail = workbenchImageTasks(finished, emptySet(), "first")
        assertEquals(listOf("first", "second"), detail.map { it.id })
        assertTrue(detail.all { it.status == GenerationSlotStatus.Succeeded })
    }

    @Test fun retryWaitingStateUsesAuthoritativeStatusAndKeepsPriorErrorTrace() {
        val trace = ImageGenerationTrace().start(10).phase(ImageGenerationPhase.Requesting, 10).finish("offline", now = 20)
        val failed = task("image", "a", "FAILED").withGenerationTrace(trace)
        assertEquals(GenerationSlotStatus.Failed, failed.imageGenerationTask().status)
        val queued = failed.copy(status = "PENDING", error = "").imageGenerationTask()
        assertEquals(GenerationSlotStatus.Pending, queued.status)
        assertEquals("offline", queued.trace.current?.error)
    }

    @Test fun batchDetailExcludesAnalysisAndUnrelatedFinishedBatches() {
        val tasks = listOf(task("image", "a", "DONE"), task("analysis", "a", "DONE", "MARK"), task("other", "b", "DONE"))
        assertEquals(listOf("image"), workbenchImageTasks(tasks, emptySet(), "image").map { it.id })
    }
}
