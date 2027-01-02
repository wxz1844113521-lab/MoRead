package com.mozhi.reader.core.speech

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Delivery intensity for newly synthesized lines; toggling never clears cached audio. */
enum class NarrationStyle {
    NATURAL,
    THEATER
}

/** Local lightweight looping ambient bed presets (no one-shot event SFX). */
enum class TheaterAmbientScene {
    OFF,
    LIGHT_RAIN,
    NIGHT_WIND,
    FIREPLACE,
    CAFE,
    QUIET_STUDY,
    SOFT_TONE,
    LOCAL_CUSTOM
}

data class TheaterSettings(
    val narrationStyle: NarrationStyle = NarrationStyle.NATURAL,
    val ambientScene: TheaterAmbientScene = TheaterAmbientScene.OFF,
    val ambientVolumePercent: Int = 25,
    val ambientAutoSwitch: Boolean = false,
    val ambientCustomAudioPath: String = "",
    val ambientCustomAudioName: String = "",
    val voiceProfile: VoiceEnhancementProfile = VoiceEnhancementProfile.ORIGINAL,
    val voiceLoudnessLeveling: Boolean = true,
    val ttsTagBlocklist: String = "",
    val fishHalfwidthPunctuation: Boolean = true
) {
    val ambientVolumeFraction: Float get() = ambientVolumePercent.coerceIn(5, 100) / 100f
}

/**
 * Persists theater narration style, voice DSP polish, and local ambient bed preferences in
 * Preferences DataStore without altering Room schema or existing TtsSettingsStore signatures.
 */
@Singleton
class TheaterSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val settings: Flow<TheaterSettings> = dataStore.data.map(::readFrom)

    suspend fun current(): TheaterSettings = settings.first().also(ActiveTheaterVoicePrefs::syncFrom)

    suspend fun setNarrationStyle(style: NarrationStyle) {
        dataStore.edit { it[KEY_NARRATION_STYLE] = style.name }
    }

    suspend fun setAmbientScene(scene: TheaterAmbientScene) {
        dataStore.edit { it[KEY_AMBIENT_SCENE] = scene.name }
    }

    suspend fun setAmbientVolumePercent(percent: Int) {
        dataStore.edit { it[KEY_AMBIENT_VOLUME] = percent.coerceIn(5, 100) }
    }

    suspend fun setAmbientAutoSwitch(enabled: Boolean) {
        dataStore.edit { it[KEY_AMBIENT_AUTO_SWITCH] = enabled }
    }

    suspend fun setCustomAmbientAudio(path: String, displayName: String) {
        dataStore.edit { prefs ->
            prefs[KEY_AMBIENT_CUSTOM_PATH] = path
            prefs[KEY_AMBIENT_CUSTOM_NAME] = displayName
            prefs[KEY_AMBIENT_SCENE] = TheaterAmbientScene.LOCAL_CUSTOM.name
        }
    }

    suspend fun setVoiceProfile(profile: VoiceEnhancementProfile) {
        ActiveTheaterVoicePrefs.profile = profile
        dataStore.edit { it[KEY_VOICE_PROFILE] = profile.name }
    }

    suspend fun setVoiceLoudnessLeveling(enabled: Boolean) {
        ActiveTheaterVoicePrefs.loudnessLeveling = enabled
        dataStore.edit { it[KEY_VOICE_LOUDNESS_LEVELING] = enabled }
    }

    suspend fun setTtsTagBlocklist(blocklist: String) {
        val cleaned = blocklist.trim()
        ActiveTheaterVoicePrefs.ttsTagBlocklist = cleaned
        dataStore.edit { it[KEY_TTS_TAG_BLOCKLIST] = cleaned }
    }

    suspend fun setFishHalfwidthPunctuation(enabled: Boolean) {
        ActiveTheaterVoicePrefs.fishHalfwidthPunctuation = enabled
        dataStore.edit { it[KEY_FISH_HALFWIDTH_PUNCTUATION] = enabled }
    }

    private fun readFrom(prefs: Preferences): TheaterSettings = TheaterSettings(
        narrationStyle = prefs[KEY_NARRATION_STYLE]
            ?.let { raw -> NarrationStyle.entries.firstOrNull { it.name == raw } }
            ?: NarrationStyle.NATURAL,
        ambientScene = prefs[KEY_AMBIENT_SCENE]
            ?.let { raw -> TheaterAmbientScene.entries.firstOrNull { it.name == raw } }
            ?: TheaterAmbientScene.OFF,
        ambientVolumePercent = (prefs[KEY_AMBIENT_VOLUME] ?: 25).coerceIn(5, 100),
        ambientAutoSwitch = prefs[KEY_AMBIENT_AUTO_SWITCH] ?: false,
        ambientCustomAudioPath = prefs[KEY_AMBIENT_CUSTOM_PATH].orEmpty(),
        ambientCustomAudioName = prefs[KEY_AMBIENT_CUSTOM_NAME].orEmpty(),
        voiceProfile = VoiceEnhancementProfile.fromStored(prefs[KEY_VOICE_PROFILE]),
        voiceLoudnessLeveling = prefs[KEY_VOICE_LOUDNESS_LEVELING] ?: true,
        ttsTagBlocklist = prefs[KEY_TTS_TAG_BLOCKLIST].orEmpty(),
        fishHalfwidthPunctuation = prefs[KEY_FISH_HALFWIDTH_PUNCTUATION] ?: true
    )

    companion object {
        private val KEY_NARRATION_STYLE = stringPreferencesKey("theater_narration_style")
        private val KEY_AMBIENT_SCENE = stringPreferencesKey("theater_ambient_scene")
        private val KEY_AMBIENT_VOLUME = intPreferencesKey("theater_ambient_volume_pct")
        private val KEY_AMBIENT_AUTO_SWITCH = booleanPreferencesKey("theater_ambient_auto_switch")
        private val KEY_AMBIENT_CUSTOM_PATH = stringPreferencesKey("theater_ambient_custom_path")
        private val KEY_AMBIENT_CUSTOM_NAME = stringPreferencesKey("theater_ambient_custom_name")
        private val KEY_VOICE_PROFILE = stringPreferencesKey("theater_voice_profile")
        private val KEY_VOICE_LOUDNESS_LEVELING = booleanPreferencesKey("theater_voice_loudness_leveling")
        private val KEY_TTS_TAG_BLOCKLIST = stringPreferencesKey("theater_tts_tag_blocklist")
        private val KEY_FISH_HALFWIDTH_PUNCTUATION = booleanPreferencesKey("theater_fish_halfwidth_punctuation")
    }
}

/** In-memory snapshot for non-suspend providers (e.g. OkHttp client mappers). */
object ActiveNarrationStyle {
    @Volatile
    var current: NarrationStyle = NarrationStyle.NATURAL
}

/** In-memory snapshot for non-suspend DSP binders and TTS pipelines. */
object ActiveTheaterVoicePrefs {
    @Volatile var profile: VoiceEnhancementProfile = VoiceEnhancementProfile.ORIGINAL
    @Volatile var loudnessLeveling: Boolean = true
    @Volatile var ttsTagBlocklist: String = ""
    @Volatile var fishHalfwidthPunctuation: Boolean = true

    fun syncFrom(settings: TheaterSettings) {
        profile = settings.voiceProfile
        loudnessLeveling = settings.voiceLoudnessLeveling
        ttsTagBlocklist = settings.ttsTagBlocklist
        fishHalfwidthPunctuation = settings.fishHalfwidthPunctuation
    }

    fun reset() {
        profile = VoiceEnhancementProfile.ORIGINAL
        loudnessLeveling = true
        ttsTagBlocklist = ""
        fishHalfwidthPunctuation = true
    }
}
