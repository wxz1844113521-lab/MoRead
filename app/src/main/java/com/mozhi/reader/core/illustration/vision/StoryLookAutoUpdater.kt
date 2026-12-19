package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.core.database.entity.ModelRole
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

data class StoryLookChapterText(val index: Int, val title: String, val text: String)

data class StoryLookCharacterInput(
    val characterKey: String,
    val name: String,
    val baseAppearance: String,
    val existingPatch: StoryLookPatch? = null
)

data class StoryLookUpdateResult(
    val updatedCharacters: List<String> = emptyList(),
    val skippedReason: String? = null,
    val error: String? = null
) {
    val ran: Boolean get() = error == null && skippedReason == null
}

/**
 * Story-driven appearance tracking: takes up to the latest four chapters (<= 12,000 chars total),
 * asks the text model for incremental look tags once, merges the accepted delta into [StoryLookStore]
 * and advances the per-book chapter cursor. A [Mutex] guarantees one in-flight request per process.
 */
class StoryLookAutoUpdater(
    private val store: StoryLookStore,
    private val cursors: StoryLookCursorStore,
    private val gate: BackgroundLlmGate = BackgroundLlmGate.shared,
    private val askLlm: suspend (system: String, user: String) -> String
) {
    constructor(store: StoryLookStore, cursorFile: File, clients: AiClientFactory) : this(
        store, StoryLookCursorStore(cursorFile), BackgroundLlmGate.shared,
        { system, user ->
            val chat = clients.forRole(ModelRole.CHEAP)
            chat.client.chat(
                listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, user)),
                chat.options.copy(reasoning = null)
            )
        }
    )

    private val mutex = Mutex()

    fun isAutoEnabled(bookId: Long): Boolean = cursors.cursor(bookId).autoEnabled

    fun cursor(bookId: Long): StoryLookCursorStore.BookCursor = cursors.cursor(bookId)

    fun setAutoEnabled(bookId: Long, enabled: Boolean) { cursors.setAutoEnabled(bookId, enabled) }

    fun isAutoUpdateDue(bookId: Long, currentChapterIndex: Int, interval: Int = DEFAULT_CHAPTER_INTERVAL): Boolean {
        if (interval <= 0 || currentChapterIndex < 0) return false
        val cursor = cursors.cursor(bookId)
        if (!cursor.autoEnabled) return false
        return cursor.lastUpdatedChapter < 0 || currentChapterIndex - cursor.lastUpdatedChapter >= interval
    }

    /** Auto mode: only runs when enabled and the chapter interval has elapsed. */
    suspend fun updateIfDue(
        bookId: Long,
        currentChapterIndex: Int,
        chapters: List<StoryLookChapterText>,
        characters: List<StoryLookCharacterInput>
    ): StoryLookUpdateResult {
        if (bookId <= 0L || currentChapterIndex < 0) return StoryLookUpdateResult(skippedReason = REASON_INVALID)
        if (!isAutoUpdateDue(bookId, currentChapterIndex)) {
            return StoryLookUpdateResult(skippedReason = if (isAutoEnabled(bookId)) REASON_NOT_DUE else REASON_DISABLED)
        }
        return runUpdate(bookId, currentChapterIndex, chapters, characters)
    }

    /** Manual 「立即更新」: ignores the chapter interval and the auto switch, still single-flight. */
    suspend fun updateNow(
        bookId: Long,
        currentChapterIndex: Int,
        chapters: List<StoryLookChapterText>,
        characters: List<StoryLookCharacterInput>
    ): StoryLookUpdateResult = runUpdate(bookId, currentChapterIndex, chapters, characters)

    fun clearAll(bookId: Long): Boolean {
        val cleared = store.clearForBook(bookId)
        cursors.resetCursor(bookId)
        return cleared
    }

    private suspend fun runUpdate(
        bookId: Long,
        currentChapterIndex: Int,
        chapters: List<StoryLookChapterText>,
        characters: List<StoryLookCharacterInput>
    ): StoryLookUpdateResult {
        if (bookId <= 0L || currentChapterIndex < 0) return StoryLookUpdateResult(skippedReason = REASON_INVALID)
        if (!mutex.tryLock()) return StoryLookUpdateResult(skippedReason = REASON_BUSY)
        try {
            val recent = selectRecentChapters(chapters, currentChapterIndex)
            if (recent.isEmpty()) return StoryLookUpdateResult(skippedReason = REASON_NO_TEXT)
            val targets = characters.filter { it.characterKey.isNotBlank() && it.name.isNotBlank() }
            if (targets.isEmpty()) return StoryLookUpdateResult(skippedReason = REASON_NO_CHARACTERS)
            val raw = try {
                gate.run { askLlm(SYSTEM_PROMPT, buildUserPrompt(recent, targets)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return StoryLookUpdateResult(error = error.message ?: error.javaClass.simpleName)
            }
            val updated = mutableListOf<String>()
            parseStoryLookDeltas(raw, targets).forEach { delta ->
                val input = targets.firstOrNull { it.characterKey == delta.characterKey } ?: return@forEach
                val patch = mergeStoryLookPatch(input, delta, currentChapterIndex) ?: return@forEach
                runCatching { store.savePatch(bookId, patch) }.onSuccess { updated += input.characterKey }
            }
            cursors.markUpdated(bookId, currentChapterIndex)
            return StoryLookUpdateResult(updatedCharacters = updated)
        } finally {
            mutex.unlock()
        }
    }

    private fun selectRecentChapters(chapters: List<StoryLookChapterText>, currentChapterIndex: Int): List<StoryLookChapterText> {
        val picked = chapters.filter { it.index in 0..currentChapterIndex && it.text.isNotBlank() }
            .sortedBy { it.index }.takeLast(MAX_RECENT_CHAPTERS)
        if (picked.isEmpty()) return emptyList()
        val budget = MAX_TOTAL_CHARS / picked.size
        return picked.map { chapter -> chapter.copy(text = chapter.text.take(budget)) }
    }

    private fun buildUserPrompt(chapters: List<StoryLookChapterText>, characters: List<StoryLookCharacterInput>): String =
        buildString {
            appendLine("Characters:")
            characters.forEach { character ->
                appendLine("- name=${character.name}; base_appearance=${character.baseAppearance.take(600)}")
                character.existingPatch?.let { patch ->
                    val added = patch.add.joinToString(", ") { it.en }
                    appendLine("  existing_story_look: add=[$added] drop=[${patch.drop.joinToString(", ")}] note=${patch.note}")
                }
            }
            chapters.forEach { chapter ->
                appendLine()
                appendLine("Chapter ${chapter.index + 1}: ${chapter.title.take(120)}")
                appendLine(chapter.text)
            }
        }

    companion object {
        const val DEFAULT_CHAPTER_INTERVAL = 4
        const val MAX_RECENT_CHAPTERS = 4
        const val MAX_TOTAL_CHARS = 12_000
        const val MAX_ADD_PER_CHARACTER = 24
        const val MAX_DROP_PER_CHARACTER = 12
        const val REASON_DISABLED = "disabled"
        const val REASON_NOT_DUE = "not_due"
        const val REASON_BUSY = "busy"
        const val REASON_INVALID = "invalid"
        const val REASON_NO_TEXT = "no_text"
        const val REASON_NO_CHARACTERS = "no_characters"

        private const val SYSTEM_PROMPT =
            "You track incremental character appearance changes across novel chapters. " +
                "Return only JSON: {\"characters\":[{\"name\":\"...\",\"add\":[{\"en\":\"wet hair\",\"zh\":\"湿发\",\"k\":\"look\"}]," +
                "\"drop\":[\"ribbon\"],\"note\":\"brief Chinese summary\"}]}. " +
                "Only include characters that visibly change in the supplied chapters. " +
                "add.en must be concise English danbooru-style tags; k is look or outfit. " +
                "drop may only repeat terms that already appear in that character's base_appearance. " +
                "note is one short Chinese sentence describing the current look. Return {\"characters\":[]} when nothing changed."
    }
}