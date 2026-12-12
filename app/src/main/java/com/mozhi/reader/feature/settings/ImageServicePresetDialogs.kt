package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettingsStore

internal sealed interface ImageServicePresetAction {
    data object List : ImageServicePresetAction
    data object New : ImageServicePresetAction
    data object Copy : ImageServicePresetAction
    data class Rename(val preset: ImageApiPreset) : ImageServicePresetAction
    data class Delete(val preset: ImageApiPreset) : ImageServicePresetAction
}

@Composable
internal fun ImageServicePresetDialogs(
    action: ImageServicePresetAction?, state: ImageGenSettingsUiState, onDismiss: () -> Unit,
    afterDrafts: (() -> Unit) -> Unit, viewModel: ImageGenSettingsViewModel
) {
    var nested by remember { mutableStateOf<ImageServicePresetAction?>(null) }
    val current = nested ?: action
    fun dismiss() { nested = null; onDismiss() }
    when (current) {
        ImageServicePresetAction.List -> ImagePresetListDialog(state.presets, state.settings.activePresetId,
            providerLabel = { it.serviceLabel() }, onActivate = { preset ->
                afterDrafts { dismiss(); viewModel.applyPreset(preset.id) }
            }, onEdit = { preset -> afterDrafts { dismiss(); viewModel.applyPreset(preset.id) } },
            onRename = { nested = ImageServicePresetAction.Rename(it) },
            onDelete = { nested = ImageServicePresetAction.Delete(it) }, onDismiss = ::dismiss)
        is ImageServicePresetAction.Delete -> AlertDialog(onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.image_service_delete_title, current.preset.name)) },
            text = { Text(stringResource(R.string.image_service_delete_hint)) },
            confirmButton = { TextButton(onClick = { afterDrafts { dismiss(); viewModel.deletePreset(current.preset.id) } }) {
                Text(stringResource(R.string.image_service_delete))
            } }, dismissButton = { TextButton(onClick = ::dismiss) { Text(stringResource(R.string.image_service_cancel)) } })
        null -> Unit
        else -> ServicePresetNameDialog(current, state, ::dismiss) { name, provider ->
            afterDrafts {
                when (current) {
                    ImageServicePresetAction.New -> viewModel.newPreset(provider, name)
                    ImageServicePresetAction.Copy -> viewModel.savePreset(name)
                    is ImageServicePresetAction.Rename -> viewModel.renamePreset(current.preset.id, name)
                    else -> Unit
                }
                dismiss()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServicePresetNameDialog(
    action: ImageServicePresetAction, state: ImageGenSettingsUiState, onDismiss: () -> Unit,
    onConfirm: (String, ImageApiProvider) -> Unit
) {
    val initial = (action as? ImageServicePresetAction.Rename)?.preset?.name
        ?: ImageApiSettingsStore.suggestedPresetName(state.settings.provider, state.presets)
    var name by remember(action) { mutableStateOf(initial) }
    var provider by remember(action) { mutableStateOf(state.settings.provider) }
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(when (action) {
        ImageServicePresetAction.New -> R.string.image_service_new_connection
        is ImageServicePresetAction.Rename -> R.string.image_service_rename_connection
        else -> R.string.image_service_save_as
    })) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.image_service_connection_name)) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (action == ImageServicePresetAction.New) ExposedDropdownMenuBox(expanded, { expanded = it }) {
                OutlinedTextField(provider.serviceLabel(), {}, readOnly = true,
                    label = { Text(stringResource(R.string.image_service_provider_list)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor())
                ExposedDropdownMenu(expanded, { expanded = false }) {
                    ImageApiProvider.entries.forEach { option -> DropdownMenuItem(text = { Text(option.serviceLabel()) },
                        onClick = { provider = option; expanded = false }) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { onConfirm(name.trim(), provider) }, enabled = name.isNotBlank()) {
        Text(stringResource(R.string.image_service_save))
    } }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.image_service_cancel)) } })
}
