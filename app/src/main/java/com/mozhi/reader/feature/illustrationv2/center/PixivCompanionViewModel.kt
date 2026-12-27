package com.mozhi.reader.feature.illustrationv2.center

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.client.PixivConnectionCheckResult
import com.mozhi.reader.ai.client.PixivImageClient
import com.mozhi.reader.ai.client.PixivPoolCache
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

internal data class PixivCheckUiState(
    val checking: Boolean = false,
    val result: PixivConnectionCheckResult? = null
)

@HiltViewModel
internal class PixivCompanionViewModel @Inject constructor(
    private val settingsStore: ImageApiSettingsStore,
    private val apiKeyStore: ApiKeyStore,
    private val httpClient: OkHttpClient
) : ViewModel() {

    val settings: StateFlow<PixivCompanionSettings> = settingsStore.pixivCompanionSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PixivCompanionSettings())

    private val _checkState = MutableStateFlow(PixivCheckUiState())
    val checkState: StateFlow<PixivCheckUiState> = _checkState.asStateFlow()

    fun update(transform: (PixivCompanionSettings) -> PixivCompanionSettings) {
        viewModelScope.launch {
            settingsStore.updatePixivCompanionSettings(transform)
            PixivPoolCache.shared.clear()
        }
    }

    fun savedMaskedCookie(apiKeyAlias: String): String {
        val raw = ImageApiKeyPoolStore(apiKeyStore).loadKeys(apiKeyAlias).firstOrNull().orEmpty()
        return PixivCompanionSettings.maskPhpSessId(raw)
    }

    fun checkConnection(proxyBaseUrl: String, draftPhpSessId: String, apiKeyAlias: String) {
        if (_checkState.value.checking) return
        _checkState.value = PixivCheckUiState(checking = true)
        viewModelScope.launch {
            var effectiveCookie = ""
            try {
                effectiveCookie = PixivCompanionSettings.sanitizePhpSessId(draftPhpSessId).ifBlank {
                    PixivCompanionSettings.sanitizePhpSessId(
                        ImageApiKeyPoolStore(apiKeyStore).loadKeys(apiKeyAlias).firstOrNull()
                    )
                }
                val client = PixivImageClient(
                    proxyBaseUrl = proxyBaseUrl.trim(),
                    phpSessId = effectiveCookie,
                    settings = settingsStore.currentPixivCompanionSettings(),
                    httpClient = httpClient
                )
                val result = client.checkConnection()
                _checkState.value = PixivCheckUiState(checking = false, result = result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val safeDetail = PixivCompanionSettings.scrubCookieSecret(
                    error.message ?: error.javaClass.simpleName,
                    effectiveCookie
                )
                _checkState.value = PixivCheckUiState(
                    checking = false,
                    result = PixivConnectionCheckResult(
                        ok = false,
                        mode = if (proxyBaseUrl.isBlank()) "direct" else "proxy",
                        detail = safeDetail
                    )
                )
            } finally {
                if (_checkState.value.checking) {
                    _checkState.value = _checkState.value.copy(checking = false)
                }
            }
        }
    }
}
