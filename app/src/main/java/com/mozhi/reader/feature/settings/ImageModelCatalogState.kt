package com.mozhi.reader.feature.settings

import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.ai.provider.ModelCatalogResult
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.i18n.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ImageModelCatalogSource(
    val presetId: String?,
    val provider: String,
    val baseUrl: String,
    val isDraft: Boolean = false
) {
    companion object {
        fun from(settings: ImageApiSettings, isDraft: Boolean = false) = ImageModelCatalogSource(
            settings.activePresetId, settings.provider.name, settings.baseUrl, isDraft
        )
    }
}

data class ImageModelCatalogState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val models: List<String> = emptyList(),
    val error: String? = null,
    val localizedError: UiText? = null,
    internal val source: ImageModelCatalogSource? = null
) {
    internal fun matches(settings: ImageApiSettings): Boolean {
        val currentSource = source ?: return false
        if (currentSource.isDraft) {
            return currentSource.presetId == null ||
                settings.activePresetId == null ||
                currentSource.presetId == settings.activePresetId
        }
        return currentSource == ImageModelCatalogSource.from(settings)
    }
}

internal class ImageModelCatalogController(private val scope: CoroutineScope, private val fetcher: ImageModelCatalogFetcher) {
    private val mutableState = MutableStateFlow(ImageModelCatalogState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var revision = 0

    fun prepareRequest(): Int {
        dismiss()
        return revision
    }

    fun isCurrentRequest(request: Int) = request == revision

    fun dismiss() {
        revision++
        job?.cancel()
        mutableState.value = ImageModelCatalogState()
    }

    fun fetch(settings: ImageApiSettings, key: String?, isDraft: Boolean = false) {
        dismiss()
        val currentRevision = revision
        val initial = ImageModelCatalogState(
            visible = true,
            loading = true,
            source = ImageModelCatalogSource.from(settings, isDraft = isDraft)
        )
        mutableState.value = initial
        job = scope.launch {
            try {
                val result = fetcher.fetch(settings, key)
                if (revision != currentRevision) return@launch
                mutableState.value = when (result) {
                    is ModelCatalogResult.Success -> initial.copy(loading = false, models = result.models.map { it.modelName })
                    is ModelCatalogResult.Failure -> initial.copy(loading = false, error = result.message, localizedError = result.uiText)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Do not display exception text: a malformed upstream error may contain credentials.
                if (revision == currentRevision) mutableState.value = initial.copy(loading = false, error = "")
            }
        }
    }
}
