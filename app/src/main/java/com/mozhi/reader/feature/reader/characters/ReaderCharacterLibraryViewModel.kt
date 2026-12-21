package com.mozhi.reader.feature.reader.characters

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.characteranalysis.AutoAnalysisOutcome
import com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings
import com.mozhi.reader.core.characteranalysis.BookAnalysisState
import com.mozhi.reader.core.characteranalysis.BookAutoAnalysisOverride
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.characteranalysis.SuggestionStatus
import com.mozhi.reader.core.characteranalysis.autoApplyNonCriticalSuggestions
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustration.vision.AliasMergeSuggestion
import com.mozhi.reader.core.illustration.vision.DnaCharacter
import com.mozhi.reader.core.illustration.vision.detectCharacterDnaConflicts
import com.mozhi.reader.core.illustration.vision.splitAliasTokens
import com.mozhi.reader.core.illustration.vision.suggestAliasMerges
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.StudioLibraryRepository
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.feature.illustrationv2.center.CharacterQuickEditDraft
import com.mozhi.reader.feature.illustrationv2.center.persistCharacterQuickEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
data class ReaderCharacterLibraryState(
    val characters: List<NovelWorkbenchCharacterEntity> = emptyList(),
    val outfits: List<StudioMaterialEntity> = emptyList(),
    val busy: Boolean = false,
    val ready: Boolean = false,
    val error: String? = null,
    val suggestions: List<CharacterSuggestion> = emptyList(),
    val analysis: BookAnalysisState = BookAnalysisState(),
    val settings: AutoAnalysisSettings = AutoAnalysisSettings(),
    val bookOverride: BookAutoAnalysisOverride? = null,
    /** Blocking pending suggestions only: quiet mode keeps them non-blocking. */
    val pendingCount: Int = 0,
    val autoApplyNonCriticalSuggestions: Boolean = true,
    val analyzing: Boolean = false,
    val analysisNote: String? = null,
    /** Outfit / appearance timeline read from character_looks (DNA 2.0). */
    val looks: List<LookSpec> = emptyList(),
    /** Character DNA 2.0 conflict alerts and alias merge suggestions derived from visible characters. */
    val dnaConflicts: List<String> = emptyList(),
    val aliasMergeSuggestions: List<AliasMergeSuggestion> = emptyList(),
    /** One-shot note shown after a character merge completes. */
    val mergeNote: String? = null,
    /** AI-assigned protagonist/supporting roles keyed by normalized character name. */
    val roles: Map<String, CharacterRole> = emptyMap(),
    val classifyingRoles: Boolean = false
)
/** True when the character has appearance text that still needs one-tap locking. */
internal fun appearanceNeedsLock(character: NovelWorkbenchCharacterEntity): Boolean =
    character.appearance.isNotBlank() && !(character.appearanceLocked && character.confirmed)
@HiltViewModel
class ReaderCharacterLibraryViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val workbench: NovelWorkbenchRepository,
    private val consistency: ImageConsistencyRepository,
    private val materials: StudioLibraryRepository,
    private val database: MoReadDatabase,
    private val runtime: NovelAiIllustrationRuntime,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(ReaderCharacterLibraryState())
    val state = mutable.asStateFlow()
    private var bookId = -1L
    private var chapterIndex = -1
    private var roleAutoTried = false
    fun open(book: Long, chapter: Int) {
        if (bookId == book && chapterIndex == chapter && mutable.value.ready) return
        bookId = book
        chapterIndex = chapter
        roleAutoTried = false
        execute { refresh() }
        checkAnalysis()
    }
    private suspend fun scope(): ReadingScope {
        val book = library.getBook(bookId) ?: error(context.getString(R.string.nai_library_book_missing))
        require(book.removedAt == 0L) { context.getString(R.string.nai_library_book_removed) }
        val scope = ReadingScope.upto(chapterIndex, Int.MAX_VALUE)
        require(chapterIndex >= 0 && scope.allowsChapter(chapterIndex)) { context.getString(R.string.nai_library_unread_chapter) }
        return scope
    }
    private suspend fun refresh() {
        val scope = scope()
        val characters = workbench.dao.characters(bookId).filter { scope.allowsPosition(it.sinceChapter, 0) }
        val outfits = materials.observeMaterials(bookId).first().filter {
            it.bookId == bookId && it.kind == MaterialParts.KIND_OUTFIT
        }
        val looks = runCatching { consistency.looks(bookId) }.getOrDefault(emptyList())
        val dna = characters.map {
            DnaCharacter(it.characterKey, it.name, splitAliasTokens(it.aliases), it.appearance, it.appearanceLocked)
        }
        mutable.update { it.copy(characters = characters, outfits = outfits, looks = looks,
            dnaConflicts = detectCharacterDnaConflicts(dna), aliasMergeSuggestions = suggestAliasMerges(dna), ready = true) }
        refreshAnalysis()
    }
    private suspend fun refreshAnalysis() {
        runCatching { runtime.characterAnalysis.document() }.onSuccess { document ->
            val pending = document.pendingFor(bookId)
            val roles = document.rolesFor(bookId)
            val quiet = document.autoApplyNonCriticalSuggestions()
            mutable.update {
                it.copy(suggestions = pending, analysis = document.stateFor(bookId),
                    settings = document.settingsFor(bookId), bookOverride = document.bookOverrides[bookId],
                    pendingCount = if (quiet) 0 else pending.size, roles = roles,
                    autoApplyNonCriticalSuggestions = quiet)
            }
            if (!roleAutoTried && mutable.value.characters.isNotEmpty() && roles.isEmpty()) { roleAutoTried = true; classifyRoles() }
        }
    }
    /** Asks the text model to auto-classify all known characters as protagonist/supporting. */
    fun classifyRoles() {
        if (bookId < 0 || mutable.value.classifyingRoles) return
        mutable.update { it.copy(classifyingRoles = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = runCatching { runtime.classifyCharacterRoles(bookId, chapterIndex) }
            val note = outcome.fold(
                onSuccess = { updated ->
                    context.getString(if (updated) R.string.nai_roles_classified else R.string.nai_roles_empty)
                },
                onFailure = { error ->
                    context.getString(R.string.nai_roles_failed, error.message ?: error.javaClass.simpleName)
                }
            )
            mutable.update { it.copy(classifyingRoles = false, analysisNote = note) }
            refreshAnalysis()
        }
    }
    fun checkAnalysis() = viewModelScope.launch(Dispatchers.IO) {
        if (bookId < 0 || mutable.value.analyzing) return@launch
        mutable.update { it.copy(analyzing = true) }
        try {
            val allowed = runCatching { runtime.networkAllowsAutoAnalysis() }.getOrDefault(false)
            val outcome = runtime.checkCharacterAnalysis(bookId, allowed)
            val note = when {
                outcome.ranChapters.isNotEmpty() -> context.getString(
                    R.string.nai_analysis_result_completed, outcome.ranChapters.size, outcome.backlogCount)
                outcome.disabled -> context.getString(R.string.nai_analysis_result_disabled)
                outcome.paused -> context.getString(R.string.nai_analysis_result_paused, outcome.pendingCount)
                outcome.pendingCount > 0 -> context.getString(R.string.character_quiet_analysis_result_pending, outcome.pendingCount)
                outcome.deferredByNetwork -> context.getString(R.string.nai_analysis_network_deferred)
                else -> context.getString(R.string.nai_analysis_result_waiting, outcome.backlogCount)
            }
            mutable.update { it.copy(analysisNote = note) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val detail = error.message?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.nai_analysis_result_unknown_error)
            mutable.update { it.copy(analysisNote = context.getString(R.string.nai_analysis_result_failed, detail)) }
        } finally {
            mutable.update { it.copy(analyzing = false) }
            refreshAnalysis()
        }
    }
    fun reviewSuggestion(id: String, accept: Boolean, lockAppearance: Boolean = true) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null, mergeNote = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val allowed = runCatching { runtime.networkAllowsAutoAnalysis() }.getOrDefault(false)
                val suggestion = mutable.value.suggestions.firstOrNull { it.id == id }
                var outcome: AutoAnalysisOutcome? = null
                var failure: Exception? = null
                try {
                    outcome = runtime.characterAnalysis.review(bookId, id, accept, allowed)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = error
                }
                val target = suggestion
                if (accept && lockAppearance && target != null && target.field == SuggestionFields.APPEARANCE) {
                    val accepted = failure == null || runCatching {
                        runtime.characterAnalysis.document().suggestions
                            .firstOrNull { it.id == id }?.status == SuggestionStatus.ACCEPTED
                    }.getOrDefault(false)
                    if (accepted) lockAcceptedAppearance(target)
                }
                refresh()
                val completed = outcome
                val note = if (completed != null && completed.ranChapters.isNotEmpty()) {
                    context.getString(R.string.nai_analysis_checked, completed.ranChapters.size, completed.backlogCount)
                } else null
                mutable.update { it.copy(analysisNote = note) }
                if (failure != null) throw failure
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutable.update { it.copy(error = error.message ?: error.javaClass.simpleName) }
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }
    fun setGlobalSettings(enabled: Boolean, allowMobile: Boolean) = execute {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled, allowMobile)); refreshAnalysis()
    }
    fun setAutoApplyNonCritical(enabled: Boolean) = execute {
        runtime.characterAnalysis.updateSettings(autoApplyNonCriticalSuggestions = enabled); refreshAnalysis()
    }
    fun setBookOverride(useOverride: Boolean, enabled: Boolean, allowMobile: Boolean) = execute {
        runtime.characterAnalysis.updateSettings(bookId = bookId,
            override = if (useOverride) BookAutoAnalysisOverride(enabled, allowMobile) else null); refreshAnalysis()
    }
    fun saveCharacter(key: String?, name: String, appearance: String, locked: Boolean, aliases: String? = null) = execute {
        val scope = scope()
        require(name.trim().isNotEmpty() && name.trim().length <= 80 && appearance.length <= 12_000) {
            context.getString(R.string.nai_library_character_invalid)
        }
        require(!locked || appearance.isNotBlank()) { context.getString(R.string.nai_library_lock_requires_appearance) }
        database.withTransaction {
            val existing = key?.let { selected -> workbench.dao.characters(bookId).firstOrNull { it.characterKey == selected } }
            require(key == null || existing != null) { context.getString(R.string.nai_library_character_changed) }
            require(existing == null || scope.allowsPosition(existing.sinceChapter, 0)) {
                context.getString(R.string.nai_library_unread_character)
            }
            val id = existing?.characterKey ?: "manual-${UUID.randomUUID()}"
            val currentRow = database.imageConsistencyDao().looks(bookId).firstOrNull {
                it.characterKey == id && it.sinceChapter == chapterIndex
            }
            val currentLook = currentRow?.let {
                runCatching { ImageRecipeCodec.json.decodeFromString<LookSpec>(it.specJson) }.getOrNull()
            }
            require(currentRow == null || currentLook?.source == "manual") {
                context.getString(R.string.nai_library_evidence_protected)
            }
            val person = (existing ?: NovelWorkbenchCharacterEntity(bookId, id, name.trim(),
                sinceChapter = chapterIndex, updatedAt = System.currentTimeMillis())).copy(
                name = name.trim(), appearance = appearance.trim(), confirmed = true,
                aliases = aliases?.trim() ?: existing?.aliases.orEmpty(),
                appearanceLocked = locked, updatedAt = System.currentTimeMillis())
            workbench.dao.saveCharacter(person)
            consistency.saveLook(bookId, LookSpec(currentLook?.id ?: UUID.randomUUID().toString(), id,
                person.name, sinceChapter = chapterIndex, natural = person.appearance, source = "manual"))
        }
        refresh()
    }
    /** Adds a new appearance/outfit point to the character's look timeline (DNA 2.0). */
    fun saveLook(characterKey: String, name: String, sinceChapter: Int, natural: String,
                 tags: String = "", referenceIds: String = "") = execute {
        scope()
        require(characterKey.isNotBlank() && name.isNotBlank()) { context.getString(R.string.nai_library_character_invalid) }
        require(natural.isNotBlank() && natural.length <= 12_000 && sinceChapter >= 0) {
            context.getString(R.string.nai_library_character_invalid)
        }
        val refs = referenceIds.split('，', ',', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
        val existing = consistency.looks(bookId).firstOrNull { it.characterKey == characterKey && it.sinceChapter == sinceChapter }
        val look = (existing ?: LookSpec(id = UUID.randomUUID().toString(), characterKey = characterKey,
            name = name, sinceChapter = sinceChapter)).copy(name = name, natural = natural.trim(),
            tags = tags.trim(), referenceIds = refs, source = "manual")
        consistency.saveLook(bookId, look)
        refresh()
    }
    /** Merges [sourceKey] into [targetKey]: target keeps aliases/appearance and inherits source looks. */
    fun mergeCharacters(sourceKey: String, targetKey: String) = execute {
        val scope = scope()
        require(sourceKey != targetKey) { context.getString(R.string.nai_library_character_changed) }
        val rows = workbench.dao.characters(bookId)
        val source = rows.firstOrNull { it.characterKey == sourceKey }
            ?: error(context.getString(R.string.nai_library_character_changed))
        val target = rows.firstOrNull { it.characterKey == targetKey }
            ?: error(context.getString(R.string.nai_library_character_changed))
        require(scope.allowsPosition(source.sinceChapter, 0) && scope.allowsPosition(target.sinceChapter, 0)) {
            context.getString(R.string.nai_library_unread_character)
        }
        require(consistency.mergeCharacters(bookId, sourceKey, targetKey)) {
            context.getString(R.string.nai_library_character_changed)
        }
        val note = context.getString(R.string.character_dna2_merge_done, source.name, target.name)
        refresh()
        mutable.update { it.copy(mergeNote = note) }
    }
    /** Removes a single look point from the character's timeline. */
    fun deleteLook(id: String) = execute {
        if (id.isNotBlank()) database.imageConsistencyDao().deleteLook(id)
        refresh()
    }
    /** Removes a character together with its look timeline. Adopted illustrations stay untouched. */
    fun deleteCharacter(characterKey: String) = execute {
        val scope = scope()
        val existing = workbench.dao.characters(bookId).firstOrNull { it.characterKey == characterKey }
            ?: error(context.getString(R.string.nai_library_character_changed))
        require(scope.allowsPosition(existing.sinceChapter, 0)) {
            context.getString(R.string.nai_library_unread_character)
        }
        database.withTransaction {
            workbench.dao.deleteCharacter(bookId, characterKey)
            database.imageConsistencyDao().looks(bookId)
                .filter { it.characterKey == characterKey }
                .forEach { database.imageConsistencyDao().deleteLook(it.id) }
        }
        refresh()
    }
    fun deleteOutfit(id: String) = execute {
        scope()
        val existing = materials.getMaterial(id)
        require(existing != null && existing.bookId == bookId && existing.kind == MaterialParts.KIND_OUTFIT) { context.getString(R.string.nai_library_outfit_changed) }
        materials.deleteMaterial(id); refresh()
    }
    fun setOutfitEnabled(id: String, enabled: Boolean) = execute {
        scope()
        val existing = materials.getMaterial(id)
        require(existing != null && existing.bookId == bookId && existing.kind == MaterialParts.KIND_OUTFIT) { context.getString(R.string.nai_library_outfit_changed) }
        materials.saveMaterial(existing.copy(enabled = enabled, updatedAt = System.currentTimeMillis())); refresh()
    }
    /** Accepts or rejects every pending suggestion in one pass. */
    fun reviewAllSuggestions(accept: Boolean, lockAppearance: Boolean = true) = execute {
        val pending = mutable.value.suggestions.toList()
        if (pending.isNotEmpty()) {
            val allowed = runCatching { runtime.networkAllowsAutoAnalysis() }.getOrDefault(false)
            var ran = 0
            var backlog = 0
            var failure: Exception? = null
            for (suggestion in pending) {
                try {
                    val outcome = runtime.characterAnalysis.review(bookId, suggestion.id, accept, allowed)
                    ran += outcome.ranChapters.size
                    backlog = outcome.backlogCount
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = error
                    break
                }
            }
            if (accept && lockAppearance) {
                val acceptedIds = if (failure == null) null else runCatching {
                    runtime.characterAnalysis.document().suggestions
                        .filter { it.bookId == bookId && it.status == SuggestionStatus.ACCEPTED }
                        .map { it.id }.toSet()
                }.getOrDefault(emptySet())
                pending.filter {
                    it.field == SuggestionFields.APPEARANCE && (acceptedIds == null || it.id in acceptedIds)
                }.forEach { lockAcceptedAppearance(it) }
            }
            refresh()
            val note = if (ran > 0) {
                context.getString(R.string.nai_analysis_checked, ran, backlog)
            } else null
            mutable.update { it.copy(analysisNote = note) }
            if (failure != null) throw failure
        }
    }
    /**
     * One-tap appearance lock/unlock from a character card. Locking also confirms the
     * profile and guarantees a manual look point so the character is immediately
     * eligible for illustration generation.
     */
    fun setAppearanceLocked(characterKey: String, locked: Boolean) = execute {
        val scope = scope()
        val existing = workbench.dao.characters(bookId).firstOrNull { it.characterKey == characterKey }
            ?: error(context.getString(R.string.nai_library_character_changed))
        require(scope.allowsPosition(existing.sinceChapter, 0)) {
            context.getString(R.string.nai_library_unread_character)
        }
        if (locked) {
            require(existing.appearance.isNotBlank()) { context.getString(R.string.nai_library_lock_requires_appearance) }
        }
        database.withTransaction {
            val updated = existing.copy(
                appearanceLocked = locked,
                confirmed = if (locked) true else existing.confirmed,
                updatedAt = System.currentTimeMillis()
            )
            workbench.dao.saveCharacter(updated)
            if (locked) ensureManualLook(updated)
        }
        refresh()
    }
    /** Locks every visible character that already has appearance text and is still unlocked. */
    fun lockAllAppearances() = execute {
        val scope = scope()
        val targets = workbench.dao.characters(bookId).filter {
            appearanceNeedsLock(it) && scope.allowsPosition(it.sinceChapter, 0)
        }
        if (targets.isNotEmpty()) {
            database.withTransaction {
                val now = System.currentTimeMillis()
                targets.forEach { character ->
                    val locked = character.copy(appearanceLocked = true, confirmed = true, updatedAt = now)
                    workbench.dao.saveCharacter(locked)
                    ensureManualLook(locked)
                }
            }
        }
        refresh()
    }
    /** Locks the character touched by an accepted appearance suggestion and creates a look if needed. */
    private suspend fun lockAcceptedAppearance(suggestion: CharacterSuggestion) {
        database.withTransaction {
            val all = workbench.dao.characters(bookId)
            val character = suggestion.characterKey?.let { key -> all.firstOrNull { it.characterKey == key } }
                ?: all.firstOrNull { it.name.trim() == suggestion.name.trim() }
            if (character == null || character.appearance.isBlank()) return@withTransaction
            val locked = character.copy(
                confirmed = true,
                appearanceLocked = true,
                updatedAt = System.currentTimeMillis()
            )
            workbench.dao.saveCharacter(locked)
            ensureManualLook(locked)
        }
    }
    /** Ensures a locked appearance has a usable manual look row for the generation gateway. */
    private suspend fun ensureManualLook(character: NovelWorkbenchCharacterEntity) {
        val desired = character.appearance.trim()
        val looks = consistency.looks(bookId).filter { it.characterKey == character.characterKey }
        val effective = looks.filter {
            it.sinceChapter <= chapterIndex && it.natural.ifBlank { it.tags }.isNotBlank()
        }.maxByOrNull { it.sinceChapter }
        if (effective != null && effective.source == "manual" && effective.natural.trim() == desired) return
        val atCurrent = looks.firstOrNull { it.sinceChapter == chapterIndex }
        if (atCurrent != null && atCurrent.source != "manual") return
        val targetChapter = if (effective == null) character.sinceChapter.coerceIn(0, chapterIndex) else chapterIndex
        val existing = looks.firstOrNull { it.sinceChapter == targetChapter }
        if (existing != null && existing.source != "manual") return
        val look = (existing ?: LookSpec(
            id = UUID.randomUUID().toString(),
            characterKey = character.characterKey,
            name = character.name,
            sinceChapter = targetChapter
        )).copy(
            name = character.name,
            natural = desired,
            tags = if (existing?.source == "manual" && existing.natural.trim() == desired) existing.tags else "",
            attributes = emptyList(),
            referenceIds = if (existing?.source == "manual") existing.referenceIds else emptyList(),
            source = "manual"
        )
        consistency.saveLook(bookId, look)
    }
    /** Merges [alias] into the character's alias list (name merge suggestion accept). */
    fun addAlias(characterKey: String, alias: String) = execute {
        val clean = alias.trim()
        require(clean.isNotEmpty() && clean.length <= 80) { context.getString(R.string.nai_library_character_invalid) }
        val existing = workbench.dao.characters(bookId).firstOrNull { it.characterKey == characterKey }
            ?: error(context.getString(R.string.nai_library_character_changed))
        val current = existing.aliases.split('，', ',', '、', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (clean !in current && clean != existing.name) {
            val merged = (current + clean).distinct().joinToString("，")
            workbench.dao.saveCharacter(existing.copy(aliases = merged, updatedAt = System.currentTimeMillis()))
        }
        refresh()
    }
    fun saveOutfit(id: String?, name: String, detail: String, enabled: Boolean) = execute {
        scope()
        require(name.trim().isNotEmpty() && name.trim().length <= 80 && detail.isNotBlank() && detail.length <= 12_000) {
            context.getString(R.string.nai_library_outfit_invalid)
        }
        val existing = id?.let { materials.getMaterial(it) }
        require(id == null || (existing != null && existing.bookId == bookId && existing.kind == MaterialParts.KIND_OUTFIT)) {
            context.getString(R.string.nai_library_outfit_changed)
        }
        val now = System.currentTimeMillis()
        val outfit = existing ?: StudioMaterialEntity(UUID.randomUUID().toString(), bookId, name.trim(),
            kind = MaterialParts.KIND_OUTFIT, createdAt = now, updatedAt = now)
        materials.saveMaterial(outfit.copy(name = name.trim(), description = detail.trim(), enabled = enabled, updatedAt = now))
        refresh()
    }
    fun saveQuickEdit(draft: CharacterQuickEditDraft, onDone: () -> Unit = {}) = execute {
        scope()
        persistCharacterQuickEdit(bookId, chapterIndex, draft, workbench, consistency, database, runtime.storyLooks)
        refresh(); kotlinx.coroutines.withContext(Dispatchers.Main) { onDone() }
    }
    private fun execute(action: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null, mergeNote = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try { action() } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { mutable.update { it.copy(error = error.message ?: error.javaClass.simpleName) } } finally { mutable.update { it.copy(busy = false) } }
        }
    }
}
