package com.mozhi.reader.feature.bookdetail

import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.feature.illustrationexport.EpubExportChapterInput
import com.mozhi.reader.feature.illustrationexport.EpubExportEstimateSource
import com.mozhi.reader.feature.illustrationexport.EpubExportIllustrationInput
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Builds the pre-export estimate source from the book's current chapters and adopted illustrations.
 * Read-only and local: missing files are skipped instead of failing the whole estimate.
 */
internal suspend fun collectEpubExportEstimateSource(
    bookId: Long,
    library: LibraryRepository,
    illustrations: IllustrationRepository,
    coverPath: String?
): EpubExportEstimateSource? = withContext(Dispatchers.IO) {
    val chapters = library.observeChapters(bookId).first().sortedBy { it.chapterIndex }
    if (chapters.isEmpty()) return@withContext null
    val chapterInputs = chapters.map { chapter ->
        EpubExportChapterInput(chapter.chapterIndex, library.readChapterTextStrict(bookId, chapter).length)
    }
    val adopted = illustrations.observeForReader(bookId).first()
        .filter { it.chapterIndex != null && it.charOffset != null }
    val illustrationInputs = adopted.mapNotNull { image ->
        val file = File(image.imagePath)
        if (!file.isFile || file.length() <= 0L) return@mapNotNull null
        val mediaType = image.mediaType?.takeIf { it in IMAGE_TYPES } ?: inferMediaType(file) ?: return@mapNotNull null
        EpubExportIllustrationInput(
            chapterIndex = requireNotNull(image.chapterIndex),
            charOffset = requireNotNull(image.charOffset),
            fileSizeBytes = file.length(),
            mediaType = mediaType
        )
    }
    val cover = coverPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
    EpubExportEstimateSource(
        chapters = chapterInputs,
        illustrations = illustrationInputs,
        coverSizeBytes = cover?.length(),
        coverMediaType = cover?.let(::inferMediaType)
    )
}

private val IMAGE_TYPES = setOf("image/jpeg", "image/png")

private fun inferMediaType(file: File): String? = when (file.extension.lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    else -> null
}