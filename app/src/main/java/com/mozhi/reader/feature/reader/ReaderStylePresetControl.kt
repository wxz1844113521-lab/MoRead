package com.mozhi.reader.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.ui.requireBookId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class ReaderStylePresetControl(
    val presets: List<StylePreset>,
    val activeStyleId: String?,
    val onSelect: (String?) -> Unit
)

/** Lightweight reader-page bridge for switching the current book's style override without leaving the reader. */
@HiltViewModel
class ReaderStylePresetViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val runtime: NovelAiIllustrationRuntime
) : ViewModel() {
    private val bookId: Long = savedStateHandle.requireBookId()
    private val mutableState = MutableStateFlow(StylePresetState())
    val state: StateFlow<StylePresetState> = mutableState.asStateFlow()

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            mutableState.value = runCatching { runtime.stylePresets.load() }
                .getOrDefault(StylePresetState())
        }
    }

    fun select(styleId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (styleId == null) runtime.stylePresets.clearBookStyle(bookId)
                else runtime.stylePresets.setBookStyle(bookId, styleId)
            }
            val fallback = mutableState.value
            mutableState.value = runCatching { runtime.stylePresets.load() }.getOrDefault(fallback)
        }
    }
}

@Composable
internal fun rememberReaderStylePresetControl(
    bookId: Long,
    visible: Boolean,
    viewModel: ReaderStylePresetViewModel = hiltViewModel()
): ReaderStylePresetControl {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(visible, bookId) { if (visible) viewModel.refresh() }
    return ReaderStylePresetControl(
        presets = state.presets,
        activeStyleId = state.activeStyleForBook(bookId)?.id,
        onSelect = { styleId -> viewModel.select(styleId) }
    )
}