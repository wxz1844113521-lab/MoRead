package com.mozhi.reader.core.library

import android.content.Context
import com.mozhi.reader.core.database.dao.IllustrationDao
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IllustrationVersionRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun switchingUsesAnExistingAssetAndNeverInsertsOrDeletesFiles() = runTest {
        val file = temporary.newFile("historical.png").apply { writeBytes(byteArrayOf(1)) }
        val current = image(15, "current.png")
        val target = image(14, file.absolutePath)
        val dao = mockk<IllustrationDao>()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        coEvery { dao.get(14) } returns target
        coEvery { dao.switchReaderReference(current, 14) } returns target

        val switched = IllustrationRepository(mockk<Context>(), dao, settings).switchReaderReference(current, 14)

        assertEquals(target, switched)
        assertTrue(file.isFile)
        coVerify(exactly = 1) { dao.switchReaderReference(current, 14) }
        coVerify(exactly = 1) { settings.setArtEmbedded(7, true) }
        coVerify(exactly = 0) { dao.insert(any()) }
        coVerify(exactly = 0) { dao.delete(any()) }
    }

    @Test fun missingHistoricalFileDoesNotChangeReaderReference() = runTest {
        val dao = mockk<IllustrationDao>()
        val target = image(14, temporary.root.resolve("missing.png").absolutePath)
        coEvery { dao.get(14) } returns target
        val repository = IllustrationRepository(mockk<Context>(), dao, mockk(relaxed = true))

        assertTrue(runCatching { repository.switchReaderReference(image(15, "current.png"), 14) }.isFailure)

        coVerify(exactly = 0) { dao.switchReaderReference(any(), any()) }
    }

    @Test fun versionsForReaderAnchorListsCurrentAndHistoricalFilesInCreationOrder() = runTest {
        val oldFile = temporary.newFile("old.png").apply { writeBytes(byteArrayOf(1)) }
        val currentFile = temporary.newFile("current.png").apply { writeBytes(byteArrayOf(1)) }
        val dao = mockk<IllustrationDao>()
        val current = image(15, currentFile.absolutePath).copy(createdAt = 3, id = 15)
        val old = image(14, oldFile.absolutePath).copy(createdAt = 1, id = 14)
        val missing = image(13, temporary.root.resolve("missing.png").absolutePath).copy(createdAt = 2, id = 13)
        coEvery { dao.usesForReaderAnchor(7, 0, 20, "anchor") } returns listOf(
            use(14, "slot-old", "INLINE"),
            use(13, "slot-missing", "CG"),
            use(12, "slot-cover", "COVER")
        )
        coEvery { dao.get(14) } returns old
        coEvery { dao.get(13) } returns missing
        coEvery { dao.get(12) } returns image(12, oldFile.absolutePath)

        val versions = IllustrationRepository(mockk<Context>(), dao, mockk(relaxed = true))
            .versionsForReaderAnchor(current)

        assertEquals(listOf(14L, 15L), versions.map { it.id })
        coVerify(exactly = 0) { dao.get(12) }
        coVerify(exactly = 1) { dao.usesForReaderAnchor(7, 0, 20, "anchor") }
    }

    @Test fun versionsForReaderAnchorWithoutChapterOnlyReturnsLiveCurrentArt() = runTest {
        val dao = mockk<IllustrationDao>()
        val missing = image(15, temporary.root.resolve("missing.png").absolutePath).copy(chapterIndex = null)
        val repository = IllustrationRepository(mockk<Context>(), dao, mockk(relaxed = true))

        assertTrue(repository.versionsForReaderAnchor(missing).isEmpty())
        coVerify(exactly = 0) { dao.usesForReaderAnchor(any(), any(), any(), any()) }
    }

    private fun use(imageId: Long, key: String, purpose: String) = com.mozhi.reader.core.database.entity.IllustrationUseEntity(
        bookId = 7, useKey = key, illustrationId = imageId, chapterIndex = 0, charOffset = 20,
        anchorJson = "anchor", purpose = purpose, characterKey = "", current = false, updatedAt = 1
    )

    private fun image(id: Long, path: String) = IllustrationEntity(id = id, bookId = 7,
        chapterIndex = 0, charOffset = 20, textAnchorJson = "anchor", imagePath = path, prompt = "", createdAt = 1)
}
