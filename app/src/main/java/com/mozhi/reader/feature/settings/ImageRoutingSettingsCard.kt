package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ui.components.imagePurposeLabel

@Composable
internal fun ImageRoutingSettingsCard(state: ImageGenSettingsUiState, viewModel: ImageGenSettingsViewModel,
    afterDrafts: (() -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val routing = state.dispatchSettings.routing
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { expanded = !expanded }) { Text(stringResource(R.string.image_routing_title)) }
        if (routing.invalid) Text(stringResource(R.string.image_routing_blocked), color = MaterialTheme.colorScheme.error)
        if (expanded) {
            Text(stringResource(R.string.image_routing_hint), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.image_routing_sfw_only), Modifier.weight(1f))
                Switch(state.settings.isSfwOnly, { enabled -> afterDrafts { viewModel.setSfwOnly(enabled) } },
                    enabled = !isKnownSfwImageEndpoint(state.settings.baseUrl))
            }
            Text(stringResource(R.string.image_routing_sfw_hint), style = MaterialTheme.typography.bodySmall)
            ImagePurpose.entries.forEach { purpose ->
                val rule = routing.purposes[purpose] ?: ImagePurposeRule()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(imagePurposeLabel(purpose), Modifier.weight(1f))
                    Switch(rule.enabled, { enabled -> afterDrafts { viewModel.setPurposeEnabled(purpose, enabled) } })
                }
                if (rule.enabled) {
                    if (rule.presetIds.isEmpty()) Text(stringResource(R.string.image_routing_empty), color = MaterialTheme.colorScheme.error)
                    state.presets.forEach { preset ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(preset.id in rule.presetIds, { afterDrafts { viewModel.togglePurposePreset(purpose, preset.id) } })
                            Text("${preset.name} · ${preset.profile.model.ifBlank { stringResource(R.string.image_dispatch_default_model) }}")
                        }
                    }
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.image_routing_nsfw_pool), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.image_routing_nsfw_hint), style = MaterialTheme.typography.bodySmall)
            state.presets.forEach { preset ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(preset.id in routing.nsfwPresetIds && !preset.profile.isSfwOnly,
                        { afterDrafts { viewModel.toggleNsfwPreset(preset.id) } }, enabled = !preset.profile.isSfwOnly)
                    Text(if (preset.profile.isSfwOnly) "${preset.name} · ${stringResource(R.string.image_routing_sfw_only)}" else preset.name)
                }
            }
        }
    }
}
