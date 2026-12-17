package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.feature.illustrationv2.FoldSection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import java.util.Locale

/** 统一的设置卡片容器：清晰的标题、可选说明、统一内边距与边框。 */
@Composable
internal fun IllustrationSettingsCard(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable
internal fun IllustrationCenterSettingsSection(
    center: IllustrationCenterState,
    state: ImageGenSettingsUiState,
    viewModel: ImageGenSettingsViewModel,
    characterState: ReaderCharacterLibraryState,
    characterViewModel: ReaderCharacterLibraryViewModel,
    onOpenWizard: () -> Unit = {}
) {
    if (!state.isLoaded) return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (center.hasBook) item { VisionSetupCard(center, onOpenWizard) }
        item { AnalysisSettingsCard(center, characterState, characterViewModel) }
        item { ApiSettingsCard(state, viewModel) }
        if (center.hasBook) item { IllustrationCenterAdvancedPanel(center) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisionSetupCard(center: IllustrationCenterState, onOpenWizard: () -> Unit) {
    val policy = center.automationPolicy ?: IllustrationAutomationPolicy()
    IllustrationSettingsCard(
        title = stringResource(R.string.vision_settings_card_title),
        subtitle = stringResource(R.string.vision_settings_card_desc,
            modeLabel(policy.mode), densityLabel(policy.density))
    ) {
        val effective = if (policy.mode == IllustrationAutomationMode.MANUAL) {
            stringResource(R.string.vision_settings_summary_manual)
        } else {
            stringResource(R.string.vision_settings_summary_auto)
        }
        Text(stringResource(R.string.vision_settings_summary_effective) + "：" + effective,
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryTile(stringResource(R.string.vision_settings_summary_mode), modeLabel(policy.mode), Modifier.weight(1f))
                SummaryTile(stringResource(R.string.vision_settings_summary_density), densityLabel(policy.density), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryTile(stringResource(R.string.vision_settings_summary_prefetch),
                    stringResource(R.string.illustration_automation_prefetch_value, policy.preGenerateChapters), Modifier.weight(1f))
            }
        }
        OutlinedButton(onClick = onOpenWizard, enabled = !center.visionSetupSaving,
            modifier = Modifier.fillMaxWidth().testTag("vision-settings-reopen")) {
            Text(stringResource(R.string.vision_settings_reopen))
        }
    }
}

@Composable
private fun SummaryTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun modeLabel(mode: IllustrationAutomationMode): String = stringResource(when (mode) {
    IllustrationAutomationMode.MANUAL -> R.string.illustration_automation_mode_manual
    IllustrationAutomationMode.SMART_ASSISTED -> R.string.illustration_automation_mode_smart
    IllustrationAutomationMode.AUTO_ILLUSTRATION -> R.string.illustration_automation_mode_auto
    IllustrationAutomationMode.IMMERSIVE -> R.string.illustration_automation_mode_immersive
})

@Composable
private fun densityLabel(density: IllustrationDensity): String = stringResource(when (density) {
    IllustrationDensity.MINIMAL -> R.string.illustration_automation_density_minimal
    IllustrationDensity.STANDARD -> R.string.illustration_automation_density_standard
    IllustrationDensity.RICH -> R.string.illustration_automation_density_rich
    IllustrationDensity.COMIC -> R.string.illustration_automation_density_comic
    IllustrationDensity.ADAPTIVE -> R.string.illustration_automation_density_adaptive
    IllustrationDensity.CUSTOM -> R.string.illustration_automation_density_custom
})

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiSettingsCard(state: ImageGenSettingsUiState, viewModel: ImageGenSettingsViewModel) {
    val settings = state.settings
    val activePreset = state.presets.firstOrNull { it.id == settings.activePresetId }
    var baseUrl by remember(settings.activePresetId) { mutableStateOf(settings.baseUrl) }
    var model by remember(settings.activePresetId) { mutableStateOf(settings.model) }
    var size by remember(settings.activePresetId) { mutableStateOf(settings.effectiveSize) }
    var steps by remember(settings.activePresetId) { mutableStateOf(settings.steps.toString()) }
    var sampler by remember(settings.activePresetId) { mutableStateOf(settings.sampler) }
    var scale by remember(settings.activePresetId) { mutableStateOf(String.format(Locale.ROOT, "%.1f", settings.scale)) }
    var apiKey by remember(settings.activePresetId) { mutableStateOf("") }
    IllustrationSettingsCard(
        title = stringResource(R.string.iv2_center_settings_api),
        subtitle = stringResource(R.string.iv2_center_settings_preset) + " · " +
            (activePreset?.name ?: settings.provider.name)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                state.presets.forEach { preset ->
                    FilterChip(selected = preset.id == settings.activePresetId,
                        onClick = { viewModel.applyPreset(preset.id) },
                        label = { Text(preset.name) },
                        modifier = Modifier.testTag("center-preset-${preset.id}"))
                }
            }
            TextButton(onClick = { viewModel.newPreset(ImageApiProvider.NOVELAI, "NovelAI ${state.presets.size + 1}") },
                modifier = Modifier.testTag("center-settings-new-preset")) { Text("＋ 新建") }
        }
        HorizontalDivider()
        FoldSection(
            title = stringResource(R.string.iv2_center_settings_connection),
            summary = "${settings.baseUrl} · ${settings.model} · ${settings.effectiveSize}",
            initiallyExpanded = false,
            bordered = false,
            testTag = "center-settings-connection"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text(stringResource(R.string.iv2_center_settings_base_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("center-settings-base-url"))
                OutlinedTextField(model, { model = it }, label = { Text(stringResource(R.string.iv2_center_settings_model)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("center-settings-model"))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(size, { size = it }, label = { Text(stringResource(R.string.iv2_center_settings_size)) },
                        singleLine = true, modifier = Modifier.weight(1.15f).testTag("center-settings-size"))
                    OutlinedTextField(steps, { steps = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.iv2_center_settings_steps)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.85f).testTag("center-settings-steps"))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(sampler, { sampler = it }, label = { Text(stringResource(R.string.iv2_center_settings_sampler)) },
                        placeholder = { Text("euler", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        singleLine = true, modifier = Modifier.weight(1.15f).testTag("center-settings-sampler"))
                    OutlinedTextField(scale, { scale = it }, label = { Text(stringResource(R.string.iv2_center_settings_scale)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.85f).testTag("center-settings-scale"))
                }
                Button(onClick = {
                    viewModel.setBaseUrl(baseUrl.trim())
                    viewModel.setModel(model.trim())
                    viewModel.setSize(size.trim())
                    steps.toIntOrNull()?.let(viewModel::setSteps)
                    viewModel.setSampler(sampler.trim())
                    scale.toFloatOrNull()?.let(viewModel::setScale)
                    viewModel.saveAllSettings()
                }, modifier = Modifier.fillMaxWidth().testTag("center-settings-save")) {
                    Text(stringResource(R.string.iv2_center_settings_save))
                }
            }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.iv2_center_settings_key),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text(stringResource(if (state.hasApiKey) R.string.iv2_center_settings_key_saved
                    else R.string.iv2_center_settings_key_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.hasApiKey) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.hasApiKey) TextButton(onClick = { viewModel.clearApiKey() }) {
                Text(stringResource(R.string.iv2_center_settings_key_delete))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(apiKey, { apiKey = it }, placeholder = { Text("sk-…") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f).testTag("center-settings-key"))
            FilledTonalButton(onClick = { viewModel.saveApiKey(apiKey); apiKey = "" }, enabled = apiKey.isNotBlank()) {
                Text(stringResource(R.string.iv2_center_settings_key_save))
            }
        }
        state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun AnalysisSettingsCard(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel
) {
    var globalEnabled by remember(state.settings) { mutableStateOf(state.settings.enabled) }
    val override = state.bookOverride
    var useOverride by remember(override) { mutableStateOf(override != null) }
    var bookEnabled by remember(override) { mutableStateOf(override?.enabled ?: state.settings.enabled) }
    IllustrationSettingsCard(
        title = stringResource(R.string.iv2_center_settings_analysis),
        subtitle = stringResource(R.string.iv2_center_settings_analysis_note)
    ) {
        Text(stringResource(R.string.iv2_center_settings_analysis_global),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        SettingSwitchRow(
            title = stringResource(R.string.iv2_center_settings_analysis_enabled),
            checked = globalEnabled,
            enabled = !state.busy,
            tag = "nai-analysis-enabled",
            onCheckedChange = { globalEnabled = it; viewModel.setGlobalSettings(it, true) }
        )
        if (center.hasBook) {
            HorizontalDivider()
            SettingSwitchRow(
                title = stringResource(R.string.iv2_center_settings_analysis_book),
                checked = useOverride,
                enabled = !state.busy,
                tag = "nai-analysis-book-override",
                onCheckedChange = { useOverride = it; viewModel.setBookOverride(it, bookEnabled, true) }
            )
            if (useOverride) {
                SettingSwitchRow(
                    title = stringResource(R.string.iv2_center_settings_analysis_enabled),
                    checked = bookEnabled,
                    enabled = !state.busy,
                    tag = "nai-analysis-book-enabled",
                    onCheckedChange = { bookEnabled = it; viewModel.setBookOverride(true, it, true) }
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
            modifier = Modifier.testTag(tag))
    }
}