package com.mozhi.reader.feature.settings

import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.media.UncensoredPromptSettings

/** 全局生图设置页状态：默认策略、角色分析总开关，以及外移承接的画风 / 导演 / ST / 全局设定集。 */
data class ImageGenGlobalState(
    val loaded: Boolean = false,
    val configuredPolicy: IllustrationAutomationPolicy? = null,
    val analysis: AutoAnalysisSettings = AutoAnalysisSettings(),
    val saving: Boolean = false,
    val analysisBusy: Boolean = false,
    val notice: String? = null,
    val noticeIsError: Boolean = false,
    val styles: StylePresetState = StylePresetState(),
    val directorFile: DirectorPresetFile = DirectorPresetFile(),
    val stFile: StDirectorPresetFile = StDirectorPresetFile(),
    val globalWorldbooks: List<LoreWorldbook> = emptyList(),
    val globalLore: List<LoreEntry> = emptyList(),
    val libraryBusy: Boolean = false,
    val libraryNotice: String? = null,
    val libraryNoticeIsError: Boolean = false,
    val regularPromptModelLabel: String = "",
    val regularPromptProviderId: Long? = null,
    val regularPromptModelName: String = "",
    val uncensoredSettings: UncensoredPromptSettings = UncensoredPromptSettings(),
    val availablePromptModels: List<PromptModelOption> = emptyList(),
    val imageConcurrency: Int = 1,
    val maxShotsPerChapter: Int = 0,
    val planningConcurrency: Int = 1,
    val activeChannelCapabilities: ImageCapabilities? = null
)

internal data class ImageGenGlobalSnapshot(
    val policy: IllustrationAutomationPolicy?,
    val analysis: AutoAnalysisSettings,
    val styles: StylePresetState,
    val directorFile: DirectorPresetFile,
    val stFile: StDirectorPresetFile,
    val globalWorldbooks: List<LoreWorldbook>,
    val globalLore: List<LoreEntry>,
    val regularPromptModelLabel: String,
    val regularPromptProviderId: Long? = null,
    val regularPromptModelName: String = "",
    val uncensoredSettings: UncensoredPromptSettings,
    val availablePromptModels: List<PromptModelOption>,
    val imageConcurrency: Int,
    val maxShotsPerChapter: Int,
    val planningConcurrency: Int
)
