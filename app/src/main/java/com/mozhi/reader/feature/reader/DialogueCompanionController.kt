package com.mozhi.reader.feature.reader

import android.media.AudioAttributes
import android.media.MediaPlayer
import com.mozhi.reader.ai.audiobook.PerformanceDirector
import com.mozhi.reader.ai.listen.ListenEngine
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs
import com.mozhi.reader.core.speech.DialogueCompanionMode
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TapSentenceVoiceResolver
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.VoiceAudioEffectBinder
import com.mozhi.reader.core.speech.withSystemVoiceId
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Abstraction for dialogue synthesis/playback so cancellation and queueing stay testable. */
internal interface DialogueCompanionSpeaker {
    suspend fun playUnit(
        bookId: Long,
        unit: CompanionDialogueUnit,
        shouldContinue: () -> Boolean,
        onPlaying: () -> Unit
    ): Boolean

    fun stopImmediate()
}

/**
 * Coordinates [DialogueCompanionPolicy] with debounced page auto-read, scroll reading-line
 * triggers, on-demand TTS synthesis, and strict cancellation on turn/mode/exit.
 */
internal class DialogueCompanionController(
    private val scope: CoroutineScope,
    private val speaker: DialogueCompanionSpeaker,
    private val policy: DialogueCompanionPolicy = DialogueCompanionPolicy(),
    private val shouldYieldToListen: () -> Boolean = { false },
    private var onBeforeTapPlay: () -> Unit = {}
) {
    private val _snapshot = MutableStateFlow(policy.snapshot())
    val snapshot: StateFlow<DialogueCompanionSnapshot> = _snapshot.asStateFlow()

    private var activeBookId: Long = -1L
    private var activeJob: Job? = null
    @Volatile private var active: Boolean = true

    fun setActive(enabled: Boolean) {
        if (active == enabled) return
        active = enabled
        if (!enabled) cancelAll()
    }

    fun setOnBeforeTapPlay(callback: () -> Unit) {
        onBeforeTapPlay = callback
    }

    fun bindBook(bookId: Long) {
        if (activeBookId == bookId) return
        activeBookId = bookId
        policy.resetChapterProgress()
        cancelExecution()
        publish()
    }

    fun updateSettings(
        mode: DialogueCompanionMode,
        pageMode: PageMode,
        scrollLineFraction: Float
    ) {
        val action = policy.onSettingsChanged(mode, pageMode, scrollLineFraction)
        if (action is DialogueCompanionAction.CancelAll) {
            cancelExecution()
        }
        publish()
    }

    fun updateScrollLinePosition(fraction: Float) {
        policy.onScrollLineMoved(fraction)
        publish()
    }

    fun onPageEntered(pageKey: String, unitsOnPage: List<CompanionDialogueUnit>) {
        if (!active) return
        if (shouldYieldToListen()) {
            if (_snapshot.value.playing || _snapshot.value.synthesizing || activeJob != null) cancelAll()
            return
        }
        dispatch(policy.onPageEntered(pageKey, unitsOnPage))
    }

    fun onScrollEvaluated(
        visible: List<CompanionVisibleDialogue>,
        readingLineY: Float,
        atBottom: Boolean
    ) {
        if (!active) return
        if (shouldYieldToListen()) {
            if (_snapshot.value.playing || _snapshot.value.synthesizing || activeJob != null) cancelAll()
            return
        }
        dispatch(policy.onScrollEvaluated(visible, readingLineY, atBottom))
    }

    fun onUnitTapped(unit: CompanionDialogueUnit, contextUnits: List<CompanionDialogueUnit>) {
        if (!active) return
        if (shouldYieldToListen()) {
            if (_snapshot.value.playing || _snapshot.value.synthesizing || activeJob != null) cancelAll()
            return
        }
        val action = policy.onUnitTapped(unit, contextUnits)
        if (action is DialogueCompanionAction.PlaySingle || action is DialogueCompanionAction.PlayQueueNow) {
            onBeforeTapPlay()
        }
        dispatch(action)
    }

    fun onChapterChanged() {
        cancelExecution()
        policy.resetChapterProgress()
        publish()
    }

    fun cancelAll() {
        policy.onCancelOrExit()
        cancelExecution()
        publish()
    }

    private fun dispatch(action: DialogueCompanionAction) {
        when (action) {
            DialogueCompanionAction.None -> Unit
            DialogueCompanionAction.CancelAll,
            is DialogueCompanionAction.StopCurrent -> {
                cancelExecution()
                publish()
            }
            is DialogueCompanionAction.SchedulePageAutoPlay -> {
                cancelExecution()
                publish()
                activeJob = scope.launch {
                    delay(action.debounceMs)
                    if (!policy.isGenerationCurrent(action.generation)) return@launch
                    runQueue(action.generation)
                }
            }
            is DialogueCompanionAction.PlayQueueNow -> {
                cancelExecution()
                publish()
                activeJob = scope.launch { runQueue(action.generation) }
            }
            is DialogueCompanionAction.PlaySingle -> {
                cancelExecution()
                publish()
                activeJob = scope.launch { runSingle(action.unit, action.generation) }
            }
        }
    }

    private suspend fun runSingle(unit: CompanionDialogueUnit, generation: Long) {
        if (!active || shouldYieldToListen()) {
            cancelAll()
            return
        }
        playOne(unit, generation)
        if (policy.isGenerationCurrent(generation)) {
            policy.onUnitFinished(unit.id, generation)
            publish()
        }
    }

    private suspend fun runQueue(generation: Long) {
        var next = policy.peekPendingQueue().firstOrNull()
        var consecutiveFailures = 0
        while (next != null && policy.isGenerationCurrent(generation)) {
            if (!active || shouldYieldToListen()) {
                cancelAll()
                return
            }
            val current = next
            val ok = playOne(current, generation)
            if (!policy.isGenerationCurrent(generation)) return
            consecutiveFailures = if (ok) 0 else consecutiveFailures + 1
            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                cancelAll()
                return
            }
            next = policy.onUnitFinished(current.id, generation)
            publish()
            if (!ok && next == null) break
        }
    }

    private companion object {
        const val MAX_CONSECUTIVE_FAILURES = 2
    }

    private suspend fun playOne(unit: CompanionDialogueUnit, generation: Long): Boolean {
        if (!policy.isGenerationCurrent(generation)) return false
        policy.onUnitStarted(unit.id, generation, isSynthesizing = true)
        publish()
        return try {
            speaker.playUnit(
                bookId = activeBookId,
                unit = unit,
                shouldContinue = { policy.isGenerationCurrent(generation) },
                onPlaying = {
                    if (policy.isGenerationCurrent(generation)) {
                        policy.onUnitStarted(unit.id, generation, isSynthesizing = false)
                        publish()
                    }
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
    }

    private fun cancelExecution() {
        activeJob?.cancel()
        activeJob = null
        speaker.stopImmediate()
    }

    private fun publish() {
        _snapshot.value = policy.snapshot()
    }
}

/** On-demand synthesis & playback backend reusing [TapSentenceVoiceResolver] and [AiMediaGenerationService]. */
internal class AndroidDialogueCompanionSpeaker(
    private val scope: CoroutineScope,
    private val mediaService: AiMediaGenerationService,
    private val ttsSettingsStore: TtsSettingsStore,
    private val theaterSettingsStore: TheaterSettingsStore,
    private val audiobookRepository: AudiobookRepository,
    private val takeStore: SegmentVoiceTakeStore,
    private val systemTtsSpeaker: SystemTtsSpeaker,
    private val listenEngine: ListenEngine
) : DialogueCompanionSpeaker {
    @Volatile private var player: MediaPlayer? = null
    private val voiceEffects = VoiceAudioEffectBinder()
    private val systemSpeechToken = AtomicLong(0L)
    @Volatile private var activeSystemToken: Long = 0L

    override suspend fun playUnit(
        bookId: Long,
        unit: CompanionDialogueUnit,
        shouldContinue: () -> Boolean,
        onPlaying: () -> Unit
    ): Boolean {
        if (!shouldContinue() || listenEngine.isActive) return false
        val theaterSettings = runCatching { theaterSettingsStore.current() }.getOrNull()
        if (theaterSettings != null) {
            ActiveNarrationStyle.current = theaterSettings.narrationStyle
            ActiveTheaterVoicePrefs.syncFrom(theaterSettings)
        }
        val prebuiltPath = unit.audioPath?.takeIf(String::isNotBlank)
        if (prebuiltPath != null) {
            val file = withContext(Dispatchers.IO) { File(prebuiltPath).takeIf(File::isFile) }
            if (file != null && shouldContinue() && !listenEngine.isActive) {
                return playFileAndWait(file, shouldContinue, onPlaying)
            }
        }
        val settings = ttsSettingsStore.current()
        val roles = runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
        val picked = TapSentenceVoiceResolver.resolve(unit.speaker, roles, settings)
        val useSystem = when (picked.engine) {
            AudiobookEngine.SYSTEM -> true
            AudiobookEngine.AI -> settings.engineMode == TtsEngineMode.SYSTEM
        }
        if (useSystem) {
            if (listenEngine.isActive) return false
            val token = systemSpeechToken.incrementAndGet()
            activeSystemToken = token
            return try {
                onPlaying()
                val sysSettings = if (picked.engine == AudiobookEngine.SYSTEM) {
                    settings.withSystemVoiceId(picked.voiceId.takeIf(String::isNotBlank))
                } else settings
                systemTtsSpeaker.speak(unit.text, sysSettings)
            } finally {
                if (activeSystemToken == token) activeSystemToken = 0L
            }
        }
        val takeKey = SegmentVoiceTakeStore.tapKey(bookId, unit.chapterIndex, unit.text)
        val savedTakes = runCatching { takeStore.getTakes(takeKey) }.getOrDefault(emptyList())
        val savedIdx = if (savedTakes.isEmpty()) -1
        else runCatching { takeStore.getSelectedIndex(takeKey) }.getOrDefault(savedTakes.lastIndex)
        val savedInstruction = savedTakes.getOrNull(savedIdx)?.instruction?.takeIf(String::isNotBlank)
            ?: unit.instruction?.takeIf(String::isNotBlank)
        val style = theaterSettings?.narrationStyle ?: ActiveNarrationStyle.current
        val speech = mediaService.synthesizeSpeech(
            bookId = bookId,
            text = unit.text,
            voiceId = picked.voiceId.takeIf(String::isNotBlank) ?: settings.aiVoiceId.takeIf(String::isNotBlank),
            speed = settings.aiSpeed.takeIf { it != 1f },
            volume = settings.aiVolume.takeIf { it != 1f },
            pitch = settings.aiPitch.takeIf { it != 0 },
            emotion = unit.emotion,
            instruction = PerformanceDirector.encodeWithStyle(savedInstruction, style),
            beforePaidRequest = { shouldContinue() && !listenEngine.isActive }
        )
        if (!shouldContinue() || listenEngine.isActive) return false
        return playFileAndWait(File(speech.path), shouldContinue, onPlaying)
    }

    override fun stopImmediate() {
        if (activeSystemToken != 0L) {
            activeSystemToken = 0L
            systemTtsSpeaker.stop()
        }
        voiceEffects.release()
        player?.let { mp ->
            player = null
            mp.runCatching { stop() }
            mp.runCatching { release() }
        }
    }

    private suspend fun playFileAndWait(
        file: File,
        shouldContinue: () -> Boolean,
        onPlaying: () -> Unit
    ): Boolean = suspendCancellableCoroutine { continuation ->
        if (!shouldContinue()) {
            continuation.resume(false)
            return@suspendCancellableCoroutine
        }
        val next = MediaPlayer()
        player = next
        next.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        var attachedSession = 0
        var prepared = false
        val released = AtomicBoolean(false)
        fun releaseOnce(stopFirst: Boolean = false) {
            if (!released.compareAndSet(false, true)) return
            voiceEffects.release(attachedSession)
            if (player === next) player = null
            if (stopFirst) next.runCatching { stop() }
            next.runCatching { release() }
        }
        val watchdog = scope.launch {
            delay(PREPARE_TIMEOUT_MS)
            if (!prepared && continuation.isActive) {
                releaseOnce()
                continuation.resume(false)
            }
        }
        next.setOnPreparedListener { mp ->
            prepared = true
            watchdog.cancel()
            if (player !== mp || !shouldContinue() || !continuation.isActive || released.get()) {
                releaseOnce()
                if (continuation.isActive) continuation.resume(false)
                return@setOnPreparedListener
            }
            attachedSession = mp.audioSessionId
            voiceEffects.attach(attachedSession)
            runCatching { mp.start() }.onSuccess {
                onPlaying()
            }.onFailure {
                releaseOnce()
                if (continuation.isActive) continuation.resume(false)
            }
        }
        next.setOnCompletionListener {
            watchdog.cancel()
            releaseOnce()
            if (continuation.isActive) continuation.resume(true)
        }
        next.setOnErrorListener { _, _, _ ->
            watchdog.cancel()
            releaseOnce()
            if (continuation.isActive) continuation.resume(false)
            true
        }
        continuation.invokeOnCancellation {
            watchdog.cancel()
            releaseOnce(stopFirst = true)
        }
        runCatching {
            next.setDataSource(file.absolutePath)
            next.prepareAsync()
        }.onFailure {
            watchdog.cancel()
            releaseOnce()
            if (continuation.isActive) continuation.resume(false)
        }
    }

    private companion object {
        const val PREPARE_TIMEOUT_MS = 15_000L
    }
}
