package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry
import com.mozhi.reader.core.illustration.vision.extractInferredMemories
import com.mozhi.reader.core.illustration.vision.extractVisionMemories
import com.mozhi.reader.core.illustration.vision.extractedToEntries
import com.mozhi.reader.R
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VisionMemoryState(
    val bookId: Long = 0L,
    val entries: List<VisionMemoryEntry> = emptyList(),
    val extracting: Boolean = false,
    val extractNote: String? = null,
    val error: String? = null
)

@HiltViewModel
class VisionMemoryViewModel @Inject constructor(
    private val runtime: NovelAiIllustrationRuntime,
    private val library: LibraryRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(VisionMemoryState())
    val state = mutable.asStateFlow()
    private var openedBook = -1L

    fun open(bookId: Long) {
        if (bookId <= 0L) {
            openedBook = 0L
            mutable.value = VisionMemoryState()
            return
        }
        if (bookId == openedBook && mutable.value.bookId == bookId) return
        openedBook = bookId
        mutable.value = VisionMemoryState(bookId = bookId)
        refresh(bookId)
    }

    fun save(entry: VisionMemoryEntry) {
        mutate { runtime.visionMemory.upsert(entry) }
    }

    fun delete(entry: VisionMemoryEntry) {
        mutate { runtime.visionMemory.delete(entry.bookId, entry.id) }
    }

    fun delete(entries: List<VisionMemoryEntry>) {
        if (entries.isEmpty()) return
        mutate { entries.forEach { runtime.visionMemory.delete(it.bookId, it.id) } }
    }

    fun setEnabled(entries: List<VisionMemoryEntry>, enabled: Boolean) {
        if (entries.isEmpty()) return
        mutate { entries.forEach { runtime.visionMemory.upsert(it.copy(enabled = enabled)) } }
    }

    fun setLocked(entry: VisionMemoryEntry, locked: Boolean) {
        save(entry.copy(locked = locked))
    }

    fun setEnabled(entry: VisionMemoryEntry, enabled: Boolean) {
        save(entry.copy(enabled = enabled))
    }

    /** Offline extraction from the chapters around current reading progress (NOVEL_TEXT source, dedup by name). */
    fun extractFromRecentChapters(count: Int = 5) {
        val bookId = mutable.value.bookId
        if (bookId <= 0L || mutable.value.extracting) return
        mutable.value = mutable.value.copy(extracting = true, error = null, extractNote = null)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val allChapters = library.getChapters(bookId)
                    val anchor = library.getBook(bookId)?.lastReadChapterIndex ?: 0
                    val start = allChapters.indexOfFirst { it.chapterIndex >= anchor }.let { if (it < 0) 0 else it }
                    val chapters = allChapters.drop(start).take(count.coerceAtLeast(1)).ifEmpty { allChapters.takeLast(count.coerceAtLeast(1)) }
                    val existing = runtime.visionMemory.entries(bookId).toMutableList()
                    var added = 0
                    for (chapter in chapters) {
                        val text = runCatching { library.readChapterText(bookId, chapter) }.getOrDefault("")
                        val entries = extractedToEntries(
                            extractVisionMemories(text, chapter.chapterIndex) +
                                extractInferredMemories(text, chapter.chapterIndex), bookId, existing)
                        entries.forEach { entry ->
                            runtime.visionMemory.upsert(entry)
                            existing += entry
                        }
                        added += entries.size
                    }
                    added
                }
            }.onSuccess { added ->
                mutable.value = mutable.value.copy(
                    extracting = false,
                    extractNote = if (added > 0) context.getString(R.string.i18n_cleanup_vision_memory_extracted_count, added) else context.getString(R.string.i18n_cleanup_vision_memory_none))
            }.onFailure { error ->
                mutable.value = mutable.value.copy(extracting = false, error = error.message)
            }
            refresh(bookId)
        }
    }

    private fun mutate(block: () -> Unit) {
        val bookId = mutable.value.bookId
        if (bookId <= 0L) return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { block() } }
                .onFailure { error -> mutable.value = mutable.value.copy(error = error.message) }
            refresh(bookId)
        }
    }

    private fun refresh(bookId: Long) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { runtime.visionMemory.entries(bookId) } }
                .onSuccess { entries ->
                    if (mutable.value.bookId == bookId) {
                        mutable.value = mutable.value.copy(entries = entries, error = null)
                    }
                }
                .onFailure { error ->
                    if (mutable.value.bookId == bookId) {
                        mutable.value = mutable.value.copy(error = error.message)
                    }
                }
        }
    }
}