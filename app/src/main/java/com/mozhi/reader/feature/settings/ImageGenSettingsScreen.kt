package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.illustrationv2.center.ApiSettingsCard
import com.mozhi.reader.feature.illustrationv2.center.IllustrationDiagnosticCard
import com.mozhi.reader.feature.illustrationv2.center.IllustrationSettingsCard
import com.mozhi.reader.feature.illustrationv2.center.SettingSwitchRow
import com.mozhi.reader.feature.illustrationv2.center.densityLabel
import com.mozhi.reader.feature.illustrationv2.center.modeLabel
import com.mozhi.reader.ui.components.MoReadBackdrop

/**
 * 独立「生图设置」页：接口方案与密钥、新书默认配图策略、角色自动分析总开关、诊断导出。
 * 与具体书籍无关，从设置入口、阅读页与演出页直达，不再借壳打开智绘中心。
 */
@Composable
fun ImageGenSettingsScreen(
    onBack: () -> Unit,
    settingsViewModel: ImageGenSettingsViewModel = hiltViewModel(),
    globalViewModel: ImageGenGlobalSettingsViewModel = hiltViewModel()
) {
    val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val global by globalViewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { globalViewModel.load() }

    ImageGenSettingsContent(
        global = global,
        loaded = state.isLoaded,
        onBack = onBack,
        apiSection = { ApiSettingsCard(state, settingsViewModel) },
        onSaveDefault = globalViewModel::saveDefaultPolicy,
        onAnalysisEnabled = globalViewModel::setAnalysisEnabled
    )
}

@Composable
internal fun ImageGenSettingsContent(
    global: ImageGenGlobalState,
    loaded: Boolean,
    onBack: () -> Unit,
    apiSection: @Composable () -> Unit,
    onSaveDefault: (IllustrationAutomationPolicy) -> Unit,
    onAnalysisEnabled: (Boolean) -> Unit
) {
    MoReadBackdrop {
        Column(Modifier.fillMaxSize()) {
            ImageGenSettingsTopBar(onBack)
            if (!loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().testTag("image-gen-settings-screen"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item { apiSection() }
                    item { NewBookDefaultPolicyCard(global, onSaveDefault) }
                    item { GlobalAnalysisCard(global, onAnalysisEnabled) }
                    item {
                        FoldSection(
                            title = stringResource(R.string.v132_settings_diag_group_title),
                            summary = stringResource(R.string.v132_settings_diag_group_summary),
                            initiallyExpanded = false,
                            bordered = true,
                            testTag = "settings-diag-fold"
                        ) { IllustrationDiagnosticCard() }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageGenSettingsTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("image-gen-settings-back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.iv2_center_close))
        }
        Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.v132_image_gen_settings_title),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.v132_image_gen_settings_subtitle),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val defaultModeChoices = listOf(
    IllustrationAutomationMode.MANUAL,
    IllustrationAutomationMode.SMART_ASSISTED,
    IllustrationAutomationMode.AUTO_ILLUSTRATION,
    IllustrationAutomationMode.IMMERSIVE
)

private val defaultDensityChoices = listOf(
    IllustrationDensity.MINIMAL,
    IllustrationDensity.STANDARD,
    IllustrationDensity.RICH,
    IllustrationDensity.COMIC,
    IllustrationDensity.ADAPTIVE,
    IllustrationDensity.CUSTOM
)

private val defaultPregenChoices = listOf(0, 1, 3, 5, 10)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewBookDefaultPolicyCard(
    global: ImageGenGlobalState,
    onSaveDefault: (IllustrationAutomationPolicy) -> Unit
) {
    val saved = global.configuredPolicy
    var mode by remember(saved) { mutableStateOf((saved ?: IllustrationAutomationPolicy()).mode) }
    var density by remember(saved) { mutableStateOf((saved ?: IllustrationAutomationPolicy()).density) }
    var pregen by remember(saved) { mutableStateOf((saved ?: IllustrationAutomationPolicy()).preGenerateChapters) }
    var immersiveAuthorized by remember(saved) {
        mutableStateOf((saved ?: IllustrationAutomationPolicy()).immersiveAuthorized)
    }
    IllustrationSettingsCard(
        title = stringResource(R.string.v132_image_gen_defaults_title),
        subtitle = saved?.let {
            stringResource(R.string.v132_image_gen_defaults_current,
                modeLabel(it.mode), densityLabel(it.density), it.preGenerateChapters)
        } ?: stringResource(R.string.v132_image_gen_defaults_unset)
    ) {
        Text(stringResource(R.string.v132_image_gen_defaults_mode),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            defaultModeChoices.forEach { option ->
                FilterChip(selected = mode == option, onClick = { mode = option },
                    label = { Text(modeLabel(option), maxLines = 1) },
                    modifier = Modifier.testTag("image-gen-defaults-mode-${option.name.lowercase()}"))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
        Text(stringResource(R.string.v132_image_gen_defaults_density),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            defaultDensityChoices.forEach { option ->
                FilterChip(selected = density == option, onClick = { density = option },
                    label = { Text(densityLabel(option), maxLines = 1) },
                    modifier = Modifier.testTag("image-gen-defaults-density-${option.name.lowercase()}"))
            }
        }
        Text(stringResource(R.string.illustration_automation_prefetch_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            defaultPregenChoices.forEach { option ->
                FilterChip(selected = pregen == option, onClick = { pregen = option },
                    label = { Text(stringResource(R.string.i18n_cleanup_chapters_value_suffix, option), maxLines = 1) },
                    modifier = Modifier.testTag("image-gen-defaults-pregen-$option"))
            }
        }
        if (mode == IllustrationAutomationMode.IMMERSIVE) {
            SettingSwitchRow(
                title = stringResource(R.string.vision_wizard_immersive_authorize),
                checked = immersiveAuthorized,
                enabled = !global.saving,
                tag = "image-gen-defaults-immersive-auth",
                onCheckedChange = { immersiveAuthorized = it }
            )
        }
        Button(
            onClick = {
                onSaveDefault(
                    IllustrationAutomationPolicy(
                        mode = mode,
                        density = density,
                        // 本页不暴露自定义张数：沿用已保存值，避免改模式时把它悄悄重置成默认 4。
                        customImageCount = saved?.customImageCount ?: 4,
                        preGenerateChapters = pregen,
                        immersiveAuthorized = mode == IllustrationAutomationMode.IMMERSIVE && immersiveAuthorized
                    )
                )
            },
            enabled = !global.saving && (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized),
            modifier = Modifier.fillMaxWidth().testTag("image-gen-defaults-save")
        ) { Text(stringResource(R.string.v132_image_gen_defaults_save)) }
        global.notice?.let { notice ->
            Text(notice, style = MaterialTheme.typography.bodySmall,
                color = if (global.noticeIsError) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun GlobalAnalysisCard(global: ImageGenGlobalState, onAnalysisEnabled: (Boolean) -> Unit) {
    IllustrationSettingsCard(
        title = stringResource(R.string.v132_image_gen_analysis_title),
        subtitle = stringResource(R.string.v132_image_gen_analysis_note)
    ) {
        SettingSwitchRow(
            title = stringResource(R.string.iv2_center_settings_analysis_enabled),
            checked = global.analysis.enabled,
            enabled = !global.analysisBusy,
            tag = "image-gen-analysis-enabled",
            onCheckedChange = onAnalysisEnabled
        )
    }
}