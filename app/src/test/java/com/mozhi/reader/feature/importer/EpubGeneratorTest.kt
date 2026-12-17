package com.mozhi.reader.feature.importer

import java.nio.file.Files
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubGeneratorTest {
    private val generator = EpubGenerator()

    @Test
    fun `generates a minimal valid epub package`() {
        val directory = Files.createTempDirectory("moread-epub-test").toFile()
        val output = directory.resolve("sample.epub")
        val chapters = listOf(
            TxtChapter(0, "第一章 初见", "江南有雨。\u000C\n\n灯火可亲。📖", 0, 12),
            TxtChapter(1, "第二章 同行", "长路漫漫。", 13, 20)
        )

        val result = generator.generate(output, "墨知示例", "墨知", chapters)

        assertTrue(result.file.isFile)
        assertEquals(2, result.chapters.size)
        ZipInputStream(result.file.inputStream()).use { input ->
            assertEquals("mimetype", input.nextEntry.name)
        }
        ZipFile(result.file).use { zip ->
            assertNotNull(zip.getEntry("META-INF/container.xml"))
            assertNotNull(zip.getEntry("OEBPS/content.opf"))
            assertNotNull(zip.getEntry("OEBPS/nav.xhtml"))
            assertNotNull(zip.getEntry("OEBPS/text/chapter-00001.xhtml"))
            val mime = zip.getInputStream(zip.getEntry("mimetype")).bufferedReader().readText()
            assertEquals("application/epub+zip", mime)

            val packageDocument = zip.getInputStream(zip.getEntry("OEBPS/content.opf"))
                .bufferedReader()
                .use { it.readText() }
            assertTrue(
                packageDocument.contains(
                    Regex("""<meta property="dcterms:modified">\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z</meta>""")
                )
            )

            val xmlEntries = listOf(
                "META-INF/container.xml",
                "OEBPS/content.opf",
                "OEBPS/nav.xhtml",
                "OEBPS/toc.ncx",
                "OEBPS/text/chapter-00001.xhtml",
                "OEBPS/text/chapter-00002.xhtml"
            )
            val documentBuilder = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
            }.newDocumentBuilder()
            xmlEntries.forEach { path ->
                val entry = requireNotNull(zip.getEntry(path))
                zip.getInputStream(entry).use { input ->
                    documentBuilder.parse(input)
                }
                val content = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                assertTrue("$path 必须从 XML 声明开始", content.startsWith("<?xml"))
            }
        }
    }

    @Test
    fun `embeds selected chapter images and cover with valid relative references`() {
        val directory = Files.createTempDirectory("moread-illustrated-epub-test").toFile()
        val output = directory.resolve("illustrated.epub")
        val image = directory.resolve("scene.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val cover = directory.resolve("cover.jpg").apply { writeBytes(byteArrayOf(5, 6, 7)) }
        val selectedChapters = listOf(TxtChapter(4, "第五章", "雨停了，少女回头。", 0, 10))

        generator.generate(output, "图文书", "作者", selectedChapters,
            images = listOf(EpubExportImage("scene-a", 4, 4, image, "image/png", "她回头 & 微笑")),
            cover = EpubExportCover(cover, "image/jpeg"))

        ZipFile(output).use { zip ->
            assertNotNull(zip.getEntry("OEBPS/images/illustration-00001.png"))
            assertNotNull(zip.getEntry("OEBPS/images/cover.jpg"))
            val opf = zip.getInputStream(zip.getEntry("OEBPS/content.opf")).bufferedReader().use { it.readText() }
            assertTrue(opf.contains("href=\"images/illustration-00001.png\" media-type=\"image/png\""))
            assertTrue(opf.contains("href=\"images/cover.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\""))
            assertTrue(opf.contains("<meta name=\"cover\" content=\"image-1\"/>"))
            val parsedOpf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(opf.byteInputStream())
            assertEquals(6, parsedOpf.getElementsByTagNameNS("http://www.idpf.org/2007/opf", "item").length)
            val chapter = zip.getInputStream(zip.getEntry("OEBPS/text/chapter-00001.xhtml"))
                .bufferedReader().use { it.readText() }
            assertTrue(chapter.contains("src=\"../images/illustration-00001.png\""))
            assertTrue(chapter.contains("alt=\"她回头 &amp; 微笑\""))
            val parsed = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(chapter.byteInputStream())
            assertEquals(1, parsed.getElementsByTagNameNS("http://www.w3.org/1999/xhtml", "img").length)
            val imageBytes = zip.getInputStream(zip.getEntry("OEBPS/images/illustration-00001.png")).readBytes()
            assertArrayEquals(image.readBytes(), imageBytes)
        }
    }

    @Test
    fun `rejects illustrations outside selected chapter scope and missing assets`() {
        val directory = Files.createTempDirectory("moread-epub-scope-test").toFile()
        val output = directory.resolve("scope.epub")
        val image = directory.resolve("image.png").apply { writeBytes(byteArrayOf(1)) }
        val selected = listOf(TxtChapter(8, "第九章", "正文", 0, 2))

        assertTrue(runCatching {
            generator.generate(output, "书", "", selected,
                images = listOf(EpubExportImage("outside", 7, 0, image, "image/png")))
        }.isFailure)
        assertTrue(runCatching {
            generator.generate(output, "书", "", selected,
                images = listOf(EpubExportImage("missing", 8, 0, File(directory, "gone.png"), "image/png")))
        }.isFailure)
    }
}
