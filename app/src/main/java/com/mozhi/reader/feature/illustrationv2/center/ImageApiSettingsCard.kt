package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.aspectRatioOptions
import com.mozhi.reader.core.media.requiresApiKey
import com.mozhi.reader.core.media.requiresModel
import com.mozhi.reader.core.media.resolutionOptions
import com.mozhi.reader.core.media.sizeOptions
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import java.util.Locale

/**
 * 生图接口方案卡片：方案切换、服务商、连接参数、采样字段、Key 与测试连接。
 * 主入口独立为 `image-gen-settings` 页，本书设置抽屉只保留一行方案快切。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApiSettingsCard(state: ImageGenSettingsUiState, viewModel: ImageGenSettingsViewModel) {
    val settings = state.settings
    val activePreset = state.presets.firstOrNull { it.id == settings.activePresetId }
    val provider = settings.provider
    val providerName = stringResource(providerNameRes(provider))
    var showProviderChooser by remember { mutableStateOf(false) }
    var baseUrl by remember(settings.activePresetId, provider) { mutableStateOf(settings.baseUrl) }
    var model by remember(settings.activePresetId, provider) { mutableStateOf(settings.model) }
    var size by remember(settings.activePresetId, provider) { mutableStateOf(settings.effectiveSize) }
    var steps by remember(settings.activePresetId, provider) { mutableStateOf(settings.steps.toString()) }
    var sampler by remember(settings.activePresetId, provider) {
        mutableStateOf(if (provider == ImageApiProvider.NOVELAI) {
            settings.sampler.ifBlank { "k_euler_ancestral" }
        } else settings.sampler)
    }
    var scale by remember(settings.activePresetId, provider) {
        mutableStateOf(String.format(Locale.ROOT, "%.1f", settings.scale))
    }
    var aspectRatio by remember(settings.activePresetId, provider) { mutableStateOf(settings.aspectRatio) }
    var resolution by remember(settings.activePresetId, provider) {
        mutableStateOf(settings.resolution.ifBlank { provider.resolutionOptions().firstOrNull().orEmpty() })
    }
    var workflow by remember(settings.activePresetId, provider) { mutableStateOf(settings.workflow) }
    var freeTierOnly by remember(settings.activePresetId, provider) { mutableStateOf(settings.freeTierOnly) }
    var nativeProtocol by remember(settings.activePresetId, provider) { mutableStateOf(settings.novelAiNativeProtocol) }
    var apiKey by remember(settings.activePresetId) { mutableStateOf("") }
    LaunchedEffect(settings.model) { model = settings.model }
    fun applyFields() {
        viewModel.setBaseUrl(baseUrl.trim())
        viewModel.setModel(model.trim())
        if (provider.sizeOptions().isNotEmpty()) viewModel.setSize(size.trim())
        if (provider.aspectRatioOptions().isNotEmpty()) {
            viewModel.setAspectRatio(aspectRatio.trim())
            viewModel.setResolution(resolution.trim())
        }
        if (provider == ImageApiProvider.NOVELAI) {
            viewModel.setFreeTierOnly(freeTierOnly)
            viewModel.setNovelAiNativeProtocol(nativeProtocol)
            steps.toIntOrNull()?.let(viewModel::setSteps)
            viewModel.setSampler(sampler.trim())
            scale.toFloatOrNull()?.let(viewModel::setScale)
        }
        if (provider == ImageApiProvider.COMFYUI) viewModel.setWorkflow(workflow)
    }
    IllustrationSettingsCard(
        title = stringResource(R.string.multiprovider_center_title),
        subtitle = activePreset?.name ?: providerName,
        trailing = {
            TextButton(
                onClick = { showProviderChooser = true },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.testTag("center-settings-new-preset")
            ) { Text(stringResource(R.string.i18n_cleanup_create_new), style = MaterialTheme.typography.labelMedium) }
        }
    ) {
        if (state.presets.isEmpty()) {
            Text(stringResource(R.string.multiprovider_center_no_presets),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.presets.forEach { preset ->
                    FilterChip(selected = preset.id == settings.activePresetId,
                        onClick = { viewModel.applyPreset(preset.id) },
                        label = { Text(preset.name, maxLines = 1) },
                        modifier = Modifier.testTag("center-preset-${preset.id}"))
                }
            }
        }
        Text(stringResource(R.string.multiprovider_center_provider_switch),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            providerChoices.forEach { option ->
                FilterChip(selected = provider == option,
                    onClick = { if (provider != option) viewModel.setProvider(option) },
                    label = { Text(stringResource(providerNameRes(option)), maxLines = 1) },
                    modifier = Modifier.testTag("center-provider-${option.name.lowercase()}"))
            }
        }
        FoldSection(
            title = stringResource(R.string.iv2_center_settings_connection),
            summary = listOf(settings.baseUrl, settings.model, settings.effectiveSize)
                .filter(String::isNotBlank).joinToString(" · ").ifBlank { providerName },
            initiallyExpanded = false,
            bordered = false,
            testTag = "center-settings-connection"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text(stringResource(R.string.iv2_center_settings_base_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("center-settings-base-url"))
                OutlinedTextField(model, { model = it }, label = { Text(stringResource(R.string.iv2_center_settings_model)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("center-settings-model"))
                if (!provider.requiresModel()) {
                    Text(stringResource(R.string.multiprovider_center_local_model_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = { viewModel.fetchModelCatalog(settings.activePresetId, provider) },
                        enabled = !state.modelCatalog.loading,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("center-settings-fetch-models")
                    ) { Text(stringResource(R.string.multiprovider_center_fetch_models), style = MaterialTheme.typography.labelMedium) }
                }
                ProviderSizeFields(provider, size, { size = it }, aspectRatio, { aspectRatio = it }, resolution, { resolution = it })
                if (provider == ImageApiProvider.NOVELAI) {
                    val officialHost = com.mozhi.reader.core.media.isOfficialNovelAiHost(baseUrl)
                    NovelAiSamplingFields(sampler, { sampler = it }, steps, { steps = it }, scale, { scale = it },
                        freeTierOnly, { freeTierOnly = it },
                        nativeProtocol = nativeProtocol ?: officialHost,
                        onNativeProtocolChange = { nativeProtocol = it },
                        officialHost = officialHost)
                }
                if (provider == ImageApiProvider.COMFYUI) {
                    ComfyUiWorkflowField(workflow, { workflow = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { applyFields(); viewModel.testGenerate() },
                        enabled = !state.isTesting,
                        modifier = Modifier.weight(1f).testTag("center-settings-test")
                    ) {
                        Text(stringResource(if (state.isTesting) R.string.multiprovider_center_testing
                            else R.string.multiprovider_center_test_connection),
                            style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = { applyFields(); viewModel.saveAllSettings() },
                        modifier = Modifier.weight(1f).testTag("center-settings-save")
                    ) { Text(stringResource(R.string.iv2_center_settings_save), style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(stringResource(R.string.iv2_center_settings_key),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(if (state.hasApiKey) R.string.iv2_center_settings_key_saved
                    else R.string.iv2_center_settings_key_missing),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.hasApiKey) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.hasApiKey) TextButton(onClick = { viewModel.clearApiKey() },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.testTag("center-settings-key-delete")) {
                Text(stringResource(R.string.iv2_center_settings_key_delete), style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(apiKey, { apiKey = it }, placeholder = { Text(stringResource(R.string.i18n_cleanup_enter_new_key_to_replace), style = MaterialTheme.typography.bodyMedium) },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f).testTag("center-settings-key"))
            FilledTonalButton(onClick = { viewModel.saveApiKey(apiKey); apiKey = "" }, enabled = apiKey.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(44.dp)) {
                Text(stringResource(R.string.iv2_center_settings_key_save), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (!provider.requiresApiKey()) {
            Text(stringResource(R.string.image_gen_key_optional),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (showProviderChooser) {
        ProviderChooserDialog(
            presets = state.presets,
            onDismiss = { showProviderChooser = false },
            onPick = { chosen, suggestedName ->
                showProviderChooser = false
                viewModel.newPreset(chosen, suggestedName)
            }
        )
    }
    ModelCatalogDialog(state, viewModel)
}