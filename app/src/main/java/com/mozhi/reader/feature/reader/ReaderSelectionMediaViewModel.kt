package com.mozhi.reader.feature.reader

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.feature.illustration.GenerationProgress
import com.mozhi.reader.R
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.PronunciationOverride
import com.mozhi.reader.core.speech.SegmentVoiceTake
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.SentenceSegmenter
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.TapSentenceSession
import com.mozhi.reader.core.speech.TapSentenceResolver
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TapSentenceVoiceResolver
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsVoiceRepository
import com.mozhi.reader.core.speech.withSystemVoiceId
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

data class SelectionMediaUiState(
    val status: UiText? = null,
    val isWorking: Boolean = false,
    /** 生图任务独立于朗读：朗读换句不应让「生图」按钮停转或取消正在画的图。 */
    val isImageWorking: Boolean = false,
    val isPlaying: Boolean = false,
    val imagePath: String? = null,
    val imagePrompt: String? = null,
    val imageRevisionAdvice: String = "",
    /** Generation context for a selected or saved image, enabling revisions. */
    val imageGeneration: SelectionImageGeneration? = null,
    /** A generated preview remains hidden until the reader explicitly keeps it. */
    val imageCandidate: IllustrationEntity? = null,
    val supportsImageToImage: Boolean = false, val supportsRedrawStrength: Boolean = false,
    val imageProgress: GenerationProgress = GenerationProgress(),
    /** 点句朗读时的说话人与音色，仅用于浮条展示；普通选区朗读保持为空。 */
    val tapSpeak: TapSpeakState? = null,
    /** 连续朗读当前句；阅读页据此高亮并自动翻页。 */
    val activeHighlight: ReaderSpeakHighlight? = null,
    val readingPaused: Boolean = false,
    val hasReadingQueue: Boolean = false
)

/** 连续朗读当前句在章节正文中的位置。 */
data class ReaderSpeakHighlight(
    val bookId: Long,
    val chapterIndex: Int,
    val startCharOffset: Int,
    val endCharOffset: Int
)

/** 点句朗读的浮条上下文：谁在说、用的哪一档音色、能否改。 */
data class TapSpeakState(
    val bookId: Long,
    val chapterIndex: Int,
    val text: String,
    val speaker: String?,
    val speakerLabel: String,
    val voiceLabel: UiText,
    val engine: AudiobookEngine,
    val voiceId: String,
    /** 命中本书有声书角色时才可写回，否则只影响本次朗读。 */
    val roleId: Long? = null,
    /** 最近一次点句调教输入的表演提示，再次打开调教抽屉时回填。 */
    val instruction: String = "",
    /** 当前点句最近成功合成的多版本配音候选（最多 5 版）。 */
    val takes: List<SegmentVoiceTake> = emptyList(),
    val adoptedTakeIndex: Int = -1
)

/** 换音色面板的候选：系统音色与云端音色分开列，避免 id 空间混用。 */
data class TapVoiceCatalog(
    val system: List<SystemTtsVoiceInfo> = emptyList(),
    val ai: List<TtsVoiceEntity> = emptyList()
)

sealed interface SelectionMediaEvent {
    data class Message(val text: UiText) : SelectionMediaEvent
}

/** 选区 TTS 与生图：TTS 按「语音朗读」设置路由到系统引擎或云端模型，生图走分配的模型。 */
@HiltViewModel
class ReaderSelectionMediaViewModel @Inject constructor(
    private val mediaService: AiMediaGenerationService,
    private val ttsSettingsStore: TtsSettingsStore,
    private val systemTtsSpeaker: SystemTtsSpeaker,
    private val listenEngine: com.mozhi.reader.ai.listen.ListenEngine,
    private val audiobookRepository: AudiobookRepository,
    private val ttsVoiceRepository: TtsVoiceRepository,
    private val library: LibraryRepository,
    private val theaterSettingsStore: TheaterSettingsStore,
    private val takeStore: SegmentVoiceTakeStore
) : ViewModel() {
    private val mutableState = MutableStateFlow(SelectionMediaUiState())
    val uiState = mutableState.asStateFlow()
    private val eventChannel = Channel<SelectionMediaEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var operationJob: Job? = null
    /** 生图单独一条任务线，避免与点句朗读互相取消。 */
    private val images by lazy { ReaderImageGenerationController(mediaService, mutableState, viewModelScope, ::stopAudio) {
        eventChannel.send(SelectionMediaEvent.Message(it))
    } }
    private var player: MediaPlayer? = null
    private val voiceEffects = com.mozhi.reader.core.speech.VoiceAudioEffectBinder()
    /** 点句朗读的当前句，换音色后就地重播，不必让读者再点一次。 */
    private var lastTapSentence: TapSpeakState? = null

    /** 连续朗读队列：按章节切句，逐句解析说话人与音色；暂停时保留位置。 */
    private var readingQueue: ReadingQueue? = null
    private var queueIndex: Int = 0
    private var queueJob: Job? = null
    @Volatile private var queuePaused = false

    private data class ReadingQueue(
        val bookId: Long,
        val chapterIndex: Int,
        val spans: List<com.mozhi.reader.core.speech.SentenceSpan>,
        val body: String,
        val sentenceSession: TapSentenceSession
    )

    /** 只反映本 VM 自己发起的系统朗读；连续听书共用同一 Speaker，不应点亮此状态条。 */
    private var ownsSystemSpeech = false

    init {
        // 系统 TTS 的播放状态由 UtteranceProgressListener 汇报，转成统一的 UI 状态条
        viewModelScope.launch {
            systemTtsSpeaker.isSpeaking.collect { speaking ->
                val state = mutableState.value
                if (speaking && ownsSystemSpeech) {
                    mutableState.value = state.copy(
                        status = UiText.of(R.string.reader_speak_status_system),
                        isWorking = false,
                        isPlaying = true
                    )
                } else if (!speaking) {
                    ownsSystemSpeech = false
                    if (state.isPlaying && player == null) {
                        mutableState.value = state.copy(status = null, isPlaying = false)
                    }
                }
            }
        }
    }

    fun speak(
        bookId: Long,
        selection: String,
        voiceId: String? = null,
        speed: Float? = null,
        volume: Float? = null,
        pitch: Int? = null
    ) {
        val text = selection.trim().take(MAX_TTS_CHARS)
        if (text.isEmpty()) return
        operationJob?.cancel()
        stopAudio()
        mutableState.value = mutableState.value.copy(tapSpeak = null)
        operationJob = viewModelScope.launch {
            speakResolved(
                bookId = bookId,
                text = text,
                voiceId = voiceId,
                speed = speed,
                volume = volume,
                pitch = pitch,
                engine = null
            )
        }
    }

    /**
     * 阅读页点句：先按“这句话是谁说的”解析音色，再走与选区朗读相同的 TTS 通道。
     * 人物音色来自本书有声书角色；没有绑定就回落旁白，再回落听书默认音色。
     */
    fun speakSentence(
        bookId: Long,
        chapterIndex: Int,
        text: String,
        speaker: String?,
        characterKey: String? = null
    ) {
        val spoken = text.trim().take(MAX_TTS_CHARS)
        if (spoken.isEmpty()) return
        operationJob?.cancel()
        stopAudio()
        operationJob = viewModelScope.launch { speakOne(bookId, chapterIndex, spoken, speaker, characterKey) }
    }

    /**
     * 从当前句开始连续朗读本章，读到章末自动进入下一章。
     * 逐句复用底层 TTS 通道：系统引擎按句切换音色，云端引擎按句合成并缓存。
     */
    fun startReading(bookId: Long, chapterIndex: Int, charOffset: Int) {
        operationJob?.cancel()
        stopAudio()
        operationJob = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_speak_status_preparing), isWorking = true)
            val chapters = runCatching { library.getChapters(bookId) }.getOrDefault(emptyList())
            val chapter = chapters.getOrNull(chapterIndex) ?: run {
                finishQueue(UiText.of(R.string.reader_speak_chapter_missing))
                return@launch
            }
            val body = runCatching { library.readChapterText(bookId, chapter) }.getOrNull() ?: run {
                finishQueue(UiText.of(R.string.reader_speak_chapter_unreadable))
                return@launch
            }
            val spans = SentenceSegmenter.segment(body)
            if (spans.isEmpty()) {
                finishQueue(UiText.of(R.string.reader_speak_chapter_empty))
                return@launch
            }
            queueIndex = SentenceSegmenter.indexAt(spans, charOffset).coerceIn(0, spans.lastIndex)
            readingQueue = ReadingQueue(bookId, chapterIndex, spans, body, TapSentenceResolver.session(body))
            queuePaused = false
            launchQueue()
        }
    }

    private fun launchQueue() {
        queueJob?.cancel()
        voiceEffects.release(); player?.release(); player = null
        mutableState.value = mutableState.value.copy(
            readingPaused = false,
            hasReadingQueue = readingQueue != null
        )
        queueJob = viewModelScope.launch { runQueue() }
    }

    private suspend fun runQueue() {
        val startQueue = readingQueue ?: return
        var bookId = startQueue.bookId
        var chapterIndex = startQueue.chapterIndex
        var body = startQueue.body
        var spans = startQueue.spans
        var sentenceSession = startQueue.sentenceSession
        while (!queuePaused) {
            if (queueIndex >= spans.size) {
                val chapters = runCatching { library.getChapters(bookId) }.getOrDefault(emptyList())
                val next = chapters.getOrNull(chapterIndex + 1) ?: run {
                    finishQueue(UiText.of(R.string.reader_speak_book_finished))
                    return
                }
                val nextBody = runCatching { library.readChapterText(bookId, next) }.getOrNull() ?: run {
                    finishQueue(UiText.of(R.string.reader_speak_next_chapter_unreadable))
                    return
                }
                chapterIndex = next.chapterIndex
                body = nextBody
                spans = SentenceSegmenter.segment(body)
                sentenceSession = TapSentenceResolver.session(body)
                queueIndex = 0
                readingQueue = ReadingQueue(bookId, chapterIndex, spans, body, sentenceSession)
                if (spans.isEmpty()) continue
            }
            val span = spans[queueIndex]
            val text = SentenceSegmenter.speakableText(body, span.start, span.end)
            if (text.isBlank()) {
                queueIndex++
                continue
            }
            val tap = sentenceSession.resolve(span.start)
            val speaker = tap?.speaker
            mutableState.value = mutableState.value.copy(
                activeHighlight = ReaderSpeakHighlight(bookId, chapterIndex, span.start, span.end)
            )
            val ok = runCatching { speakOne(bookId, chapterIndex, text, speaker) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(false)
            if (queuePaused) return
            if (!ok) {
                // 单句失败不吞掉整章：提示后继续下一句，读者仍可正常阅读。
                eventChannel.send(SelectionMediaEvent.Message(
                    UiText.of(R.string.reader_speak_sentence_failed)))
            }
            queueIndex++
        }
    }

    private fun finishQueue(message: UiText?) {
        readingQueue = null
        queueIndex = 0
        lastTapSentence = null
        mutableState.value = mutableState.value.copy(
            status = null,
            isPlaying = false,
            isWorking = false,
            tapSpeak = null,
            activeHighlight = null,
            hasReadingQueue = false,
            readingPaused = false
        )
        if (message != null) viewModelScope.launch { eventChannel.send(SelectionMediaEvent.Message(message)) }
    }

    fun pauseReading() {
        if (readingQueue == null) return
        queuePaused = true
        queueJob?.cancel()
        queueJob = null
        stopPlaybackOnly()
        mutableState.value = mutableState.value.copy(
            status = UiText.of(R.string.reader_speak_status_paused),
            isPlaying = false,
            isWorking = false,
            readingPaused = true,
            hasReadingQueue = true
        )
    }

    fun resumeReading() {
        if (readingQueue == null) return
        queuePaused = false
        mutableState.value = mutableState.value.copy(
            status = UiText.of(R.string.reader_speak_status_resuming), readingPaused = false)
        launchQueue()
    }

    private fun stopPlaybackOnly() {
        ownsSystemSpeech = false
        systemTtsSpeaker.stop()
        voiceEffects.release(); player?.runCatching { stop() }; player?.release()
        player = null
    }

    /** 返回 true 表示整句正常读完；false 表示引擎启动/合成失败。 */
    private suspend fun speakOne(
        bookId: Long,
        chapterIndex: Int,
        text: String,
        speaker: String?,
        characterKey: String? = null
    ): Boolean {
        val settings = ttsSettingsStore.current()
        val roles = runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
        val picked = TapSentenceVoiceResolver.resolve(speaker, roles, settings, characterKey)
        val takeKey = SegmentVoiceTakeStore.tapKey(bookId, chapterIndex, text)
        val savedTakes = runCatching { takeStore.getTakes(takeKey) }.getOrDefault(emptyList())
        val savedIdx = if (savedTakes.isEmpty()) -1 else runCatching { takeStore.getSelectedIndex(takeKey) }.getOrDefault(savedTakes.lastIndex)
        val savedInstruction = savedTakes.getOrNull(savedIdx)?.instruction.orEmpty()
        val state = TapSpeakState(
            bookId = bookId,
            chapterIndex = chapterIndex,
            text = text,
            speaker = speaker,
            speakerLabel = picked.speakerName,
            voiceLabel = voiceLabel(picked.voiceId, picked.engine),
            engine = picked.engine,
            voiceId = picked.voiceId,
            roleId = picked.roleId,
            instruction = savedInstruction,
            takes = savedTakes,
            adoptedTakeIndex = savedIdx
        )
        lastTapSentence = state
        mutableState.value = mutableState.value.copy(tapSpeak = state)
        return speakResolved(
            bookId = bookId,
            text = text,
            voiceId = picked.voiceId.takeIf(String::isNotBlank),
            speed = null,
            volume = null,
            pitch = null,
            engine = picked.engine,
            instruction = savedInstruction.takeIf(String::isNotBlank)
        )
    }

    /** 浮条里换音色：写回本书角色，下次同一人物、下次做有声书都直接复用。 */
    fun changeTapVoice(voiceId: String, engine: AudiobookEngine) {
        val state = lastTapSentence ?: return
        operationJob?.cancel()
        stopAudio()
        operationJob = viewModelScope.launch {
            val updated = state.copy(
                engine = engine,
                voiceId = voiceId,
                voiceLabel = voiceLabel(voiceId, engine)
            )
            // 没有角色也要落库：否则下次点同一人物又是默认音色，“配置保存下来”就不成立。
            val roleId = runCatching {
                audiobookRepository.rememberTapVoice(
                    bookId = state.bookId,
                    speaker = state.speaker,
                    engine = engine,
                    voiceId = voiceId
                )
            }.getOrNull() ?: state.roleId
            val persisted = updated.copy(roleId = roleId)
            lastTapSentence = persisted
            mutableState.value = mutableState.value.copy(tapSpeak = persisted)
            speakResolved(
                bookId = persisted.bookId,
                text = persisted.text,
                voiceId = voiceId.takeIf(String::isNotBlank),
                speed = null,
                volume = null,
                pitch = null,
                engine = engine
            )
        }
    }

    /** 加载本书有声书角色列表，供点句三段式调教抽屉的说话人滚轮使用。 */
    suspend fun loadBookRoles(bookId: Long): List<com.mozhi.reader.core.database.entity.AudiobookRoleEntity> =
        runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())

    /** 原地调教当前点句：记住表演提示、同步写回匹配剧本句段，并在合成成功后追加配音候选版。 */
    fun revoiceTapSentence(roleId: Long?, instruction: String, pronunciationOverride: String = "") {
        val state = lastTapSentence ?: return
        operationJob?.cancel()
        stopAudio()
        val cleanInstruction = instruction.trim().takeIf(String::isNotEmpty)
        val ttsText = PronunciationOverride.apply(state.text, pronunciationOverride)
        val takeKey = SegmentVoiceTakeStore.tapKey(state.bookId, state.chapterIndex, state.text)
        operationJob = viewModelScope.launch {
            val roles = loadBookRoles(state.bookId)
            val role = roles.firstOrNull { it.id == roleId }
            val nextEngine = role?.let {
                if (it.engine == AudiobookEngine.SYSTEM.name) AudiobookEngine.SYSTEM else AudiobookEngine.AI
            } ?: state.engine
            val nextVoiceId = role?.voiceId ?: state.voiceId
            val nextSpeaker = role?.name ?: state.speakerLabel
            val updated = state.copy(
                speaker = nextSpeaker,
                speakerLabel = nextSpeaker,
                roleId = role?.id ?: state.roleId,
                engine = nextEngine,
                voiceId = nextVoiceId,
                voiceLabel = voiceLabel(nextVoiceId, nextEngine),
                instruction = cleanInstruction.orEmpty()
            )
            lastTapSentence = updated
            mutableState.value = mutableState.value.copy(tapSpeak = updated)
            syncTapTuneToScriptSegment(audiobookRepository, library, state.bookId, state.chapterIndex, state.text, updated.roleId, cleanInstruction, null)
            val synthesizedPath = speakResolvedWithPath(
                bookId = updated.bookId,
                text = ttsText,
                voiceId = nextVoiceId.takeIf(String::isNotBlank),
                speed = null,
                volume = null,
                pitch = null,
                engine = nextEngine,
                instruction = cleanInstruction
            )
            if (synthesizedPath != null) {
                val newTake = SegmentVoiceTake(
                    id = "tap_${System.currentTimeMillis()}",
                    audioPath = synthesizedPath,
                    speakerName = updated.speakerLabel,
                    roleId = updated.roleId,
                    instruction = cleanInstruction.orEmpty()
                )
                val updatedTakes = runCatching { takeStore.recordTake(takeKey, newTake, selectNew = true) }
                    .getOrDefault(updated.takes)
                val synced = updated.copy(takes = updatedTakes, adoptedTakeIndex = updatedTakes.lastIndex)
                lastTapSentence = synced
                mutableState.value = mutableState.value.copy(tapSpeak = synced)
                syncTapTuneToScriptSegment(audiobookRepository, library, state.bookId, state.chapterIndex, state.text, updated.roleId, cleanInstruction, synthesizedPath)
            }
        }
    }

    /** 预先装载某一拍/点句的角色与多版本候选，供舞台「调教」抽屉直接打开而不先触发合成。 */
    suspend fun prepareTapLine(bookId: Long, chapterIndex: Int, text: String, speaker: String?, characterKey: String? = null): TapSpeakState {
        val spoken = text.trim().take(MAX_TTS_CHARS)
        val settings = ttsSettingsStore.current()
        val roles = runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
        val picked = TapSentenceVoiceResolver.resolve(speaker, roles, settings, characterKey)
        val takeKey = SegmentVoiceTakeStore.tapKey(bookId, chapterIndex, spoken)
        val takes = runCatching { takeStore.getTakes(takeKey) }.getOrDefault(emptyList())
        val idx = if (takes.isEmpty()) -1 else runCatching { takeStore.getSelectedIndex(takeKey) }.getOrDefault(takes.lastIndex)
        val state = TapSpeakState(bookId, chapterIndex, spoken, speaker, picked.speakerName, voiceLabel(picked.voiceId, picked.engine),
            picked.engine, picked.voiceId, picked.roleId, takes.getOrNull(idx)?.instruction.orEmpty(), takes, idx)
        lastTapSentence = state
        mutableState.value = mutableState.value.copy(tapSpeak = state)
        return state
    }

    /** Silently pre-synthesizes an upcoming sentence into the shared speech cache (AI mode only). */
    fun prefetchSentence(bookId: Long, chapterIndex: Int, text: String, speaker: String?, characterKey: String? = null) {
        val spoken = text.trim().take(MAX_TTS_CHARS).ifEmpty { return }
        viewModelScope.launch {
            prefetchTapLineToCache(bookId, chapterIndex, spoken, speaker, characterKey,
                ttsSettingsStore, audiobookRepository, takeStore, theaterSettingsStore, mediaService)
        }
    }

    /** Toggles in-reader continuous reading starting from the current tap sentence. */
    fun toggleContinuousRead() {
        val state = mutableState.value
        if (state.hasReadingQueue) { if (state.readingPaused) resumeReading() else pauseReading(); return }
        val tap = state.tapSpeak ?: lastTapSentence ?: return
        viewModelScope.launch {
            resolveTapLineOffset(library, tap.bookId, tap.chapterIndex, tap.text)
                ?.let { startReading(tap.bookId, tap.chapterIndex, it) }
        }
    }

    /** 刷新当前点句/舞台句的配音候选列表（不触发合成）。 */
    suspend fun refreshTapTakes(): TapSpeakState? {
        val state = lastTapSentence ?: return null
        val key = SegmentVoiceTakeStore.tapKey(state.bookId, state.chapterIndex, state.text)
        val takes = runCatching { takeStore.getTakes(key) }.getOrDefault(emptyList())
        val idx = if (takes.isEmpty()) -1 else runCatching { takeStore.getSelectedIndex(key) }.getOrDefault(takes.lastIndex)
        val refreshed = state.copy(takes = takes, adoptedTakeIndex = idx)
        lastTapSentence = refreshed
        mutableState.value = mutableState.value.copy(tapSpeak = refreshed)
        return refreshed
    }

    /** 切换并采用当前点句的某一历史配音版本（零云端费用）。 */
    fun adoptTapTake(index: Int, take: SegmentVoiceTake) {
        val state = lastTapSentence ?: return
        val key = SegmentVoiceTakeStore.tapKey(state.bookId, state.chapterIndex, state.text)
        viewModelScope.launch {
            val chosen = runCatching { takeStore.selectTake(key, index) }.getOrNull() ?: return@launch
            val updated = state.copy(
                speaker = chosen.speakerName,
                speakerLabel = chosen.speakerName,
                roleId = chosen.roleId ?: state.roleId,
                instruction = chosen.instruction,
                adoptedTakeIndex = index
            )
            lastTapSentence = updated
            mutableState.value = mutableState.value.copy(tapSpeak = updated)
            syncTapTuneToScriptSegment(audiobookRepository, library, state.bookId, state.chapterIndex, state.text, updated.roleId, chosen.instruction.ifBlank { null }, chosen.audioPath)
            playCachedSpeech(chosen.audioPath)
        }
    }

    /** 打开换音色面板前按当前引擎拉取候选；系统音色要现场查询引擎，可能稍慢。 */
    suspend fun loadTapVoiceCatalog(): TapVoiceCatalog {
        val settings = ttsSettingsStore.current()
        // 不同服务商的音色 ID 不通用，只列当前服务商的条目（历史条目 providerHint 可能为空）。
        val ai = runCatching { ttsVoiceRepository.getVoices() }.getOrDefault(emptyList())
            .filter { it.providerHint.isBlank() || it.providerHint == settings.aiProvider.name }
        val system = runCatching { systemTtsSpeaker.voices(settings.systemEnginePackage) }
            .getOrDefault(emptyList())
        return TapVoiceCatalog(system = system, ai = ai)
    }

    private suspend fun speakResolved(
        bookId: Long,
        text: String,
        voiceId: String?,
        speed: Float?,
        volume: Float?,
        pitch: Int?,
        engine: AudiobookEngine?,
        instruction: String? = null
    ): Boolean = speakResolvedWithPath(bookId, text, voiceId, speed, volume, pitch, engine, instruction) != null ||
        mutableState.value.isPlaying

    private suspend fun speakResolvedWithPath(
        bookId: Long,
        text: String,
        voiceId: String?,
        speed: Float?,
        volume: Float?,
        pitch: Int?,
        engine: AudiobookEngine?,
        instruction: String? = null
    ): String? {
        val settings = ttsSettingsStore.current()
        // 角色可能按 AI 建过音色，但本机没配云端时仍要能用系统 TTS 读出来。
        val useSystem = when (engine) {
            AudiobookEngine.SYSTEM -> true
            // AI 音色只在用户确实把朗读引擎切成 AI 时才走云端，否则用系统 TTS 兜底。
            AudiobookEngine.AI -> settings.engineMode == TtsEngineMode.SYSTEM
            null -> settings.engineMode == TtsEngineMode.SYSTEM
        }
        if (useSystem) {
            // 系统引擎是共享队列：选区朗读会 QUEUE_FLUSH 掉听书批次，先停掉听书会话。
            if (listenEngine.isActive) listenEngine.stop()
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_speak_status_system_starting),
                isWorking = true
            )
            ownsSystemSpeech = true
            val systemSettings = if (engine == AudiobookEngine.SYSTEM) {
                settings.withSystemVoiceId(voiceId)
            } else {
                settings
            }
            val ok = systemTtsSpeaker.speak(text, systemSettings)
            if (!ok) {
                ownsSystemSpeech = false
                mutableState.value = mutableState.value.copy(
                    status = null,
                    isWorking = false,
                    isPlaying = false
                )
                eventChannel.send(
                    SelectionMediaEvent.Message(UiText.of(R.string.reader_speak_system_start_failed))
                )
            }
            return null
        }
        mutableState.value = mutableState.value.copy(
            status = UiText.of(R.string.reader_speak_status_synthesizing),
            isWorking = true
        )
        try {
            // Cold-start tap-to-speak must read persisted Natural/Theater style before encoding.
            val narrationStyle = theaterSettingsStore.current().also { ActiveNarrationStyle.current = it.narrationStyle; com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs.syncFrom(it) }.narrationStyle
            val speech = mediaService.synthesizeSpeech(
                bookId = bookId,
                text = text,
                voiceId = voiceId ?: settings.aiVoiceId.takeIf(String::isNotBlank),
                speed = speed ?: settings.aiSpeed.takeIf { it != 1f },
                volume = volume ?: settings.aiVolume.takeIf { it != 1f },
                pitch = pitch ?: settings.aiPitch.takeIf { it != 0 },
                instruction = com.mozhi.reader.ai.audiobook.PerformanceDirector.encodeWithStyle(
                    instruction,
                    narrationStyle
                )
            )
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_speak_status_loading),
                isWorking = true
            )
            val played = playAndWait(File(speech.path))
            if (!played) {
                mutableState.value = mutableState.value.copy(
                    status = null,
                    isWorking = false,
                    isPlaying = false
                )
                eventChannel.send(SelectionMediaEvent.Message(
                    UiText.of(R.string.reader_speak_audio_unplayable)))
                return null
            }
            return speech.path
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            mutableState.value = mutableState.value.copy(
                status = null,
                isWorking = false,
                isPlaying = false
            )
            eventChannel.send(SelectionMediaEvent.Message(
                error.userMessage(R.string.reader_speak_synthesis_failed)))
            return null
        }
    }

    private suspend fun voiceLabel(voiceId: String, engine: AudiobookEngine): UiText {
        if (voiceId.isBlank()) return UiText.of(R.string.reader_speak_default_voice)
        return if (engine == AudiobookEngine.SYSTEM) {
            SystemTtsVoiceInfo.decode(voiceId)?.second?.let(UiText::raw)
                ?: UiText.of(R.string.reader_speak_system_voice)
        } else {
            runCatching { ttsVoiceRepository.getVoices().firstOrNull { it.voiceId == voiceId }?.displayName }
                .getOrNull()?.let(UiText::raw) ?: UiText.raw(voiceId)
        }
    }

    fun stopAudio() {
        // 结束朗读会清空队列；暂停标志必须一起复位，否则紧接着的单句朗读会在
        // playAndWait 里把「已暂停」误当成连续朗读的暂停，合成完却永远不播放。
        queuePaused = false
        queueJob?.cancel()
        queueJob = null
        readingQueue = null
        queueIndex = 0
        if (ownsSystemSpeech) {
            ownsSystemSpeech = false
            systemTtsSpeaker.stop()
        }
        voiceEffects.release(); player?.runCatching { stop() }; player?.release()
        player = null
        lastTapSentence = null
        mutableState.value = mutableState.value.copy(
            status = null,
            isWorking = false,
            isPlaying = false,
            tapSpeak = null,
            activeHighlight = null,
            hasReadingQueue = false,
            readingPaused = false
        )
    }

    fun generateImage(
        bookId: Long,
        bookTitle: String,
        chapterTitle: String,
        chapterIndex: Int,
        charOffset: Int?,
        textAnchorJson: String,
        selection: String,
        contextText: String
    ) {
        // Keep the complete selection as the source of truth. Planner-side budgeting is
        // responsible for an explicit, reported window; the reader must not silently drop
        // the ending before the user ever reaches the image workflow.
        val selected = selection.trim()
        if (selected.isEmpty()) return
        val nearby = contextText.trim().take(MAX_IMAGE_CONTEXT_CHARS)
        val fallbackPrompt = buildString {
            append("小说插画，忠实表现以下选段；无文字、无水印。")
            if (bookTitle.isNotBlank()) append("书名《").append(bookTitle).append("》。")
            if (chapterTitle.isNotBlank()) append("章节：").append(chapterTitle).append("。")
            append("画面内容：").append(selected)
            if (nearby.isNotBlank()) append("。附近语境：").append(nearby)
        }
        val requested = SelectionImageGeneration(
                bookId = bookId,
                chapterIndex = chapterIndex,
                charOffset = charOffset,
                textAnchorJson = textAnchorJson,
                sourceText = selection,
                basePrompt = fallbackPrompt
            )
        images.generate(requested, fallbackPrompt)
    }

    suspend fun previewImagePrompt(prompt: String, advice: String) = mediaService.revisePrompt(prompt, advice, mutableState.value.imageGeneration?.frozenRecipe?.style)
    fun rerollImage(prompt: String, improvement: String = "", imageToImage: Boolean = false, strength: Float? = null) =
        images.reroll(prompt, improvement, imageToImage, strength)

    fun retryImage() = images.retry()
    fun regenerateImage() = images.regenerate()

    fun playCachedSpeech(path: String) {
        val file = File(path)
        if (!file.isFile) {
            viewModelScope.launch { eventChannel.send(SelectionMediaEvent.Message(
                UiText.of(R.string.reader_speak_cache_missing))) }
            return
        }
        stopAudio()
        mutableState.value = mutableState.value.copy(
            status = UiText.of(R.string.reader_speak_status_loading), isWorking = true)
        operationJob = viewModelScope.launch { runCatching { theaterSettingsStore.current() }; play(file) }
    }

    fun showSavedImage(image: IllustrationEntity) = images.showSaved(image)

    /** Promote the hidden preview into the illustration library and enable reader embedding. */
    fun keepCurrentImage() = images.keep()

    fun dismissImage() = images.dismiss()

    /** 生图出口是否可用：只查配置，不发请求；舞台按钮据此给明确提示。 */
    suspend fun imageBackendReady(): Boolean = mediaService.illustrationBackendReady()

    fun cancelOperation() {
        if (images.cancel()) return
        operationJob?.cancel()
        operationJob = null
        mutableState.value = mutableState.value.copy(status = null, isWorking = false)
    }

    private fun play(file: File) {
        val next = MediaPlayer().apply { setAudioAttributes(speechAudioAttributes()) }
        player = next
        var attachedSession = 0
        var isPrepared = false
        next.setOnPreparedListener { prepared ->
            if (player !== prepared) { prepared.runCatching { release() }; return@setOnPreparedListener }
            isPrepared = true; attachedSession = prepared.audioSessionId; voiceEffects.attach(attachedSession); prepared.start()
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_speak_status_reading_selection),
                isWorking = false,
                isPlaying = true
            )
        }
        next.setOnCompletionListener {
            voiceEffects.release(attachedSession); it.release()
            if (player === it) player = null
            mutableState.value = mutableState.value.copy(
                status = null,
                isPlaying = false
            )
        }
        next.setOnErrorListener { mediaPlayer, _, _ ->
            voiceEffects.release(attachedSession); mediaPlayer.release()
            if (player === mediaPlayer) player = null
            mutableState.value = mutableState.value.copy(
                status = null,
                isWorking = false,
                isPlaying = false
            )
            viewModelScope.launch {
                eventChannel.send(SelectionMediaEvent.Message(
                    UiText.of(R.string.reader_speak_audio_unplayable)))
            }
            true
        }
        runCatching { next.setDataSource(file.absolutePath); next.prepareAsync() }.onFailure {
            voiceEffects.release(attachedSession); if (player === next) player = null; next.runCatching { release() }
            mutableState.value = mutableState.value.copy(status = null, isWorking = false, isPlaying = false)
            viewModelScope.launch { eventChannel.send(SelectionMediaEvent.Message(UiText.of(R.string.reader_speak_audio_unplayable))) }; return
        }
        viewModelScope.launch {
            delay(MEDIA_PLAYER_PREPARE_TIMEOUT_MS)
            if (!isPrepared && player === next) {
                voiceEffects.release(attachedSession); next.runCatching { reset() }; next.release()
                player = null
                mutableState.value = mutableState.value.copy(
                    status = null,
                    isWorking = false,
                    isPlaying = false
                )
                eventChannel.send(SelectionMediaEvent.Message(
                    UiText.of(R.string.reader_speak_audio_unplayable)))
            }
        }
    }

    /** 连续朗读需要等这一句真正播完再切下一句，避免系统引擎队列被反复 FLUSH。 */
    private suspend fun playAndWait(file: File): Boolean {
        if (queuePaused) return false
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val next = MediaPlayer().apply { setAudioAttributes(speechAudioAttributes()) }
            player = next
            var attachedSession = 0
            var preparedAlready = false
            var watchdog: Job? = null
            next.setOnPreparedListener { prepared ->
                if (player !== prepared || !continuation.isActive) { prepared.runCatching { release() }; return@setOnPreparedListener }
                preparedAlready = true; watchdog?.cancel(); attachedSession = prepared.audioSessionId; voiceEffects.attach(attachedSession); prepared.start()
                mutableState.value = mutableState.value.copy(
                    status = UiText.of(R.string.reader_speak_status_reading),
                    isWorking = false,
                    isPlaying = true
                )
            }
            next.setOnCompletionListener {
                watchdog?.cancel(); voiceEffects.release(attachedSession); it.release()
                if (player === it) player = null
                if (continuation.isActive) continuation.resume(true)
            }
            next.setOnErrorListener { mediaPlayer, _, _ ->
                watchdog?.cancel(); voiceEffects.release(attachedSession); mediaPlayer.release()
                if (player === mediaPlayer) player = null
                if (continuation.isActive) continuation.resume(false)
                true
            }
            continuation.invokeOnCancellation {
                watchdog?.cancel(); voiceEffects.release(attachedSession); next.runCatching { stop() }; next.release()
                if (player === next) player = null
            }
            watchdog = viewModelScope.launch {
                delay(MEDIA_PLAYER_PREPARE_TIMEOUT_MS)
                if (!preparedAlready && continuation.isActive) {
                    voiceEffects.release(attachedSession); next.runCatching { reset() }; next.release()
                    if (player === next) player = null
                    continuation.resume(false)
                }
            }
            runCatching { next.setDataSource(file.absolutePath); next.prepareAsync() }.onFailure {
                watchdog?.cancel(); voiceEffects.release(attachedSession); if (player === next) player = null; next.runCatching { release() }
                if (continuation.isActive) continuation.resume(false)
            }
        }
    }

    private fun speechAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    override fun onCleared() {
        operationJob?.cancel()
        images.close()
        voiceEffects.release(); player?.release()
        player = null
    }

    private fun Throwable.userMessage(@StringRes fallback: Int): UiText = when (this) {
        is AiClientException, is IllegalArgumentException -> message?.let(UiText::raw) ?: UiText.of(fallback)
        else -> UiText.of(fallback, message ?: javaClass.simpleName)
    }

    private companion object {
        const val MAX_TTS_CHARS = 5_000
        const val MAX_IMAGE_CONTEXT_CHARS = 1_200
        /** 云端音频偶尔会返回容器可识别但 MediaPlayer 无法准备的损坏文件。 */
        const val MEDIA_PLAYER_PREPARE_TIMEOUT_MS = 15_000L
    }
}
