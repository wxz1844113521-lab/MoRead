package com.mozhi.reader.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.core.speech.TtsVoiceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Lightweight observer exposing total voice library count without altering TtsSettingsViewModel. */
@HiltViewModel
class TtsVoiceCountViewModel @Inject constructor(
    voiceRepository: TtsVoiceRepository
) : ViewModel() {
    val voiceCount: StateFlow<Int> = voiceRepository.voices
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
}
