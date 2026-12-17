package com.mozhi.reader.feature.illustrationexport

/** Image format written into exported EPUB packages. */
enum class EpubImageFormat {
    /** Keep the original source file bytes untouched. */
    ORIGINAL,
    /** Transcode to JPEG at the selected [EpubJpegQuality], falling back to the source on failure. */
    JPEG,
    /** Transcode to lossless PNG, falling back to the source on failure. */
    PNG
}

/** JPEG quality tiers used when [EpubImageFormat.JPEG] is selected. */
enum class EpubJpegQuality(val quality: Int) {
    /** High quality (92). */
    HIGH(92),
    /** Balanced quality (82). */
    BALANCED(82),
    /** Compact quality (70). */
    COMPACT(70)
}

/**
 * Options controlling EPUB export. Defaults preserve legacy behavior:
 * original image files, plus cover and chapter title-page illustrations included.
 */
data class EpubExportOptions(
    val imageFormat: EpubImageFormat = EpubImageFormat.ORIGINAL,
    val jpegQuality: EpubJpegQuality = EpubJpegQuality.BALANCED,
    val includeCoverAndTitlePage: Boolean = true
) {
    /**
     * Whether an illustration at [charOffset] should be written into the EPUB.
     * A chapter title-page illustration sits at the very start of a chapter (offset 0);
     * when [includeCoverAndTitlePage] is off those images (and the book cover) are omitted.
     */
    fun includesIllustration(charOffset: Int): Boolean =
        includeCoverAndTitlePage || !isTitlePageIllustration(charOffset)

    companion object {
        const val TITLE_PAGE_CHAR_OFFSET = 0

        fun isTitlePageIllustration(charOffset: Int): Boolean = charOffset == TITLE_PAGE_CHAR_OFFSET
    }
}