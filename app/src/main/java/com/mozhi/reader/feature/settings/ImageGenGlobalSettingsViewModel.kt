package com.mozhi.reader.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationDefaultsStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全局生图设置页里与「某本书」无关的两块状态：新书默认配图策略与角色自动分析总开关。 */
data class ImageGenGlobalState(
    val loaded: Boolean = false,
    val configuredPolicy: IllustrationAutomationPolicy? = null,
    val analysis: AutoAnalysisSettings = AutoAnalysisSettings(),
    val saving: Boolean = false,
    val analysisBusy: Boolean = false,
    val notice: String? = null,
    val noticeIsError: Boolean = false
)

@HiltViewModel
class ImageGenGlobalSettingsViewModel @Inject constructor(
    private val defaults: IllustrationAutomationDefaultsStore,
    private val runtime: NovelAiIllustrationRuntime,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(ImageGenGlobalState())
    val state = mutable.asStateFlow()

    fun load() {
        if (mutable.value.loaded) return
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    val policy = defaults.configuredDefaultPolicy()
                    val global = runtime.characterAnalysis.document().settings
                    policy to global
                }.getOrNull()
            }
            mutable.value = (snapshot?.let { (policy, global) ->
                mutable.value.copy(configuredPolicy = policy, analysis = global)
            } ?: mutable.value).copy(loaded = true)
        }
    }

    fun saveDefaultPolicy(policy: IllustrationAutomationPolicy) {
        if (mutable.value.saving) return
        mutable.value = mutable.value.copy(saving = true, notice = null)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { defaults.saveDefaultPolicy(policy) }
            }
            mutable.value = result.fold(
                onSuccess = {
                    mutable.value.copy(
                        saving = false,
                        configuredPolicy = policy,
                        notice = context.getString(R.string.vision_settings_default_saved),
                        noticeIsError = false
                    )
                },
                onFailure = { error ->
                    mutable.value.copy(
                        saving = false,
                        notice = error.message ?: context.getString(R.string.vision_settings_default_save_failed),
                        noticeIsError = true
                    )
                }
            )
        }
    }

    fun setAnalysisEnabled(enabled: Boolean) {
        if (mutable.value.analysisBusy) return
        val previous = mutable.value.analysis
        mutable.value = mutable.value.copy(analysisBusy = true, analysis = previous.copy(enabled = enabled))
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    runtime.characterAnalysis.updateSettings(
                        global = AutoAnalysisSettings(enabled, previous.allowMobileNetwork)
                    )
                }
            }.isSuccess
            mutable.value = mutable.value.copy(
                analysisBusy = false,
                analysis = if (ok) previous.copy(enabled = enabled) else previous
            )
        }
    }
}