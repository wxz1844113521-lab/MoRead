package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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

/** First-run 「智绘阅读」 onboarding: style/preset/density/consistency/automation/quota in one scroll. */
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
                    Modifier.weight(1f, fill = false).padding(top = 10.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                Text(stringResource(R.string.vision_wizard_subtitle), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

                WizardSection(stringResource(R.string.vision_wizard_style_title))
                Text(stringResource(R.string.vision_wizard_style_note), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { onDismiss(); onOpenSection(IllustrationCenterSection.SETTINGS) },
                    modifier = Modifier.testTag("vision-wizard-open-settings")) {
                    Text(stringResource(R.string.i18n_cleanup_wizard_open_settings))
                }

                WizardSection(stringResource(R.string.vision_wizard_preset_title))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = followModel, onClick = { followModel = true },
                        label = { Text(stringResource(R.string.vision_wizard_preset_follow)) },
                        modifier = Modifier.testTag("vision-wizard-preset-follow"))
                    state.directorPresets.forEach { (id, name) ->
                        FilterChip(selected = !followModel && presetId == id,
                            onClick = { followModel = false; presetId = id },
                            label = { Text(name) },
                            modifier = Modifier.testTag("vision-wizard-preset-$id"))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.vision_wizard_lore, state.loreActiveCount),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onDismiss(); onOpenSection(IllustrationCenterSection.LORE) }) {
                        Text(stringResource(R.string.vision_wizard_lore_action))
                    }
                }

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
                    OutlinedTextField(customCount, { customCount = it.filter(Char::isDigit).take(2) },
                        label = { Text(stringResource(R.string.vision_wizard_custom_count)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("vision-wizard-custom-count"))
                }

                WizardSection(stringResource(R.string.vision_wizard_consistency_title))
                Text(stringResource(R.string.vision_wizard_consistency_note, state.lockedCharacterCount),
                    style = MaterialTheme.typography.bodySmall)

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
                Text(stringResource(R.string.illustration_automation_prefetch_title) + stringResource(R.string.i18n_cleanup_chapter_count_paren, pregen),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 1, 3, 5, 10).forEach { value ->
                        FilterChip(selected = pregen == value, onClick = { pregen = value },
                            label = { Text(stringResource(R.string.i18n_cleanup_chapters_value_suffix, value)) },
                            modifier = Modifier.testTag("vision-wizard-pregen-$value"))
                    }
                }
                Text(stringResource(R.string.illustration_automation_prefetch_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End,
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
}

@Composable
private fun WizardSection(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}