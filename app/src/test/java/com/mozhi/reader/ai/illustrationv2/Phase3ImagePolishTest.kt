package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.NovelAiV5ReferenceScaler
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustrationv2.host.stylePresetModelMismatchWarning
import com.mozhi.reader.core.media.IllustrationThumbnailCache
import com.mozhi.reader.core.media.ImageStorageTranscoder
import com.mozhi.reader.feature.illustrationautomation.shouldRescheduleAfterExit
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Phase3ImagePolishTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun thumbnailCacheClearsPerBookAndPrunesOldestOverBudget() {
        val filesDir = temp.newFolder("files")
        val thumbsRoot = File(filesDir, "illustrations/thumbs")
        val book1 = File(thumbsRoot, "book-1").apply { mkdirs() }
        val book2 = File(thumbsRoot, "book-2").apply { mkdirs() }
        val f1 = File(book1, "a.jpg").apply { writeBytes(ByteArray(100)); setLastModified(1_000L) }
        val f2 = File(book1, "b.jpg").apply { writeBytes(ByteArray(100)); setLastModified(2_000L) }
        val f3 = File(book2, "c.jpg").apply { writeBytes(ByteArray(100)); setLastModified(3_000L) }

        val evicted = IllustrationThumbnailCache.pruneCacheIfNeeded(thumbsRoot, maxBytes = 150L)
        assertEquals(2, evicted)
        assertFalse(f1.exists())
        assertFalse(f2.exists())
        assertTrue(f3.exists())

        val f1New = File(book1, "d.jpg").apply { writeBytes(ByteArray(50)) }
        assertEquals(1, IllustrationThumbnailCache.clearBookThumbnails(filesDir, 1L))
        assertFalse(f1New.exists())
        assertTrue(f3.exists())
        assertEquals(0, IllustrationThumbnailCache.clearBookThumbnails(filesDir, -1L))
    }

    @Test fun decodeSampleSizesPreventOversizedOom() {
        assertEquals(1, ImageStorageTranscoder.sampleSizeForMaxEdge(1024, 1536))
        assertTrue(ImageStorageTranscoder.sampleSizeForMaxEdge(6000, 4000) >= 2)
        assertEquals(1, NovelAiV5ReferenceScaler.sampleSizeForReference(1024, 1536))
        assertTrue(NovelAiV5ReferenceScaler.sampleSizeForReference(8192, 6000) >= 4)
    }

    @Test fun stripStyleConflictingNegativesRemovesOnlyConflictingTokens() {
        val baseNeg = "lowres, film grain, negative space, blank page, screentone, halftone, watermark, 1.2::bad hands::"
        val ink = ImagePromptQuality.stripStyleConflictingNegatives(baseNeg, "ink wash, xieyi, watercolor")
        assertFalse(ink.contains("negative space"))
        assertFalse(ink.contains("blank page"))
        assertTrue(ink.contains("film grain"))
        assertTrue(ink.contains("1.2::bad hands::"))

        val vintage = ImagePromptQuality.stripStyleConflictingNegatives(baseNeg, "35mm analog vintage photo")
        assertFalse(vintage.contains("film grain"))
        assertTrue(vintage.contains("negative space"))

        val manga = ImagePromptQuality.stripStyleConflictingNegatives(baseNeg, "monochrome manga panel")
        assertFalse(manga.contains("screentone"))
        assertFalse(manga.contains("halftone"))
        assertTrue(manga.contains("watermark"))

        assertEquals(baseNeg, ImagePromptQuality.stripStyleConflictingNegatives(baseNeg, "1girl, sunny garden"))
    }

    @Test fun stylePresetModelMismatchWarningChecksBoundModel() {
        val preset = StylePreset(id = "s1", name = "水墨", boundModel = "nai-diffusion-4-5-full")
        assertNull(stylePresetModelMismatchWarning(null, "gpt-image-1"))
        assertNull(stylePresetModelMismatchWarning(preset, "nai-diffusion-4-5-full"))
        assertNull(stylePresetModelMismatchWarning(preset.copy(boundModel = null), "gpt-image-1"))
        val warning = stylePresetModelMismatchWarning(preset, "gpt-image-1")
        assertNotNull(warning)
        assertTrue(warning!!.contains("nai-diffusion-4-5-full"))
        assertTrue(warning.contains("gpt-image-1"))
    }

    @Test fun shouldRescheduleAfterExitDetectsNewQueuedTaskOnlyWhenEnabled() = runBlocking {
        val repo = mockk<IllustrationAutomationRepository>()
        val queued = IllustrationAutomationTask(
            id = "t1", bookId = 7L, chapterIndex = 2, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.QUEUED,
            createdAt = 1L, updatedAt = 1L
        )
        coEvery { repo.policy(7L) } returns IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION)
        coEvery { repo.scheduledTasks(7L) } returns listOf(queued)
        assertTrue(shouldRescheduleAfterExit(7L, repo))

        coEvery { repo.policy(7L) } returns IllustrationAutomationPolicy(mode = IllustrationAutomationMode.MANUAL)
        assertFalse(shouldRescheduleAfterExit(7L, repo))

        coEvery { repo.policy(7L) } returns IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION)
        coEvery { repo.scheduledTasks(7L) } returns listOf(queued.copy(status = IllustrationAutomationTask.Status.FAILED))
        assertFalse(shouldRescheduleAfterExit(7L, repo))
    }
}
