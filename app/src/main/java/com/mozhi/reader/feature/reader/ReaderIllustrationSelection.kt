package com.mozhi.reader.feature.reader

import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.library.ReaderTextAnchorCodec
import com.mozhi.reader.core.library.ReaderTextAnchors
import java.util.UUID

internal suspend fun ReaderViewModel.illustrationRequestForDisplayed(
    bookId: Long,
    chapterIndex: Int,
    ranges: List<IntRange>
): ReaderIllustrationRequest? = resolveReaderIllustrationSelection(
    bookId, chapterIndex, ranges,
    sourceBody = { contentController.chapterSource(chapterIndex)?.body },
    resolve = { sourceSelectionForDisplayed(chapterIndex, it) }
)

internal suspend fun resolveReaderIllustrationSelection(
    bookId: Long,
    chapterIndex: Int,
    ranges: List<IntRange>,
    sourceBody: suspend () -> String?,
    resolve: suspend (IntRange) -> ReaderSourceSelection?
): ReaderIllustrationRequest? {
    if (chapterIndex < 0 || ranges.isEmpty() || ranges.any { it.isEmpty() }) return null
    val body = sourceBody() ?: return null
    val passages = ranges.map { range ->
        val source = resolve(range) ?: return null
        if (source.start < 0 || source.end <= source.start || source.end > body.length ||
            body.substring(source.start, source.end) != source.text) return null
        ReaderIllustrationPassage(
            id = UUID.randomUUID().toString(),
            startOffset = source.start,
            endOffset = source.end,
            text = source.text,
            stableAnchorJson = ReaderTextAnchorCodec.encode(
                ReaderTextAnchors.create(body, source.start, source.end, ChineseConversionMode.OFF)
            )
        )
    }.sortedWith(compareBy<ReaderIllustrationPassage> { it.startOffset }.thenBy { it.endOffset })
    if (sourceBody() != body) return null
    return ReaderIllustrationRequest(bookId, chapterIndex, passages)
}

internal suspend fun ReaderImagePickState.completeIllustration(
    bookId: Long,
    resolve: suspend (Int, List<IntRange>) -> ReaderIllustrationRequest?
): ReaderIllustrationRequest? {
    if (!active || ranges.isEmpty()) return null
    val selected = ranges
    val chapterIndex = chapter
    val selectionSession = session
    val request = resolve(chapterIndex, selected) ?: return null
    if (!active || session != selectionSession || chapter != chapterIndex || ranges != selected ||
        request.bookId != bookId || request.chapterIndex != chapterIndex) return null
    cancel()
    return request
}
