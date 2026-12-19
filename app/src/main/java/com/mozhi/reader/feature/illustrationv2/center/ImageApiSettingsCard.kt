package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import java.util.Locale

/**
 * 生图接口方案卡片：方案切换、服务商、连接参数、采样字段、Key 与测试连接。
 * 接口方案（横向胶囊）与服务商（双列勾选卡片）彻底分层；连接摘要分两行键值展示，不再单行截断。
 */
@Composable
internal fun ApiSettingsCard(state: ImageGenSettingsUiState, viewModel: ImageGenSettingsViewModel) {
    val settings = state.settings
    val activePreset = state.presets.firstOrNull { it.id == settings.activePresetId }
    val provider = settings.provider
    val providerName = stringResource(providerNameRes(provider))
    var showProviderChooser by remember { mutableStateOf(false) }
    var showDeleteKeyConfirm by remember { mutableStateOf(false) }
    var connectionExpanded by rememberSaveable { mutableStateOf(false) }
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
    val hostSummary = settings.baseUrl.trim().ifBlank { providerName }
    val modelSizeSummary = listOf(settings.model.trim(), settings.effectiveSize.trim())
        .filter(String::isNotBlank).joinToString(" · ")
        .ifBlank { stringResource(R.string.v133_image_gen_summary_empty) }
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
        // 接口方案：单行横向滚动胶囊，带勾选图标，绝不把最后一个方案挤到第二行。
        Text(
            stringResource(R.string.v133_image_gen_section_scheme),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (state.presets.isEmpty()) {
            Text(stringResource(R.string.multiprovider_center_no_presets),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("center-preset-row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.presets.forEach { preset ->
                    PresetPill(
                        name = preset.name,
                        selected = preset.id == settings.activePresetId,
                        tag = "center-preset-${preset.id}",
                        onClick = { viewModel.applyPreset(preset.id) }
                    )
                }
            }
        }
        HorizontalDivider(
            Modifier.padding(top = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
        // 服务商：拉开组间距并换成双列勾选卡片，与上方方案胶囊形态明显区分。
        Text(
            stringResource(R.string.v133_image_gen_section_provider),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            providerChoices.chunked(2).forEach { rowProviders ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowProviders.forEach { option ->
                        ProviderChoiceCard(
                            provider = option,
                            selected = provider == option,
                            tag = "center-provider-${option.name.lowercase()}",
                            onClick = { if (provider != option) viewModel.setProvider(option) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowProviders.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        // 连接参数：两行键值摘要，不再使用单行省略截断主机 / 模型 / 尺寸。
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { connectionExpanded = !connectionExpanded }
                    .padding(vertical = 6.dp).testTag("center-settings-connection"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.iv2_center_settings_connection),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    ConnectionSummaryRow(
                        label = stringResource(R.string.v133_image_gen_summary_host),
                        value = hostSummary,
                        valueTag = "center-settings-summary-host"
                    )
                    ConnectionSummaryRow(
                        label = stringResource(R.string.v133_image_gen_summary_model_size),
                        value = modelSizeSummary,
                        valueTag = "center-settings-summary-model"
                    )
                }
                Icon(
                    if (connectionExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(
                        if (connectionExpanded) R.string.i18n_cleanup_collapse else R.string.i18n_cleanup_expand
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (connectionExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            if (state.hasApiKey) {
                OutlinedButton(
                    onClick = { showDeleteKeyConfirm = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("center-settings-key-delete")
                ) {
                    Text(stringResource(R.string.iv2_center_settings_key_delete), style = MaterialTheme.typography.labelMedium)
                }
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
    if (showDeleteKeyConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteKeyConfirm = false },
            title = { Text(stringResource(R.string.v133_image_gen_delete_key_title)) },
            text = { Text(stringResource(R.string.v133_image_gen_delete_key_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteKeyConfirm = false
                        viewModel.clearApiKey()
                    },
                    modifier = Modifier.testTag("center-settings-key-delete-confirm")
                ) {
                    Text(
                        stringResource(R.string.v133_image_gen_delete_key_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteKeyConfirm = false },
                    modifier = Modifier.testTag("center-settings-key-delete-cancel")
                ) { Text(stringResource(R.string.v133_image_gen_delete_key_cancel)) }
            }
        )
    }
    ModelCatalogDialog(state, viewModel)
}

@Composable
private fun PresetPill(name: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier.testTag(tag).semantics { this.selected = selected }
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (selected) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = stringResource(R.string.v133_image_gen_selected),
                    modifier = Modifier.size(16.dp).testTag("center-preset-selected-check")
                )
            }
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun ProviderChoiceCard(
    provider: ImageApiProvider,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = modifier.testTag(tag).semantics { this.selected = selected }
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = if (selected) stringResource(R.string.v133_image_gen_selected) else null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                stringResource(providerNameRes(provider)),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun ConnectionSummaryRow(label: String, value: String, valueTag: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).testTag(valueTag)
        )
    }
}