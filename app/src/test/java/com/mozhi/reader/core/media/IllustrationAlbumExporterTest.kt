package com.mozhi.reader.core.media

import java.nio.file.Files
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationAlbumExporterTest {
    @Test fun `exports in selected order without reencoding original bytes`() {
        val root = Files.createTempDirectory("moread-album-export").toFile()
        val firstBytes = byteArrayOf(1, 2, 3, 4)
        val secondBytes = byteArrayOf(9, 8, 7)
        val first = item(root, "a", "窗边", 2, firstBytes)
        val second = item(root, "b", "雨夜", 3, secondBytes, "image/jpeg")
        val selection = IllustrationAlbumSelection.fromAdopted(listOf(first, second))
            .reorder(listOf("b", "a"))
        val output = root.resolve("album.zip")

        IllustrationAlbumExporter.export(selection, "雨中 & 书", output)

        ZipInputStream(output.inputStream()).use { zip ->
            assertEquals("images/001-illustration.jpg", zip.nextEntry.name)
            assertArrayEquals(secondBytes, zip.readBytes())
            assertEquals("images/002-illustration.png", zip.nextEntry.name)
            assertArrayEquals(firstBytes, zip.readBytes())
            assertEquals("metadata.csv", zip.nextEntry.name)
        }
        ZipFile(output).use { zip ->
            val csv = zip.getInputStream(zip.getEntry("metadata.csv")).bufferedReader().use { it.readText() }
            assertTrue(csv.contains("\"雨中 & 书\",\"1\",\"b\",\"雨夜\""))
            assertTrue(csv.contains("\"雨中 & 书\",\"2\",\"a\",\"窗边\""))
            assertTrue(csv.contains("images/001-illustration.jpg"))
        }
    }

    @Test fun `chapter filter builds a smaller sortable export list`() {
        val root = Files.createTempDirectory("moread-album-filter").toFile()
        val selection = IllustrationAlbumSelection.fromAdopted(listOf(
            item(root, "a", "one", 0, byteArrayOf(1)),
            item(root, "b", "two", 1, byteArrayOf(2)),
            item(root, "c", "three", 2, byteArrayOf(3))
        )).filterChapters(setOf(0, 2))

        assertEquals(listOf("a", "c"), selection.items.map { it.id })
        assertEquals(listOf("c", "a"), selection.reorder(listOf("c", "a")).items.map { it.id })
        assertTrue(runCatching { selection.reorder(listOf("a", "a")) }.isFailure)
    }

    @Test fun `untrusted names cannot create zip paths or traversal entries`() {
        val root = Files.createTempDirectory("moread-album-traversal").toFile()
        val malicious = item(root, "../../outside", "../../secret\\evil.png", 0, byteArrayOf(1))
        val output = root.resolve("safe.zip")

        IllustrationAlbumExporter.export(IllustrationAlbumSelection.fromAdopted(listOf(malicious)), "../book", output)

        ZipFile(output).use { zip ->
            val paths = zip.entries().asSequence().map { it.name }.toList()
            assertEquals(listOf("images/001-secret-evil-png.png", "metadata.csv"), paths)
            assertFalse(paths.any { it.contains("..") || it.startsWith("/") })
        }
    }

    private fun item(root: java.io.File, id: String, name: String, chapter: Int, bytes: ByteArray,
        mediaType: String = "image/png") = AdoptedIllustrationAlbumItem(
        id, name, chapter, "第${chapter + 1}章", 12, root.resolve("$chapter-${id.hashCode()}.img").apply { writeBytes(bytes) }, mediaType, 1000L + chapter
    )
}
