package com.mozhi.reader.feature.illustrationv2.host

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.core.illustrationv2.host.*
import com.mozhi.reader.core.worldbook.WorldbookLibrary
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.feature.worldbook.WorldbookBindingChoice
import com.mozhi.reader.feature.worldbook.WorldbookScreenState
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

data class IllustrationHostState(
    val chapter: HostChapterContext? = null,
    val drafts: List<SelectedPassage> = emptyList(),
    val selections: List<HostCharacterSelection> = emptyList(),
    val schemeId: String = "",
    val instruction: String = "",
    val sessions: List<GenerationSession> = emptyList(),
    val session: GenerationSession? = null,
    val liveInput: GenerationSessionInput? = null,
    val worldbook: WorldbookScreenState = WorldbookScreenState("", WorldbookLibrary()),
    val busy: Boolean = false,
    val pickingChapter: Boolean = false,
    val error: String? = null,
    val warnings: List<String> = emptyList(),
    val pendingOptions: List<SessionAsset> = emptyList(),
    val splitProposals: List<ProposedShot> = emptyList(),
    val splitInput: GenerationSessionInput? = null,
    val candidateCount: Int = 1,
    val pendingSuggestions: Int = 0,
    val analysisPaused: Boolean = false,
    val adopting: Boolean = false,
    val adoptMessage: String? = null
)

@HiltViewModel
class NovelAiIllustrationViewModel @Inject constructor(
    val runtime: NovelAiIllustrationRuntime,
    private val saved: SavedStateHandle,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(IllustrationHostState())
    val state = mutable.asStateFlow()
    private var bookId = -1L
    private var chapterIndex = -1
    private val codec = Json { ignoreUnknownKeys = true }

    fun open(book: Long, chapter: Int) {
        if (bookId == book && chapterIndex == chapter) return
        bookId = book
        chapterIndex = chapter
        val drafts = runCatching {
            codec.decodeFromString<List<SelectedPassage>>(saved.get<String>("nai-drafts").orEmpty())
        }.getOrDefault(emptyList())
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
        val incoming = request.passages.map { SelectedPassage(it.id, chapterIndex, it.startOffset,
            it.endOffset, it.text, it.stableAnchorJson) }
        val drafts = (mutable.value.drafts + incoming).distinctBy { it.startOffset to it.endOffset }
        saved["nai-drafts"] = codec.encodeToString(drafts)
        mutable.value = mutable.value.copy(drafts = drafts, splitProposals = emptyList(), splitInput = null)
    }

    fun removeDraft(id: String) = setDrafts(mutable.value.drafts.filterNot { it.id == id })
    fun moveDraftUp(id: String) {
        val drafts = mutable.value.drafts.toMutableList()
        val index = drafts.indexOfFirst { it.id == id }
        if (index > 0) { val passage = drafts.removeAt(index); drafts.add(index - 1, passage); setDrafts(drafts) }
    }
    private fun setDrafts(drafts: List<SelectedPassage>) {
        saved["nai-drafts"] = codec.encodeToString(drafts)
        mutable.value = mutable.value.copy(drafts = drafts, splitProposals = emptyList(), splitInput = null)
    }
    fun instruction(text: String) {
        saved["nai-instruction"] = text
        mutable.value = mutable.value.copy(instruction = text)
    }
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
        mutable.value = mutable.value.copy(selections = mutable.value.selections.map {
            if (it.characterKey == key) it.copy(appearanceId = id) else it
        })
        reload()
    }
    fun outfit(key: String, id: String) {
        mutable.value = mutable.value.copy(selections = mutable.value.selections.map {
            if (it.characterKey == key) it.copy(outfitId = id.takeIf(String::isNotBlank)) else it
        })
        reload()
    }
    fun selectSession(id: String) {
        saved["nai-session"] = id
        mutable.value.sessions.firstOrNull { it.id == id }?.let { restoreSelection(it) }
        reload()
    }
    fun reload() {
        if (bookId < 0 || chapterIndex < 0) return
        execute { refresh() }
    }

    private fun restoreSelection(session: GenerationSession) {
        mutable.value = mutable.value.copy(selections = runtime.hostSelections(session),
            schemeId = session.input.schemeId, instruction = session.input.recipe.taskInstruction)
        saved["nai-instruction"] = session.input.recipe.taskInstruction
    }

    private suspend fun refresh() {
        val chapter = runtime.context(bookId, chapterIndex)
        val all = runtime.sessions.store.load()
        val sessions = all.sessions.filter { it.input.bookId == bookId && it.input.chapterIndex == chapterIndex }
            .sortedByDescending { it.updatedAt }
        val session = sessions.firstOrNull { it.id == saved.get<String>("nai-session") } ?: sessions.firstOrNull()
        if (session != null && mutable.value.session?.id != session.id) restoreSelection(session)
        val scheme = mutable.value.schemeId.ifBlank { session?.input?.schemeId ?: chapter.schemes.firstOrNull()?.id.orEmpty() }
        mutable.value = mutable.value.copy(chapter = chapter, sessions = sessions, session = session,
            schemeId = scheme, warnings = (mutable.value.warnings + all.warnings).distinct())
        val live = session?.let { runCatching { runtime.currentInput(it) }.onFailure { error ->
            mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
        }.getOrNull() }
        mutable.value = mutable.value.copy(liveInput = live)
        refreshWorldbook()
    }

    suspend fun refreshWorldbook(selected: String? = null) = withContext(Dispatchers.IO) {
        val library = runtime.worldbooks.list()
        val id = selected ?: mutable.value.worldbook.selectedId ?: library.mountedByBook[bookId.toString()]
        val bindings = bindingChoices()
        val preview = id?.let { runtime.worldbooks.preview(bookId.toString(), it) }
        mutable.value = mutable.value.copy(worldbook = WorldbookScreenState(bookId.toString(), library,
            id, preview, bindingChoices = bindings))
    }

    private fun bindingChoices(): List<WorldbookBindingChoice> {
        val chapter = mutable.value.chapter ?: return emptyList()
        return mutable.value.selections.flatMap { selection ->
            val character = chapter.characters.firstOrNull { it.key == selection.characterKey } ?: return@flatMap emptyList()
            val look = character.appearances.firstOrNull { it.id == selection.appearanceId }
            val outfit = chapter.outfits.firstOrNull { it.id == selection.outfitId }
            listOfNotNull(WorldbookBindingChoice("character:${character.key}", character.name, character.name),
                look?.let { WorldbookBindingChoice("appearance:${it.id}", it.name, it.natural.ifBlank { it.tags }) },
                outfit?.let { WorldbookBindingChoice("outfit:${it.id}", it.name, it.detail) })
        }
    }

    fun worldbookAction(action: suspend () -> Unit) = execute { withContext(Dispatchers.IO) { action() }; refresh() }
    fun worldbookEdit(action: suspend (String) -> Unit) = worldbookAction {
        mutable.value.worldbook.selectedId?.let { action(it) }
    }
    fun reportError(message: String) { mutable.value = mutable.value.copy(error = message) }
    fun importWorldbook(text: String, name: String) = worldbookAction {
        val document = runtime.worldbooks.import(text, name)
        refreshWorldbook(document.id)
    }

    // ---- Stage 1: AI storyboard split ----
    fun splitDrafts() = execute {
        val current = mutable.value
        val input = runtime.snapshot(bookId, chapterIndex, current.drafts, current.selections,
            current.schemeId, current.instruction)
        val proposals = runtime.service.split(input, current.drafts)
        require(proposals.isNotEmpty()) { context.getString(R.string.iv2_host_split_empty) }
        mutable.value = mutable.value.copy(splitProposals = proposals, splitInput = input)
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
            require(latest.drafts == current.drafts && latest.selections == current.selections &&
                latest.instruction == current.instruction && latest.schemeId == current.schemeId &&
                latest.splitProposals == current.splitProposals) { context.getString(R.string.chapter_plan_changed) }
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
    fun updateControls(shotId: String, controls: PromptControls) = execute {
        val session = mutable.value.session ?: return@execute
        runtime.service.updateControls(session.id, shotId, controls)
        refresh()
    }
    fun updateRuleOverride(shotId: String, override: ShotRuleOverride) = execute {
        val session = mutable.value.session ?: return@execute
        runtime.service.updateShotRuleOverride(session.id, shotId, override)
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
    fun clearUnknown(id: String) = execute {
        mutable.value.session?.let { runtime.service.confirmUnknownNotCompleted(it.id, id, true) }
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
