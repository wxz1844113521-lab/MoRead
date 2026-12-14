package com.mozhi.reader.core.library

import android.content.Context
import com.mozhi.reader.core.database.dao.IllustrationDao
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.every
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.io.File

class IllustrationRepositoryTest {
    @Test
    fun `anchored illustration enables reader embedding after insert`() = runTest {
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        coEvery { dao.insert(any()) } returns 41L
        coEvery { settings.setArtEmbedded(7L, true) } just Runs
        val repository = IllustrationRepository(mockk<Context>(), dao, settings)

        val saved = repository.insert(
            image(
                chapter = 3,
                source = "雨停以后",
                anchor = """{"quote":"雨停以后"}"""
            )
        )

        assertEquals(41L, saved.id)
        coVerify(exactly = 1) { settings.setArtEmbedded(7L, true) }
    }

    @Test
    fun `book level illustration does not change reader embedding`() = runTest {
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        coEvery { dao.insert(any()) } returns 42L
        val repository = IllustrationRepository(mockk<Context>(), dao, settings)

        repository.insert(image(chapter = null, source = "封面"))

        coVerify(exactly = 0) { settings.setArtEmbedded(any(), any()) }
    }

    @Test
    fun `replacing an embedded illustration keeps reader embedding enabled`() = runTest {
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        coEvery { dao.replaceInReader(any(), any()) } returns 45L
        coEvery { settings.setArtEmbedded(7L, true) } just Runs
        val previous = image(chapter = 2, source = "原文", anchor = "{\"quote\":\"原文\"}").copy(id = 31L)
        val filesRoot = Files.createTempDirectory("moread-illustration-replacement").toFile()
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        val repository = IllustrationRepository(context, dao, settings)

        val saved = repository.keepStudioCandidate(image(2, "原文", "{\"quote\":\"原文\"}"), replace = previous)

        assertEquals(45L, saved.id)
        coVerify(exactly = 1) { dao.replaceInReader(previous, any()) }
        coVerify(exactly = 1) { settings.setArtEmbedded(7L, true) }
    }

    @Test
    fun `keeping a studio preview promotes it out of the hidden annotations directory`() = runTest {
        val filesRoot = Files.createTempDirectory("moread-illustrations").toFile()
        val pendingDir = File(filesRoot, "illustrations/7/annotations").apply { mkdirs() }
        val pending = File(pendingDir, "preview.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val sidecar = File("${pending.absolutePath}.recipe.json").apply { writeText("{}") }
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        coEvery { dao.insert(any()) } returns 43L

        val saved = IllustrationRepository(context, dao, settings).keepStudioCandidate(
            image(chapter = 2, source = "选中的原文", anchor = "{\"quote\":\"选中的原文\"}").copy(
                imagePath = pending.absolutePath
            )
        )

        assertTrue(saved.imagePath.startsWith(File(filesRoot, "illustrations/7").absolutePath))
        assertFalse(saved.imagePath.contains("${File.separator}annotations${File.separator}"))
        assertTrue(File(saved.imagePath).isFile)
        assertTrue(File("${saved.imagePath}.recipe.json").isFile)
        assertFalse(pending.exists())
        assertFalse(sidecar.exists())
        coVerify { dao.insert(match { it.imagePath == saved.imagePath }) }
    }

    @Test
    fun `failed database save leaves the preview available for retry`() = runTest {
        val filesRoot = Files.createTempDirectory("moread-illustration-retry").toFile()
        val pending = File(filesRoot, "illustrations/7/annotations/preview.png").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val dao = mockk<IllustrationDao>()
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        coEvery { dao.insert(any()) } throws IllegalStateException("storage busy")
        val repository = IllustrationRepository(context, dao, mockk(relaxed = true))
        val candidate = image(2, "选中的原文").copy(imagePath = pending.absolutePath)

        val failure = runCatching { repository.keepStudioCandidate(candidate) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(pending.isFile)
        coEvery { dao.insert(any()) } returns 44L
        val saved = repository.keepStudioCandidate(candidate)
        assertEquals(44L, saved.id)
        assertTrue(File(saved.imagePath).isFile)
        assertFalse(pending.exists())
    }

    @Test
    fun `discarding a studio preview removes only its image and recipe sidecar`() = runTest {
        val filesRoot = Files.createTempDirectory("moread-illustration-discard").toFile()
        val annotationsDir = File(filesRoot, "illustrations/7/annotations").apply { mkdirs() }
        val pending = File(annotationsDir, "preview.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val sidecar = File("${pending.absolutePath}.recipe.json").apply { writeText("{}") }
        val unrelated = File(annotationsDir, "other.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val dao = mockk<IllustrationDao>()
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        val repository = IllustrationRepository(context, dao, mockk(relaxed = true))

        repository.discardStudioCandidate(bookId = 7, imagePath = pending.absolutePath)

        assertFalse(pending.exists())
        assertFalse(sidecar.exists())
        assertTrue(unrelated.isFile)
        coVerify(exactly = 0) { dao.insert(any()) }
    }

    @Test
    fun `discard refuses files outside the books annotations directory`() = runTest {
        val filesRoot = Files.createTempDirectory("moread-illustration-outside").toFile()
        val outside = File(filesRoot, "illustrations/8/annotations/preview.png").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val dao = mockk<IllustrationDao>()
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        val repository = IllustrationRepository(context, dao, mockk(relaxed = true))

        repository.discardStudioCandidate(bookId = 7, imagePath = outside.absolutePath)

        assertTrue(outside.isFile)
        coVerify(exactly = 0) { dao.insert(any()) }
    }

    private fun image(
        chapter: Int?,
        source: String,
        anchor: String = ""
    ) = IllustrationEntity(
        bookId = 7,
        chapterIndex = chapter,
        charOffset = 0,
        sourceText = source,
        prompt = "prompt",
        imagePath = "/tmp/image.png",
        textAnchorJson = anchor,
        createdAt = 1
    )
}
