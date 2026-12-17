package com.mozhi.reader.feature.illustrationexport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubExportSizeEstimatorTest {
    @Test
    fun `default options keep legacy export behavior`() {
        val options = EpubExportOptions()

        assertEquals(EpubImageFormat.ORIGINAL, options.imageFormat)
        assertEquals(82, options.jpegQuality.quality)
        assertTrue(options.includeCoverAndTitlePage)
        assertTrue(options.includesIllustration(0))
        assertTrue(options.includesIllustration(42))
        assertEquals(92, EpubJpegQuality.HIGH.quality)
        assertEquals(82, EpubJpegQuality.BALANCED.quality)
        assertEquals(70, EpubJpegQuality.COMPACT.quality)
    }

    @Test
    fun `title page toggle only filters chapter opening illustrations`() {
        val options = EpubExportOptions(includeCoverAndTitlePage = false)

        assertFalse(options.includesIllustration(0))
        assertTrue(options.includesIllustration(1))
        assertTrue(EpubExportOptions.isTitlePageIllustration(0))
        assertFalse(EpubExportOptions.isTitlePageIllustration(1))
    }

    @Test
    fun `format coefficients rank formats and quality tiers predictably`() {
        val original = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.ORIGINAL, EpubJpegQuality.BALANCED, "image/png")
        val png = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.PNG, EpubJpegQuality.BALANCED, "image/png")
        val high = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.JPEG, EpubJpegQuality.HIGH, "image/png")
        val balanced = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.JPEG, EpubJpegQuality.BALANCED, "image/png")
        val compact = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.JPEG, EpubJpegQuality.COMPACT, "image/png")

        assertEquals(1.0, original, 0.0001)
        assertTrue(png < original)
        assertTrue(compact < balanced)
        assertTrue(balanced < high)
        assertTrue(high < png)

        val pngFromJpeg = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.PNG, EpubJpegQuality.BALANCED, "image/jpeg")
        assertEquals(1.35, pngFromJpeg, 0.0001)
        val jpegFromJpeg = EpubExportSizeEstimator.imageCompressionCoefficient(EpubImageFormat.JPEG, EpubJpegQuality.BALANCED, "image/jpeg")
        assertTrue(jpegFromJpeg < balanced)
    }

    @Test
    fun `estimator applies selected format coefficients to matching illustrations and cover`() {
        val source = EpubExportEstimateSource(
            chapters = listOf(EpubExportChapterInput(0, 1_000)),
            illustrations = listOf(
                EpubExportIllustrationInput(0, 4, 1_000_000, "image/png"),
                EpubExportIllustrationInput(0, 20, 1_000_000, "image/png")
            ),
            coverSizeBytes = 500_000,
            coverMediaType = "image/png"
        )
        val textBytes = 5_498L // 1000 chars * 3 bytes * 1.15 markup + 2048 chapter overhead

        val original = EpubExportSizeEstimator.estimate(source, options = EpubExportOptions())
        assertEquals(2, original.illustrationCount)
        assertEquals(textBytes + 2_000_000 + 500_000, original.estimatedBytes)
        assertEquals(original.estimatedBytes, original.originalBytes)
        assertEquals(1f, original.sizeFraction, 0.0001f)

        val png = EpubExportSizeEstimator.estimate(source,
            options = EpubExportOptions(imageFormat = EpubImageFormat.PNG))
        val jpegHigh = EpubExportSizeEstimator.estimate(source,
            options = EpubExportOptions(imageFormat = EpubImageFormat.JPEG, jpegQuality = EpubJpegQuality.HIGH))
        val jpegBalanced = EpubExportSizeEstimator.estimate(source,
            options = EpubExportOptions(imageFormat = EpubImageFormat.JPEG, jpegQuality = EpubJpegQuality.BALANCED))
        val jpegCompact = EpubExportSizeEstimator.estimate(source,
            options = EpubExportOptions(imageFormat = EpubImageFormat.JPEG, jpegQuality = EpubJpegQuality.COMPACT))

        assertEquals(textBytes + 2 * 950_000 + 475_000, png.estimatedBytes)
        assertEquals(textBytes + 2 * 600_000 + 300_000, jpegHigh.estimatedBytes)
        assertEquals(textBytes + 2 * 420_000 + 210_000, jpegBalanced.estimatedBytes)
        assertEquals(textBytes + 2 * 300_000 + 150_000, jpegCompact.estimatedBytes)
        assertTrue(jpegCompact.estimatedBytes < jpegBalanced.estimatedBytes)
        assertTrue(jpegBalanced.estimatedBytes < jpegHigh.estimatedBytes)
        assertTrue(jpegHigh.estimatedBytes < png.estimatedBytes)
        assertTrue(png.estimatedBytes < original.estimatedBytes)
        assertEquals(2, jpegBalanced.illustrationCount)
        assertEquals(EpubExportSizeEstimator.formatBytes(jpegBalanced.estimatedBytes), jpegBalanced.formattedSize)
    }

    @Test
    fun `chapter range filters chapters and illustrations before estimating`() {
        val source = EpubExportEstimateSource(
            chapters = listOf(
                EpubExportChapterInput(0, 100),
                EpubExportChapterInput(1, 200),
                EpubExportChapterInput(2, 300)
            ),
            illustrations = listOf(
                EpubExportIllustrationInput(0, 4, 1_000, "image/png"),
                EpubExportIllustrationInput(1, 0, 2_000, "image/png"),
                EpubExportIllustrationInput(1, 9, 3_000, "image/png"),
                EpubExportIllustrationInput(2, 4, 4_000, "image/png")
            ),
            coverSizeBytes = 5_000,
            coverMediaType = "image/png"
        )

        val middle = EpubExportSizeEstimator.estimate(source, chapterRange = 1..1)
        assertEquals(2, middle.illustrationCount)
        assertEquals(2_738L + 2_000 + 3_000 + 5_000, middle.estimatedBytes)

        val first = EpubExportSizeEstimator.estimate(source, chapterRange = 0..0)
        assertEquals(1, first.illustrationCount)
        assertEquals(2_393L + 1_000 + 5_000, first.estimatedBytes)

        val none = EpubExportSizeEstimator.estimate(source, chapterRange = 9..10)
        assertEquals(0, none.illustrationCount)
        assertEquals(0L, none.estimatedBytes)
        assertEquals("约 0 B", none.formattedSize)
        assertEquals(0f, none.sizeFraction, 0.0001f)
    }

    @Test
    fun `title page toggle removes cover and chapter opening illustrations from estimate`() {
        val source = EpubExportEstimateSource(
            chapters = listOf(
                EpubExportChapterInput(0, 100),
                EpubExportChapterInput(1, 200),
                EpubExportChapterInput(2, 300)
            ),
            illustrations = listOf(
                EpubExportIllustrationInput(0, 4, 1_000, "image/png"),
                EpubExportIllustrationInput(1, 0, 2_000, "image/png"),
                EpubExportIllustrationInput(1, 9, 3_000, "image/png"),
                EpubExportIllustrationInput(2, 0, 4_000, "image/png")
            ),
            coverSizeBytes = 5_000,
            coverMediaType = "image/png"
        )

        val all = EpubExportSizeEstimator.estimate(source, options = EpubExportOptions())
        val withoutTitlePages = EpubExportSizeEstimator.estimate(
            source,
            options = EpubExportOptions(includeCoverAndTitlePage = false)
        )

        assertEquals(4, all.illustrationCount)
        assertEquals(2, withoutTitlePages.illustrationCount)
        assertEquals(all.estimatedBytes - 2_000 - 4_000 - 5_000, withoutTitlePages.estimatedBytes)
        assertEquals(withoutTitlePages.estimatedBytes, withoutTitlePages.originalBytes)
    }

    @Test
    fun `formats human readable size with one decimal and about prefix`() {
        assertEquals("约 0 B", EpubExportSizeEstimator.formatBytes(0))
        assertEquals("约 512 B", EpubExportSizeEstimator.formatBytes(512))
        assertEquals("约 1.5 KB", EpubExportSizeEstimator.formatBytes(1536))
        assertEquals("约 4.2 MB", EpubExportSizeEstimator.formatBytes((4.2 * 1024 * 1024).toLong()))
        assertEquals("约 3.0 GB", EpubExportSizeEstimator.formatBytes(3L * 1024 * 1024 * 1024))

        val estimate = EpubExportSizeEstimator.estimate(
            EpubExportEstimateSource(
                chapters = listOf(EpubExportChapterInput(0, 1_000_000)),
                illustrations = emptyList()
            )
        )
        assertTrue(estimate.formattedSize.startsWith("约 "))
        assertTrue(estimate.formattedSize.endsWith(" MB"))
    }
}