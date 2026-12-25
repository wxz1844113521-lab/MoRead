package com.mozhi.reader.core.characteranalysis

import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterAnalysisResult
import com.mozhi.reader.ai.characteranalysis.CharacterAnalyzer
import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    val disabled: Boolean = false,
    val autoAppliedCount: Int = 0
)

/** Sentinel override key that stores the quiet-mode switch inside the existing JSON document schema. */
private const val QUIET_AUTO_APPLY_KEY = Long.MIN_VALUE

/**
 * Whether routine (non-critical) suggestions are silently applied instead of waiting for review.
 * Legacy documents without the key default to true (quiet mode on).
 */
fun CharacterAnalysisDocument.autoApplyNonCriticalSuggestions(): Boolean =
    bookOverrides[QUIET_AUTO_APPLY_KEY]?.enabled ?: true

/**
 * Schedules automatic analysis chapter by chapter:
 * - completed chapters enter the backlog from chapter 1 onward, with no lookback skip;
 * - by default (quiet mode), description updates and unlocked supporting-character updates are
 *   applied silently, and remaining pending suggestions never block later chapters;
 * - only when [autoApplyNonCriticalSuggestions] is explicitly turned off (strict mode) does a
 *   pending suggestion pause further analysis for that book.
 */
class CharacterAutoAnalysisCoordinator(
    private val store: CharacterAnalysisStore,
    private val analyzer: CharacterAnalyzer,
    private val gateway: CharacterProfileGateway,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val minRunIntervalMs: Long = 0L,
    private val maxChaptersPerRun: Int = Int.MAX_VALUE
) {
    private val bookMutexes = ConcurrentHashMap<Long, Mutex>()
    private val activeProgressBooks = ConcurrentHashMap.newKeySet<Long>()

    private fun bookMutex(bookId: Long): Mutex = bookMutexes.computeIfAbsent(bookId) { Mutex() }
    suspend fun document(): CharacterAnalysisDocument = store.load()

    suspend fun autoApplyNonCriticalSuggestions(): Boolean = store.load().autoApplyNonCriticalSuggestions()

    suspend fun updateSettings(global: AutoAnalysisSettings? = null, bookId: Long? = null,
        override: BookAutoAnalysisOverride? = null,
        autoApplyNonCriticalSuggestions: Boolean? = null): CharacterAnalysisDocument = store.update { document ->
        var updated = when {
            global != null -> document.copy(settings = global)
            bookId != null && override != null -> document.copy(bookOverrides = document.bookOverrides + (bookId to override))
            bookId != null -> document.copy(bookOverrides = document.bookOverrides - bookId)
            else -> document
        }
        if (autoApplyNonCriticalSuggestions != null) {
            updated = updated.copy(
                bookOverrides = updated.bookOverrides + (QUIET_AUTO_APPLY_KEY to
                    BookAutoAnalysisOverride(enabled = autoApplyNonCriticalSuggestions)),
                books = if (autoApplyNonCriticalSuggestions) updated.books.mapValues { (_, state) ->
                    if (state.paused) state.copy(paused = false) else state
                } else updated.books
            )
        }
        updated
    }

    /** `completedChapters` is the count of chapters already finished (chapter index the reader moved to). */
    suspend fun onProgress(bookId: Long, completedChapters: Int, networkAllowed: Boolean): AutoAnalysisOutcome {
        if (!activeProgressBooks.add(bookId)) {
            val snapshot = store.load()
            return AutoAnalysisOutcome(
                pendingCount = snapshot.pendingFor(bookId).size,
                backlogCount = snapshot.stateFor(bookId).backlogChapters.size
            )
        }
        return try {
            bookMutex(bookId).withLock {
                val doc = store.load()
                val settings = doc.settingsFor(bookId)
                if (!settings.enabled) return@withLock AutoAnalysisOutcome(disabled = true)
                val quiet = doc.autoApplyNonCriticalSuggestions()
                val withState = store.update { current ->
                    val state = current.books[bookId] ?: BookAnalysisState()
                    val known = state.backlogChapters.toSet()
                    val fresh = (state.analyzedThroughChapter + 1 until completedChapters).filterNot { it in known }
                    current.copy(books = current.books + (bookId to state.copy(backlogChapters = (state.backlogChapters + fresh).distinct().sorted())))
                }
                val pending = withState.pendingFor(bookId)
                if (!quiet && pending.isNotEmpty()) {
                    store.update { it.copy(books = it.books + (bookId to it.stateFor(bookId).copy(paused = true))) }
                    return@withLock AutoAnalysisOutcome(paused = true, pendingCount = pending.size, backlogCount = withState.stateFor(bookId).backlogChapters.size)
                }
                val state = withState.stateFor(bookId)
                // Pending suggestions were reviewed (or quiet mode ignores them) while away; drain the backlog.
                if (state.paused) return@withLock resumeAfterReviewLocked(bookId, networkAllowed)
                if (state.backlogChapters.isEmpty()) {
                    return@withLock AutoAnalysisOutcome(pendingCount = pending.size, backlogCount = state.backlogChapters.size)
                }
                if (minRunIntervalMs > 0L && state.lastRunAt > 0L && clock() - state.lastRunAt < minRunIntervalMs) {
                    return@withLock AutoAnalysisOutcome(pendingCount = pending.size, backlogCount = state.backlogChapters.size)
                }
                // 不再按 Wi-Fi / 移动网络类型推迟分析，设置里也不存在网络类型开关。
                analyzeBatches(bookId, networkAllowed)
            }
        } finally {
            activeProgressBooks.remove(bookId)
        }
    }

    /** Drains the backlog after the last pending suggestion of a book was reviewed. */
    suspend fun resumeAfterReview(bookId: Long, networkAllowed: Boolean): AutoAnalysisOutcome =
        bookMutex(bookId).withLock { resumeAfterReviewLocked(bookId, networkAllowed) }

    private suspend fun resumeAfterReviewLocked(bookId: Long, networkAllowed: Boolean): AutoAnalysisOutcome {
        val doc = store.load()
        if (!doc.settingsFor(bookId).enabled) return AutoAnalysisOutcome(disabled = true)
        val quiet = doc.autoApplyNonCriticalSuggestions()
        val pending = doc.pendingFor(bookId)
        if (!quiet && pending.isNotEmpty()) {
            return AutoAnalysisOutcome(paused = true, pendingCount = pending.size, backlogCount = doc.stateFor(bookId).backlogChapters.size)
        }
        val state = doc.stateFor(bookId)
        if (state.paused) store.update { it.copy(books = it.books + (bookId to state.copy(paused = false))) }
        if (state.backlogChapters.isEmpty()) return AutoAnalysisOutcome(pendingCount = pending.size)
        return analyzeBatches(bookId, networkAllowed)
    }

    suspend fun review(bookId: Long, suggestionId: String, accept: Boolean, networkAllowed: Boolean): AutoAnalysisOutcome =
        bookMutex(bookId).withLock {
            val doc = store.load()
            val suggestion = doc.suggestions.firstOrNull { it.id == suggestionId && it.bookId == bookId } ?: error("待确认建议不存在。")
            require(suggestion.status == SuggestionStatus.PENDING) { "该建议已处理。" }
            if (accept) gateway.accept(bookId, suggestion)
            val accepted = suggestion.copy(status = SuggestionStatus.ACCEPTED)
            val updated = store.update { current ->
                val withStatus = current.copy(suggestions = current.suggestions.map {
                    if (it.id == suggestionId) it.copy(status = if (accept) SuggestionStatus.ACCEPTED else SuggestionStatus.REJECTED) else it
                })
                if (accept) withAcceptedAppearanceTags(withStatus, bookId, listOf(accepted)) else withStatus
            }
            val quiet = updated.autoApplyNonCriticalSuggestions()
            val pending = updated.pendingFor(bookId)
            if (!quiet && pending.isNotEmpty()) {
                return@withLock AutoAnalysisOutcome(paused = true, pendingCount = pending.size, backlogCount = updated.stateFor(bookId).backlogChapters.size)
            }
            resumeAfterReviewLocked(bookId, networkAllowed)
        }

    private suspend fun analyzeBatches(bookId: Long, networkAllowed: Boolean): AutoAnalysisOutcome {
        val ran = mutableListOf<Int>()
        var autoApplied = 0
        while (ran.size < maxChaptersPerRun) {
            val doc = store.load()
            val settings = doc.settingsFor(bookId)
            if (!settings.enabled) return AutoAnalysisOutcome(ran, disabled = true,
                backlogCount = doc.stateFor(bookId).backlogChapters.size, autoAppliedCount = autoApplied)
            val quiet = doc.autoApplyNonCriticalSuggestions()
            val pending = doc.pendingFor(bookId)
            if (!quiet && pending.isNotEmpty()) {
                store.update { it.copy(books = it.books + (bookId to it.stateFor(bookId).copy(paused = true))) }
                return AutoAnalysisOutcome(ran, paused = true, pendingCount = pending.size,
                    backlogCount = doc.stateFor(bookId).backlogChapters.size, autoAppliedCount = autoApplied)
            }
            val state = doc.stateFor(bookId)
            if (state.backlogChapters.isEmpty()) {
                if (state.paused) store.update { it.copy(books = it.books + (bookId to state.copy(paused = false))) }
                return AutoAnalysisOutcome(ran, pendingCount = pending.size,
                    backlogCount = state.backlogChapters.size, autoAppliedCount = autoApplied)
            }
            val batch = state.backlogChapters.take(BATCH)
            val chapters = batch.map { index -> gateway.chapter(bookId, index) ?: error("章节 $index 不存在，无法分析。") }
            val profiles = gateway.profiles(bookId)
            val result = analyzer.analyze(chapters, profiles)
            // 模型请求耗时较长，返回后重新读取最新档案，避免请求期间用户手工锁定的外貌被旧快照覆盖。
            val latestProfiles = gateway.profiles(bookId)
            val now = clock()
            val created = result.suggestions.mapNotNull { item ->
                val suggestion = CharacterSuggestion(
                    id = idFactory(),
                    bookId = bookId,
                    characterKey = item.characterKey,
                    name = item.name,
                    field = item.field,
                    oldValue = item.oldValue,
                    newValue = item.newValue,
                    createdAt = now,
                    sourceChapterStart = batch.first(),
                    sourceChapterEnd = batch.last(),
                    newAppearanceTags = item.appearanceTags
                )
                val latestProfile = profileFor(latestProfiles, suggestion)
                if (suggestion.field == SuggestionFields.APPEARANCE && latestProfile?.appearanceLocked == true) {
                    null
                } else {
                    suggestion
                }
            }
            val roles = result.roles.associate { it.name.trim() to it.role.wire }.filterKeys { it.isNotEmpty() }
            val (autoCandidates, pendingCandidates) = if (quiet) {
                partitionQuietSuggestions(created, result, doc, bookId, latestProfiles)
            } else {
                emptyList<CharacterSuggestion>() to created
            }
            val acceptedRecords = mutableListOf<CharacterSuggestion>()
            val fallbackPending = mutableListOf<CharacterSuggestion>()
            autoCandidates.forEach { candidate ->
                try {
                    gateway.accept(bookId, candidate)
                    acceptedRecords += candidate.copy(status = SuggestionStatus.ACCEPTED)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    fallbackPending += candidate
                }
            }
            autoApplied += acceptedRecords.size
            val pendingToStore = pendingCandidates + fallbackPending
            store.update { current ->
                val currentState = current.stateFor(bookId)
                val remaining = currentState.backlogChapters.filterNot { it in batch }
                val additions = pendingToStore.filter { candidate ->
                    current.suggestions.none { existing ->
                        existing.bookId == bookId && existing.status == SuggestionStatus.PENDING &&
                            existing.characterKey == candidate.characterKey && existing.name == candidate.name &&
                            existing.field == candidate.field && existing.newValue == candidate.newValue
                    }
                }
                val acceptedAdditions = acceptedRecords.filter { candidate ->
                    current.suggestions.none { existing ->
                        existing.bookId == bookId && existing.status == SuggestionStatus.ACCEPTED &&
                            existing.characterKey == candidate.characterKey && existing.name == candidate.name &&
                            existing.field == candidate.field && existing.newValue == candidate.newValue
                    }
                }
                val suggestions = current.suggestions + acceptedAdditions + additions
                val blockingPending = suggestions.count { it.bookId == bookId && it.status == SuggestionStatus.PENDING }
                val baseDoc = current.copy(
                    books = current.books + (bookId to currentState.copy(
                        analyzedThroughChapter = maxOf(currentState.analyzedThroughChapter, batch.max()),
                        backlogChapters = remaining, lastRunAt = now,
                        paused = !current.autoApplyNonCriticalSuggestions() && blockingPending > 0)),
                    suggestions = suggestions,
                    characterRoles = if (roles.isEmpty()) current.characterRoles
                    else current.characterRoles + (bookId to (current.characterRoles[bookId].orEmpty() + roles))
                )
                withAcceptedAppearanceTags(baseDoc, bookId, acceptedRecords)
            }
            ran += batch
        }
        val finalDoc = store.load()
        return AutoAnalysisOutcome(
            ran,
            pendingCount = finalDoc.pendingFor(bookId).size,
            backlogCount = finalDoc.stateFor(bookId).backlogChapters.size,
            autoAppliedCount = autoApplied
        )
    }

    /** Splits analyzer output into silently applied routine updates and light-review suggestions. */
    private fun partitionQuietSuggestions(
        created: List<CharacterSuggestion>,
        result: CharacterAnalysisResult,
        document: CharacterAnalysisDocument,
        bookId: Long,
        profiles: List<CharacterProfile>
    ): Pair<List<CharacterSuggestion>, List<CharacterSuggestion>> {
        val auto = mutableListOf<CharacterSuggestion>()
        val pending = mutableListOf<CharacterSuggestion>()
        created.forEach { candidate ->
            val profile = profileFor(profiles, candidate)
            if (candidate.field == SuggestionFields.APPEARANCE && profile?.appearanceLocked == true) return@forEach
            val role = roleFor(result, document, bookId, candidate)
            val routine = candidate.field == SuggestionFields.DESCRIPTION ||
                (candidate.field == SuggestionFields.APPEARANCE && role == CharacterRole.SUPPORTING)
            if (routine) auto += candidate else pending += candidate
        }
        return auto to pending
    }

    private fun roleFor(result: CharacterAnalysisResult, document: CharacterAnalysisDocument,
        bookId: Long, suggestion: CharacterSuggestion): CharacterRole? {
        val key = suggestion.characterKey?.trim()?.takeIf(String::isNotEmpty)
        val name = suggestion.name.trim()
        if (key != null) {
            result.roles.firstOrNull { it.characterKey == key }?.let { return it.role }
            // 仅当角色条目没有 key 时才按名字回退，避免同名配角误判并静默覆盖主角外貌。
            result.roles.firstOrNull { it.characterKey.isNullOrBlank() && it.name.trim() == name }?.let { return it.role }
            return null
        }
        result.roles.firstOrNull { it.name.trim() == name }?.let { return it.role }
        return document.rolesFor(bookId)[name]
    }

    private fun profileFor(profiles: List<CharacterProfile>, suggestion: CharacterSuggestion): CharacterProfile? {
        val key = suggestion.characterKey?.trim()?.takeIf(String::isNotEmpty)
        if (key != null) return profiles.firstOrNull { it.key == key }
        return profiles.filter { it.name.trim() == suggestion.name.trim() }.singleOrNull()
    }

    /** Asks the analyzer to classify every known character as protagonist/supporting without touching suggestions. */
    suspend fun classifyRoles(bookId: Long, chapterIndex: Int): Boolean = bookMutex(bookId).withLock {
        val chapter = gateway.chapter(bookId, chapterIndex) ?: return@withLock false
        val profiles = gateway.profiles(bookId)
        val result = analyzer.analyze(listOf(chapter), profiles)
        val roles = result.roles.associate { it.name.trim() to it.role.wire }.filterKeys { it.isNotEmpty() }
        if (roles.isEmpty()) return@withLock false
        store.update { current ->
            current.copy(characterRoles = current.characterRoles +
                (bookId to (current.characterRoles[bookId].orEmpty() + roles)))
        }
        true
    }

    private fun withAcceptedAppearanceTags(
        document: CharacterAnalysisDocument,
        bookId: Long,
        accepted: List<CharacterSuggestion>
    ): CharacterAnalysisDocument {
        val updates = linkedMapOf<String, String>()
        accepted.forEach { item ->
            if (item.field != SuggestionFields.APPEARANCE) return@forEach
            val tags = item.newAppearanceTags.trim()
            if (tags.isEmpty()) return@forEach
            val key = item.characterKey?.trim()?.takeIf { it.isNotEmpty() }
            if (key != null) {
                updates[key] = tags
            } else {
                item.name.trim().takeIf { it.isNotEmpty() }?.let { updates[it] = tags }
            }
        }
        if (updates.isEmpty()) return document
        val merged = document.characterAppearanceTags[bookId].orEmpty() + updates
        return document.copy(characterAppearanceTags = document.characterAppearanceTags + (bookId to merged))
    }

    private companion object {
        /** 每读完 1 章即可分析，不再等凑满 5 章。 */
        const val BATCH = 1
    }
}