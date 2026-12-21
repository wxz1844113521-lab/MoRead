package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.components.chapterCountWheelOptions
import com.mozhi.reader.ui.components.customShotCountWheelOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity

private val modeLabels = listOf(
    IllustrationAutomationMode.MANUAL to (R.string.illustration_automation_mode_manual to R.string.illustration_automation_mode_manual_detail),
    IllustrationAutomationMode.SMART_ASSISTED to (R.string.illustration_automation_mode_smart to R.string.illustration_automation_mode_smart_detail),
    IllustrationAutomationMode.AUTO_ILLUSTRATION to (R.string.illustration_automation_mode_auto to R.string.illustration_automation_mode_auto_detail),
    IllustrationAutomationMode.IMMERSIVE to (R.string.illustration_automation_mode_immersive to R.string.illustration_automation_mode_immersive_detail)
)

private val densityLabels = listOf(
    IllustrationDensity.MINIMAL to R.string.illustration_automation_density_minimal,
    IllustrationDensity.STANDARD to R.string.illustration_automation_density_standard,
    IllustrationDensity.RICH to R.string.illustration_automation_density_rich,
    IllustrationDensity.COMIC to R.string.illustration_automation_density_comic,
    IllustrationDensity.ADAPTIVE to R.string.illustration_automation_density_adaptive,
    IllustrationDensity.CUSTOM to R.string.illustration_automation_density_custom
)

/** First-run 「智绘阅读」 onboarding: three steps in one scroll with a pinned bottom action bar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IllustrationCenterSetupWizard(
    state: IllustrationCenterState,
    onConfirm: (IllustrationAutomationPolicy, String?, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenSection: (IllustrationCenterSection) -> Unit
) {
    val initial = state.automationPolicy ?: IllustrationAutomationPolicy()
    var mode by remember(initial) { mutableStateOf(initial.mode) }
    var density by remember(initial) { mutableStateOf(initial.density) }
    var customCount by remember(initial) { mutableStateOf(initial.customImageCount.toString()) }
    var pregen by remember(initial) { mutableStateOf(initial.preGenerateChapters) }
    var showPregenWheel by remember { mutableStateOf(false) }
    var showCustomCountWheel by remember { mutableStateOf(false) }
    var immersiveAuthorized by remember(initial) { mutableStateOf(initial.immersiveAuthorized) }
    var followModel by remember(state.directorFollowModel, state.directorPresets) {
        mutableStateOf(state.directorFollowModel || state.directorPresets.isEmpty())
    }
    var presetId by remember(state.activeDirectorPresetId, state.directorPresets) {
        mutableStateOf(state.activeDirectorPresetId ?: state.directorPresets.firstOrNull()?.first)
    }
    val customValue = customCount.toIntOrNull()
    val valid = (density != IllustrationDensity.CUSTOM || (customValue != null && customValue in 1..20)) &&
        (mode != IllustrationAutomationMode.IMMERSIVE || immersiveAuthorized)

    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    Dialog(
        onDismissRequest = { if (!state.visionSetupSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(max = maxHeight)
                .testTag("vision-setup-wizard")
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text(stringResource(R.string.vision_wizard_title), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold)
                Column(
                    Modifier.weight(1f, fill = false).padding(top = 10.dp)
                        .verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(stringResource(R.string.vision_wizard_subtitle), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)

                    WizardStep(
                        step = 1,
                        title = stringResource(R.string.v133_wizard_step1_title)
                    ) {
                        WizardSection(stringResource(R.string.vision_wizard_style_title))
                        StyleSummaryCard(onAdjust = { onOpenSection(IllustrationCenterSection.SETTINGS) })

                        WizardSection(stringResource(R.string.vision_wizard_preset_title))
                        PresetOptionRow(
                            title = stringResource(R.string.vision_wizard_preset_follow),
                            description = stringResource(R.string.v133_wizard_preset_follow_desc),
                            selected = followModel,
                            recommended = true,
                            tag = "vision-wizard-preset-follow",
                            onClick = { followModel = true }
                        )
                        state.directorPresets.forEach { (id, name) ->
                            PresetOptionRow(
                                title = name,
                                description = stringResource(R.string.v133_wizard_preset_option_desc),
                                selected = !followModel && presetId == id,
                                recommended = false,
                                tag = "vision-wizard-preset-$id",
                                onClick = { followModel = false; presetId = id }
                            )
                        }

                        LoreEntryRow(
                            count = state.loreActiveCount,
                            onManage = { onDismiss(); onOpenSection(IllustrationCenterSection.LORE) }
                        )
                    }

                    WizardStep(
                        step = 2,
                        title = stringResource(R.string.v133_wizard_step2_title)
                    ) {
                        WizardSection(stringResource(R.string.vision_wizard_density_title))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            densityLabels.forEach { (value, label) ->
                                FilterChip(selected = density == value, onClick = { density = value },
                                    label = { Text(stringResource(label)) },
                                    modifier = Modifier.testTag("vision-wizard-density-${value.name}"))
                            }
                        }
                        Text(stringResource(R.string.vision_wizard_density_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (density == IllustrationDensity.CUSTOM) {
                            val currentCustom = (customValue ?: 4).coerceIn(1, 20)
                            MoReadWheelSettingRow(
                                title = stringResource(R.string.pb_wheel_custom_count_title),
                                valueText = stringResource(R.string.pb_wheel_custom_count_value, currentCustom),
                                onClick = { showCustomCountWheel = true },
                                valueTestTag = "vision-wizard-custom-count-value",
                                modifier = Modifier.testTag("vision-wizard-custom-count")
                            )
                        }

                        WizardSection(stringResource(R.string.vision_wizard_consistency_title))
                        Text(stringResource(R.string.vision_wizard_consistency_note, state.lockedCharacterCount),
                            style = MaterialTheme.typography.bodySmall)
                    }

                    WizardStep(
                        step = 3,
                        title = stringResource(R.string.v133_wizard_step3_title)
                    ) {
                        WizardSection(stringResource(R.string.vision_wizard_mode_title))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            modeLabels.forEach { (value, pair) ->
                                FilterChip(selected = mode == value, onClick = { mode = value },
                                    label = { Text(stringResource(pair.first)) },
                                    modifier = Modifier.testTag("vision-wizard-mode-${value.name}"))
                            }
                        }
                        modeLabels.firstOrNull { it.first == mode }?.let { (_, pair) ->
                            Text(stringResource(pair.second), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (mode == IllustrationAutomationMode.IMMERSIVE) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(immersiveAuthorized, { immersiveAuthorized = it },
                                    modifier = Modifier.testTag("vision-wizard-immersive-auth"))
                                Text(stringResource(R.string.vision_wizard_immersive_authorize),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        WizardSection(stringResource(R.string.vision_wizard_quota_title))
                        MoReadWheelSettingRow(
                            title = stringResource(R.string.illustration_automation_prefetch_title),
                            subtitle = stringResource(R.string.illustration_automation_prefetch_detail),
                            valueText = if (pregen <= 0) stringResource(R.string.pb_wheel_chapters_zero)
                            else stringResource(R.string.pb_wheel_chapters_value, pregen),
                            onClick = { showPregenWheel = true },
                            valueTestTag = "vision-wizard-pregen-value",
                            modifier = Modifier.testTag("vision-wizard-pregen-row")
                        )
                    }

                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider(
                    Modifier.padding(top = 10.dp).testTag("vision-wizard-bottom-divider"),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !state.visionSetupSaving, onClick = onDismiss,
                        modifier = Modifier.testTag("vision-wizard-later")) {
                        Text(stringResource(R.string.vision_wizard_later))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = valid && !state.visionSetupSaving, onClick = {
                        val policy = IllustrationAutomationPolicy(
                            mode = mode,
                            density = density,
                            customImageCount = (customValue ?: 4).coerceIn(1, 20),
                            preGenerateChapters = pregen,
                            immersiveAuthorized = mode == IllustrationAutomationMode.IMMERSIVE && immersiveAuthorized
                        )
                        onConfirm(policy, if (followModel) null else presetId, followModel)
                    }, modifier = Modifier.testTag("vision-wizard-confirm")) {
                        Text(stringResource(if (state.visionSetupSaving) R.string.vision_wizard_saving else R.string.vision_wizard_confirm))
                    }
                }
            }
        }
    }
    if (showPregenWheel) {
        MoReadWheelPickerSheet(
            title = stringResource(R.string.illustration_automation_prefetch_title),
            options = chapterCountWheelOptions(0..10),
            selectedValue = pregen.coerceIn(0, 10),
            onDismiss = { showPregenWheel = false },
            onConfirm = { picked ->
                showPregenWheel = false
                pregen = picked
            }
        )
    }
    if (showCustomCountWheel) {
        MoReadWheelPickerSheet(
            title = stringResource(R.string.pb_wheel_custom_count_title),
            options = customShotCountWheelOptions(1..20),
            selectedValue = (customValue ?: 4).coerceIn(1, 20),
            onDismiss = { showCustomCountWheel = false },
            onConfirm = { picked ->
                showCustomCountWheel = false
                customCount = picked.toString()
            }
        )
    }
}
