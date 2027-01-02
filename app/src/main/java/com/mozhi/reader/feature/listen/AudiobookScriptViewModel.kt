package com.mozhi.reader.feature.listen

import com.mozhi.reader.R
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.mozhi.reader.ai.audiobook.PerformanceDirector
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.SegmentVoiceTake
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.TheaterSettingsStore
import kotlinx.coroutines.Job
import com.mozhi.reader.ui.bookIdOrNull
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.audiobook.AudiobookCostEstimate
import com.mozhi.reader.ai.audiobook.AudiobookCostEstimator
import com.mozhi.reader.ai.audiobook.AudiobookScriptAgent
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.database.entity.AudiobookChapterEntity
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.AudiobookSegmentEntity
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.withSystemVoiceId
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AudiobookScriptUiState(
    val book: BookEntity? = null,
    val chapter: ChapterEntity? = null,
    val body: String = "",
    val roles: List<AudiobookRoleEntity> = emptyList(),
    val segments: List<AudiobookSegmentEntity> = emptyList(),
    val chapterState: AudiobookChapterEntity? = null,
    val estimate: AudiobookCostEstimate = AudiobookCostEstimate(0, 0, 0, 0, 0.0),
    val isWorking: Boolean = false,
    val message: String? = null,
    val previewPath: String? = null,
    val tuneWorking: Boolean = false,
    val tuneProgressLabel: String? = null,
    val tuneTakes: List<SegmentVoiceTake> = emptyList(),
    val tuneAdoptedTakeIndex: Int = -1
)

sealed interface AudiobookScriptEvent {
    data object Confirmed : AudiobookScriptEvent
}

@HiltViewModel
class AudiobookScriptViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val audiobookRepository: AudiobookRepository,
    private val scriptAgent: AudiobookScriptAgent,
    private val systemTtsSpeaker: SystemTtsSpeaker,
    private val ttsSettingsStore: TtsSettingsStore,
    private val theaterSettingsStore: TheaterSettingsStore,
    private val mediaService: AiMediaGenerationService,
    private val takeStore: SegmentVoiceTakeStore
) : ViewModel() {
    val bookId = savedStateHandle.bookIdOrNull() ?: 0L
    val chapterIndex = savedStateHandle.get<String>("chapter")?.toIntOrNull() ?: 0
    private val body = MutableStateFlow("")
    private val working = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val previewPath = MutableStateFlow<String?>(null)
    private val tuneWorking = MutableStateFlow(false)
    private val tuneProgressLabel = MutableStateFlow<String?>(null)
    private val tuneTakes = MutableStateFlow<List<SegmentVoiceTake>>(emptyList())
    private val tuneAdoptedTakeIndex = MutableStateFlow(-1)
    private var tuneJob: Job? = null
    private val eventsChannel = Channel<AudiobookScriptEvent>(Channel.BUFFERED)
    val events = eventsChannel.receiveAsFlow()

    private data class Content(
        val book: BookEntity?,
        val chapters: List<ChapterEntity>,
        val roles: List<AudiobookRoleEntity>,
        val segments: List<AudiobookSegmentEntity>,
        val chapterStates: List<AudiobookChapterEntity>
    )

    private val content = combine(
        libraryRepository.observeBook(bookId),
        libraryRepository.observeChapters(bookId),
        audiobookRepository.observeRoles(bookId),
        audiobookRepository.observeSegments(bookId, chapterIndex),
        audiobookRepository.observeChapters(bookId)
    ) { book, chapters, roles, segments, chapterStates ->
        Content(book, chapters, roles, segments, chapterStates)
    }

    val uiState = combine(
        content,
        combine(
            combine(body, tuneWorking, tuneProgressLabel) { chapterBody, tBusy, tLabel ->
                Triple(chapterBody, tBusy, tLabel)
            },
            combine(tuneTakes, tuneAdoptedTakeIndex) { takes, idx -> takes to idx }
        ) { base, takesPair -> base to takesPair },
        combine(working, message, previewPath) { busy, notice, preview -> Triple(busy, notice, preview) }
    ) { content, tuneBundle, transient ->
        val tuneState = tuneBundle.first
        val (takes, adoptedIdx) = tuneBundle.second
        val chapterBody = tuneState.first
        val roleMap = content.roles.associateBy(AudiobookRoleEntity::id)
        val counts = content.segments.map { segment ->
            (segment.endCharOffset - segment.startCharOffset).coerceAtLeast(0)
        }
        val engines = content.segments.map { segment ->
            roleMap[segment.roleId]?.engine ?: AudiobookEngine.SYSTEM.name
        }
        AudiobookScriptUiState(
            book = content.book,
            chapter = content.chapters.firstOrNull { it.chapterIndex == chapterIndex },
            body = chapterBody,
            roles = content.roles,
            segments = content.segments,
            chapterState = content.chapterStates.firstOrNull { it.chapterIndex == chapterIndex },
            estimate = AudiobookCostEstimator.estimate(counts, engines, DEFAULT_PRICE_PER_10K),
            isWorking = transient.first,
            message = transient.second,
            previewPath = transient.third,
            tuneWorking = tuneState.second,
            tuneProgressLabel = tuneState.third,
            tuneTakes = takes,
            tuneAdoptedTakeIndex = adoptedIdx
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudiobookScriptUiState())

    init {
        viewModelScope.launch {
            val chapter = libraryRepository.getChapters(bookId)
                .firstOrNull { it.chapterIndex == chapterIndex } ?: return@launch
            body.value = libraryRepository.readChapterText(bookId, chapter)
            if (audiobookRepository.getSegments(bookId, chapterIndex).isEmpty()) generate(false)
        }
    }

    fun generate(useAi: Boolean) {
        if (working.value) return
        viewModelScope.launch {
            working.value = true
            message.value = if (useAi) "AI 正在精排本章…" else "正在按规则排剧本…"
            runCatching { scriptAgent.generate(bookId, chapterIndex, useAi) }
                .onSuccess { result ->
                    body.value = result.body
                    message.value = if (result.unresolvedDialogueCount > 0)
                        "有 "+result.unresolvedDialogueCount+" 段对白证据不足，暂用旁白，请校对说话人"
                    else if (result.usedAi) "AI 精排完成，请逐段确认" else "规则排版完成，请逐段确认"
                }
                .onFailure { message.value = it.message ?: "剧本生成失败" }
            working.value = false
        }
    }

    fun setRole(segment: AudiobookSegmentEntity, roleId: Long?) {
        viewModelScope.launch { audiobookRepository.updateSegment(segment.copy(roleId = roleId, audioPath = null, audioMillis = 0)) }
    }

    fun setEmotion(segment: AudiobookSegmentEntity, emotion: String) {
        viewModelScope.launch { audiobookRepository.updateSegment(segment.copy(emotion = emotion, audioPath = null, audioMillis = 0)) }
    }

    fun preview(segment: AudiobookSegmentEntity) {
        val current = uiState.value
        val role = current.roles.firstOrNull { it.id == segment.roleId } ?: return
        val text = current.body.substring(
            segment.startCharOffset.coerceIn(0, current.body.length),
            segment.endCharOffset.coerceIn(0, current.body.length)
        ).trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            working.value = true
            runCatching {
                val theater = theaterSettingsStore.current()
                val style = theater.narrationStyle
                ActiveNarrationStyle.current = style
                com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs.syncFrom(theater)
                if (role.engine == AudiobookEngine.SYSTEM.name) {
                    check(systemTtsSpeaker.speak(text, ttsSettingsStore.current().withSystemVoiceId(role.voiceId))) {
                        "本地音色不可用，请重新选择音色"
                    }
                    null
                } else mediaService.synthesizeSpeech(
                    bookId = bookId,
                    text = text,
                    voiceId = role.voiceId.takeIf(String::isNotBlank),
                    emotion = segment.emotion,
                    instruction = PerformanceDirector.encodeWithStyle(segment.instruction, style)
                ).path
            }.onSuccess { previewPath.value = it }
                .onFailure { if (it is CancellationException) throw it; message.value = it.message ?: "试听生成失败" }
            working.value = false
        }
    }

    /** Loads persisted voice take history for a segment when opening the tune sheet. */
    fun loadTakesForSegment(segment: AudiobookSegmentEntity) {
        viewModelScope.launch {
            val key = SegmentVoiceTakeStore.scriptKey(bookId, chapterIndex, segment.id)
            val existing = takeStore.getTakes(key)
            val selected = takeStore.getSelectedIndex(key)
            tuneTakes.value = existing
            tuneAdoptedTakeIndex.value = selected
        }
    }

    fun previewTake(take: SegmentVoiceTake) {
        if (take.audioPath.isNotBlank()) previewPath.value = take.audioPath
    }

    fun adoptTake(segment: AudiobookSegmentEntity, index: Int, take: SegmentVoiceTake) {
        viewModelScope.launch {
            val key = SegmentVoiceTakeStore.scriptKey(bookId, chapterIndex, segment.id)
            val chosen = takeStore.selectTake(key, index) ?: return@launch
            tuneAdoptedTakeIndex.value = index
            val preserved = preserveInlineEvents(segment.instruction, chosen.instruction.ifBlank { null })
            audiobookRepository.updateProducedSegment(
                segment.copy(
                    roleId = chosen.roleId ?: segment.roleId,
                    instruction = preserved,
                    audioPath = chosen.audioPath
                )
            )
            previewPath.value = chosen.audioPath
            message.value = context.getString(R.string.sw3_take_adopted, index + 1)
        }
    }

    /**
     * In-place single-line re-voice & preview with strict preservation of previous paid audio:
     * never clears existing `audioPath`/`audioMillis` before new cloud synthesis succeeds on disk.
     */
    fun revoiceSegment(segment: AudiobookSegmentEntity, roleId: Long?, rawInstruction: String) {
        cancelTune()
        val cleanInstruction = rawInstruction.trim().takeIf(String::isNotEmpty)
        val mergedInstruction = preserveInlineEvents(segment.instruction, cleanInstruction)
        val takeKey = SegmentVoiceTakeStore.scriptKey(bookId, chapterIndex, segment.id)
        tuneJob = viewModelScope.launch {
            tuneWorking.value = true
            tuneProgressLabel.value = context.getString(R.string.theater_tune_progress_saving)
            try {
                val role = uiState.value.roles.firstOrNull { it.id == roleId }
                if (role == null) {
                    // Explicit "skip line" clears audio and persists skipped role.
                    audiobookRepository.updateSegment(
                        segment.copy(
                            roleId = null,
                            instruction = mergedInstruction,
                            audioPath = null,
                            audioMillis = 0
                        )
                    )
                    message.value = context.getString(R.string.theater_tune_skipped_notice)
                    return@launch
                }
                val currentBody = uiState.value.body
                val text = currentBody.substring(
                    segment.startCharOffset.coerceIn(0, currentBody.length),
                    segment.endCharOffset.coerceIn(0, currentBody.length)
                ).trim()
                if (text.isEmpty()) return@launch
                val theater = theaterSettingsStore.current()
                val style = theater.narrationStyle
                ActiveNarrationStyle.current = style
                com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs.syncFrom(theater)
                if (role.engine == AudiobookEngine.SYSTEM.name) {
                    audiobookRepository.updateSegment(
                        segment.copy(roleId = roleId, instruction = mergedInstruction)
                    )
                    tuneProgressLabel.value = context.getString(R.string.theater_tune_progress_system)
                    systemTtsSpeaker.speak(text, ttsSettingsStore.current().withSystemVoiceId(role.voiceId))
                } else {
                    tuneProgressLabel.value = context.getString(R.string.theater_tune_progress_synthesizing)
                    val speech = mediaService.synthesizeSpeech(
                        bookId = bookId,
                        text = text,
                        voiceId = role.voiceId.takeIf(String::isNotBlank),
                        emotion = segment.emotion,
                        instruction = PerformanceDirector.encodeWithStyle(mergedInstruction, style)
                    )
                    val oldPath = segment.audioPath?.takeIf(String::isNotBlank)
                    val oldRoleName = uiState.value.roles.firstOrNull { it.id == segment.roleId }?.name.orEmpty()
                    val previousTake = oldPath?.let { path ->
                        SegmentVoiceTake(
                            id = "legacy_${path.hashCode()}",
                            audioPath = path,
                            speakerName = oldRoleName.ifBlank { role.name },
                            roleId = segment.roleId,
                            instruction = PerformanceDirector.stripStylePrefix(segment.instruction)
                        )
                    }
                    val newTake = SegmentVoiceTake(
                        id = "take_${System.currentTimeMillis()}",
                        audioPath = speech.path,
                        speakerName = role.name,
                        roleId = role.id,
                        instruction = cleanInstruction.orEmpty()
                    )
                    val updatedTakes = takeStore.seedAndRecord(takeKey, previousTake, newTake)
                    tuneTakes.value = updatedTakes
                    tuneAdoptedTakeIndex.value = updatedTakes.lastIndex
                    audiobookRepository.updateProducedSegment(
                        segment.copy(
                            roleId = roleId,
                            instruction = mergedInstruction,
                            audioPath = speech.path
                        )
                    )
                    tuneProgressLabel.value = context.getString(R.string.theater_tune_progress_playing)
                    previewPath.value = speech.path
                }
            } catch (cancelled: CancellationException) {
                message.value = context.getString(R.string.theater_tune_cancelled)
                throw cancelled
            } catch (error: Throwable) {
                message.value = context.getString(
                    R.string.theater_tune_failed,
                    error.message ?: error.javaClass.simpleName
                )
            } finally {
                tuneWorking.value = false
                tuneProgressLabel.value = null
            }
        }
    }

    fun cancelTune() {
        val active = tuneJob
        tuneJob = null
        active?.cancel()
        systemTtsSpeaker.stop()
        tuneWorking.value = false
        tuneProgressLabel.value = null
    }

    fun confirm(applyToNextChapters: Boolean) {
        if (working.value) return
        viewModelScope.launch {
            working.value = true
            runCatching {
                audiobookRepository.confirmScript(bookId, chapterIndex)
                if (applyToNextChapters) {
                    val chapters = libraryRepository.getChapters(bookId)
                        .filter { it.chapterIndex in (chapterIndex + 1)..(chapterIndex + 3) }
                    chapters.forEach { chapter ->
                        scriptAgent.generate(bookId, chapter.chapterIndex, useAi = false)
                        audiobookRepository.confirmScript(bookId, chapter.chapterIndex)
                    }
                }
            }.onSuccess { eventsChannel.send(AudiobookScriptEvent.Confirmed) }
                .onFailure { message.value = it.message ?: "确认剧本失败" }
            working.value = false
        }
    }

    fun consumePreview() { previewPath.value = null }
    fun clearMessage() { message.value = null }

    private fun preserveInlineEvents(existingInstruction: String?, editedInstruction: String?): String? {
        val editedEvents = com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec.decode(editedInstruction)
        val events = editedEvents.ifEmpty {
            com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec.decode(existingInstruction)
        }
        val cleanCue = PerformanceDirector.stripStylePrefix(editedInstruction).takeIf(String::isNotEmpty)
        return com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec.encode(cleanCue, events)
    }

    companion object {
        val EMOTIONS = listOf("中性", "开心", "悲伤", "愤怒", "恐惧", "厌恶", "惊讶")
        const val DEFAULT_PRICE_PER_10K = 0.10
    }
}
