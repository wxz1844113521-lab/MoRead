package com.mozhi.reader.feature.reader

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class ReaderIllustrationPassage(
    val id: String,
    val startOffset: Int,
    val endOffset: Int,
    val text: String,
    val stableAnchorJson: String
)

data class ReaderIllustrationRequest(
    val bookId: Long,
    val chapterIndex: Int,
    val passages: List<ReaderIllustrationPassage>,
    val chapterMode: Boolean = false,
    val editHint: String? = null
)

private const val REQUEST_KEY = "reader-illustration-request"

internal fun SavedStateHandle.requestReaderIllustration(request: ReaderIllustrationRequest) {
    this[REQUEST_KEY] = Bundle().apply {
        putLong("book", request.bookId)
        putInt("chapter", request.chapterIndex)
        putBoolean("chapterMode", request.chapterMode)
        putString("editHint", request.editHint)
        putInt("count", request.passages.size)
        request.passages.forEachIndexed { index, passage ->
            putBundle("passage-$index", Bundle().apply {
                putString("id", passage.id)
                putInt("start", passage.startOffset)
                putInt("end", passage.endOffset)
                putString("text", passage.text)
                putString("anchor", passage.stableAnchorJson)
            })
        }
    }
}

internal fun SavedStateHandle.readerIllustrationRequest(): Flow<ReaderIllustrationRequest?> =
    getStateFlow<Bundle?>(REQUEST_KEY, null).map { it?.toIllustrationRequest() }

internal fun SavedStateHandle.consumeReaderIllustration(request: ReaderIllustrationRequest) {
    if (get<Bundle>(REQUEST_KEY)?.toIllustrationRequest() == request) this[REQUEST_KEY] = null
}

private fun Bundle.toIllustrationRequest(): ReaderIllustrationRequest? {
    if (!containsKey("book") || !containsKey("chapter")) return null
    val count = getInt("count", -1).takeIf { it >= 0 } ?: return null
    val passages = (0 until count).map { index ->
        val passage = getBundle("passage-$index") ?: return null
        ReaderIllustrationPassage(
            passage.getString("id") ?: return null,
            passage.getInt("start"), passage.getInt("end"),
            passage.getString("text") ?: return null,
            passage.getString("anchor") ?: return null
        )
    }
    return ReaderIllustrationRequest(getLong("book"), getInt("chapter"), passages, getBoolean("chapterMode"),
        getString("editHint"))
}
