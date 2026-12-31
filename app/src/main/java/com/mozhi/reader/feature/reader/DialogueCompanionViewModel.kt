package com.mozhi.reader.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.audiobook.DialogueRuleSegmenter
import com.mozhi.reader.ai.listen.ListenEngine
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.speech.DialogueCompanionMode
import com.mozhi.reader.core.speech.DialogueCompanionSettings
import com.mozhi.reader.core.speech.DialogueCompanionSettingsStore
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.TtsSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reader-scoped ViewModel exposing adaptive dialogue companion settings, chapter units, and actions. */
@HiltViewModel
class DialogueCompanionViewModel @Inject constructor(
    private val settingsStore: DialogueCompanionSettingsStore,
    private val audiobookRepository: AudiobookRepository,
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

    private val chapterUnitsCache = mutableMapOf<String, List<CompanionDialogueUnit>>()
    private val _chapterUnits = MutableStateFlow<Map<Int, List<CompanionDialogueUnit>>>(emptyMap())
    val chapterUnits: StateFlow<Map<Int, List<CompanionDialogueUnit>>> = _chapterUnits.asStateFlow()

    fun bindBook(bookId: Long) {
        chapterUnitsCache.clear()
        _chapterUnits.value = emptyMap()
        controller.bindBook(bookId)
    }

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

    fun ensureChapterUnits(bookId: Long, chapterIndex: Int, body: String) {
        val cacheKey = "$bookId:$chapterIndex:${body.length}:${body.hashCode()}"
        val cached = chapterUnitsCache[cacheKey]
        if (cached != null) {
            if (_chapterUnits.value[chapterIndex] != cached) {
                _chapterUnits.value = _chapterUnits.value + (chapterIndex to cached)
            }
            return
        }
        viewModelScope.launch {
            val units = withContext(Dispatchers.Default) {
                val segments = runCatching { audiobookRepository.getSegments(bookId, chapterIndex) }
                    .getOrDefault(emptyList())
                val roles = runCatching { audiobookRepository.getRoles(bookId) }
                    .getOrDefault(emptyList())
                val rules = if (segments.isEmpty() || segments.any { it.roleId == null }) {
                    DialogueRuleSegmenter.segment(body)
                } else emptyList()
                DialogueCompanionPolicy.buildChapterDialogueUnits(chapterIndex, body, segments, roles, rules)
            }
            chapterUnitsCache[cacheKey] = units
            _chapterUnits.value = _chapterUnits.value + (chapterIndex to units)
        }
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
}
