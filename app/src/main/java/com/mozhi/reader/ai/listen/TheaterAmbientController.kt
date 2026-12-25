package com.mozhi.reader.ai.listen

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import com.mozhi.reader.core.di.ApplicationScope
import com.mozhi.reader.core.speech.AmbientAudioCoordinator
import com.mozhi.reader.core.speech.AmbientOwner
import com.mozhi.reader.core.speech.AmbientSource
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.stage.sound.StageSynth
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zero-cloud-cost local ambient bed controller.
 * - Uses existing on-device [StageSynth] for 6 gentle looping beds (rain, wind, fireplace, cafe, study, soft tone).
 * - Uses looping [MediaPlayer] for user-imported device audio files.
 * - Smoothly cross-fades on chapter scene changes and ducks automatically while voice speaks.
 * - Never triggers one-shot event SFX (thunder, knocks, footsteps, etc.).
 */
@Singleton
class TheaterAmbientController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: TheaterSettingsStore,
    @ApplicationScope private val appScope: CoroutineScope
) {
    private val mutableActiveScene = MutableStateFlow(TheaterAmbientScene.OFF)
    val activeScene: StateFlow<TheaterAmbientScene> = mutableActiveScene.asStateFlow()

    private data class SourcePlayback(val active: Boolean = false, val speaking: Boolean = false, val paused: Boolean = false)

    @Volatile private var currentSettings = TheaterSettings()
    @Volatile private var chapterSuggestedScene: TheaterAmbientScene? = null
    @Volatile private var speechSpeaking = false
    @Volatile private var playbackPaused = false
    @Volatile private var listeningActive = false
    @Volatile private var yieldedToStage = false
    @Volatile private var targetGain = 0f
    @Volatile private var renderedScene = TheaterAmbientScene.OFF
    /** Tracks the audio path actually loaded in [customPlayer], never overwritten by settings flow. */
    @Volatile private var playingCustomPath = ""
    private val sourceStates = java.util.concurrent.ConcurrentHashMap<AmbientSource, SourcePlayback>()

    private val running = AtomicBoolean(false)
    private val synthGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var synthThread: Thread? = null
    @Volatile private var pendingSynthScene: TheaterAmbientScene? = null
    private var customPlayer: MediaPlayer? = null
    private var customFadeJob: Job? = null
    private var currentCustomVolume = 0f

    init {
        AmbientAudioCoordinator.registerTheater {
            yieldedToStage = true
            recomputeOutput()
        }
        appScope.launch {
            settingsStore.settings.collect { next ->
                currentSettings = next
                recomputeOutput()
            }
        }
    }

    /** Called by [ListenEngine] when listen session starts, pauses, loses focus, speaks, or stops. */
    fun updatePlaybackContext(active: Boolean, speaking: Boolean, paused: Boolean = false) {
        updateSourceContext(AmbientSource.LISTEN, active, speaking, paused)
    }

    /** Unified context entry shared by Listen, Reader, and Visual Novel (never overlaps Stage). */
    fun updateSourceContext(source: AmbientSource, active: Boolean, speaking: Boolean, paused: Boolean = false) {
        if (active) {
            yieldedToStage = false
            sourceStates[source] = SourcePlayback(active = true, speaking = speaking, paused = paused)
        } else {
            sourceStates.remove(source)
        }
        val activeEntries = sourceStates.values.filter { it.active }
        listeningActive = activeEntries.isNotEmpty()
        playbackPaused = activeEntries.isNotEmpty() && activeEntries.all { it.paused }
        speechSpeaking = activeEntries.any { it.speaking && !it.paused }
        if (!listeningActive) {
            chapterSuggestedScene = null
            AmbientAudioCoordinator.release(AmbientOwner.THEATER)
        } else if (!playbackPaused && currentSettings.ambientScene != TheaterAmbientScene.OFF) {
            AmbientAudioCoordinator.acquire(AmbientOwner.THEATER)
        }
        recomputeOutput()
    }

    /** Called when moving to a new chapter so auto-switch can gently cross-fade. */
    fun onChapterEntered(chapterTitle: String, chapterOpening: String) {
        chapterSuggestedScene = TheaterAmbientSceneMatcher.match(chapterTitle, chapterOpening)
        recomputeOutput()
    }

    /** Imports a user-selected local audio file into app-private storage for reliable looping. */
    suspend fun importLocalAudio(uri: Uri): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "theater_ambient").apply { mkdirs() }
        val displayName = resolveDisplayName(uri) ?: "ambient-track"
        val ext = displayName.substringAfterLast('.', "").lowercase()
            .takeIf { it in SUPPORTED_EXTS } ?: "mp3"
        val target = File(dir, "custom_${System.currentTimeMillis()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Cannot read selected audio file")
        require(target.length() in 1..MAX_IMPORT_BYTES) { "Audio file is empty or exceeds 50 MB" }
        // Keep only the latest imported track to avoid ballooning storage.
        dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
        settingsStore.setCustomAmbientAudio(target.absolutePath, displayName)
        displayName
    }

    fun release() {
        sourceStates.clear()
        listeningActive = false
        playbackPaused = false
        speechSpeaking = false
        chapterSuggestedScene = null
        AmbientAudioCoordinator.release(AmbientOwner.THEATER)
        stopSynth()
        stopCustomPlayer(immediate = true)
        mutableActiveScene.value = TheaterAmbientScene.OFF
    }

    private fun resolveEffectiveScene(): TheaterAmbientScene {
        val settings = currentSettings
        if (yieldedToStage || !listeningActive || playbackPaused || settings.ambientScene == TheaterAmbientScene.OFF) {
            return TheaterAmbientScene.OFF
        }
        if (settings.ambientScene == TheaterAmbientScene.LOCAL_CUSTOM) {
            val valid = settings.ambientCustomAudioPath.isNotBlank() &&
                File(settings.ambientCustomAudioPath).isFile
            return if (valid) TheaterAmbientScene.LOCAL_CUSTOM else TheaterAmbientScene.OFF
        }
        return if (settings.ambientAutoSwitch) {
            chapterSuggestedScene ?: settings.ambientScene
        } else {
            settings.ambientScene
        }
    }

    private fun recomputeOutput() {
        val effective = resolveEffectiveScene()
        mutableActiveScene.value = effective
        targetGain = resolveAmbientTargetGain(
            active = listeningActive,
            paused = playbackPaused,
            speaking = speechSpeaking,
            baseVolume = currentSettings.ambientVolumeFraction,
            sceneOff = effective == TheaterAmbientScene.OFF
        )

        if (effective == TheaterAmbientScene.OFF) {
            if (renderedScene == TheaterAmbientScene.LOCAL_CUSTOM) {
                fadeOutCustomAndStop()
            } else {
                pendingSynthScene = TheaterAmbientScene.OFF
            }
            renderedScene = TheaterAmbientScene.OFF
            return
        }

        if (effective == TheaterAmbientScene.LOCAL_CUSTOM) {
            stopSynth()
            startOrUpdateCustomPlayer(currentSettings.ambientCustomAudioPath, targetGain)
            renderedScene = TheaterAmbientScene.LOCAL_CUSTOM
        } else {
            fadeOutCustomAndStop()
            pendingSynthScene = effective
            renderedScene = effective
            ensureSynthStarted()
        }
    }

    private fun ensureSynthStarted() {
        if (running.getAndSet(true)) return
        val generation = synthGeneration.incrementAndGet()
        val thread = Thread({
            val synth = StageSynth(SAMPLE_RATE)
            var lastScene = TheaterAmbientScene.OFF
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAMES_PER_BLOCK * 4)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: run {
                if (synthGeneration.get() == generation) running.set(false)
                return@Thread
            }
            val floatBuf = FloatArray(FRAMES_PER_BLOCK * 2)
            val pcmBuf = ShortArray(FRAMES_PER_BLOCK * 2)
            var silentBlocks = 0
            try {
                track.play()
                while (running.get() && synthGeneration.get() == generation) {
                    val requested = pendingSynthScene
                    if (requested != null && requested != lastScene) {
                        lastScene = requested
                        synth.setScene(
                            TheaterAmbientSceneMatcher.toSynthScene(requested),
                            fadeSeconds = SCENE_FADE_SECONDS
                        )
                    }
                    val gain = targetGain
                    val musicDominant = TheaterAmbientSceneMatcher.isMusicDominant(lastScene)
                    val ambVol = if (musicDominant) gain * 0.45f else gain
                    val musVol = if (musicDominant) gain * 0.24f else 0f
                    synth.setVolumes(ambience = ambVol, music = musVol)
                    synth.render(floatBuf, FRAMES_PER_BLOCK)
                    for (i in floatBuf.indices) {
                        pcmBuf[i] = (floatBuf[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                    }
                    track.write(pcmBuf, 0, pcmBuf.size)
                    if (lastScene == TheaterAmbientScene.OFF && gain <= 0.001f) {
                        if (++silentBlocks >= IDLE_SHUTDOWN_BLOCKS) break
                    } else {
                        silentBlocks = 0
                    }
                }
            } catch (_: Throwable) {
                // Swallow unexpected audio device teardown errors silently.
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
                if (synthGeneration.get() == generation) running.set(false)
            }
        }, "moread-theater-ambient").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
        synthThread = thread
        thread.start()
    }

    private fun stopSynth() {
        synthGeneration.incrementAndGet()
        running.set(false)
        pendingSynthScene = TheaterAmbientScene.OFF
        synthThread = null
    }

    private fun startOrUpdateCustomPlayer(path: String, volume: Float) {
        if (path.isBlank() || !File(path).isFile) return
        val existing = customPlayer
        if (existing != null && !shouldSwitchCustomAudioTrack(hasPlayer = true, playingPath = playingCustomPath, requestedPath = path)) {
            fadeCustomTo(existing, volume, stopAfter = false)
            return
        }
        stopCustomPlayer(immediate = true)
        playingCustomPath = path
        val player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                isLooping = true
                setDataSource(path)
                setVolume(0f, 0f)
                setOnPreparedListener { ready ->
                    if (!shouldStartPreparedCustomPlayer(
                            isCurrentPlayer = customPlayer === ready,
                            active = listeningActive,
                            paused = playbackPaused,
                            yieldedToStage = yieldedToStage
                        )
                    ) {
                        ready.runCatching { release() }
                        if (customPlayer === ready) {
                            customPlayer = null
                            playingCustomPath = ""
                            currentCustomVolume = 0f
                        }
                        return@setOnPreparedListener
                    }
                    ready.start()
                    fadeCustomTo(ready, targetGain, stopAfter = false)
                }
                setOnErrorListener { failed, _, _ ->
                    failed.release()
                    if (customPlayer === failed) {
                        customPlayer = null
                        playingCustomPath = ""
                        currentCustomVolume = 0f
                    }
                    true
                }
                prepareAsync()
            }
        }.getOrNull()
        customPlayer = player
    }

    private fun fadeOutCustomAndStop() {
        val player = customPlayer ?: return
        fadeCustomTo(player, 0f, stopAfter = true)
    }

    private fun fadeCustomTo(player: MediaPlayer, goal: Float, stopAfter: Boolean) {
        customFadeJob?.cancel()
        customFadeJob = appScope.launch {
            val start = currentCustomVolume
            val steps = FADE_STEPS
            repeat(steps) { index ->
                val v = start + (goal - start) * ((index + 1).toFloat() / steps)
                currentCustomVolume = v.coerceIn(0f, 1f)
                runCatching { player.setVolume(currentCustomVolume, currentCustomVolume) }
                delay(FADE_STEP_MS)
            }
            if (stopAfter && customPlayer === player) {
                stopCustomPlayer(immediate = true)
            }
        }
    }

    private fun stopCustomPlayer(immediate: Boolean) {
        if (immediate) customFadeJob?.cancel()
        customPlayer?.runCatching {
            stop()
            release()
        }
        customPlayer = null
        playingCustomPath = ""
        currentCustomVolume = 0f
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) else null
            }
    }.getOrNull()

    private companion object {
        const val SAMPLE_RATE = 32_000
        const val FRAMES_PER_BLOCK = 1024
        const val SCENE_FADE_SECONDS = 2.5f
        const val IDLE_SHUTDOWN_BLOCKS = 90 // ~2.9s tail fade-out before releasing AudioTrack
        const val SPEECH_DUCK_FACTOR = 0.28f
        const val FADE_STEPS = 12
        const val FADE_STEP_MS = 50L
        const val MAX_IMPORT_BYTES = 50L * 1024 * 1024
        val SUPPORTED_EXTS = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    }
}

/** Pure policy: paused/inactive sessions must mute ambience rather than boosting it to 100%. */
internal fun resolveAmbientTargetGain(
    active: Boolean,
    paused: Boolean,
    speaking: Boolean,
    baseVolume: Float,
    sceneOff: Boolean
): Float {
    if (!active || paused || sceneOff) return 0f
    val duckFactor = if (speaking) 0.28f else 1f
    return (baseVolume * duckFactor).coerceIn(0f, 1f)
}

/** Pure policy: re-importing a local audio track under LOCAL_CUSTOM must switch playback. */
internal fun shouldSwitchCustomAudioTrack(
    hasPlayer: Boolean,
    playingPath: String,
    requestedPath: String
): Boolean = !hasPlayer || playingPath != requestedPath

/** Pure policy: stale MediaPlayer prepare callbacks must never start ghost audio. */
internal fun shouldStartPreparedCustomPlayer(
    isCurrentPlayer: Boolean,
    active: Boolean,
    paused: Boolean,
    yieldedToStage: Boolean
): Boolean = isCurrentPlayer && active && !paused && !yieldedToStage
