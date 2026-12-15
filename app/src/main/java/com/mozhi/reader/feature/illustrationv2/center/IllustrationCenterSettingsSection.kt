package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import java.util.Locale

@Composable
internal fun IllustrationCenterSettingsSection(
    center: IllustrationCenterState,
    state: ImageGenSettingsUiState,
    viewModel: ImageGenSettingsViewModel,
    characterState: ReaderCharacterLibraryState,
    characterViewModel: ReaderCharacterLibraryViewModel
) {
    if (!state.isLoaded) return
    val settings = state.settings
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(stringResource(R.string.iv2_center_settings_title),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        item { ApiSettingsCard(state, viewModel) }
        item { AnalysisSettingsCard(center, characterState, characterViewModel) }
    }
}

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
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.iv2_center_settings_api), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.iv2_center_settings_preset) + " · " +
                (activePreset?.name ?: settings.provider.name), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.presets.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.presets.take(6).forEach { preset ->
                        FilterChip(selected = preset.id == settings.activePresetId,
                            onClick = { viewModel.applyPreset(preset.id) },
                            label = { Text(preset.name) },
                            modifier = Modifier.testTag("center-preset-${preset.id}"))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    viewModel.newPreset(ImageApiProvider.NOVELAI, "NovelAI ${state.presets.size + 1}")
                }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.iv2_center_settings_new_preset))
                }
                Button(onClick = {
                    viewModel.setBaseUrl(baseUrl.trim())
                    viewModel.setModel(model.trim())
                    viewModel.setSize(size.trim())
                    steps.toIntOrNull()?.let(viewModel::setSteps)
                    viewModel.setSampler(sampler.trim())
                    scale.toFloatOrNull()?.let(viewModel::setScale)
                    viewModel.saveAllSettings()
                }, modifier = Modifier.weight(1f).testTag("center-settings-save")) {
                    Text(stringResource(R.string.iv2_center_settings_save))
                }
            }
            OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text(stringResource(R.string.iv2_center_settings_base_url)) },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("center-settings-base-url"))
            OutlinedTextField(model, { model = it }, label = { Text(stringResource(R.string.iv2_center_settings_model)) },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("center-settings-model"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(size, { size = it }, label = { Text(stringResource(R.string.iv2_center_settings_size)) },
                    singleLine = true, modifier = Modifier.weight(1.2f).testTag("center-settings-size"))
                OutlinedTextField(steps, { steps = it }, label = { Text(stringResource(R.string.iv2_center_settings_steps)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.8f).testTag("center-settings-steps"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(sampler, { sampler = it }, label = { Text(stringResource(R.string.iv2_center_settings_sampler)) },
                    singleLine = true, modifier = Modifier.weight(1.2f).testTag("center-settings-sampler"))
                OutlinedTextField(scale, { scale = it }, label = { Text(stringResource(R.string.iv2_center_settings_scale)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(0.8f).testTag("center-settings-scale"))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.iv2_center_settings_key) + " · " + stringResource(
                    if (state.hasApiKey) R.string.iv2_center_settings_key_saved else R.string.iv2_center_settings_key_missing),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (state.hasApiKey) TextButton(onClick = { viewModel.clearApiKey() }) {
                    Text(stringResource(R.string.iv2_center_settings_key_delete))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(apiKey, { apiKey = it }, label = { Text(stringResource(R.string.iv2_center_settings_key)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f).testTag("center-settings-key"))
                Button(onClick = { viewModel.saveApiKey(apiKey); apiKey = "" }, enabled = apiKey.isNotBlank()) {
                    Text(stringResource(R.string.iv2_center_settings_key_save))
                }
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun AnalysisSettingsCard(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel
) {
    var globalEnabled by remember(state.settings) { mutableStateOf(state.settings.enabled) }
    var globalMobile by remember(state.settings) { mutableStateOf(state.settings.allowMobileNetwork) }
    val override = state.bookOverride
    var useOverride by remember(override) { mutableStateOf(override != null) }
    var bookEnabled by remember(override) { mutableStateOf(override?.enabled ?: state.settings.enabled) }
    var bookMobile by remember(override) { mutableStateOf(override?.allowMobileNetwork ?: state.settings.allowMobileNetwork) }
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.iv2_center_settings_analysis), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.iv2_center_settings_analysis_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.iv2_center_settings_analysis_global),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(globalEnabled, { globalEnabled = it; viewModel.setGlobalSettings(it, globalMobile) },
                    enabled = !state.busy, modifier = Modifier.testTag("nai-analysis-enabled"))
                Text(stringResource(R.string.iv2_center_settings_analysis_enabled))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(globalMobile, { globalMobile = it; viewModel.setGlobalSettings(globalEnabled, it) },
                    enabled = !state.busy, modifier = Modifier.testTag("nai-analysis-mobile"))
                Text(stringResource(R.string.iv2_center_settings_analysis_mobile))
            }
            if (center.hasBook) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(useOverride, {
                        useOverride = it
                        viewModel.setBookOverride(it, bookEnabled, bookMobile)
                    }, enabled = !state.busy, modifier = Modifier.testTag("nai-analysis-book-override"))
                    Text(stringResource(R.string.iv2_center_settings_analysis_book))
                }
                if (useOverride) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(bookEnabled, { bookEnabled = it; viewModel.setBookOverride(true, it, bookMobile) },
                            enabled = !state.busy)
                        Text(stringResource(R.string.iv2_center_settings_analysis_enabled))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(bookMobile, { bookMobile = it; viewModel.setBookOverride(true, bookEnabled, it) },
                            enabled = !state.busy)
                        Text(stringResource(R.string.iv2_center_settings_analysis_mobile))
                    }
                }
            }
        }
    }
}
