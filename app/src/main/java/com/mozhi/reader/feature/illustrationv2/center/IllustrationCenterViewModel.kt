package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class IllustrationCenterSection(val routeArg: String) {
    CREATE("create"), GALLERY("gallery"), CHARACTERS("characters"), WORLDBOOK("worldbook"), SETTINGS("settings");

    companion object {
        fun fromRoute(value: String?): IllustrationCenterSection =
            entries.firstOrNull { it.routeArg.equals(value, ignoreCase = true) } ?: CREATE
    }
}

data class IllustrationCenterState(
    val ready: Boolean = false,
    val bookId: Long = 0L,
    val chapterIndex: Int = -1,
    val bookTitle: String = "",
    val chapterTitle: String = "",
    val gallery: List<IllustrationEntity> = emptyList(),
    val error: String? = null
) {
    val hasBook: Boolean get() = bookId > 0L && chapterIndex >= 0 && error == null
}

@HiltViewModel
class IllustrationCenterViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val illustrations: IllustrationRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(IllustrationCenterState())
    val state = mutable.asStateFlow()
    private var observedBook = -1L
    private var requestedBook = -1L
    private var requestedChapter = -2

    fun open(bookId: Long, chapter: Int) {
        if (bookId == requestedBook && chapter == requestedChapter && mutable.value.ready) return
        requestedBook = bookId
        requestedChapter = chapter
        if (bookId <= 0L) {
            mutable.value = IllustrationCenterState(ready = true)
            return
        }
        viewModelScope.launch {
            val book = library.getBook(bookId)
            if (book == null || book.removedAt != 0L) {
                mutable.value = IllustrationCenterState(ready = true, bookId = bookId, error = context.getString(R.string.iv2_center_book_missing))
                return@launch
            }
            val resolved = (if (chapter >= 0) chapter else book.maxReachedChapterIndex).coerceAtLeast(0)
            val chapterEntity = library.getChapter(bookId, resolved)
            mutable.value = IllustrationCenterState(ready = true, bookId = bookId, chapterIndex = resolved,
                bookTitle = book.title, chapterTitle = chapterEntity?.title.orEmpty())
            if (observedBook != bookId) {
                observedBook = bookId
                launch {
                    illustrations.observeForBook(bookId).collectLatest { items ->
                        mutable.value = mutable.value.copy(gallery = items.sortedByDescending { it.createdAt })
                    }
                }
            }
        }
    }
}
