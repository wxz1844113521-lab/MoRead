@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.util.Locale
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.requiresApiKey
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.SemanticSlot

@Composable
internal fun ImageServiceHome(
    state: ImageGenSettingsUiState,
    imageToImage: Boolean?,
    onSheet: (ImageServiceSheet) -> Unit,
    onFreeTier: (Boolean) -> Unit,
    onAdvanced: () -> Unit,
    onStorage: () -> Unit
) {
    val settings = state.settings
    MoReadSection(tone = SemanticSlot.AI, modifier = Modifier.testTag("image-service-home")) {
        MoReadRow(settings.provider.serviceLabel(), icon = Icons.Outlined.Cloud,
            subtitle = state.presets.firstOrNull { it.id == settings.activePresetId }?.name,
            onClick = { onSheet(ImageServiceSheet.PROVIDER) }, modifier = Modifier.testTag("image-service-provider"))
        MoReadRowDivider()
        MoReadRow(stringResource(R.string.image_model_label), icon = Icons.Outlined.Layers,
            subtitle = settings.model.ifBlank { stringResource(R.string.image_service_model_default) },
            onClick = { onSheet(ImageServiceSheet.MODEL) }, modifier = Modifier.testTag("image-service-model"))
        MoReadRowDivider()
        MoReadRow(stringResource(R.string.image_service_key), icon = Icons.Outlined.Key,
            subtitle = stringResource(when {
                state.hasApiKey -> R.string.image_service_key_configured
                !settings.provider.requiresApiKey() -> R.string.image_gen_key_optional
                else -> R.string.image_gen_key_missing
            }), onClick = { onSheet(ImageServiceSheet.KEY) }, modifier = Modifier.testTag("image-service-key"))
    }
    MoReadSection(tone = SemanticSlot.AI) {
        if (settings.usesNovelAiDialect()) {
            MoReadSwitchRow(stringResource(R.string.image_service_savings), settings.freeTierOnly, onFreeTier,
                icon = Icons.Outlined.Savings, subtitle = stringResource(R.string.image_service_savings_hint),
                modifier = Modifier.testTag("image-service-savings"))
            MoReadRowDivider()
        }
        MoReadRow(stringResource(R.string.image_service_img2img), icon = Icons.Outlined.Image,
            subtitle = stringResource(when (imageToImage) {
                true -> R.string.image_service_img2img_supported
                false -> R.string.image_service_img2img_unsupported
                null -> R.string.image_service_img2img_unconfigured
            }), modifier = Modifier.testTag("image-service-capability"), trailing = {
                if (imageToImage == true) Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            })
        MoReadRowDivider()
        MoReadRow(stringResource(R.string.image_service_prompt_model_title), icon = Icons.Outlined.Tune,
            subtitle = stringResource(R.string.image_service_prompt_model_tip))
    }
    MoReadSection(title = stringResource(R.string.image_service_more)) {
        val paramsSubtitle = if (settings.usesNovelAiDialect()) {
            stringResource(
                R.string.image_service_params_summary,
                settings.effectiveSize,
                settings.effectiveSteps(),
                String.format(Locale.ROOT, "%.1f", settings.scale)
            )
        } else {
            stringResource(R.string.image_service_advanced_hint)
        }
        MoReadNavRow(stringResource(R.string.image_service_advanced), onAdvanced, icon = Icons.Outlined.Tune,
            subtitle = paramsSubtitle, modifier = Modifier.testTag("image-service-advanced"))
        MoReadRowDivider()
        MoReadNavRow(stringResource(R.string.image_api_tab_storage), onStorage, icon = Icons.Outlined.Storage,
            subtitle = stringResource(R.string.image_service_storage_hint), modifier = Modifier.testTag("image-service-storage"))
    }
    state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
internal fun ImageServiceProviderSheet(
    state: ImageGenSettingsUiState,
    onDismiss: () -> Unit,
    onSelect: (ImageApiProvider) -> Unit,
    onPreset: (String) -> Unit
) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.image_service_switch), style = MaterialTheme.typography.titleLarge)
            if (state.presets.isNotEmpty()) {
                Text(stringResource(R.string.image_service_saved_connections), style = MaterialTheme.typography.labelLarge)
                state.presets.forEach { preset ->
                    MoReadRow(preset.name, subtitle = preset.provider.serviceLabel(), onClick = { onPreset(preset.id) },
                        trailing = { if (preset.id == state.settings.activePresetId) Icon(Icons.Outlined.CheckCircle, null) },
                        modifier = Modifier.testTag("image-service-preset-${preset.id}"))
                }
                HorizontalDivider()
            }
            Text(stringResource(R.string.image_service_provider_list), style = MaterialTheme.typography.labelLarge)
            ImageApiProvider.entries.forEach { provider ->
                val badges = buildList {
                    if (provider in state.savedProviders) add(stringResource(R.string.image_service_connection_configured))
                    if (provider in state.savedKeyProviders) add(stringResource(R.string.image_service_key_configured))
                }.joinToString(" · ")
                MoReadRow(provider.serviceLabel(), subtitle = badges.takeIf { it.isNotBlank() }, onClick = { onSelect(provider) },
                    trailing = { if (provider == state.settings.provider) Icon(Icons.Outlined.CheckCircle, null) },
                    modifier = Modifier.testTag("image-service-provider-${provider.name}"))
            }
        }
    }
}

@Composable
internal fun ImageServiceModelSheet(settings: ImageApiSettings, onDismiss: () -> Unit, onFetch: () -> Unit, onSave: (String) -> Unit) {
    var input by remember { mutableStateOf(settings.model) }
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.image_model_choose), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(input, { input = it }, label = { Text(stringResource(R.string.image_model_label)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(stringResource(R.string.image_model_manual_hint)) })
            OutlinedButton(onClick = onFetch, modifier = Modifier.fillMaxWidth().testTag("image-fetch-models")) {
                Text(stringResource(R.string.image_model_fetch))
            }
            Button(onClick = { onSave(input.trim()) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.image_service_apply_model))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.image_model_close)) }
        }
    }
}

@Composable
internal fun ImageServiceKeySheet(state: ImageGenSettingsUiState, onDismiss: () -> Unit, onSave: (String) -> Unit, onDelete: () -> Unit) {
    // Never hydrate the stored key into the editor, saveable state, or semantics.
    var input by remember { mutableStateOf("") }
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.image_service_key), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(input, { input = it }, label = { Text(stringResource(R.string.image_service_key_new)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(), singleLine = true,
                modifier = Modifier.fillMaxWidth(), supportingText = {
                    Text(stringResource(if (state.hasApiKey) R.string.image_gen_key_saved else R.string.image_gen_key_missing))
                })
            state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Button(onClick = { onSave(input) }, enabled = input.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.image_service_key_save))
            }
            if (state.hasApiKey) TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.image_service_key_delete), color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.image_model_close)) }
        }
    }
}

@Composable
internal fun ImageApiProvider.serviceLabel(): String = stringResource(when (this) {
    ImageApiProvider.OPENAI_IMAGES -> R.string.image_gen_provider_openai_images
    ImageApiProvider.OPENAI_CHAT -> R.string.image_gen_provider_openai_chat
    ImageApiProvider.NOVELAI -> R.string.image_gen_provider_novelai
    ImageApiProvider.SD_WEBUI -> R.string.image_gen_provider_sd_webui
    ImageApiProvider.GEMINI -> R.string.image_gen_provider_gemini
    ImageApiProvider.GROK -> R.string.image_gen_provider_grok
    ImageApiProvider.COMFYUI -> R.string.image_gen_provider_comfyui
})
