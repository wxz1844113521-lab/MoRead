package com.mozhi.reader.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.audiobook.DialogueRuleSegmenter
import com.mozhi.reader.ai.listen.ListenEngine
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.datastore.audiobookRevision
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.speech.DialogueCompanionMode
import com.mozhi.reader.core.speech.DialogueCompanionSettings
import com.mozhi.reader.core.speech.DialogueCompanionSettingsStore
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.feature.reader.engine.ChineseChapterPresenter
import com.mozhi.reader.feature.reader.engine.ReaderChapterSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reader-scoped ViewModel exposing adaptive dialogue companion settings, chapter units, and actions. */
@HiltViewModel
class DialogueCompanionViewModel @Inject constructor(
    private val settingsStore: DialogueCompanionSettingsStore,
    private val audiobookRepository: AudiobookRepository,
    private val readerSettingsRepository: ReaderSettingsRepository,
    private val chapterPresenter: ChineseChapterPresenter,
    mediaService: AiMediaGenerationService,
    ttsSettingsStore: TtsSettingsStore,
    theaterSettingsStore: TheaterSettingsStore,
    takeStore: SegmentVoiceTakeStore,
    systemTtsSpeaker: SystemTtsSpeaker,
    private val listenEngine: ListenEngine
) : ViewModel() {
    val settings: StateFlow<DialogueCompanionSettings> = settingsStore.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        DialogueCompanionSettings()
    )

    private val controller = DialogueCompanionController(
        scope = viewModelScope,
        speaker = AndroidDialogueCompanionSpeaker(
            scope = viewModelScope,
            mediaService = mediaService,
            ttsSettingsStore = ttsSettingsStore,
            theaterSettingsStore = theaterSettingsStore,
            audiobookRepository = audiobookRepository,
            takeStore = takeStore,
            systemTtsSpeaker = systemTtsSpeaker,
            listenEngine = listenEngine
        ),
        shouldYieldToListen = { listenEngine.isActive }
    )

    val snapshot: StateFlow<DialogueCompanionSnapshot> = controller.snapshot

    private var activeBookId: Long = -1L
    private val inFlightKeys = mutableSetOf<String>()
    private val chapterUnitsCache = LinkedHashMap<String, List<CompanionDialogueUnit>>()
    private val _chapterUnits = MutableStateFlow<Map<Int, List<CompanionDialogueUnit>>>(emptyMap())
    val chapterUnits: StateFlow<Map<Int, List<CompanionDialogueUnit>>> = _chapterUnits.asStateFlow()

    fun bindBook(bookId: Long) {
        if (activeBookId == bookId) return
        activeBookId = bookId
        inFlightKeys.clear()
        chapterUnitsCache.clear()
        _chapterUnits.value = emptyMap()
        controller.bindBook(bookId)
    }

    fun setActive(active: Boolean) = controller.setActive(active)

    fun setOnBeforeTapPlay(callback: () -> Unit) = controller.setOnBeforeTapPlay(callback)

    fun syncState(mode: DialogueCompanionMode, pageMode: PageMode, scrollLineFraction: Float) {
        controller.updateSettings(mode, pageMode, scrollLineFraction)
    }

    fun setMode(mode: DialogueCompanionMode) {
        viewModelScope.launch { settingsStore.setMode(mode) }
    }

    fun previewScrollLine(fraction: Float) {
        controller.updateScrollLinePosition(fraction)
    }

    fun persistScrollLine(fraction: Float) {
        controller.updateScrollLinePosition(fraction)
        viewModelScope.launch { settingsStore.setScrollLineFraction(fraction) }
    }

    fun ensureChapterUnits(
        bookId: Long,
        chapterIndex: Int,
        body: String,
        source: ReaderChapterSource? = null
    ) {
        if (bookId != activeBookId) return
        val cacheKey = "$bookId:$chapterIndex:${body.length}:${body.hashCode()}:${source?.mode?.name.orEmpty()}"
        val cached = chapterUnitsCache[cacheKey]
        if (cached != null) {
            if (_chapterUnits.value[chapterIndex] != cached) {
                _chapterUnits.value = (_chapterUnits.value + (chapterIndex to cached)).trimChapters(chapterIndex)
            }
            return
        }
        if (!inFlightKeys.add(cacheKey)) return
        viewModelScope.launch {
            try {
                val units = withContext(Dispatchers.Default) {
                    val rawSegments = runCatching { audiobookRepository.getSegments(bookId, chapterIndex) }
                        .getOrDefault(emptyList())
                    val validSegments = if (rawSegments.isNotEmpty() && source != null) {
                        val rules = runCatching { readerSettingsRepository.settings.first().textReplacementRules }
                            .getOrDefault(emptyList())
                        val expectedRev = audiobookRevision(source.body, rules)
                        if (rawSegments.all { it.revision == 0 || it.revision == expectedRev }) rawSegments
                        else emptyList()
                    } else rawSegments
                    val roles = if (validSegments.isNotEmpty()) {
                        runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
                    } else emptyList()
                    val rules = if (validSegments.isEmpty() || validSegments.any { it.roleId == null }) {
                        DialogueRuleSegmenter.segment(body)
                    } else emptyList()
                    val mapper: ((Int, Int) -> IntRange?)? = source
                        ?.takeIf { it.mode != ChineseConversionMode.OFF }
                        ?.let { src ->
                            { s, e ->
                                chapterPresenter.resolveDisplayedRange(src, s, e)
                                    ?.takeIf { it.end > it.start }
                                    ?.let { it.start until it.end }
                            }
                        }
                    DialogueCompanionPolicy.buildChapterDialogueUnits(
                        chapterIndex = chapterIndex,
                        body = body,
                        segments = validSegments,
                        roles = roles,
                        ruleSegments = rules,
                        rangeMapper = mapper
                    )
                }
                if (bookId != activeBookId) return@launch
                chapterUnitsCache[cacheKey] = units
                while (chapterUnitsCache.size > MAX_CACHED_CHAPTERS) {
                    val oldest = chapterUnitsCache.keys.firstOrNull() ?: break
                    chapterUnitsCache.remove(oldest)
                }
                _chapterUnits.value = (_chapterUnits.value + (chapterIndex to units)).trimChapters(chapterIndex)
            } finally {
                inFlightKeys.remove(cacheKey)
            }
        }
    }

    private fun Map<Int, List<CompanionDialogueUnit>>.trimChapters(anchorChapter: Int): Map<Int, List<CompanionDialogueUnit>> {
        if (size <= MAX_CACHED_CHAPTERS) return this
        return entries
            .sortedBy { kotlin.math.abs(it.key - anchorChapter) }
            .take(MAX_CACHED_CHAPTERS)
            .associate { it.key to it.value }
    }

    fun onPageEntered(pageKey: String, unitsOnPage: List<CompanionDialogueUnit>) =
        controller.onPageEntered(pageKey, unitsOnPage)

    fun onScrollEvaluated(visible: List<CompanionVisibleDialogue>, readingLineY: Float, atBottom: Boolean) =
        controller.onScrollEvaluated(visible, readingLineY, atBottom)

    fun onUnitTapped(unit: CompanionDialogueUnit, contextUnits: List<CompanionDialogueUnit>) =
        controller.onUnitTapped(unit, contextUnits)

    fun onChapterChanged() = controller.onChapterChanged()

    fun cancelAll() = controller.cancelAll()

    override fun onCleared() {
        controller.cancelAll()
        super.onCleared()
    }

    private companion object {
        const val MAX_CACHED_CHAPTERS = 8
    }
}
