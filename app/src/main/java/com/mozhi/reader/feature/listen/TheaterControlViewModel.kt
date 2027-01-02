package com.mozhi.reader.feature.listen

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.listen.TheaterAmbientController
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs
import com.mozhi.reader.core.speech.AmbientSource
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.core.speech.TheaterSettingsStore
import com.mozhi.reader.core.speech.VoiceAudioEffectBinder
import com.mozhi.reader.core.speech.VoiceEnhancementProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Lightweight ViewModel powering the listen bottom panel's delivery style toggle,
 * local voice enhancement polish, and local looping ambient bed without altering
 * ListenPlayerViewModel's constructor.
 */
@HiltViewModel
class TheaterControlViewModel @Inject constructor(
    private val settingsStore: TheaterSettingsStore,
    private val ambientController: TheaterAmbientController
) : ViewModel() {
    val settings: StateFlow<TheaterSettings> = settingsStore.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TheaterSettings()
    )
    val activeAmbientScene: StateFlow<TheaterAmbientScene> = ambientController.activeScene

    private val _ambientStatus = MutableStateFlow<String?>(null)
    val ambientStatus: StateFlow<String?> = _ambientStatus.asStateFlow()

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { latest ->
                val dspChanged = ActiveTheaterVoicePrefs.profile != latest.voiceProfile ||
                    ActiveTheaterVoicePrefs.loudnessLeveling != latest.voiceLoudnessLeveling
                ActiveNarrationStyle.current = latest.narrationStyle
                ActiveTheaterVoicePrefs.syncFrom(latest)
                if (dspChanged) {
                    VoiceAudioEffectBinder.notifyActivePrefsChanged(
                        profile = latest.voiceProfile,
                        loudnessLeveling = latest.voiceLoudnessLeveling
                    )
                }
            }
        }
    }

    fun setNarrationStyle(style: NarrationStyle) {
        ActiveNarrationStyle.current = style
        viewModelScope.launch {
            settingsStore.setNarrationStyle(style)
        }
    }

    fun setVoiceProfile(profile: VoiceEnhancementProfile) {
        ActiveTheaterVoicePrefs.profile = profile
        VoiceAudioEffectBinder.notifyActivePrefsChanged(
            profile = profile,
            loudnessLeveling = ActiveTheaterVoicePrefs.loudnessLeveling
        )
        viewModelScope.launch {
            settingsStore.setVoiceProfile(profile)
        }
    }

    fun setVoiceLoudnessLeveling(enabled: Boolean) {
        ActiveTheaterVoicePrefs.loudnessLeveling = enabled
        VoiceAudioEffectBinder.notifyActivePrefsChanged(
            profile = ActiveTheaterVoicePrefs.profile,
            loudnessLeveling = enabled
        )
        viewModelScope.launch {
            settingsStore.setVoiceLoudnessLeveling(enabled)
        }
    }

    fun setTtsTagBlocklist(blocklist: String) {
        val cleaned = blocklist.trim()
        ActiveTheaterVoicePrefs.ttsTagBlocklist = cleaned
        viewModelScope.launch {
            settingsStore.setTtsTagBlocklist(cleaned)
        }
    }

    fun setFishHalfwidthPunctuation(enabled: Boolean) {
        ActiveTheaterVoicePrefs.fishHalfwidthPunctuation = enabled
        viewModelScope.launch {
            settingsStore.setFishHalfwidthPunctuation(enabled)
        }
    }

    fun setAmbientScene(scene: TheaterAmbientScene) {
        _ambientStatus.value = null
        viewModelScope.launch { settingsStore.setAmbientScene(scene) }
    }

    fun setAmbientVolumePercent(percent: Int) {
        viewModelScope.launch { settingsStore.setAmbientVolumePercent(percent) }
    }

    fun setAmbientAutoSwitch(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAmbientAutoSwitch(enabled) }
    }

    fun importLocalAmbient(uri: Uri, successFormat: (String) -> String, failureFormat: (String) -> String) {
        viewModelScope.launch {
            runCatching { ambientController.importLocalAudio(uri) }
                .onSuccess { name -> _ambientStatus.value = successFormat(name) }
                .onFailure { error -> _ambientStatus.value = failureFormat(error.message ?: "unknown") }
        }
    }

    fun updateVnAmbient(active: Boolean, speaking: Boolean, paused: Boolean) {
        ambientController.updateSourceContext(AmbientSource.VN, active, speaking, paused)
    }

    fun updateReaderAmbient(active: Boolean, speaking: Boolean, paused: Boolean) {
        ambientController.updateSourceContext(AmbientSource.READER, active, speaking, paused)
    }
}
