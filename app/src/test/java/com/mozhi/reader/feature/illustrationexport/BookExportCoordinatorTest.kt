package com.mozhi.reader.feature.illustrationexport

import android.app.Application
import android.content.ContentResolver
import android.content.ContextWrapper
import android.net.Uri
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.feature.importer.EpubGenerator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookExportCoordinatorTest {
    @get:Rule val temporary = TemporaryFolder()

    private class ExportHarness(
        val coordinator: BookExportCoordinator,
        val sink: ByteArrayOutputStream,
        val uri: Uri,
        val cacheDir: File
    )

    private fun newHarness(
        root: File,
        texts: Map<Int, String>,
        illustrations: List<IllustrationEntity>,
        coverPath: String? = null
    ): ExportHarness {
        val uri = Uri.parse("content://test.export/book.epub")
        val sink = ByteArrayOutputStream()
        val resolver = mockk<ContentResolver>()
        every { resolver.openOutputStream(uri, "w") } returns sink
        val cacheDir = File(root, "cache").apply { mkdirs() }
        val book = BookEntity(
            id = BOOK_ID,
            title = "测试书",
            author = "作者",
            coverPath = coverPath,
            epubPath = "",
            sourceType = BookSourceType.TXT,
            importedAt = 1L,
            totalChapters = texts.size
        )
        val chapters = texts.keys.sorted().map { index ->
            ChapterEntity(
                id = index + 1L,
                bookId = BOOK_ID,
                chapterIndex = index,
                title = "第 ${index + 1} 章",
                href = "",
                charCount = texts.getValue(index).length
            )
        }
        val library = mockk<LibraryRepository>()
        every { library.observeBook(BOOK_ID) } returns flowOf(book)
        every { library.observeChapters(BOOK_ID) } returns flowOf(chapters)
        coEvery { library.readChapterTextStrict(BOOK_ID, any()) } answers {
            texts.getValue(secondArg<ChapterEntity>().chapterIndex)
        }
        val illustrationRepo = mockk<IllustrationRepository>()
        every { illustrationRepo.observeForReader(BOOK_ID) } returns flowOf(illustrations)
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getCacheDir(): File = cacheDir
            override fun getContentResolver(): ContentResolver = resolver
        }
        val coordinator = BookExportCoordinator(
            context = context,
            library = library,
            illustrations = illustrationRepo,
            epubGenerator = EpubGenerator(),
            imageConsistency = mockk<ImageConsistencyRepository>(relaxed = true),
            automation = mockk<IllustrationAutomationRepository>(relaxed = true)
        )
        return ExportHarness(coordinator, sink, uri, cacheDir)
    }

    private fun illustration(
        id: Long,
        chapterIndex: Int,
        charOffset: Int,
        file: File,
        mediaType: String = "image/png"
    ) = IllustrationEntity(
        id = id,
        bookId = BOOK_ID,
        chapterIndex = chapterIndex,
        charOffset = charOffset,
        prompt = "scene-$id",
        imagePath = file.absolutePath,
        mediaType = mediaType,
        createdAt = id
    )

    private fun byteFile(root: File, name: String, bytes: ByteArray = byteArrayOf(1, 2, 3, 4)): File =
        File(root, name).apply { writeBytes(bytes) }

    private fun pngFile(root: File, name: String): File {
        val file = File(root, name)
        val image = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val pixels = IntArray(16 * 16) { 0x80FF0000.toInt() }
        image.setRGB(0, 0, 16, 16, pixels, 0, 16)
        ImageIO.write(image, "png", file)
        return file
    }

    private fun ZipFile.readBytes(path: String): ByteArray =
        getInputStream(requireNotNull(getEntry(path))).use { it.readBytes() }

    private fun ZipFile.readText(path: String): String =
        getInputStream(requireNotNull(getEntry(path))).bufferedReader().use { it.readText() }

    private fun openZip(harness: ExportHarness): ZipFile {
        val file = File(temporary.root, "exported-${System.nanoTime()}.epub")
        file.writeBytes(harness.sink.toByteArray())
        return ZipFile(file)
    }

    @Test
    fun `legacy three argument export keeps cover and title page illustrations by default`() = runBlocking {
        val root = temporary.newFolder("legacy")
        val cover = byteFile(root, "cover.png", byteArrayOf(9, 9, 9))
        val first = byteFile(root, "ch0.png", byteArrayOf(1, 1, 1))
        val titlePage = byteFile(root, "ch1-title.png", byteArrayOf(2, 2, 2))
        val last = byteFile(root, "ch2.png", byteArrayOf(3, 3, 3))
        val harness = newHarness(
            root = root,
            texts = mapOf(0 to "第一章正文内容。", 1 to "第二章正文内容。", 2 to "第三章正文内容。"),
            illustrations = listOf(
                illustration(1, 0, 4, first),
                illustration(2, 1, 0, titlePage),
                illustration(3, 2, 4, last)
            ),
            coverPath = cover.absolutePath
        )
        harness.coordinator.exportEpub(BOOK_ID, harness.uri, 1..1)

        openZip(harness).use { zip ->
            assertNull(zip.getEntry("OEBPS/text/chapter-00002.xhtml"))
            assertNotNull(zip.getEntry("OEBPS/text/chapter-00001.xhtml"))
            assertNotNull(zip.getEntry("OEBPS/images/cover.png"))
            assertNotNull(zip.getEntry("OEBPS/images/illustration-00001.png"))
            assertNull(zip.getEntry("OEBPS/images/illustration-00002.png"))
            assertArrayEquals(titlePage.readBytes(), zip.readBytes("OEBPS/images/illustration-00001.png"))
            val opf = zip.readText("OEBPS/content.opf")
            assertTrue(opf.contains("properties=\"cover-image\""))
            assertEquals(2, Regex("media-type=\"image/png\"").findAll(opf).count())
        }
    }

    @Test
    fun `chapter range filters chapters and adopted illustrations`() = runBlocking {
        val root = temporary.newFolder("range")
        val img0 = byteFile(root, "ch0.png", byteArrayOf(1, 1))
        val img1 = byteFile(root, "ch1.png", byteArrayOf(2, 2))
        val img2 = byteFile(root, "ch2.png", byteArrayOf(3, 3))
        val harness = newHarness(
            root = root,
            texts = mapOf(0 to "甲章独特正文。", 1 to "乙章独特正文。", 2 to "丙章独特正文。"),
            illustrations = listOf(
                illustration(1, 0, 2, img0),
                illustration(2, 1, 4, img1),
                illustration(3, 2, 2, img2)
            )
        )
        harness.coordinator.exportEpub(
            bookId = BOOK_ID,
            destination = harness.uri,
            chapterRange = 1..2,
            options = EpubExportOptions()
        )

        openZip(harness).use { zip ->
            assertNull(zip.getEntry("OEBPS/text/chapter-00003.xhtml"))
            val chapter1 = zip.readText("OEBPS/text/chapter-00001.xhtml")
            val chapter2 = zip.readText("OEBPS/text/chapter-00002.xhtml")
            val chapter1Text = chapter1.replace(Regex("<[^>]+>|\\s+"), "")
            val chapter2Text = chapter2.replace(Regex("<[^>]+>|\\s+"), "")
            assertTrue(chapter1.contains("第 2 章"))
            assertTrue(chapter1Text.contains("乙章独特正文。"))
            assertTrue(chapter2.contains("第 3 章"))
            assertTrue(chapter2Text.contains("丙章独特正文。"))
            assertNull(zip.getEntry("OEBPS/images/illustration-00003.png"))
            assertArrayEquals(img1.readBytes(), zip.readBytes("OEBPS/images/illustration-00001.png"))
            assertArrayEquals(img2.readBytes(), zip.readBytes("OEBPS/images/illustration-00002.png"))
        }
        val failure = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.coordinator.exportEpub(BOOK_ID, harness.uri, 9..10) }
        }
        assertEquals("EXPORT_NO_CHAPTERS", failure.message)
    }

    @Test
    fun `title page toggle omits cover and chapter opening illustrations`() = runBlocking {
        val root = temporary.newFolder("toggle")
        val cover = byteFile(root, "cover.png", byteArrayOf(9, 9))
        val titlePage = byteFile(root, "title.png", byteArrayOf(5, 5))
        val body = byteFile(root, "body.png", byteArrayOf(6, 6))
        val harness = newHarness(
            root = root,
            texts = mapOf(0 to "章节正文。"),
            illustrations = listOf(
                illustration(1, 0, 0, titlePage),
                illustration(2, 0, 3, body)
            ),
            coverPath = cover.absolutePath
        )
        harness.coordinator.exportEpub(
            bookId = BOOK_ID,
            destination = harness.uri,
            options = EpubExportOptions(includeCoverAndTitlePage = false)
        )

        openZip(harness).use { zip ->
            assertNull(zip.getEntry("OEBPS/images/cover.png"))
            assertNull(zip.getEntry("OEBPS/images/illustration-00002.png"))
            assertArrayEquals(body.readBytes(), zip.readBytes("OEBPS/images/illustration-00001.png"))
            val opf = zip.readText("OEBPS/content.opf")
            assertFalse(opf.contains("cover-image"))
            assertEquals(1, Regex("media-type=\"image/png\"").findAll(opf).count())
        }
    }

    @Test
    fun `jpeg format transcodes real image and falls back to original when decode fails`() = runBlocking {
        val root = temporary.newFolder("jpeg")
        val good = pngFile(root, "good.png")
        val brokenBytes = "not-an-image".toByteArray()
        val broken = byteFile(root, "broken.png", brokenBytes)
        val harness = newHarness(
            root = root,
            texts = mapOf(0 to "章节正文足够容纳插图位置。"),
            illustrations = listOf(
                illustration(1, 0, 2, good),
                illustration(2, 0, 6, broken)
            )
        )
        harness.coordinator.exportEpub(
            bookId = BOOK_ID,
            destination = harness.uri,
            options = EpubExportOptions(imageFormat = EpubImageFormat.JPEG, jpegQuality = EpubJpegQuality.BALANCED)
        )

        openZip(harness).use { zip ->
            val opf = zip.readText("OEBPS/content.opf")
            assertTrue(opf.contains("href=\"images/illustration-00001.jpg\" media-type=\"image/jpeg\""))
            val jpegBytes = zip.readBytes("OEBPS/images/illustration-00001.jpg")
            assertTrue(jpegBytes.size > 2)
            assertEquals(0xFF, jpegBytes[0].toInt() and 0xFF)
            assertEquals(0xD8, jpegBytes[1].toInt() and 0xFF)
            assertTrue(opf.contains("href=\"images/illustration-00002.png\" media-type=\"image/png\""))
            assertArrayEquals(brokenBytes, zip.readBytes("OEBPS/images/illustration-00002.png"))
        }
        val leftovers = harness.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("moread-epub-image-") }
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun `estimateEpubSize reflects chapter range and selected format`() = runBlocking {
        val root = temporary.newFolder("estimate")
        val cover = pngFile(root, "cover.png")
        val first = pngFile(root, "ch0.png")
        val second = pngFile(root, "ch1.png")
        val harness = newHarness(
            root = root,
            texts = mapOf(0 to "第一章正文内容。", 1 to "第二章正文内容。"),
            illustrations = listOf(
                illustration(1, 0, 4, first),
                illustration(2, 1, 4, second)
            ),
            coverPath = cover.absolutePath
        )

        val originalRange = harness.coordinator.estimateEpubSize(
            BOOK_ID, 0..0, EpubExportOptions()
        )
        val compactRange = harness.coordinator.estimateEpubSize(
            BOOK_ID, 0..0, EpubExportOptions(imageFormat = EpubImageFormat.JPEG, jpegQuality = EpubJpegQuality.COMPACT)
        )
        val wholeBook = harness.coordinator.estimateEpubSize(BOOK_ID)

        assertEquals(1, originalRange.illustrationCount)
        assertEquals(1, compactRange.illustrationCount)
        assertTrue(originalRange.formattedSize.startsWith("约 "))
        assertTrue(compactRange.estimatedBytes < originalRange.estimatedBytes)
        assertEquals(2, wholeBook.illustrationCount)
        assertTrue(wholeBook.originalBytes > originalRange.originalBytes)
    }

    private companion object {
        const val BOOK_ID = 7L
    }
}