package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.media.*
import com.mozhi.reader.feature.illustration.ImageZoomDialog
import com.mozhi.reader.ui.components.*
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ImageServiceAdvancedPage(
    state: ImageGenSettingsUiState,
    baseUrl: CommittedTextFieldState,
    model: CommittedTextFieldState,
    size: CommittedTextFieldState,
    workflow: CommittedTextFieldState,
    afterDrafts: (() -> Unit) -> Unit,
    acceptChanges: () -> Unit,
    viewModel: ImageGenSettingsViewModel,
    onFetchModels: () -> Unit,
    onPresetAction: (ImageServicePresetAction) -> Unit
) {
    val settings = state.settings
    val focus = LocalFocusManager.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    ImagePresetSection(state.presets.firstOrNull { it.id == settings.activePresetId }?.name ?: settings.provider.serviceLabel(),
        state.presets.size, { onPresetAction(ImageServicePresetAction.List) }, { onPresetAction(ImageServicePresetAction.New) })
    TextButton(onClick = { onPresetAction(ImageServicePresetAction.Copy) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.image_service_save_as))
    }
    MoReadSection(title = stringResource(R.string.image_service_connection)) {
        MoReadBlock {
            OutlinedTextField(baseUrl.value, baseUrl::edit, label = { Text("Base URL") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), singleLine = true, shape = shape,
                supportingText = { Text(stringResource(if (settings.provider == ImageApiProvider.NOVELAI)
                    R.string.image_service_novelai_url_hint else R.string.image_service_url_hint)) },
                modifier = Modifier.fillMaxWidth().committedDraft(baseUrl))
            ImageModelField(settings, model, state.modelCatalog.loading, onFetchModels)
        }
    }
    MoReadSection(title = stringResource(R.string.image_service_parameters)) {
        MoReadBlock {
            val sizes = settings.sizeOptions()
            if (sizes.isNotEmpty()) {
                OutlinedTextField(size.value, size::edit, label = { Text(stringResource(R.string.image_service_size)) },
                    placeholder = { Text(settings.effectiveSize) }, singleLine = true, shape = shape,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    supportingText = { Text(stringResource(R.string.image_service_size_hint, sizes.first())) },
                    modifier = Modifier.fillMaxWidth().committedDraft(size))
                ServiceChoice(stringResource(R.string.image_service_common_sizes), settings.effectiveSize, sizes) { value ->
                    afterDrafts { acceptChanges(); viewModel.setSize(value) }
                }
            }
            val aspects = settings.provider.aspectRatioOptions()
            if (aspects.isNotEmpty()) ServiceChoice(stringResource(R.string.image_gen_aspect_ratio),
                settings.aspectRatio.ifBlank { aspects.first() }, aspects) { value -> afterDrafts { viewModel.setAspectRatio(value) } }
            val resolutions = settings.provider.resolutionOptions()
            if (resolutions.isNotEmpty()) ServiceChoice(stringResource(R.string.image_gen_resolution),
                settings.resolution, resolutions, emptyLabel = stringResource(R.string.image_gen_resolution_default)) {
                value -> afterDrafts { viewModel.setResolution(value) }
            }
            if (settings.usesNovelAiDialect()) {
                Text(settings.billingSummary(), style = MaterialTheme.typography.bodySmall)
                if (settings.usesPassThroughRelay()) Text(stringResource(R.string.image_gen_passthrough_hint),
                    style = MaterialTheme.typography.bodySmall)
                else {
                    ServiceChoice(stringResource(R.string.image_service_sampler), settings.sampler.ifBlank { "k_euler_ancestral" },
                        NOVELAI_SAMPLERS) { value -> afterDrafts { viewModel.setSampler(value) } }
                    Text(stringResource(R.string.image_service_sampler_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val maximum = if (settings.usesSafeSizeLock()) ImageApiSettingsStore.FREE_TIER_MAX_STEPS else 50
                    Text(stringResource(R.string.image_service_steps, settings.effectiveSteps(), maximum), style = MaterialTheme.typography.bodySmall)
                    Slider(settings.effectiveSteps().toFloat().coerceIn(10f, maximum.toFloat()),
                        { viewModel.setSteps(it.roundToInt()) }, valueRange = 10f..maximum.toFloat(), steps = (maximum - 11).coerceAtLeast(0))
                    Text(stringResource(R.string.image_service_steps_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.image_service_scale, String.format(Locale.ROOT, "%.1f", settings.scale)),
                        style = MaterialTheme.typography.bodySmall)
                    Slider(settings.scale.coerceIn(1f, 10f), { viewModel.setScale((it * 2).roundToInt() / 2f) }, valueRange = 1f..10f)
                    Text(stringResource(R.string.image_service_scale_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (settings.provider == ImageApiProvider.COMFYUI) {
                Text(stringResource(R.string.image_gen_comfyui_unsupported), color = MaterialTheme.colorScheme.error)
                OutlinedTextField(workflow.value, workflow::edit, label = { Text(stringResource(R.string.image_service_workflow)) },
                    modifier = Modifier.fillMaxWidth().committedDraft(workflow), minLines = 3, maxLines = 8)
            }
        }
    }
    MoReadSection(title = stringResource(R.string.image_service_test)) {
        MoReadBlock {
            OutlinedButton(onClick = { afterDrafts(viewModel::testGenerate) }, enabled = !state.isTesting,
                modifier = Modifier.fillMaxWidth()) {
                if (state.isTesting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(if (state.isTesting) R.string.image_service_testing else R.string.image_service_test))
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            var zoom by remember { mutableStateOf(false) }
            state.testImagePath?.let { path ->
                androidx.compose.foundation.layout.Box {
                    AsyncImage(path, stringResource(R.string.image_service_test_result), contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(shape).clickable { zoom = true })
                    TextButton(onClick = { zoom = true }) { Text(stringResource(R.string.image_service_view_image)) }
                }
                if (zoom) ImageZoomDialog(path, onDismiss = { zoom = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServiceChoice(title: String, current: String, options: List<String>, emptyLabel: String = "", onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { expanded = it }) {
        OutlinedTextField(current.ifBlank { emptyLabel }, {}, readOnly = true, label = { Text(title) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor())
        ExposedDropdownMenu(expanded, { expanded = false }) {
            options.forEach { value -> DropdownMenuItem(text = { Text(value.ifBlank { emptyLabel }) },
                onClick = { expanded = false; onSelect(value) }) }
        }
    }
}
