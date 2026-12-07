package com.mozhi.reader.core.library

import android.content.Context
import com.mozhi.reader.core.database.dao.IllustrationDao
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.retrieval.AnnotationVisibility
import com.mozhi.reader.core.retrieval.ReadingScope
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class IllustrationEmbeddingEndToEndTest {
    @Test
    fun `selection preview becomes an anchored reader illustration and survives chapter re-entry`() = runTest {
        val filesRoot = Files.createTempDirectory("moread-illustration-e2e").toFile()
        val annotationsDir = File(filesRoot, "illustrations/7/annotations").apply { mkdirs() }
        val preview = File(annotationsDir, "selected.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        File("${preview.absolutePath}.recipe.json").writeText("""{"prompt":"selected scene"}""")
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        val inserted = slot<IllustrationEntity>()
        coEvery { dao.insert(capture(inserted)) } returns 51L
        coEvery { settings.setArtEmbedded(7L, true) } just Runs
        val repository = IllustrationRepository(context, dao, settings)
        val candidate = illustration(
            imagePath = preview.absolutePath.replace(File.separatorChar, '/'),
            chapter = 2,
            offset = 4,
            anchor = """{"quote":"雨停以后"}"""
        )

        assertTrue(preview.isFile)
        assertFalse(
            AnnotationVisibility.isIllustrationVisible(
                candidate,
                emptyList(),
                ReadingScope.WholeBook
            )
        )

        val saved = repository.keepStudioCandidate(candidate)
        val roomRow = inserted.captured.copy(id = saved.id)
        coEvery { dao.get(saved.id) } returns roomRow
        val reopened = repository.get(saved.id)

        assertTrue(saved.imagePath.startsWith(File(filesRoot, "illustrations/7").absolutePath))
        assertFalse(saved.imagePath.contains("/annotations/"))
        assertTrue(File(saved.imagePath).isFile)
        assertTrue(File("${saved.imagePath}.recipe.json").isFile)
        assertFalse(preview.exists())
        assertEquals(2, roomRow.chapterIndex)
        assertEquals(4, roomRow.charOffset)
        assertEquals("""{"quote":"雨停以后"}""", roomRow.textAnchorJson)
        assertTrue(roomRow.shouldEmbedInReader())
        assertTrue(
            AnnotationVisibility.isIllustrationVisible(
                roomRow,
                emptyList(),
                ReadingScope.WholeBook
            )
        )
        assertEquals(saved.id, reopened?.id)
        assertEquals(saved.imagePath, reopened?.imagePath)
        coVerify(exactly = 1) { settings.setArtEmbedded(7L, true) }
    }

    @Test
    fun `dismissed selection preview leaves no reader row`() = runTest {
        val filesRoot = Files.createTempDirectory("moread-illustration-dismiss").toFile()
        val annotationsDir = File(filesRoot, "illustrations/7/annotations").apply { mkdirs() }
        val preview = File(annotationsDir, "dismissed.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        File("${preview.absolutePath}.recipe.json").writeText("{}")
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val context = mockk<Context> { every { filesDir } returns filesRoot }
        val repository = IllustrationRepository(context, dao, settings)

        repository.discardStudioCandidate(7L, preview.absolutePath)

        assertFalse(preview.exists())
        assertFalse(File("${preview.absolutePath}.recipe.json").exists())
        coVerify(exactly = 0) { dao.insert(any()) }
        coVerify(exactly = 0) { settings.setArtEmbedded(any(), any()) }
    }

    private fun illustration(
        imagePath: String,
        chapter: Int?,
        offset: Int?,
        anchor: String
    ) = IllustrationEntity(
        bookId = 7,
        chapterIndex = chapter,
        charOffset = offset,
        sourceText = "雨停以后",
        prompt = "雨停以后，少女站在书店门口",
        imagePath = imagePath,
        textAnchorJson = anchor,
        createdAt = 1
    )
}
