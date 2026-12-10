package com.mozhi.reader.feature.reader

import android.media.MediaPlayer
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.R
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.SentenceSegmenter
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
    /** Non-null only for an image created from the current text selection, enabling re-roll. */
    val imageGeneration: SelectionImageGeneration? = null,
    /** A generated preview remains hidden until the reader explicitly keeps it. */
    val imageCandidate: IllustrationEntity? = null,
    /** 第一次触发命中付费风险时置位；用户再次点击同一生图动作即确认本次请求。 */
    val billingConfirmationRequired: Boolean = false,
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
    val roleId: Long? = null
)

/** 换音色面板的候选：系统音色与云端音色分开列，避免 id 空间混用。 */
data class TapVoiceCatalog(
    val system: List<SystemTtsVoiceInfo> = emptyList(),
    val ai: List<TtsVoiceEntity> = emptyList()
)

data class SelectionImageGeneration(
    val bookId: Long,
    val chapterIndex: Int,
    val charOffset: Int?,
    val textAnchorJson: String,
    val sourceText: String,
    val basePrompt: String,
    val billingConfirmed: Boolean = false,
    val effectiveSize: String? = null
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
    private val library: LibraryRepository
) : ViewModel() {
    private val mutableState = MutableStateFlow(SelectionMediaUiState())
    val uiState = mutableState.asStateFlow()
    private val eventChannel = Channel<SelectionMediaEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var operationJob: Job? = null
    /** 生图单独一条任务线，避免与点句朗读互相取消。 */
    private var imageJob: Job? = null
    private var player: MediaPlayer? = null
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
        speaker: String?
    ) {
        val spoken = text.trim().take(MAX_TTS_CHARS)
        if (spoken.isEmpty()) return
        operationJob?.cancel()
        stopAudio()
        operationJob = viewModelScope.launch { speakOne(bookId, chapterIndex, spoken, speaker) }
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
        player?.release()
        player = null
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
        player?.runCatching { stop() }
        player?.release()
        player = null
    }

    /** 返回 true 表示整句正常读完；false 表示引擎启动/合成失败。 */
    private suspend fun speakOne(
        bookId: Long,
        chapterIndex: Int,
        text: String,
        speaker: String?
    ): Boolean {
        val settings = ttsSettingsStore.current()
        val roles = runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
        val picked = TapSentenceVoiceResolver.resolve(speaker, roles, settings)
        val state = TapSpeakState(
            bookId = bookId,
            chapterIndex = chapterIndex,
            text = text,
            speaker = speaker,
            speakerLabel = picked.speakerName,
            voiceLabel = voiceLabel(picked.voiceId, picked.engine),
            engine = picked.engine,
            voiceId = picked.voiceId,
            roleId = picked.roleId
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
            engine = picked.engine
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
        engine: AudiobookEngine?
    ): Boolean {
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
            return ok
        }
        mutableState.value = mutableState.value.copy(
            status = UiText.of(R.string.reader_speak_status_synthesizing),
            isWorking = true
        )
        try {
            val speech = mediaService.synthesizeSpeech(
                bookId = bookId,
                text = text,
                voiceId = voiceId ?: settings.aiVoiceId.takeIf(String::isNotBlank),
                speed = speed ?: settings.aiSpeed.takeIf { it != 1f },
                volume = volume ?: settings.aiVolume.takeIf { it != 1f },
                pitch = pitch ?: settings.aiPitch.takeIf { it != 0 }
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
            }
            return played
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            mutableState.value = mutableState.value.copy(
                status = null,
                isWorking = false,
                isPlaying = false
            )
            eventChannel.send(SelectionMediaEvent.Message(
                error.userMessage(R.string.reader_speak_synthesis_failed)))
            return false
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
        player?.runCatching { stop() }
        player?.release()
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
        val selected = selection.trim().take(MAX_IMAGE_SOURCE_CHARS)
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
        val pending = mutableState.value.imageGeneration
        val confirming = mutableState.value.billingConfirmationRequired && pending != null &&
            pending.bookId == requested.bookId &&
            pending.chapterIndex == requested.chapterIndex &&
            pending.charOffset == requested.charOffset &&
            pending.textAnchorJson == requested.textAnchorJson &&
            pending.sourceText == requested.sourceText
        generateImage(
            if (confirming) requested.copy(billingConfirmed = true, effectiveSize = pending?.effectiveSize) else requested,
            prompt = fallbackPrompt,
            keepPreview = false
        )
    }

    /** Reuses the original selection/anchor while letting the user re-roll or revise the prompt. */
    fun rerollImage(prompt: String, improvement: String = "") {
        val generation = mutableState.value.imageGeneration ?: return
        val revised = buildString {
            append(prompt.trim().ifBlank { generation.basePrompt })
            improvement.trim().takeIf(String::isNotBlank)?.let {
                append("\n\n改进要求：").append(it)
            }
        }
        generateImage(generation.copy(basePrompt = revised, billingConfirmed = false, effectiveSize = null), revised, keepPreview = true)
    }

    private fun generateImage(
        generation: SelectionImageGeneration,
        prompt: String,
        keepPreview: Boolean
    ) {
        imageJob?.cancel()
        stopAudio()
        imageJob = viewModelScope.launch {
            val previousCandidate = mutableState.value.imageCandidate
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_image_preparing),
                isWorking = true,
                isImageWorking = true,
                imagePath = if (keepPreview) mutableState.value.imagePath else null,
                imagePrompt = if (keepPreview) mutableState.value.imagePrompt else null,
                imageGeneration = generation,
                billingConfirmationRequired = false
            )
            try {
                val billing = mediaService.billingDecision(generation.effectiveSize)
                if (billing.requiresManualConfirmation && !generation.billingConfirmed) {
                    val warning = UiText.of(R.string.image_billing_confirmation_required, billing.summary)
                    mutableState.value = mutableState.value.copy(
                        status = warning,
                        isWorking = false,
                        isImageWorking = false,
                        imageGeneration = generation.copy(effectiveSize = billing.effectiveSize),
                        billingConfirmationRequired = true
                    )
                    eventChannel.send(SelectionMediaEvent.Message(warning))
                    return@launch
                }
                mediaService.authorizeImageRequest(
                    requestedSize = generation.effectiveSize,
                    allowPaidRequest = generation.billingConfirmed,
                    automation = false
                )
                mutableState.value = mutableState.value.copy(status = UiText.of(R.string.reader_image_generating))
                val illustration = withTimeout(IMAGE_GENERATION_TIMEOUT_MS) {
                    mediaService.generateIllustration(
                        bookId = generation.bookId,
                        chapterIndex = generation.chapterIndex,
                        charOffset = generation.charOffset,
                        sourceText = generation.sourceText,
                        prompt = prompt,
                        personaId = null,
                        textAnchorJson = generation.textAnchorJson,
                        size = billing.effectiveSize,
                        allowPaidRequest = generation.billingConfirmed
                    )
                }
                if (previousCandidate != null && previousCandidate.imagePath != illustration.imagePath) {
                    mediaService.discardSelectionCandidate(previousCandidate.bookId, previousCandidate.imagePath)
                }
                mutableState.value = mutableState.value.copy(
                    status = null,
                    isWorking = false,
                    isImageWorking = false,
                    imagePath = illustration.imagePath,
                    imagePrompt = illustration.prompt,
                    imageCandidate = illustration,
                    imageGeneration = generation.copy(basePrompt = prompt, effectiveSize = billing.effectiveSize),
                    billingConfirmationRequired = false
                )
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                // 保留一条失败说明，弹层里不至于只剩一个空白框。
                mutableState.value = mutableState.value.copy(
                    status = UiText.of(R.string.reader_image_timeout), isWorking = false, isImageWorking = false,
                    billingConfirmationRequired = false)
                eventChannel.send(SelectionMediaEvent.Message(
                    UiText.of(R.string.reader_image_timeout)))
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                val message = error.userMessage(R.string.reader_image_generate_failed)
                mutableState.value = mutableState.value.copy(
                    status = message,
                    isWorking = false,
                    isImageWorking = false,
                    billingConfirmationRequired = false
                )
                eventChannel.send(SelectionMediaEvent.Message(message))
            }
        }
    }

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
        play(file)
    }

    fun showSavedImage(path: String, prompt: String? = null) {
        if (!File(path).isFile) {
            viewModelScope.launch { eventChannel.send(SelectionMediaEvent.Message(
                UiText.of(R.string.reader_image_missing))) }
            return
        }
        discardCurrentCandidate()
        mutableState.value = mutableState.value.copy(
            imagePath = path,
            imagePrompt = prompt,
            imageGeneration = null,
            imageCandidate = null,
            billingConfirmationRequired = false
        )
    }

    /** Promote the hidden preview into the illustration library and enable正文 embedding. */
    fun keepCurrentImage() {
        val candidate = mutableState.value.imageCandidate ?: return
        if (operationJob?.isActive == true) return
        operationJob = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_image_keeping),
                isWorking = true
            )
            try {
                val saved = mediaService.keepSelectionIllustration(candidate)
                mutableState.value = mutableState.value.copy(
                    status = null,
                    isWorking = false,
                    imagePath = saved.imagePath,
                    imagePrompt = saved.prompt,
                    imageGeneration = null,
                    imageCandidate = null
                )
                eventChannel.send(SelectionMediaEvent.Message(UiText.of(R.string.reader_image_kept)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val warning = error.userMessage(R.string.reader_image_keep_failed)
                mutableState.value = mutableState.value.copy(status = warning, isWorking = false)
                eventChannel.send(SelectionMediaEvent.Message(warning))
            } finally {
                operationJob = null
            }
        }
    }

    fun dismissImage() {
        discardCurrentCandidate()
        mutableState.value = mutableState.value.copy(
            imagePath = null,
            imagePrompt = null,
            imageGeneration = null,
            imageCandidate = null,
            billingConfirmationRequired = false
        )
    }

    private fun discardCurrentCandidate() {
        val candidate = mutableState.value.imageCandidate ?: return
        viewModelScope.launch {
            mediaService.discardSelectionCandidate(candidate.bookId, candidate.imagePath)
        }
    }

    /** 生图出口是否可用：只查配置，不发请求；舞台按钮据此给明确提示。 */
    suspend fun imageBackendReady(): Boolean = mediaService.illustrationBackendReady()

    fun cancelOperation() {
        if (imageJob?.isActive == true) {
            imageJob?.cancel()
            imageJob = null
            mutableState.value = mutableState.value.copy(
                status = null, isImageWorking = false, isWorking = false,
                billingConfirmationRequired = false)
            return
        }
        operationJob?.cancel()
        operationJob = null
        mutableState.value = mutableState.value.copy(status = null, isWorking = false)
    }

    private fun play(file: File) {
        val next = MediaPlayer()
        player = next
        var isPrepared = false
        next.setDataSource(file.absolutePath)
        next.setOnPreparedListener { prepared ->
            isPrepared = true
            prepared.start()
            mutableState.value = mutableState.value.copy(
                status = UiText.of(R.string.reader_speak_status_reading_selection),
                isWorking = false,
                isPlaying = true
            )
        }
        next.setOnCompletionListener {
            it.release()
            if (player === it) player = null
            mutableState.value = mutableState.value.copy(
                status = null,
                isPlaying = false
            )
        }
        next.setOnErrorListener { mediaPlayer, _, _ ->
            mediaPlayer.release()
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
        next.prepareAsync()
        viewModelScope.launch {
            delay(MEDIA_PLAYER_PREPARE_TIMEOUT_MS)
            if (!isPrepared && player === next) {
                next.runCatching { reset() }
                next.release()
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
            val next = MediaPlayer()
            player = next
            var preparedAlready = false
            var watchdog: Job? = null
            next.setDataSource(file.absolutePath)
            next.setOnPreparedListener { prepared ->
                preparedAlready = true
                watchdog?.cancel()
                prepared.start()
                mutableState.value = mutableState.value.copy(
                    status = UiText.of(R.string.reader_speak_status_reading),
                    isWorking = false,
                    isPlaying = true
                )
            }
            next.setOnCompletionListener {
                watchdog?.cancel()
                it.release()
                if (player === it) player = null
                if (continuation.isActive) continuation.resume(true)
            }
            next.setOnErrorListener { mediaPlayer, _, _ ->
                watchdog?.cancel()
                mediaPlayer.release()
                if (player === mediaPlayer) player = null
                if (continuation.isActive) continuation.resume(false)
                true
            }
            continuation.invokeOnCancellation {
                watchdog?.cancel()
                next.runCatching { stop() }
                next.release()
                if (player === next) player = null
            }
            watchdog = viewModelScope.launch {
                delay(MEDIA_PLAYER_PREPARE_TIMEOUT_MS)
                if (!preparedAlready && continuation.isActive) {
                    next.runCatching { reset() }
                    next.release()
                    if (player === next) player = null
                    continuation.resume(false)
                }
            }
            next.prepareAsync()
        }
    }

    override fun onCleared() {
        operationJob?.cancel()
        imageJob?.cancel()
        player?.release()
        player = null
    }

    private fun Throwable.userMessage(@StringRes fallback: Int): UiText = when (this) {
        is AiClientException, is IllegalArgumentException -> message?.let(UiText::raw) ?: UiText.of(fallback)
        else -> UiText.of(fallback, message ?: javaClass.simpleName)
    }

    private companion object {
        const val MAX_TTS_CHARS = 5_000
        const val MAX_IMAGE_SOURCE_CHARS = 2_000
        const val MAX_IMAGE_CONTEXT_CHARS = 1_200
        /** 规划 + 出图整体上限；超时后给出可重试提示，避免一直转圈。 */
        const val IMAGE_GENERATION_TIMEOUT_MS = 180_000L
        /** 云端音频偶尔会返回容器可识别但 MediaPlayer 无法准备的损坏文件。 */
        const val MEDIA_PLAYER_PREPARE_TIMEOUT_MS = 15_000L
    }
}
