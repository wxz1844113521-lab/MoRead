package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.ui.components.MoReadBottomSheet

/**
 * 右上角齿轮打开的「本书设置」：只放强绑定这本书的三张轻卡。
 * 接口地址、模型表单、Key 与诊断导出都在外部独立「生图设置」页，不在这里重复一遍。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookIllustrationSettingsSheet(
    center: IllustrationCenterState,
    settings: ImageGenSettingsUiState,
    characterState: ReaderCharacterLibraryState,
    onApplyPreset: (String) -> Unit,
    onSetBookAnalysisOverride: (useOverride: Boolean, enabled: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onReconfigure: () -> Unit,
    onSaveAsDefault: () -> Unit
) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        BookIllustrationSettingsContent(
            center = center,
            settings = settings,
            characterState = characterState,
            onApplyPreset = onApplyPreset,
            onSetBookAnalysisOverride = onSetBookAnalysisOverride,
            onDismiss = onDismiss,
            onOpenGlobalSettings = onOpenGlobalSettings,
            onReconfigure = onReconfigure,
            onSaveAsDefault = onSaveAsDefault
        )
    }
}

@Composable
internal fun BookIllustrationSettingsContent(
    center: IllustrationCenterState,
    settings: ImageGenSettingsUiState,
    characterState: ReaderCharacterLibraryState,
    onApplyPreset: (String) -> Unit,
    onSetBookAnalysisOverride: (useOverride: Boolean, enabled: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onReconfigure: () -> Unit,
    onSaveAsDefault: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
            .testTag("book-illustration-settings"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.v132_book_settings_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("book-settings-close")) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.iv2_center_close))
            }
        }
        SchemeQuickSwitchCard(settings, onApplyPreset, onOpenGlobalSettings)
        BookAutomationCard(
            center = center,
            characterState = characterState,
            onSetBookAnalysisOverride = onSetBookAnalysisOverride,
            onReconfigure = onReconfigure,
            onSaveAsDefault = onSaveAsDefault
        )
        FoldSection(
            title = stringResource(R.string.v132_settings_advanced_group_title),
            summary = stringResource(R.string.v132_settings_advanced_group_summary),
            initiallyExpanded = false,
            bordered = true,
            testTag = "settings-advanced-fold"
        ) { IllustrationCenterAdvancedPanel(center) }
    }
}

@Composable
private fun SchemeQuickSwitchCard(
    settings: ImageGenSettingsUiState,
    onApplyPreset: (String) -> Unit,
    onOpenGlobalSettings: () -> Unit
) {
    val active = settings.settings
    val activePreset = settings.presets.firstOrNull { it.id == active.activePresetId }
    val summary = listOfNotNull(
        activePreset?.name?.takeIf(String::isNotBlank),
        active.model.takeIf(String::isNotBlank),
        active.effectiveSize.takeIf(String::isNotBlank)
    ).joinToString(" · ").ifBlank { stringResource(R.string.v132_book_settings_scheme_empty) }
    IllustrationSettingsCard(
        title = stringResource(R.string.v132_book_settings_scheme_title),
        subtitle = summary,
        trailing = {
            TextButton(
                onClick = onOpenGlobalSettings,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.testTag("book-settings-open-global")
            ) {
                Text(stringResource(R.string.v132_book_settings_manage),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    ) {
        if (settings.presets.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                settings.presets.forEach { preset ->
                    FilterChip(
                        selected = preset.id == active.activePresetId,
                        onClick = { onApplyPreset(preset.id) },
                        label = { Text(preset.name, maxLines = 1) },
                        modifier = Modifier.testTag("book-settings-preset-${preset.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun BookAutomationCard(
    center: IllustrationCenterState,
    characterState: ReaderCharacterLibraryState,
    onSetBookAnalysisOverride: (useOverride: Boolean, enabled: Boolean) -> Unit,
    onReconfigure: () -> Unit,
    onSaveAsDefault: () -> Unit
) {
    val policy = center.automationPolicy ?: IllustrationAutomationPolicy()
    val override = characterState.bookOverride
    var useOverride by remember(override) { mutableStateOf(override != null) }
    var bookEnabled by remember(override) {
        mutableStateOf(override?.enabled ?: characterState.settings.enabled)
    }
    IllustrationSettingsCard(
        title = stringResource(R.string.v132_book_settings_auto_title),
        subtitle = stringResource(R.string.vision_settings_card_desc,
            modeLabel(policy.mode), densityLabel(policy.density))
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onReconfigure,
                enabled = !center.visionSetupSaving,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("book-settings-reconfigure")
            ) {
                Text(stringResource(R.string.v132_book_settings_reconfigure),
                    style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = onSaveAsDefault,
                enabled = !center.defaultPolicySaving && !center.visionSetupSaving,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.testTag("book-settings-save-default")
            ) {
                Text(stringResource(R.string.v132_book_settings_save_default),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        center.defaultPolicyNotice?.let { notice ->
            Text(
                notice,
                style = MaterialTheme.typography.bodySmall,
                color = if (center.defaultPolicyNoticeIsError) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("book-settings-default-notice")
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
        SettingSwitchRow(
            title = stringResource(R.string.v132_book_settings_analysis_book),
            checked = useOverride,
            enabled = !characterState.busy,
            tag = "nai-analysis-book-override",
            onCheckedChange = { useOverride = it; onSetBookAnalysisOverride(it, bookEnabled) }
        )
        if (useOverride) {
            SettingSwitchRow(
                title = stringResource(R.string.v132_book_settings_analysis_enabled),
                checked = bookEnabled,
                enabled = !characterState.busy,
                tag = "nai-analysis-book-enabled",
                onCheckedChange = { bookEnabled = it; onSetBookAnalysisOverride(true, it) }
            )
        }
    }
}