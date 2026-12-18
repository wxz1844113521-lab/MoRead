package com.mozhi.reader.feature.illustrationv2.center

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.i18n.resolve
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.aspectRatioOptions
import com.mozhi.reader.core.media.resolutionOptions
import com.mozhi.reader.core.media.samplerOptions
import com.mozhi.reader.core.media.sizeOptions
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel

internal val providerChoices = listOf(
    ImageApiProvider.NOVELAI,
    ImageApiProvider.OPENAI_IMAGES,
    ImageApiProvider.OPENAI_CHAT,
    ImageApiProvider.GEMINI,
    ImageApiProvider.GROK,
    ImageApiProvider.SD_WEBUI,
    ImageApiProvider.COMFYUI
)

@StringRes
internal fun providerNameRes(provider: ImageApiProvider): Int = when (provider) {
    ImageApiProvider.NOVELAI -> R.string.multiprovider_center_provider_novelai
    ImageApiProvider.OPENAI_IMAGES -> R.string.multiprovider_center_provider_openai_images
    ImageApiProvider.OPENAI_CHAT -> R.string.multiprovider_center_provider_openai_chat
    ImageApiProvider.GEMINI -> R.string.multiprovider_center_provider_gemini
    ImageApiProvider.GROK -> R.string.multiprovider_center_provider_grok
    ImageApiProvider.SD_WEBUI -> R.string.multiprovider_center_provider_sd_webui
    ImageApiProvider.COMFYUI -> R.string.multiprovider_center_provider_comfyui
}

@StringRes
internal fun providerDescRes(provider: ImageApiProvider): Int = when (provider) {
    ImageApiProvider.NOVELAI -> R.string.multiprovider_center_provider_novelai_desc
    ImageApiProvider.OPENAI_IMAGES -> R.string.multiprovider_center_provider_openai_images_desc
    ImageApiProvider.OPENAI_CHAT -> R.string.multiprovider_center_provider_openai_chat_desc
    ImageApiProvider.GEMINI -> R.string.multiprovider_center_provider_gemini_desc
    ImageApiProvider.GROK -> R.string.multiprovider_center_provider_grok_desc
    ImageApiProvider.SD_WEBUI -> R.string.multiprovider_center_provider_sd_webui_desc
    ImageApiProvider.COMFYUI -> R.string.multiprovider_center_provider_comfyui_desc
}

/** Compact provider chooser shown by the「＋ 新建」action; picking one creates a scheme with a suggested name. */
@Composable
internal fun ProviderChooserDialog(
    presets: List<ImageApiPreset>,
    onDismiss: () -> Unit,
    onPick: (ImageApiProvider, String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.multiprovider_center_choose_provider_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.multiprovider_center_choose_provider_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                providerChoices.forEach { provider ->
                    val name = stringResource(providerNameRes(provider))
                    val description = stringResource(providerDescRes(provider))
                    val nextNumber = presets.count { it.provider == provider } + 1
                    val suggestedName = stringResource(R.string.multiprovider_center_suggested_name, name, nextNumber)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(provider, suggestedName) }
                            .testTag("center-provider-option-${provider.name.lowercase()}")
                    ) {
                        Column(
                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.multiprovider_center_cancel))
            }
        }
    )
}

/** Result dialog for「获取模型列表」: loading, error, empty and selectable model rows. */
@Composable
internal fun ModelCatalogDialog(state: ImageGenSettingsUiState, viewModel: ImageGenSettingsViewModel) {
    val catalog = state.modelCatalog
    if (!catalog.visible) return
    val context = LocalContext.current
    val localizedError = catalog.localizedError
    val catalogError = catalog.error
    AlertDialog(
        onDismissRequest = { viewModel.dismissModelCatalog() },
        title = { Text(stringResource(R.string.multiprovider_center_model_dialog_title)) },
        text = {
            when {
                catalog.loading -> Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.multiprovider_center_model_dialog_loading),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                localizedError != null -> Text(
                    localizedError.resolve(context),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                catalog.models.isEmpty() -> Text(
                    when {
                        !catalogError.isNullOrBlank() ->
                            stringResource(R.string.multiprovider_center_model_dialog_error, catalogError.orEmpty())
                        catalogError != null -> stringResource(R.string.multiprovider_center_model_dialog_failed)
                        else -> stringResource(R.string.multiprovider_center_model_dialog_empty)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (catalogError != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> LazyColumn(
                    Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(catalog.models) { name ->
                        TextButton(
                            onClick = {
                                viewModel.setModel(name)
                                viewModel.dismissModelCatalog()
                            },
                            modifier = Modifier.fillMaxWidth().testTag("center-model-option-$name")
                        ) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.dismissModelCatalog() }) {
                Text(stringResource(R.string.multiprovider_center_close))
            }
        }
    )
}

/** Pixel-size chips for fixed-size providers; aspect-ratio and resolution tiers for Gemini and Grok. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProviderSizeFields(
    provider: ImageApiProvider,
    size: String,
    onSizeChange: (String) -> Unit,
    aspectRatio: String,
    onAspectRatioChange: (String) -> Unit,
    resolution: String,
    onResolutionChange: (String) -> Unit
) {
    val sizes = provider.sizeOptions()
    if (sizes.isNotEmpty()) {
        FieldLabel(stringResource(R.string.multiprovider_center_size))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            sizes.forEach { option ->
                FilterChip(
                    selected = size == option,
                    onClick = { onSizeChange(option) },
                    label = { Text(option) },
                    modifier = Modifier.testTag("center-size-$option")
                )
            }
        }
    }
    val ratios = provider.aspectRatioOptions()
    if (ratios.isNotEmpty()) {
        FieldLabel(stringResource(R.string.multiprovider_center_aspect_ratio))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ratios.forEach { option ->
                FilterChip(
                    selected = aspectRatio.ifBlank { "auto" } == option,
                    onClick = { onAspectRatioChange(if (option == "auto") "" else option) },
                    label = {
                        Text(if (option == "auto") stringResource(R.string.multiprovider_center_aspect_auto) else option)
                    },
                    modifier = Modifier.testTag("center-aspect-$option")
                )
            }
        }
    }
    val resolutions = provider.resolutionOptions()
    if (resolutions.isNotEmpty()) {
        FieldLabel(stringResource(R.string.multiprovider_center_resolution))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            resolutions.forEach { option ->
                FilterChip(
                    selected = resolution == option,
                    onClick = { onResolutionChange(option) },
                    label = {
                        Text(option.ifBlank { stringResource(R.string.multiprovider_center_resolution_default) })
                    },
                    modifier = Modifier.testTag("center-resolution-${option.ifBlank { "default" }}")
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** NovelAI-only sampler, steps, guidance scale and free-tier guard. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelAiSamplingFields(
    sampler: String,
    onSamplerChange: (String) -> Unit,
    steps: String,
    onStepsChange: (String) -> Unit,
    scale: String,
    onScaleChange: (String) -> Unit,
    freeTierOnly: Boolean,
    onFreeTierOnlyChange: (Boolean) -> Unit,
    nativeProtocol: Boolean = true,
    onNativeProtocolChange: (Boolean) -> Unit = {},
    officialHost: Boolean = true
) {
    FieldLabel(stringResource(R.string.multiprovider_center_novelai_sampling))
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ImageApiProvider.NOVELAI.samplerOptions().forEach { option ->
            FilterChip(
                selected = sampler == option,
                onClick = { onSamplerChange(option) },
                label = { Text(option) },
                modifier = Modifier.testTag("center-sampler-$option")
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            steps,
            { onStepsChange(it.filter(Char::isDigit).take(4)) },
            label = { Text(stringResource(R.string.iv2_center_settings_steps)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f).testTag("center-settings-steps")
        )
        OutlinedTextField(
            scale,
            onScaleChange,
            label = { Text(stringResource(R.string.iv2_center_settings_scale)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f).testTag("center-settings-scale")
        )
    }
    if (officialHost && nativeProtocol) {
        var advancedExpanded by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable { advancedExpanded = !advancedExpanded }
                    .padding(vertical = 6.dp)
                    .testTag("center-settings-advanced-connection"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.multiprovider_center_advanced_connection),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (advancedExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(
                        if (advancedExpanded) R.string.i18n_cleanup_collapse else R.string.i18n_cleanup_expand
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (advancedExpanded) NativeProtocolRow(nativeProtocol, onNativeProtocolChange)
        }
    } else {
        NativeProtocolRow(nativeProtocol, onNativeProtocolChange)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                stringResource(R.string.multiprovider_center_free_tier),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.multiprovider_center_free_tier_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = freeTierOnly,
            onCheckedChange = onFreeTierOnlyChange,
            modifier = Modifier.testTag("center-settings-free-tier")
        )
    }
}

/** Shared NovelAI native-protocol toggle; collapsed behind "Advanced connection" for official hosts. */
@Composable
private fun NativeProtocolRow(nativeProtocol: Boolean, onNativeProtocolChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                stringResource(R.string.multiprovider_center_native_protocol),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.multiprovider_center_native_protocol_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = nativeProtocol,
            onCheckedChange = onNativeProtocolChange,
            modifier = Modifier.testTag("center-settings-native-protocol")
        )
    }
}

/** ComfyUI-only workflow JSON editor. */
@Composable
internal fun ComfyUiWorkflowField(workflow: String, onWorkflowChange: (String) -> Unit) {
    OutlinedTextField(
        workflow,
        onWorkflowChange,
        label = { Text(stringResource(R.string.multiprovider_center_workflow)) },
        supportingText = { Text(stringResource(R.string.multiprovider_center_workflow_hint)) },
        minLines = 4,
        maxLines = 8,
        modifier = Modifier.fillMaxWidth().testTag("center-settings-workflow")
    )
}