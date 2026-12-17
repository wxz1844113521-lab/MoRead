package com.mozhi.reader.core.illustration.automation

import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.database.entity.IllustrationAutomationPolicyEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationTaskEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationImageUsageEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationAutomationRepositoryTest {
    private val dao = mockk<IllustrationAutomationDao>(relaxed = true)
    private val repository = IllustrationAutomationRepository(dao)

    @Test
    fun missingPolicyUsesSafeManualDefaults() = runTest {
        coEvery { dao.policy(12L) } returns null

        assertEquals(IllustrationAutomationPolicy(), repository.policy(12L))
    }

    @Test
    fun immersiveModeRequiresExplicitAuthorization() {
        val policy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.IMMERSIVE,
            immersiveAuthorized = false
        )

        assertThrows(IllegalArgumentException::class.java) { policy.validate() }
    }

    @Test
    fun policyDefaultsMatchConservativePerBookSettings() {
        val policy = IllustrationAutomationPolicy()

        assertEquals(IllustrationAutomationMode.MANUAL, policy.mode)
        assertEquals(IllustrationDensity.ADAPTIVE, policy.density)
        assertEquals(5, policy.dailyImageLimit)
        assertEquals(4, policy.customImageCount)
        assertEquals(1, policy.preGenerateChapters)
        assertFalse(policy.immersiveAuthorized)
    }

    @Test
    fun customDensityCountRoundTripsThroughRoomDensityField() = runTest {
        val custom = IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM, customImageCount = 17)
        coEvery { dao.policy(12L) } returns IllustrationAutomationPolicyEntity(
            bookId = 12L,
            density = "CUSTOM:17",
            updatedAt = 78L
        )

        repository.savePolicy(12L, custom, 77L)
        val restored = repository.policy(12L)

        assertEquals(IllustrationDensity.CUSTOM, restored.density)
        assertEquals(17, restored.customImageCount)
        coVerify(exactly = 1) {
            dao.savePolicy(match { it.density == "CUSTOM:17" && it.bookId == 12L })
        }
    }

    @Test
    fun customDensityCountMustStayWithinOneAndTwenty() {
        assertThrows(IllegalArgumentException::class.java) {
            IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM, customImageCount = 0).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM, customImageCount = 21).validate()
        }
    }

    @Test
    fun disablingWritesManualPolicyAndCancelsOnlyQueuedRows() = runTest {
        coEvery { dao.cancelQueued(12L, any(), 77L) } returns 1
        val manual = IllustrationAutomationPolicy()

        repository.savePolicy(12L, manual, 77L)

        coVerify(exactly = 1) {
            dao.savePolicy(
                match<IllustrationAutomationPolicyEntity> {
                    it.bookId == 12L && it.mode == "MANUAL" && it.updatedAt == 77L
                }
            )
        }
        coVerify(exactly = 1) { dao.cancelQueued(12L, any(), 77L) }
    }

    @Test
    fun enqueueUsesUniqueBookChapterFingerprintAndPreservesProgressFields() = runTest {
        val persisted = IllustrationAutomationTaskEntity(
            id = "existing-task",
            bookId = 12L,
            chapterIndex = 3,
            sourceFingerprint = "chapter-hash",
            mode = "AUTO_ILLUSTRATION",
            origin = "CURRENT",
            status = "GENERATING",
            sessionId = "session-9",
            expectedImages = 4,
            generatedImages = 2,
            adoptedImages = 1,
            createdAt = 10L,
            updatedAt = 20L
        )
        coEvery { dao.task(12L, 3, "chapter-hash") } returns persisted

        val task = repository.enqueueIfAbsent(
            bookId = 12L,
            chapterIndex = 3,
            sourceFingerprint = "chapter-hash",
            mode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            now = 30L
        )

        assertEquals("existing-task", task.id)
        assertEquals(IllustrationAutomationTask.Status.GENERATING, task.status)
        assertEquals("session-9", task.sessionId)
        assertEquals(2, task.generatedImages)
        assertEquals(1, task.adoptedImages)
        coVerify(exactly = 1) { dao.insertTask(any()) }
    }

    @Test
    fun reserveImageUsagePassesDistinctStableKeysAndDailyLimitAtomically() = runTest {
        coEvery { dao.reserveImageUsage(any(), 3) } returns true

        assertTrue(
            repository.reserveImageUsage(
                bookId = 12L,
                localDate = "2026-12-16",
                generationKeys = listOf("session/shot/version/image-0", "session/shot/version/image-0", "session/shot/version/image-1"),
                dailyLimit = 3,
                now = 77L
            )
        )

        coVerify(exactly = 1) {
            dao.reserveImageUsage(
                match<List<IllustrationAutomationImageUsageEntity>> {
                    it.map(IllustrationAutomationImageUsageEntity::generationKey) ==
                        listOf("session/shot/version/image-0", "session/shot/version/image-1") &&
                        it.all { usage -> usage.bookId == 12L && usage.localDate == "2026-12-16" && usage.recordedAt == 77L }
                },
                3
            )
        }
    }

    @Test
    fun pendingTasksKeepsUnknownAttemptsRecoverableButDropsTerminalTasks() = runTest {
        coEvery { dao.pendingTasks(12L) } returns listOf(
            taskEntity("unknown", "UNKNOWN_RESULT"),
            taskEntity("paused", "PAUSED"),
            taskEntity("queued", "QUEUED"),
            taskEntity("failed", "FAILED")
        )

        val pending = repository.pending(12L)

        assertEquals(listOf("unknown", "paused", "queued"), pending.map { it.id })
    }

    private fun taskEntity(id: String, status: String) = IllustrationAutomationTaskEntity(
        id = id,
        bookId = 12L,
        chapterIndex = 3,
        sourceFingerprint = "fingerprint-$id",
        mode = "AUTO_ILLUSTRATION",
        origin = "CURRENT",
        status = status,
        createdAt = 1L,
        updatedAt = 2L
    )

    @Test
    fun readingCurrentPregeneratedChapterPromotesExistingTask() = runTest {
        val promoted = IllustrationAutomationTaskEntity(
            id = "prefetch-task", bookId = 12L, chapterIndex = 3, sourceFingerprint = "chapter-hash",
            mode = "IMMERSIVE", origin = "CURRENT", status = "QUEUED", createdAt = 10L, updatedAt = 30L
        )
        coEvery { dao.task(12L, 3, "chapter-hash") } returns promoted

        val task = repository.enqueueIfAbsent(
            bookId = 12L,
            chapterIndex = 3,
            sourceFingerprint = "chapter-hash",
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            now = 30L
        )

        assertEquals(IllustrationAutomationTask.Origin.CURRENT, task.origin)
        assertEquals(IllustrationAutomationTask.Status.QUEUED, task.status)
        coVerify(exactly = 1) {
            dao.promotePregeneratedTask(12L, 3, "chapter-hash", "IMMERSIVE", 30L)
        }
    }
}
