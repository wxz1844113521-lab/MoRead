package com.mozhi.reader.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.client.UncensoredModelUnavailableException
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.SelectionDirectDraft
import com.mozhi.reader.core.illustrationv2.host.SelectionDirectIllustrationEngine
import com.mozhi.reader.core.illustrationv2.host.SelectionDirectOverrides
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.LinkedPresetApplyResult
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.core.media.applyLinkedPresetsForScheme
import com.mozhi.reader.core.media.isSfwOnly
import com.mozhi.reader.feature.illustrationv2.center.CharacterQuickEditDraft
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.illustrationv2.center.persistCharacterQuickEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReaderSelectionDirectUiState(
    val visible: Boolean = false,
    val bookId: Long = 0L,
    val chapterIndex: Int = -1,
    val passages: List<SelectedPassage> = emptyList(),
    val extraInstruction: String = "",
    val sheet: SelectionDirectSheetState = SelectionDirectSheetState(),
    val selectedStyleId: String? = null,
    val selectedSchemeId: String? = null,
    val availableStyles: List<StylePreset> = emptyList(),
    val availableSchemes: List<ImageApiPreset> = emptyList(),
    val stylePickerOpen: Boolean = false,
    val schemePickerOpen: Boolean = false,
    val editingCharacter: CharacterQuickEditDraft? = null,
    val activeDraft: SelectionDirectDraft? = null,
    val errorMessage: String? = null,
    val uncensoredMissingDialog: Boolean = false,
    val embedTick: Int = 0
)

@HiltViewModel
class ReaderSelectionDirectViewModel @Inject constructor(
    private val engine: SelectionDirectIllustrationEngine,
    private val runtime: NovelAiIllustrationRuntime,
    private val apiSettings: ImageApiSettingsStore,
    private val uncensoredSettings: UncensoredPromptSettingsStore,
    private val providerDao: AiProviderDao,
    private val workbench: NovelWorkbenchRepository,
    private val consistency: ImageConsistencyRepository,
    private val database: MoReadDatabase
) : ViewModel() {

    private val mutable = MutableStateFlow(ReaderSelectionDirectUiState())
    val state = mutable.asStateFlow()

    private var cachedChapterContext: HostChapterContext? = null
    private var sfwOnlySchemeIds: Set<String> = emptySet()
    private var activeTaskJob: Job? = null

    fun openForPassages(
        bookId: Long,
        chapterIndex: Int,
        passages: List<SelectedPassage>,
        extraInstruction: String = "",
        excerptOverride: String? = null
    ) {
        if (passages.isEmpty() || bookId <= 0L || chapterIndex < 0) return
        viewModelScope.launch {
            runCatching { loadInitialState(bookId, chapterIndex, passages, extraInstruction, excerptOverride) }
                .onSuccess { mutable.value = it }
                .onFailure { err ->
                    mutable.value = mutable.value.copy(errorMessage = err.message ?: err.javaClass.simpleName)
                }
        }
    }

    fun openFromCompanionText(bookId: Long, chapterIndex: Int, sceneText: String) {
        val clean = sceneText.trim()
        if (clean.isEmpty() || bookId <= 0L || chapterIndex < 0) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val chapter = runtime.library.getChapter(bookId, chapterIndex)
                        ?: error("Chapter $chapterIndex not found")
                    val body = runtime.library.readChapterTextStrict(bookId, chapter)
                    val idx = body.indexOf(clean)
                    val passage = if (idx >= 0) {
                        SelectedPassage("cmp-${UUID.randomUUID()}", chapterIndex, idx, idx + clean.length, clean)
                    } else {
                        val anchorEnd = body.indexOf('\n', 0).takeIf { it >= 6 } ?: body.length.coerceAtMost(240)
                        val start = body.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                        val end = anchorEnd.coerceAtLeast((start + 1).coerceAtMost(body.length))
                        SelectedPassage("cmp-${UUID.randomUUID()}", chapterIndex, start, end, body.substring(start, end))
                    }
                    val instruction = if (idx >= 0) "" else clean
                    loadInitialState(bookId, chapterIndex, listOf(passage), instruction, clean)
                }
            }.onSuccess { mutable.value = it }
                .onFailure { err ->
                    mutable.value = mutable.value.copy(errorMessage = err.message ?: err.javaClass.simpleName)
                }
        }
    }

    private suspend fun loadInitialState(
        bookId: Long,
        chapterIndex: Int,
        passages: List<SelectedPassage>,
        extraInstruction: String,
        excerptOverride: String?
    ): ReaderSelectionDirectUiState = withContext(Dispatchers.IO) {
        val context = runtime.context(bookId, chapterIndex, fullChapterAuthorized = false, includeSoftCharacters = true)
        cachedChapterContext = context
        val presets = apiSettings.presets.first()
        val currentApi = apiSettings.current()
        sfwOnlySchemeIds = apiSettings.generationDispatchSettings.first().routing.sfwOnlyPresetIds
        val styleState = runtime.stylePresets.load()
        val activeStyle = styleState.activeStyleForBook(bookId)
        val uncensored = uncensoredSettings.current()
        val uncensoredLabel = resolveUncensoredPromptLabel(
            providerDao, uncensored.uncensoredProviderId, uncensored.uncensoredModelName
        )
        val activePreset = currentApi.activePresetId?.let { id -> presets.firstOrNull { it.id == id } }
            ?: presets.firstOrNull()
        val excerpt = excerptOverride?.takeIf(String::isNotBlank)
            ?: passages.joinToString("\n") { it.text.trim() }
        val chips = buildDirectCharacterChips(context, excerpt, isNsfw = false, existing = null)
        val recipe = IllustrationRecipeBarState(
            styleName = activeStyle?.name.orEmpty(),
            schemeName = activePreset?.name.orEmpty(),
            hasStyleWarning = activeStyle == null,
            hasSchemeWarning = activePreset == null,
            uncensoredModelName = uncensoredLabel
        )
        ReaderSelectionDirectUiState(
            visible = true,
            bookId = bookId,
            chapterIndex = chapterIndex,
            passages = passages,
            extraInstruction = extraInstruction,
            selectedStyleId = activeStyle?.id,
            selectedSchemeId = activePreset?.id,
            availableStyles = styleState.presets,
            availableSchemes = presets,
            sheet = SelectionDirectSheetState(
                excerpt = excerpt,
                recipe = recipe,
                isNsfw = false,
                uncensoredModelName = uncensoredLabel,
                characters = chips
            )
        )
    }

    fun dismiss() {
        cancelBusy()
        mutable.value = ReaderSelectionDirectUiState(embedTick = mutable.value.embedTick)
    }

    fun cancelBusy() { activeTaskJob?.cancel(); activeTaskJob = null; mutable.value = mutable.value.copy(sheet = SelectionDirectDraftReducer.clearBusyFlags(mutable.value.sheet)) }
    fun setGateMode(mode: SelectionDirectGateMode) { mutable.value = mutable.value.copy(sheet = mutable.value.sheet.copy(gateMode = mode)) }
    fun setPanelMode(mode: com.mozhi.reader.ai.media.ComicPanelMode) { mutable.value = mutable.value.copy(activeDraft = null, sheet = SelectionDirectDraftReducer.switchPanelMode(mutable.value.sheet, mode)) }
    fun updateDraftChineseOverview(v: String) { mutable.value = mutable.value.copy(sheet = SelectionDirectDraftReducer.updateChineseOverview(mutable.value.sheet, v)) }
    fun updateDraftChinesePanel(index: Int, v: String) { mutable.value = mutable.value.copy(sheet = SelectionDirectDraftReducer.updateChinesePanel(mutable.value.sheet, index, v)) }
    fun closeDraftConfirm() { mutable.value = mutable.value.copy(sheet = mutable.value.sheet.copy(draftConfirmOpen = false)) }
    fun applyQuickTweakAndRedraft(modifierHint: String) {
        val cur = mutable.value
        if (cur.sheet.isDrafting || cur.sheet.isGenerating) return
        mutable.value = cur.copy(sheet = SelectionDirectDraftReducer.appendQuickModifier(cur.sheet, modifierHint))
        draftPrompt()
    }

    fun toggleNsfw(enabled: Boolean) {
        val current = mutable.value
        val presets = current.availableSchemes
        val chosenPreset = presets.firstOrNull { it.id == current.selectedSchemeId }
        var switchedName: String? = null
        var nextSchemeId = current.selectedSchemeId
        if (enabled && (chosenPreset == null || chosenPreset.profile.isSfwOnly || chosenPreset.id in sfwOnlySchemeIds)) {
            val nonSfw = presets.firstOrNull { !it.profile.isSfwOnly && it.id !in sfwOnlySchemeIds }
            if (nonSfw != null) {
                nextSchemeId = nonSfw.id
                switchedName = nonSfw.name
            }
        }
        val schemeObj = presets.firstOrNull { it.id == nextSchemeId }
        val chips = cachedChapterContext?.let {
            buildDirectCharacterChips(it, current.sheet.excerpt, enabled, current.sheet.characters)
        } ?: current.sheet.characters
        mutable.value = current.copy(
            selectedSchemeId = nextSchemeId,
            activeDraft = null,
            sheet = current.sheet.copy(
                isNsfw = enabled,
                autoSwitchedSchemeName = switchedName,
                characters = chips,
                recipe = current.sheet.recipe.copy(
                    schemeName = schemeObj?.name.orEmpty(),
                    hasSchemeWarning = schemeObj == null
                )
            )
        )
    }

    fun toggleHighFidelity(enabled: Boolean) {
        val current = mutable.value
        mutable.value = current.copy(
            activeDraft = null,
            sheet = current.sheet.copy(highFidelity = enabled)
        )
    }

    fun toggleCharacter(key: String) {
        val current = mutable.value
        val next = current.sheet.characters.map { if (it.key == key) it.copy(selected = !it.selected) else it }
        mutable.value = current.copy(sheet = current.sheet.copy(characters = next))
    }

    fun openCharacterEdit(key: String) {
        val ch = cachedChapterContext?.characters?.firstOrNull { it.key == key } ?: return
        val look = ch.appearances.firstOrNull()
        mutable.value = mutable.value.copy(
            editingCharacter = CharacterQuickEditDraft(
                characterKey = ch.key,
                name = ch.name,
                appearanceZh = look?.natural.orEmpty(),
                tagsEn = look?.tags.orEmpty(),
                outfit = "",
                locked = ch.appearanceLocked
            )
        )
    }

    fun dismissCharacterEdit() { mutable.value = mutable.value.copy(editingCharacter = null) }

    fun saveCharacterEdit(draft: CharacterQuickEditDraft) {
        val cur = mutable.value
        mutable.value = cur.copy(editingCharacter = null)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    persistCharacterQuickEdit(
                        cur.bookId, cur.chapterIndex, draft, workbench, consistency, database, runtime.storyLooks
                    )
                    val refreshed = runtime.context(cur.bookId, cur.chapterIndex, includeSoftCharacters = true)
                    cachedChapterContext = refreshed
                    buildDirectCharacterChips(refreshed, cur.sheet.excerpt, cur.sheet.isNsfw, cur.sheet.characters)
                }
            }.onSuccess { chips ->
                mutable.value = mutable.value.copy(sheet = mutable.value.sheet.copy(characters = chips))
            }.onFailure { err ->
                mutable.value = mutable.value.copy(errorMessage = err.message ?: err.javaClass.simpleName)
            }
        }
    }

    fun openStylePicker() { mutable.value = mutable.value.copy(stylePickerOpen = true) }
    fun dismissStylePicker() { mutable.value = mutable.value.copy(stylePickerOpen = false) }
    fun selectStyle(styleId: String?) {
        val cur = mutable.value
        val style = cur.availableStyles.firstOrNull { it.id == styleId }
        mutable.value = cur.copy(
            selectedStyleId = styleId,
            stylePickerOpen = false,
            sheet = cur.sheet.copy(
                recipe = cur.sheet.recipe.copy(
                    styleName = style?.name.orEmpty(),
                    hasStyleWarning = style == null
                )
            )
        )
    }

    fun openSchemePicker() { mutable.value = mutable.value.copy(schemePickerOpen = true) }
    fun dismissSchemePicker() { mutable.value = mutable.value.copy(schemePickerOpen = false) }
    fun selectScheme(schemeId: String?) {
        val cur = mutable.value
        val scheme = cur.availableSchemes.firstOrNull { it.id == schemeId }
        mutable.value = cur.copy(
            selectedSchemeId = schemeId,
            schemePickerOpen = false,
            sheet = cur.sheet.copy(
                autoSwitchedSchemeName = null,
                recipe = cur.sheet.recipe.copy(
                    schemeName = scheme?.name.orEmpty(),
                    hasSchemeWarning = scheme == null
                )
            )
        )
    }

    fun updateDraftPositive(v: String) {
        val cur = mutable.value
        mutable.value = cur.copy(sheet = cur.sheet.copy(draftPositive = v))
    }

    fun updateDraftNegative(v: String) {
        val cur = mutable.value
        mutable.value = cur.copy(sheet = cur.sheet.copy(draftNegative = v))
    }

    fun updateDraftCharacterPrompt(index: Int, v: String) {
        val cur = mutable.value
        val list = cur.sheet.draftCharacterPrompts.toMutableList()
        if (index in list.indices) list[index] = v
        mutable.value = cur.copy(sheet = cur.sheet.copy(draftCharacterPrompts = list))
    }

    fun clearDraft() {
        val cur = mutable.value
        mutable.value = cur.copy(
            activeDraft = null,
            sheet = cur.sheet.copy(
                draftExpanded = false,
                draftPositive = "",
                draftNegative = "",
                draftCharacterPrompts = emptyList(),
                draftWarning = null
            )
        )
    }

    fun draftPrompt() {
        val cur = mutable.value
        if (cur.sheet.isDrafting || cur.sheet.isGenerating) return
        val draftFirst = cur.sheet.gateMode == SelectionDirectGateMode.DRAFT_FIRST
        mutable.value = cur.copy(errorMessage = null, sheet = cur.sheet.copy(isDrafting = true))
        activeTaskJob = viewModelScope.launch {
            try {
                val draft = engine.draftPrompt(cur.bookId, cur.chapterIndex, cur.passages, buildOverrides(cur, draftFirst))
                mutable.value = mutable.value.copy(
                    activeDraft = draft,
                    sheet = mutable.value.sheet.copy(
                        isDrafting = false,
                        draftExpanded = !draftFirst,
                        draftConfirmOpen = draftFirst,
                        draftPositive = draft.positive,
                        draftNegative = draft.negative,
                        draftCharacterPrompts = draft.characterPrompts,
                        draftWarning = draft.draftWarning,
                        promptModelLabel = draft.promptModelLabel,
                        draftChineseOverview = draft.chineseDescription,
                        draftPanelsZh = draft.panelDescriptionsZh
                    )
                )
            } catch (cancelled: CancellationException) {
                mutable.value = mutable.value.copy(sheet = mutable.value.sheet.copy(isDrafting = false))
                throw cancelled
            } catch (missing: UncensoredModelUnavailableException) {
                mutable.value = mutable.value.copy(
                    uncensoredMissingDialog = true, errorMessage = missing.message,
                    sheet = mutable.value.sheet.copy(isDrafting = false)
                )
            } catch (err: Exception) {
                mutable.value = mutable.value.copy(
                    errorMessage = err.message ?: err.javaClass.simpleName,
                    sheet = mutable.value.sheet.copy(isDrafting = false)
                )
            } finally {
                activeTaskJob = null
            }
        }
    }

    fun generate() {
        val cur = mutable.value
        if (cur.sheet.isDrafting || cur.sheet.isGenerating) return
        mutable.value = cur.copy(errorMessage = null, sheet = cur.sheet.copy(isGenerating = true))
        activeTaskJob = viewModelScope.launch {
            try {
                val draft = cur.activeDraft
                if ((cur.sheet.draftExpanded || cur.sheet.draftConfirmOpen) && draft != null) {
                    val zhChanged = cur.sheet.draftConfirmOpen &&
                        (cur.sheet.draftChineseOverview.trim() != draft.chineseDescription.trim() ||
                            cur.sheet.draftPanelsZh != draft.panelDescriptionsZh)
                    val resolvedPositive = if (zhChanged) {
                        engine.compileChineseDraftPrompt(draft, cur.sheet.draftChineseOverview, cur.sheet.draftPanelsZh, cur.sheet.panelMode)
                    } else cur.sheet.draftPositive
                    engine.generateAndEmbed(draft, resolvedPositive, cur.sheet.draftNegative, cur.sheet.draftCharacterPrompts)
                } else {
                    engine.generateDirect(cur.bookId, cur.chapterIndex, cur.passages, buildOverrides(cur, false))
                }
                mutable.value = ReaderSelectionDirectUiState(embedTick = cur.embedTick + 1)
            } catch (cancelled: CancellationException) {
                mutable.value = mutable.value.copy(sheet = mutable.value.sheet.copy(isGenerating = false))
                throw cancelled
            } catch (missing: UncensoredModelUnavailableException) {
                mutable.value = mutable.value.copy(
                    uncensoredMissingDialog = true, errorMessage = missing.message,
                    sheet = mutable.value.sheet.copy(isGenerating = false)
                )
            } catch (err: Exception) {
                mutable.value = mutable.value.copy(
                    errorMessage = err.message ?: err.javaClass.simpleName,
                    sheet = mutable.value.sheet.copy(isGenerating = false)
                )
            } finally {
                activeTaskJob = null
            }
        }
    }

    fun dismissUncensoredMissingDialog() { mutable.value = mutable.value.copy(uncensoredMissingDialog = false) }
    fun clearError() { mutable.value = mutable.value.copy(errorMessage = null) }

    suspend fun loadQuickPanelLiveState(bookId: Long, chapterIndex: Int): QuickPanelLiveSnapshot =
        fetchQuickPanelLiveSnapshot(runtime, apiSettings, uncensoredSettings, providerDao, database, bookId, chapterIndex)

    suspend fun toggleDirectorMode(): Boolean = withContext(Dispatchers.IO) {
        if (runtime.stDirectorPresets.activePreset() != null) {
            runtime.stDirectorPresets.setActivePreset(null); true
        } else {
            val firstPreset = runtime.stDirectorPresets.load().presets.firstOrNull()
            if (firstPreset != null) { runtime.stDirectorPresets.setActivePreset(firstPreset.id); true } else false
        }
    }

    suspend fun switchToBuiltinMode() = withContext(Dispatchers.IO) {
        runtime.stDirectorPresets.setActivePreset(null)
    }

    suspend fun loadRecipePickerSnapshot(): ReaderRecipePickerSnapshot = withContext(Dispatchers.IO) {
        val presets = apiSettings.presets.first()
        val activePresetId = apiSettings.current().activePresetId
        val stFile = runtime.stDirectorPresets.load()
        val directorFile = runtime.directorPresets.load()
        ReaderRecipePickerSnapshot(
            schemes = presets,
            activeSchemeId = activePresetId,
            stPresets = stFile.presets,
            activeStPresetId = stFile.activePresetId,
            directorPresets = directorFile.presets,
            activeDirectorPresetId = directorFile.activePresetId,
            directorFollowModel = directorFile.followModelType
        )
    }

    suspend fun applySchemeInPlace(bookId: Long, presetId: String): LinkedPresetApplyResult =
        withContext(Dispatchers.IO) {
            val applied = apiSettings.applyPreset(presetId) ?: return@withContext LinkedPresetApplyResult()
            applyLinkedPresetsForScheme(
                preset = applied,
                styleStore = runtime.stylePresets,
                stDirectorStore = runtime.stDirectorPresets,
                directorStore = runtime.directorPresets,
                bookId = bookId
            )
        }

    suspend fun selectStDirectorPreset(id: String?) = withContext(Dispatchers.IO) {
        runtime.stDirectorPresets.setActivePreset(id)
    }

    suspend fun selectSingleDirectorPreset(id: String?, followModel: Boolean) = withContext(Dispatchers.IO) {
        if (followModel) {
            runtime.directorPresets.setFollowModelType(true)
        } else if (id != null) {
            runtime.directorPresets.setActivePreset(id)
        }
    }

    private fun buildOverrides(cur: ReaderSelectionDirectUiState, preferChineseDraft: Boolean): SelectionDirectOverrides =
        SelectionDirectOverrides(
            isNsfw = cur.sheet.isNsfw, useUncensoredModel = cur.sheet.isNsfw,
            highFidelity = cur.sheet.highFidelity, schemeId = cur.selectedSchemeId,
            stylePresetId = cur.selectedStyleId,
            selectedCharacterKeys = cur.sheet.characters.filter { it.selected }.map { it.key }.toSet(),
            extraInstruction = cur.extraInstruction, panelMode = cur.sheet.panelMode,
            panelDrafts = if (cur.sheet.panelMode.isMultiPanel) cur.sheet.draftPanelsZh else emptyList(),
            preferChineseDraft = preferChineseDraft, quickModifier = cur.sheet.quickModifier
        )
}
