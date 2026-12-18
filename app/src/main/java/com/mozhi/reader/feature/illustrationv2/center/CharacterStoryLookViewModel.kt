package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StoryLookAutoUpdater
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookUpdateResult
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CharacterStoryLookUiState(
    val patches: Map<String, StoryLookPatch> = emptyMap(),
    val autoEnabled: Boolean = false,
    val updating: Boolean = false,
    val note: String? = null,
    val noteIsError: Boolean = false,
    val loaded: Boolean = false
) {
    val recordCount: Int get() = patches.values.count { it.hasVisibleStoryLook() }
}

internal fun StoryLookPatch.hasVisibleStoryLook(): Boolean =
    add.isNotEmpty() || drop.isNotEmpty() || note.isNotBlank()

/** Pure display summary: prefers the story note, otherwise falls back to added tags. */
internal fun storyLookSummary(patch: StoryLookPatch?): String {
    if (patch == null) return ""
    val note = patch.note.trim()
    if (note.isNotEmpty()) return note
    val added = patch.add.joinToString("、") { tag -> tag.zh.trim().ifBlank { tag.en.trim().replace('_', ' ') } }
    if (added.isNotBlank()) return added
    return patch.drop.joinToString(" · ")
}

@HiltViewModel
class CharacterStoryLookViewModel @Inject constructor(
    private val runtime: NovelAiIllustrationRuntime,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(CharacterStoryLookUiState())
    val state = mutable.asStateFlow()
    private var bookId = -1L
    private var chapterIndex = -1
    private var autoCheckedFor: Pair<Long, Int>? = null

    fun open(book: Long, chapter: Int) {
        if (book <= 0L) {
            bookId = book
            chapterIndex = chapter
            mutable.value = CharacterStoryLookUiState(loaded = true)
            return
        }
        val changed = book != bookId || chapter != chapterIndex
        bookId = book
        chapterIndex = chapter
        if (!changed && mutable.value.loaded) return
        reload()
        val key = book to chapter
        if (autoCheckedFor != key) {
            autoCheckedFor = key
            autoUpdateIfDue()
        }
    }

    fun reload() {
        if (bookId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            val patches = runCatching { runtime.storyLooks.patchesForBook(bookId) }.getOrDefault(emptyMap())
            val auto = runCatching { runtime.storyLookUpdater.isAutoEnabled(bookId) }.getOrDefault(false)
            mutable.value = mutable.value.copy(patches = patches, autoEnabled = auto, loaded = true)
        }
    }

    private fun autoUpdateIfDue() {
        if (bookId <= 0L || mutable.value.updating) return
        viewModelScope.launch(Dispatchers.IO) {
            val due = runCatching { runtime.storyLookUpdater.isAutoUpdateDue(bookId, chapterIndex) }.getOrDefault(false)
            if (!due) return@launch
            runStoryLookUpdate(force = false)
        }
    }

    fun updateNow() {
        if (bookId <= 0L || mutable.value.updating) return
        viewModelScope.launch(Dispatchers.IO) { runStoryLookUpdate(force = true) }
    }

    private suspend fun runStoryLookUpdate(force: Boolean) {
        mutable.value = mutable.value.copy(updating = true, note = null, noteIsError = false)
        val result = runCatching { runtime.updateStoryLooks(bookId, chapterIndex, force) }.getOrNull()
        val patches = runCatching { runtime.storyLooks.patchesForBook(bookId) }.getOrDefault(emptyMap())
        val failed = result == null || result.error != null
        val note = storyLookNote(result)
        mutable.value = mutable.value.copy(
            patches = patches,
            updating = false,
            note = note,
            noteIsError = failed,
            loaded = true
        )
    }

    private fun storyLookNote(result: StoryLookUpdateResult?): String? = when {
        result == null -> context.getString(
            R.string.v132_story_look_note_failed,
            context.getString(R.string.nai_analysis_result_unknown_error)
        )
        result.error != null -> context.getString(R.string.v132_story_look_note_failed, result.error)
        result.skippedReason == StoryLookAutoUpdater.REASON_BUSY -> null
        result.updatedCharacters.isNotEmpty() ->
            context.getString(R.string.v132_story_look_note_updated, result.updatedCharacters.size)
        else -> context.getString(R.string.v132_story_look_note_none)
    }

    fun setAutoEnabled(enabled: Boolean) {
        if (bookId <= 0L) return
        mutable.value = mutable.value.copy(autoEnabled = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { runtime.storyLookUpdater.setAutoEnabled(bookId, enabled) }
            mutable.value = mutable.value.copy(
                note = if (enabled) null else context.getString(R.string.v132_story_look_note_disabled),
                noteIsError = false
            )
        }
    }

    fun clearForCharacter(characterKey: String) {
        if (bookId <= 0L || characterKey.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { runtime.storyLooks.clearForCharacter(bookId, characterKey) }
            val patches = runCatching { runtime.storyLooks.patchesForBook(bookId) }.getOrDefault(emptyMap())
            mutable.value = mutable.value.copy(
                patches = patches,
                note = context.getString(R.string.v132_story_look_note_reset),
                noteIsError = false
            )
        }
    }

    fun clearAll() {
        if (bookId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { runtime.storyLookUpdater.clearAll(bookId) }
            val patches = runCatching { runtime.storyLooks.patchesForBook(bookId) }.getOrDefault(emptyMap())
            mutable.value = mutable.value.copy(
                patches = patches,
                note = context.getString(R.string.v132_story_look_note_cleared),
                noteIsError = false
            )
        }
    }
}