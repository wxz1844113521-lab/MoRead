package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.dao.NovelWorkbenchDao
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageBillingRisk
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class WorkbenchImageExecutionTest {
    private val dao = mockk<NovelWorkbenchDao>()
    private val library = mockk<LibraryRepository>()
    private val media = mockk<AiMediaGenerationService>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val channels = mockk<ImageGenerationChannelResolver>()
    private val lock = Mutex()
    private val channel = ImageGenerationChannel("Named lane", "local", ResolvedImageGeneration(mockk(), "local"))
    private lateinit var latest: NovelWorkbenchTaskEntity
    private fun execution() = WorkbenchImageExecution(dao, library, media, consistency, channels, lock, { 100L }, { "outcome unknown" })

    @Before fun setup() {
        latest = NovelWorkbenchTaskEntity("image", 1, 0, "CG", "scene", "Scene", prompt = "scene",
            sourceRevision = "r", status = "RUNNING", createdAt = 1, updatedAt = 1)
        coEvery { dao.task("image") } answers { latest }
        coEvery { dao.saveTask(any()) } answers { latest = firstArg() }
        coEvery { dao.characters(1) } returns emptyList()
        coEvery { library.getBook(1) } returns BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, 1)
        coEvery { library.bookTextRevision(1) } returns "r"
        coEvery { consistency.style(1) } returns StyleSpec()
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageBillingDecision(ImageBillingRisk.FREE_SAFE, "1216x832", 28, "safe")
    }

    @Test fun cancellationWhileFirstTraceWriteWaitsRecordsCancelledUnknown() = runBlocking {
        lock.lock()
        val running = launch(start = CoroutineStart.UNDISPATCHED) { execution().execute(latest, channel, false) }
        running.cancel()
        lock.unlock()
        running.join()
        assertEquals("UNKNOWN", latest.status)
        assertEquals(true, latest.generationTrace().current?.cancelled)
        assertNotNull(latest.generationTrace().current?.endedAt)
        coVerify(exactly = 0) { media.authorizeImageRequest(any(), any(), any(), any()) }
    }

    @Test fun observerKeepsLatestFieldsAndSpecificUnknownFailureForDetails() = runBlocking {
        val failure = AiClientException.Timeout()
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(),
            any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            latest = latest.copy(prompt = "updated while running", candidateJson = "retained")
            observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Requesting))
            assertEquals("updated while running", latest.prompt)
            assertEquals("retained", latest.candidateJson)
            assertEquals("RUNNING", latest.status)
            throw failure
        }
        execution().execute(latest, channel, false)
        assertEquals("UNKNOWN", latest.status)
        assertEquals("outcome unknown", latest.error)
        assertEquals(failure.message, latest.generationTrace().current?.error)
        assertEquals(ImageGenerationPhase.Requesting, latest.generationTrace().current?.phases?.last()?.phase)
        assertNotNull(latest.generationTrace().current?.endedAt)
        assertEquals("updated while running", latest.prompt)
    }
}
