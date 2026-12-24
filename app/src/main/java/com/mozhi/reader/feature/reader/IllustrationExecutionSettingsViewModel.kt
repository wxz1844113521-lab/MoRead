package com.mozhi.reader.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.core.media.IllustrationExecutionSettings
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class IllustrationExecutionSettingsViewModel @Inject constructor(
    private val store: IllustrationExecutionSettingsStore
) : ViewModel() {
    private val mutable = MutableStateFlow(IllustrationExecutionSettings())
    val state = mutable.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            mutable.value = store.current()
        }
    }

    fun setMaxShotsPerChapter(value: Int) {
        val previous = mutable.value.maxShotsPerChapter
        mutable.value = mutable.value.copy(
            maxShotsPerChapter = normalize(value)
        )
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { store.setMaxShotsPerChapter(value) }
                .onSuccess { mutable.value = store.current() }
                .onFailure { mutable.value = mutable.value.copy(maxShotsPerChapter = previous) }
        }
    }

    fun setAutoComicStrategy(value: Int) {
        val previous = mutable.value.autoComicStrategy
        val clamped = value.coerceIn(0, 2)
        mutable.value = mutable.value.copy(autoComicStrategy = clamped)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { store.setAutoComicStrategy(clamped) }
                .onSuccess { mutable.value = store.current() }
                .onFailure { mutable.value = mutable.value.copy(autoComicStrategy = previous) }
        }
    }

    private fun normalize(value: Int): Int = when {
        value == -1 || value == 0 -> value
        value > 0 -> value.coerceIn(1, 20)
        else -> 0
    }
}
