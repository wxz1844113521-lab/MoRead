package com.mozhi.reader.feature.illustrationv2.host

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.core.illustrationv2.host.*
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.stpreset.StPresetDocument
import java.util.UUID
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@HiltViewModel
class NovelAiIllustrationViewModel @Inject constructor(
    val runtime: NovelAiIllustrationRuntime,
    private val saved: SavedStateHandle,
    @ApplicationContext private val context: Context,
    val generateConfirmPolisher: GenerateConfirmPolisher = UnconfiguredGenerateConfirmPolisher
) : ViewModel() {
    private val mutable = MutableStateFlow(IllustrationHostState())
    val state = mutable.asStateFlow()
    private var bookId = -1L
    private var chapterIndex = -1
    private var pendingEditHint: String? = null
    private var pendingHintDraft: String? = null
    internal var unmergedDrafts: List<SelectedPassage> = emptyList()
    private val codec = Json { ignoreUnknownKeys = true }
    private val confirmPreferences = GenerateConfirmPreferences(context)

    init {
        mutable.value = mutable.value.copy(skipGenerateConfirm = confirmPreferences.skipGenerateConfirm)
    }

    fun setSkipGenerateConfirm(skip: Boolean) {
        confirmPreferences.skipGenerateConfirm = skip
        mutable.value = mutable.value.copy(skipGenerateConfirm = skip)
    }

    fun open(book: Long, chapter: Int) {
        if (bookId == book && chapterIndex == chapter) return
        bookId = book
        chapterIndex = chapter
        pendingEditHint = null; pendingHintDraft = null
        val drafts = runCatching { codec.decodeFromString<List<SelectedPassage>>(saved.get<String>("nai-drafts").orEmpty()) }.getOrDefault(emptyList())
        unmergedDrafts = emptyList()
        mutable.value = mutable.value.copy(drafts = drafts, instruction = saved["nai-instruction"] ?: "")
        execute {
            val warnings = runtime.service.recover()
            mutable.value = mutable.value.copy(warnings = warnings)
            refresh()
        }
        refreshSuggestions()
        checkAutoAnalysis()
    }

    fun accept(request: ReaderIllustrationRequest) {
        if (request.bookId != bookId || request.chapterIndex != chapterIndex) return
        val incoming = request.passages.map { SelectedPassage(it.id, chapterIndex, it.startOffset, it.endOffset, it.text, it.stableAnchorJson) }
        val plan = planCompanionAccept(mutable.value.drafts, mutable.value.chapter?.body, chapterIndex, request.editHint, incoming)
        if (plan.pendingHint != null) pendingHintDraft = plan.pendingHint
        val next = DraftPassageMerger.acceptIncoming(DraftMergeState(mutable.value.drafts, unmergedDrafts), plan.drafts)
        unmergedDrafts = next.unmergedDrafts
        saved["nai-drafts"] = codec.encodeToString(next.drafts)
        if (plan.hint != null) { pendingEditHint = plan.hint; saved["nai-instruction"] = plan.hint }
        mutable.value = mutable.value.copy(drafts = next.drafts, splitProposals = emptyList(), splitInput = null,
            instruction = plan.hint ?: mutable.value.instruction)
    }

    fun removeDraft(id: String) = setDrafts(mutable.value.drafts.filterNot { it.id == id })
    fun moveDraftUp(id: String) {
        val drafts = mutable.value.drafts.toMutableList(); val index = drafts.indexOfFirst { it.id == id }
        if (index > 0) { val passage = drafts.removeAt(index); drafts.add(index - 1, passage); setDrafts(drafts) }
    }
    /** Number of remembered original segments when the current single draft is a merge; otherwise 0. */
    val splitMergedCount: Int get() = if (mutable.value.drafts.size == 1 && unmergedDrafts.size > 1) unmergedDrafts.size else 0
    fun mergeDraftsToSingle() = DraftPassageMerger.mergeToSingle(mutable.value.drafts, unmergedDrafts).let { applyDrafts(it.drafts, it.unmergedDrafts) }
    fun splitDraftsToParagraphs() = DraftPassageMerger.splitToParagraphs(mutable.value.drafts, unmergedDrafts).let { applyDrafts(it.drafts, it.unmergedDrafts) }
    fun clearDrafts() = applyDrafts(emptyList(), emptyList())
    private fun setDrafts(drafts: List<SelectedPassage>) = applyDrafts(drafts, emptyList())
    private fun applyDrafts(drafts: List<SelectedPassage>, unmerged: List<SelectedPassage>) {
        unmergedDrafts = unmerged; saved["nai-drafts"] = codec.encodeToString(drafts)
        mutable.value = mutable.value.copy(drafts = drafts, splitProposals = emptyList(), splitInput = null)
    }
    fun instruction(text: String) { saved["nai-instruction"] = text; mutable.value = mutable.value.copy(instruction = text) }
    fun scheme(id: String) { mutable.value = mutable.value.copy(schemeId = id); reload() }
    fun chooseCharacter(key: String, selected: Boolean) {
        val current = mutable.value
        val choices = current.selections.filterNot { it.characterKey == key }.toMutableList()
        if (selected) current.chapter?.characters?.firstOrNull { it.key == key }?.appearances?.firstOrNull()?.let {
            choices += HostCharacterSelection(key, it.id)
        }
        mutable.value = current.copy(selections = choices)
        reload()
    }
    fun appearance(key: String, id: String) {
        mutable.value = mutable.value.copy(selections = mutable.value.selections.map { if (it.characterKey == key) it.copy(appearanceId = id) else it })
        reload()
    }
    fun outfit(key: String, id: String) {
        mutable.value = mutable.value.copy(selections = mutable.value.selections.map { if (it.characterKey == key) it.copy(outfitId = id.takeIf(String::isNotBlank)) else it })
        reload()
    }
    fun selectSession(id: String) {
        pendingEditHint = null
        saved["nai-session"] = id
        mutable.value.sessions.firstOrNull { it.id == id }?.let { restoreSelection(it) }
        reload()
    }
    fun reload() {
        if (bookId < 0 || chapterIndex < 0) return
        execute { refresh() }
    }

    private fun restoreSelection(session: GenerationSession) {
        val hint = pendingEditHint
        pendingEditHint = null
        val instruction = hint?.takeIf { it.isNotBlank() } ?: session.input.recipe.taskInstruction
        mutable.value = mutable.value.copy(selections = runtime.hostSelections(session),
            schemeId = session.input.schemeId, instruction = instruction)
        saved["nai-instruction"] = instruction
    }

    private suspend fun refresh() {
        val chapter = runtime.context(bookId, chapterIndex)
        val all = runtime.sessions.store.load()
        val sessions = all.sessions.filter { it.input.bookId == bookId && it.input.chapterIndex == chapterIndex }
            .sortedByDescending { it.updatedAt }
        val session = sessions.firstOrNull { it.id == saved.get<String>("nai-session") } ?: sessions.firstOrNull()
        if (session != null && mutable.value.session?.id != session.id) restoreSelection(session)
        val activeScheme = runCatching { runtime.activeNovelAiSchemeId(chapter.schemes) }.getOrNull()
            ?.takeIf { id -> chapter.schemes.any { it.id == id } }
        val sessionScheme = session?.input?.schemeId
            ?.takeIf { id -> chapter.schemes.any { it.id == id } }
        val currentScheme = mutable.value.schemeId
            .takeIf { id -> chapter.schemes.any { it.id == id } }
        val scheme = sessionScheme ?: activeScheme ?: currentScheme ?: chapter.schemes.firstOrNull()?.id.orEmpty()
        mutable.value = mutable.value.copy(chapter = chapter, sessions = sessions, session = session,
            schemeId = scheme, warnings = (mutable.value.warnings + all.warnings).distinct())
        pendingHintDraft?.let { hint -> resolveFallbackDraftFromChapter(chapterIndex, chapter.body, hint)?.takeIf { mutable.value.drafts.isEmpty() }?.let { draft ->
            saved["nai-drafts"] = codec.encodeToString(listOf(draft)); mutable.value = mutable.value.copy(drafts = listOf(draft)) }; pendingHintDraft = null }
        val live = session?.let { runCatching { runtime.currentInput(it) }.onFailure { error ->
            mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
        }.getOrNull() }
        mutable.value = mutable.value.copy(liveInput = live)
        refreshLore()
    }

    suspend fun refreshLore() = withContext(Dispatchers.IO) {
        val library = runtime.lore.list()
        val file = runtime.directorPresets.load()
        val director = runtime.directorPresets.resolve(file, true)
        val stFile = runCatching { runtime.stDirectorPresets.load() }.getOrNull()
        mutable.value = mutable.value.copy(lore = LoreUiState(library.entries, library.warning, director.name,
            file.presets, file.activePresetId, file.followModelType,
            stFile?.presets.orEmpty(), stFile?.activePresetId))
    }

    fun loreAction(action: suspend () -> Unit) = execute { withContext(Dispatchers.IO) { action() }; refresh() }
    fun saveLore(entry: LoreEntry) = loreAction { runtime.lore.upsert(entry) }
    fun importLore(entries: List<LoreEntry>) = loreAction { runtime.lore.importEntries(entries) }
    fun deleteLore(id: String) = loreAction { runtime.lore.delete(id) }
    fun setLoreEnabled(id: String, enabled: Boolean) = loreAction { runtime.lore.setEnabled(id, enabled) }
    fun selectDirectorPreset(id: String) = loreAction { runtime.directorPresets.setActivePreset(id) }
    fun setDirectorFollowModel(follow: Boolean) = loreAction { runtime.directorPresets.setFollowModelType(follow) }
    fun saveDirectorPreset(preset: DirectorPreset) = loreAction { runtime.directorPresets.savePreset(preset) }

    fun duplicateDirectorPreset(preset: DirectorPreset) = loreAction {
        val file = runtime.directorPresets.load()
        val copySuffix = context.getString(R.string.nai_copy_suffix)
        val base = preset.name.substringBefore(copySuffix).trim() + copySuffix
        var name = base
        var index = 2
        while (file.presets.any { it.name == name }) { name = "$base $index"; index++ }
        val copy = preset.copy(id = "custom-${UUID.randomUUID()}", name = name, builtIn = false)
        runtime.directorPresets.savePreset(copy)
        runtime.directorPresets.setActivePreset(copy.id)
    }

    fun deleteDirectorPreset(id: String) = loreAction {
        val file = runtime.directorPresets.load()
        val target = file.presets.firstOrNull { it.id == id }
            ?: error(context.getString(R.string.nai_error_director_preset_missing))
        require(!target.builtIn) { context.getString(R.string.nai_error_builtin_director_not_deletable) }
        runtime.directorPresets.deletePreset(id)
        if (file.activePresetId == id) runtime.directorPresets.setFollowModelType(true)
    }

    /** Persists the given entry order (100, 200, …) for a lore group in one pass. */
    fun reorderLore(ordered: List<LoreEntry>) = loreAction {
        ordered.forEachIndexed { index, entry ->
            val target = (index + 1) * 100
            if (entry.order != target) runtime.lore.upsert(entry.copy(order = target))
        }
    }

    fun duplicateLore(entry: LoreEntry, order: Int) = loreAction {
        runtime.lore.upsert(entry.copy(id = UUID.randomUUID().toString(),
            title = entry.title.trim().ifBlank { context.getString(R.string.nai_lore_default_title) } +
            context.getString(R.string.nai_copy_suffix), order = order))
    }

    fun deleteSession(id: String) = execute {
        val current = mutable.value
        val target = current.sessions.firstOrNull { it.id == id }
        if (target != null) {
            require(target.status != SessionStatus.RUNNING) {
                context.getString(R.string.nai_error_session_running_delete)
            }
            require(target.shots.none { it.status in setOf(ShotStatus.REQUESTING, ShotStatus.QUEUED, ShotStatus.ADOPTING) }) {
                context.getString(R.string.nai_error_session_pending_delete)
            }
            runtime.sessions.delete(id)
            if (saved.get<String>("nai-session") == id) saved.remove<String>("nai-session")
        }
        refresh()
    }

    fun reportError(message: String) { mutable.value = mutable.value.copy(error = message) }

    // ---- ST multi-image director ----
    fun importStDirectorPreset(text: String) = execute {
        announceStDirectorImport(runtime.importStDirectorPreset(text))
    }

    fun importStDirectorPreset(document: StPresetDocument) = execute {
        announceStDirectorImport(runtime.importStDirectorPreset(document))
    }

    private suspend fun announceStDirectorImport(document: StPresetDocument) {
        refreshLore()
        mutable.value = mutable.value.copy(warnings = (mutable.value.warnings +
            context.getString(R.string.nai_warning_st_director_imported, document.name,
                document.enabledEntries.size, document.entries.size)).distinct())
    }

    /** Imports a lightweight chat-completion preset and makes it the active director preset. */
    fun importDirectorPreset(preset: DirectorPreset) = loreAction {
        runtime.directorPresets.savePreset(preset)
        runtime.directorPresets.setActivePreset(preset.id)
    }

    fun selectStDirectorPreset(id: String?) = loreAction {
        runtime.stDirectorPresets.setActivePreset(id)
    }

    private fun editStDirectorPresets(op: () -> Unit) = execute { withContext(Dispatchers.IO) { op() }; refreshLore() }
    fun saveStDirectorPreset(document: StPresetDocument) = editStDirectorPresets { runtime.stDirectorPresets.savePreset(document) }
    fun deleteStDirectorPreset(id: String) = editStDirectorPresets { runtime.stDirectorPresets.deletePreset(id) }
    fun renameStDirectorPreset(id: String, newName: String) = editStDirectorPresets { runtime.stDirectorPresets.renamePreset(id, newName) }

    /** Runs the ST multi-image director for the current chapter, then freezes each anchored shot for review. */
    fun runStDirectorChapter() = execute {
        val current = mutable.value
        require(current.schemeId.isNotBlank()) { context.getString(R.string.st_director_need_scheme) }
        val session = runtime.startStDirectorChapter(bookId, chapterIndex, current.selections,
            current.schemeId, current.instruction)
        saved["nai-session"] = session.id
        for (shot in session.shots) {
            runtime.service.analyze(session.id, shot.id)
        }
        refresh()
    }

    // ---- Stage 1: AI storyboard split ----
    fun splitDrafts() = execute {
        val current = mutable.value
        val passages = DraftPassageMerger.snapshotPassages(current.drafts, unmergedDrafts)
        val input = runtime.snapshot(bookId, chapterIndex, passages, current.selections, current.schemeId, current.instruction)
        val proposals = runtime.service.split(input, passages)
        require(proposals.isNotEmpty()) { context.getString(R.string.iv2_host_split_empty) }
        mutable.value = mutable.value.copy(splitProposals = proposals, splitInput = input)
    }
    /** Single-image fast lane: skips the split review page and freezes one shot straight from the single draft. */
    fun directGenerateSingleDraft() = execute {
        val current = mutable.value
        val draft = current.drafts.singleOrNull() ?: error(context.getString(R.string.single_shot_need_one_draft))
        val source = DraftPassageMerger.snapshotPassages(current.drafts, unmergedDrafts)
        val input = runtime.snapshot(bookId, chapterIndex, source, current.selections, current.schemeId, current.instruction)
        mutable.value = mutable.value.copy(splitInput = input, splitProposals = listOf(ProposedShot(source.map { it.id }, summary = draft.text.take(80))))
        prepareSplit()
    }
    fun splitRemove(index: Int) {
        val proposals = mutable.value.splitProposals.toMutableList()
        if (index in proposals.indices) {
            proposals.removeAt(index)
            mutable.value = mutable.value.copy(splitProposals = proposals, splitInput = proposals.takeIf { it.isNotEmpty() }?.let { mutable.value.splitInput })
        }
    }
    fun splitMoveUp(index: Int) {
        val proposals = mutable.value.splitProposals.toMutableList()
        if (index in 1 until proposals.size) {
            val item = proposals.removeAt(index)
            proposals.add(index - 1, item)
            mutable.value = mutable.value.copy(splitProposals = proposals)
        }
    }
    fun splitMergePrevious(index: Int) {
        val proposals = mutable.value.splitProposals.toMutableList()
        if (index in 1 until proposals.size) {
            val previous = proposals[index - 1]
            val current = proposals[index]
            proposals[index - 1] = previous.copy(
                passageIds = (previous.passageIds + current.passageIds).distinct(),
                summary = listOf(previous.summary, current.summary).filter(String::isNotBlank).joinToString(" / ").take(200),
                characterKeys = (previous.characterKeys + current.characterKeys).distinct()
            )
            proposals.removeAt(index)
            mutable.value = mutable.value.copy(splitProposals = proposals)
        }
    }
    fun discardSplit() { mutable.value = mutable.value.copy(splitProposals = emptyList(), splitInput = null) }
    fun pickChapter(limit: Int, prepare: Boolean) = execute {
        val current = mutable.value
        mutable.value = current.copy(pickingChapter = true)
        try {
            val passages = runtime.pickChapter(bookId, chapterIndex, limit)
            require(passages.size in 1..limit) { context.getString(R.string.iv2_host_split_empty) }
            val input = runtime.snapshot(bookId, chapterIndex, passages, current.selections,
                current.schemeId, current.instruction)
            val latest = mutable.value
            require(latest.drafts == current.drafts && latest.selections == current.selections && latest.instruction == current.instruction && latest.schemeId == current.schemeId && latest.splitProposals == current.splitProposals) { context.getString(R.string.chapter_plan_changed) }
            setDrafts(passages)
            mutable.value = mutable.value.copy(splitInput = input, splitProposals = passages.map {
                ProposedShot(listOf(it.id), summary = it.text.take(80))
            })
            if (prepare) prepareSplit()
        } finally {
            mutable.value = mutable.value.copy(pickingChapter = false)
        }
    }
    fun confirmSplit() = execute { prepareSplit() }
    private suspend fun prepareSplit() {
        val current = mutable.value
        val input = current.splitInput ?: error(context.getString(R.string.iv2_host_split_missing))
        val proposals = current.splitProposals
        require(proposals.isNotEmpty()) { context.getString(R.string.iv2_host_split_keep_one) }
        val session = runtime.create(input, proposals.map { it.passageIds }, current.selections, proposals)
        saved["nai-session"] = session.id
        mutable.value = mutable.value.copy(splitProposals = emptyList(), splitInput = null)
        for (shot in session.shots) {
            runtime.service.analyze(session.id, shot.id)
            refresh()
        }
    }

    // ---- Batch review / candidates / unified adoption ----
    fun approveAll() = execute {
        val session = mutable.value.session ?: return@execute
        runtime.service.approveAll(session.id)
        refresh()
    }
    fun approve(id: String) = execute {
        val session = mutable.value.session ?: return@execute
        val shot = session.shots.first { it.id == id }
        val prompt = shot.versions.first { it.id == shot.activeVersionId }.frozenPrompt
        runtime.service.approve(session.id, id, prompt.fingerprint)
        refresh()
    }
    fun selectCandidate(shotId: String, versionId: String, index: Int) = execute {
        val session = mutable.value.session ?: return@execute
        runtime.service.selectCandidate(session.id, shotId, versionId, index)
        refresh()
    }
    fun setCandidateCount(count: Int) {
        if (count in 1..4) mutable.value = mutable.value.copy(candidateCount = count)
    }
    fun generate(ids: List<String>) = execute {
        val session = mutable.value.session ?: return@execute
        runtime.service.generateApproved(session.id, ids, mutable.value.candidateCount)
        refresh()
    }
    fun adoptSelected() = execute {
        val session = mutable.value.session ?: return@execute
        val ids = adoptableShotIds(session)
        require(ids.isNotEmpty()) { context.getString(R.string.iv2_host_adopt_none) }
        mutable.value = mutable.value.copy(adopting = true)
        try {
            val result = runtime.service.adoptSelected(session.id, ids)
            mutable.value = mutable.value.copy(adoptMessage = if (result.failed.isEmpty()) {
                context.getString(R.string.iv2_host_adopt_done, result.adopted.size)
            } else {
                context.getString(R.string.iv2_host_adopt_result, result.adopted.size, result.failed.size,
                    result.failed.joinToString("; ") { it.second })
            })
            refresh()
        } finally {
            mutable.value = mutable.value.copy(adopting = false)
        }
    }
    private fun adoptableShotIds(session: GenerationSession): List<String> = session.shots.filter { shot ->
        if (shot.adoptionPendingVersionId != null) return@filter false
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@filter false
        if (version.status !in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.PAUSED)) return@filter false
        val candidate = version.selectedCandidate() ?: return@filter false
        val alreadyAdopted = shot.adoptedVersionId == version.id &&
            (shot.adoptedCandidateIndex ?: 0) == version.selectedCandidateIndex
        !alreadyAdopted && File(candidate.path).isFile
    }.map { it.id }

    fun analyzeShot(id: String, redraw: Boolean = false) = execute {
        val session = mutable.value.session ?: return@execute
        if (redraw) runtime.service.redraw(session.id, id, session.input) else runtime.service.analyze(session.id, id)
        refresh()
    }
    fun pause() { viewModelScope.launch {
        try { mutable.value.session?.let { runtime.service.pause(it.id) }; refresh() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { reportError(error.message ?: error.javaClass.simpleName) }
    } }
    fun adopt(id: String, version: String, candidateIndex: Int? = null) = execute {
        mutable.value.session?.let { runtime.service.adopt(it.id, id, version, candidateIndex) }
        refresh()
    }
    fun retryUnknownAsNewVersion(id: String) = execute {
        val session = mutable.value.session ?: return@execute
        runtime.service.retryUnknownAsNewVersion(session.id, id, runtime.currentInput(session))
        refresh()
    }
    fun inspectPending(id: String) = execute {
        mutable.value = mutable.value.copy(pendingOptions = emptyList())
        val session = mutable.value.session ?: return@execute
        mutable.value = mutable.value.copy(pendingOptions = runtime.adoptionRecovery.options(session.id, id))
    }
    fun resolvePending(id: String, assetId: Long) = execute {
        val session = mutable.value.session ?: return@execute
        runtime.adoptionRecovery.resolve(session.id, id, assetId)
        mutable.value = mutable.value.copy(pendingOptions = emptyList())
        refresh()
    }
    fun editPrompt(id: String, positive: String, negative: String, characters: List<String>) = execute {
        mutable.value.session?.let { runtime.service.editPrompt(it.id, id, positive, negative, characters) }
        refresh()
    }
    fun updateSnapshot() = execute {
        val current = mutable.value
        current.session?.let { runtime.refreshInput(it.id, current.selections, current.schemeId, current.instruction) }
        refresh()
    }

    // ---- Character auto analysis status ----
    private fun refreshSuggestions() {
        if (bookId < 0) return
        viewModelScope.launch {
            runCatching { runtime.characterAnalysis.document() }.onSuccess { document ->
                val pending = document.pendingFor(bookId).size
                mutable.value = mutable.value.copy(pendingSuggestions = pending,
                    analysisPaused = document.stateFor(bookId).paused && pending > 0)
            }
        }
    }
    fun checkAutoAnalysis() {
        if (bookId < 0) return
        viewModelScope.launch {
            runCatching {
                val allowed = runCatching { runtime.networkAllowsAutoAnalysis() }.getOrDefault(false)
                runtime.checkCharacterAnalysis(bookId, allowed)
            }.onSuccess { refreshSuggestions() }
        }
    }

    private fun execute(action: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch {
            val polling = launch {
                while (true) {
                    delay(400)
                    val id = mutable.value.session?.id ?: continue
                    runCatching { runtime.sessions.get(id) }.onSuccess {
                        mutable.value = mutable.value.copy(session = it)
                    }
                }
            }
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                runCatching { refresh() }
                mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
            }
            finally { polling.cancelAndJoin(); mutable.value = mutable.value.copy(busy = false) }
        }
    }
}
