package com.mozhi.reader.core.characteranalysis

import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterAnalyzer
import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import java.util.UUID

/** Profile reads/writes and chapter text needed by automatic analysis. */
interface CharacterProfileGateway {
    suspend fun profiles(bookId: Long): List<CharacterProfile>
    suspend fun chapter(bookId: Long, chapterIndex: Int): AnalysisChapter?
    suspend fun accept(bookId: Long, suggestion: CharacterSuggestion)
}

data class AutoAnalysisOutcome(
    val ranChapters: List<Int> = emptyList(),
    val paused: Boolean = false,
    val pendingCount: Int = 0,
    val backlogCount: Int = 0,
    val deferredByNetwork: Boolean = false,
    val disabled: Boolean = false
)

/**
 * Schedules automatic analysis chapter by chapter:
 * - completed chapters enter the backlog from chapter 1 onward, with no lookback skip;
 * - a pending suggestion pauses further analysis for that book;
 * - once every suggestion is reviewed, the backlog drains automatically.
 */
class CharacterAutoAnalysisCoordinator(
    private val store: CharacterAnalysisStore,
    private val analyzer: CharacterAnalyzer,
    private val gateway: CharacterProfileGateway,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    suspend fun document(): CharacterAnalysisDocument = store.load()

    suspend fun updateSettings(global: AutoAnalysisSettings? = null, bookId: Long? = null,
        override: BookAutoAnalysisOverride? = null): CharacterAnalysisDocument = store.update { document ->
        when {
            global != null -> document.copy(settings = global)
            bookId != null && override != null -> document.copy(bookOverrides = document.bookOverrides + (bookId to override))
            bookId != null -> document.copy(bookOverrides = document.bookOverrides - bookId)
            else -> document
        }
    }

    /** `completedChapters` is the count of chapters already finished (chapter index the reader moved to). */
    suspend fun onProgress(bookId: Long, completedChapters: Int, networkAllowed: Boolean): AutoAnalysisOutcome {
        val doc = store.load()
        val settings = doc.settingsFor(bookId)
        if (!settings.enabled) return AutoAnalysisOutcome(disabled = true)
        val withState = store.update { current ->
            val state = current.books[bookId] ?: BookAnalysisState()
            val known = state.backlogChapters.toSet()
            val fresh = (state.analyzedThroughChapter + 1 until completedChapters).filterNot { it in known }
            current.copy(books = current.books + (bookId to state.copy(backlogChapters = (state.backlogChapters + fresh).distinct().sorted())))
        }
        val pending = withState.pendingFor(bookId)
        if (pending.isNotEmpty()) {
            store.update { it.copy(books = it.books + (bookId to it.stateFor(bookId).copy(paused = true))) }
            return AutoAnalysisOutcome(paused = true, pendingCount = pending.size, backlogCount = withState.stateFor(bookId).backlogChapters.size)
        }
        val state = withState.stateFor(bookId)
        // Pending suggestions were reviewed while the app was away; drain the backlog on return.
        if (state.paused) return resumeAfterReview(bookId, networkAllowed)
        if (state.backlogChapters.isEmpty()) {
            if (state.paused) store.update { it.copy(books = it.books + (bookId to state.copy(paused = false))) }
            return AutoAnalysisOutcome(backlogCount = state.backlogChapters.size)
        }
        // 不再按 Wi-Fi / 移动网络类型推迟分析，设置里也不存在网络类型开关。
        return analyzeBatches(bookId, networkAllowed)
    }

    /** Drains the backlog after the last pending suggestion of a book was reviewed. */
    suspend fun resumeAfterReview(bookId: Long, networkAllowed: Boolean): AutoAnalysisOutcome {
        val doc = store.load()
        if (!doc.settingsFor(bookId).enabled) return AutoAnalysisOutcome(disabled = true)
        val pending = doc.pendingFor(bookId)
        if (pending.isNotEmpty()) return AutoAnalysisOutcome(paused = true, pendingCount = pending.size, backlogCount = doc.stateFor(bookId).backlogChapters.size)
        val state = doc.stateFor(bookId)
        if (state.backlogChapters.isEmpty()) {
            if (state.paused) store.update { it.copy(books = it.books + (bookId to state.copy(paused = false))) }
            return AutoAnalysisOutcome()
        }
        return analyzeBatches(bookId, networkAllowed)
    }

    suspend fun review(bookId: Long, suggestionId: String, accept: Boolean, networkAllowed: Boolean): AutoAnalysisOutcome {
        val doc = store.load()
        val suggestion = doc.suggestions.firstOrNull { it.id == suggestionId && it.bookId == bookId } ?: error("待确认建议不存在。")
        require(suggestion.status == SuggestionStatus.PENDING) { "该建议已处理。" }
        if (accept) gateway.accept(bookId, suggestion)
        val updated = store.update { current -> current.copy(suggestions = current.suggestions.map {
            if (it.id == suggestionId) it.copy(status = if (accept) SuggestionStatus.ACCEPTED else SuggestionStatus.REJECTED) else it
        }) }
        val pending = updated.pendingFor(bookId)
        if (pending.isNotEmpty()) {
            return AutoAnalysisOutcome(paused = true, pendingCount = pending.size, backlogCount = updated.stateFor(bookId).backlogChapters.size)
        }
        return resumeAfterReview(bookId, networkAllowed)
    }

    private suspend fun analyzeBatches(bookId: Long, networkAllowed: Boolean): AutoAnalysisOutcome {
        val ran = mutableListOf<Int>()
        while (true) {
            val doc = store.load()
            val settings = doc.settingsFor(bookId)
            if (!settings.enabled) return AutoAnalysisOutcome(ran, disabled = true, backlogCount = doc.stateFor(bookId).backlogChapters.size)
            val pending = doc.pendingFor(bookId)
            if (pending.isNotEmpty()) {
                store.update { it.copy(books = it.books + (bookId to it.stateFor(bookId).copy(paused = true))) }
                return AutoAnalysisOutcome(ran, paused = true, pendingCount = pending.size, backlogCount = doc.stateFor(bookId).backlogChapters.size)
            }
            val state = doc.stateFor(bookId)
            if (state.backlogChapters.isEmpty()) {
                if (state.paused) store.update { it.copy(books = it.books + (bookId to state.copy(paused = false))) }
                return AutoAnalysisOutcome(ran, backlogCount = state.backlogChapters.size)
            }
            val batch = state.backlogChapters.take(BATCH)
            val chapters = batch.map { index -> gateway.chapter(bookId, index) ?: error("章节 $index 不存在，无法分析。") }
            val profiles = gateway.profiles(bookId)
            val result = analyzer.analyze(chapters, profiles)
            val now = clock()
            val created = result.suggestions.map { item ->
                CharacterSuggestion(idFactory(), bookId, item.characterKey, item.name, item.field, item.oldValue,
                    item.newValue, batch.first(), batch.last(), createdAt = now)
            }
            val roles = result.roles.associate { it.name.trim() to it.role.wire }.filterKeys { it.isNotEmpty() }
            store.update { current ->
                val currentState = current.stateFor(bookId)
                val remaining = currentState.backlogChapters.filterNot { it in batch }
                val additions = created.filter { candidate ->
                    current.suggestions.none { existing ->
                        existing.bookId == bookId && existing.status == SuggestionStatus.PENDING &&
                            existing.characterKey == candidate.characterKey && existing.name == candidate.name &&
                            existing.field == candidate.field && existing.newValue == candidate.newValue
                    }
                }
                val suggestions = current.suggestions + additions
                current.copy(
                    books = current.books + (bookId to currentState.copy(
                        analyzedThroughChapter = maxOf(currentState.analyzedThroughChapter, batch.max()),
                        backlogChapters = remaining, lastRunAt = now,
                        paused = suggestions.count { it.bookId == bookId && it.status == SuggestionStatus.PENDING } > 0)),
                    suggestions = suggestions,
                    characterRoles = if (roles.isEmpty()) current.characterRoles
                    else current.characterRoles + (bookId to (current.characterRoles[bookId].orEmpty() + roles))
                )
            }
            ran += batch
        }
    }

    /** Asks the analyzer to classify every known character as protagonist/supporting without touching suggestions. */
    suspend fun classifyRoles(bookId: Long, chapterIndex: Int): Boolean {
        val chapter = gateway.chapter(bookId, chapterIndex) ?: return false
        val profiles = gateway.profiles(bookId)
        val result = analyzer.analyze(listOf(chapter), profiles)
        val roles = result.roles.associate { it.name.trim() to it.role.wire }.filterKeys { it.isNotEmpty() }
        if (roles.isEmpty()) return false
        store.update { current ->
            current.copy(characterRoles = current.characterRoles +
                (bookId to (current.characterRoles[bookId].orEmpty() + roles)))
        }
        return true
    }

    private companion object {
        /** 每读完 1 章即可分析，不再等凑满 5 章。 */
        const val BATCH = 1
    }
}
