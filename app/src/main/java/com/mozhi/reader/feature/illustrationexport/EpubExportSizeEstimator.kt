package com.mozhi.reader.feature.illustrationexport

import java.util.Locale
import kotlin.math.roundToLong

/** One chapter as seen by the pre-export size estimator. */
data class EpubExportChapterInput(
    val chapterIndex: Int,
    val charCount: Int
)

/** One adopted illustration as seen by the pre-export size estimator. */
data class EpubExportIllustrationInput(
    val chapterIndex: Int,
    val charOffset: Int,
    val fileSizeBytes: Long,
    val mediaType: String
)

/** Lightweight source snapshot that can be collected once and re-estimated for any options. */
data class EpubExportEstimateSource(
    val chapters: List<EpubExportChapterInput>,
    val illustrations: List<EpubExportIllustrationInput>,
    val coverSizeBytes: Long? = null,
    val coverMediaType: String? = null
)

/** Result of a pre-export size estimate. */
data class EpubExportSizeEstimate(
    val estimatedBytes: Long,
    val originalBytes: Long,
    val formattedSize: String,
    val illustrationCount: Int
) {
    /** Estimated size relative to the uncompressed baseline, clamped for progress bars. */
    val sizeFraction: Float
        get() = if (originalBytes <= 0L) 0f
        else (estimatedBytes.toFloat() / originalBytes.toFloat()).coerceIn(0f, 1f)
}

/**
 * Pure pre-export estimator: selected chapter text length + matching illustration sizes
 * multiplied by the compression coefficient of the chosen format/quality.
 */
object EpubExportSizeEstimator {
    private const val UTF8_BYTES_PER_CHAR = 3L
    private const val MARKUP_OVERHEAD = 1.15
    private const val CHAPTER_FIXED_BYTES = 2048L

    private const val PNG_FROM_PNG = 0.95
    private const val PNG_FROM_OTHER = 1.35
    private const val JPEG_HIGH = 0.60
    private const val JPEG_BALANCED = 0.42
    private const val JPEG_COMPACT = 0.30
    private const val JPEG_REENCODE_FACTOR = 0.90

    fun estimate(
        source: EpubExportEstimateSource,
        chapterRange: IntRange? = null,
        options: EpubExportOptions = EpubExportOptions()
    ): EpubExportSizeEstimate {
        val chapters = source.chapters.filter { chapterRange == null || it.chapterIndex in chapterRange }
        val selectedChapters = chapters.mapTo(hashSetOf()) { it.chapterIndex }
        val images = source.illustrations.filter { illustration ->
            illustration.chapterIndex in selectedChapters &&
                illustration.fileSizeBytes > 0L &&
                options.includesIllustration(illustration.charOffset)
        }
        val textBytes = chapters.sumOf { chapter ->
            val raw = chapter.charCount.coerceAtLeast(0).toLong() * UTF8_BYTES_PER_CHAR
            (raw * MARKUP_OVERHEAD).roundToLong() + CHAPTER_FIXED_BYTES
        }
        val coverBytes = if (options.includeCoverAndTitlePage && chapters.isNotEmpty()) {
            (source.coverSizeBytes ?: 0L).coerceAtLeast(0L)
        } else {
            0L
        }
        val coverMediaType = source.coverMediaType ?: "image/jpeg"
        val imagesOriginal = images.sumOf { it.fileSizeBytes }
        val imagesEstimated = images.sumOf {
            estimateImageBytes(it.fileSizeBytes, it.mediaType, options)
        }
        val coverEstimated = estimateImageBytes(coverBytes, coverMediaType, options)
        val originalBytes = textBytes + imagesOriginal + coverBytes
        val estimatedBytes = textBytes + imagesEstimated + coverEstimated
        return EpubExportSizeEstimate(
            estimatedBytes = estimatedBytes,
            originalBytes = originalBytes,
            formattedSize = formatBytes(estimatedBytes),
            illustrationCount = images.size
        )
    }

    /** Estimated bytes for one image after applying the chosen format/quality coefficient. */
    fun estimateImageBytes(
        originalBytes: Long,
        mediaType: String,
        options: EpubExportOptions
    ): Long {
        if (originalBytes <= 0L) return 0L
        val coefficient = imageCompressionCoefficient(options.imageFormat, options.jpegQuality, mediaType)
        return (originalBytes * coefficient).roundToLong().coerceAtLeast(1L)
    }

    /** Compression coefficient of [format]/[jpegQuality] relative to the source file bytes. */
    fun imageCompressionCoefficient(
        format: EpubImageFormat = EpubImageFormat.ORIGINAL,
        jpegQuality: EpubJpegQuality = EpubJpegQuality.BALANCED,
        sourceMediaType: String = "image/png"
    ): Double = when (format) {
        EpubImageFormat.ORIGINAL -> 1.0
        EpubImageFormat.PNG -> if (sourceMediaType.equals("image/png", ignoreCase = true)) {
            PNG_FROM_PNG
        } else {
            PNG_FROM_OTHER
        }
        EpubImageFormat.JPEG -> {
            val base = when (jpegQuality) {
                EpubJpegQuality.HIGH -> JPEG_HIGH
                EpubJpegQuality.BALANCED -> JPEG_BALANCED
                EpubJpegQuality.COMPACT -> JPEG_COMPACT
            }
            if (sourceMediaType.equals("image/jpeg", ignoreCase = true)) base * JPEG_REENCODE_FACTOR else base
        }
    }

    /** Human readable size such as `约 4.2 MB`. */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "约 $safe B"
            safe < 1024L * 1024L -> "约 ${oneDecimal(safe / 1024.0)} KB"
            safe < 1024L * 1024L * 1024L -> "约 ${oneDecimal(safe / (1024.0 * 1024.0))} MB"
            else -> "约 ${oneDecimal(safe / (1024.0 * 1024.0 * 1024.0))} GB"
        }
    }

    private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)
}