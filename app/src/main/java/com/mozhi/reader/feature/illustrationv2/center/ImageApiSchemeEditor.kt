package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import java.io.File
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.LinkedDirectorModes
import com.mozhi.reader.core.media.defaultBaseUrl
import com.mozhi.reader.core.media.defaultModel
import com.mozhi.reader.core.media.isOfficialNovelAiHost
import com.mozhi.reader.core.media.requiresModel
import com.mozhi.reader.core.media.resolutionOptions
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.theme.SemanticSlot
import java.util.Locale

/** Level-2 scheme editor: cohesive single-page form with a sticky bottom Test + Save bar. */
@Composable
internal fun ImageApiSchemeEditor(
    preset: ImageApiPreset?,
    state: ImageGenSettingsUiState,
    viewModel: ImageGenSettingsViewModel,
    stylePresets: List<StylePreset>,
    stPresets: List<StPresetDocument>,
    onBack: () -> Unit
) {
    val initialSettings = state.settings
    var name by remember(preset?.id) { mutableStateOf(preset?.name.orEmpty()) }
    var provider by remember(preset?.id) { mutableStateOf(initialSettings.provider) }
    var baseUrl by remember(preset?.id) { mutableStateOf(initialSettings.baseUrl) }
    var model by remember(preset?.id) { mutableStateOf(initialSettings.model) }
    var size by remember(preset?.id) { mutableStateOf(initialSettings.effectiveSize) }
    var aspectRatio by remember(preset?.id) { mutableStateOf(initialSettings.aspectRatio) }
    var resolution by remember(preset?.id) {
        mutableStateOf(initialSettings.resolution.ifBlank { initialSettings.provider.resolutionOptions().firstOrNull().orEmpty() })
    }
    var steps by remember(preset?.id) { mutableIntStateOf(initialSettings.steps.coerceIn(1, 50)) }
    var scale by remember(preset?.id) { mutableFloatStateOf(initialSettings.scale.coerceIn(1f, 10f)) }
    var sampler by remember(preset?.id) {
        mutableStateOf(initialSettings.sampler.ifBlank { "k_euler_ancestral" })
    }
    var freeTierOnly by remember(preset?.id) { mutableStateOf(initialSettings.freeTierOnly) }
    var nativeProtocol by remember(preset?.id) { mutableStateOf(initialSettings.novelAiNativeProtocol) }
    var sfwOnly by remember(preset?.id) { mutableStateOf(initialSettings.sfwOnly) }
    var workflow by remember(preset?.id) { mutableStateOf(initialSettings.workflow) }
    var linkedStyleId by remember(preset?.id) { mutableStateOf(initialSettings.linkedStylePresetId) }
    var linkedDirectorMode by remember(preset?.id) { mutableStateOf(initialSettings.linkedDirectorMode) }
    var linkedStId by remember(preset?.id) { mutableStateOf(initialSettings.linkedStPresetId) }
    var apiKey by remember(preset?.id) { mutableStateOf("") }
    var keyVisible by remember(preset?.id) { mutableStateOf(false) }
    var clearKeyPending by remember(preset?.id) { mutableStateOf(false) }
    var showProviderPicker by remember { mutableStateOf(false) }
    var showStylePicker by remember { mutableStateOf(false) }
    var showDirectorPicker by remember { mutableStateOf(false) }
    var showStepsWheel by remember { mutableStateOf(false) }
    var showScaleWheel by remember { mutableStateOf(false) }
    var showSamplerWheel by remember { mutableStateOf(false) }
    var showDeleteKeyConfirm by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var lowFreqExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(state.settings.model) { if (state.settings.activePresetId == preset?.id) model = state.settings.model }

    val hasUnsavedChanges = name.trim() != preset?.name.orEmpty().trim() ||
        provider != initialSettings.provider ||
        baseUrl.trim() != initialSettings.baseUrl.trim() ||
        model.trim() != initialSettings.model.trim() ||
        size.trim() != initialSettings.effectiveSize.trim() ||
        aspectRatio.trim() != initialSettings.aspectRatio.trim() ||
        steps != initialSettings.steps.coerceIn(1, 50) ||
        scale != initialSettings.scale.coerceIn(1f, 10f) ||
        sampler.trim() != initialSettings.sampler.ifBlank { "k_euler_ancestral" }.trim() ||
        freeTierOnly != initialSettings.freeTierOnly ||
        nativeProtocol != initialSettings.novelAiNativeProtocol ||
        sfwOnly != initialSettings.sfwOnly ||
        workflow != initialSettings.workflow ||
        linkedStyleId != initialSettings.linkedStylePresetId ||
        linkedDirectorMode != initialSettings.linkedDirectorMode ||
        linkedStId != initialSettings.linkedStPresetId ||
        apiKey.isNotBlank() ||
        clearKeyPending

    val handleBack: () -> Unit = {
        if (hasUnsavedChanges) showUnsavedDialog = true else onBack()
    }
    BackHandler { handleBack() }

    fun buildDraftSettings(): ImageApiSettings = state.settings.copy(
        provider = provider,
        baseUrl = baseUrl.trim(),
        model = model.trim(),
        size = size.trim(),
        aspectRatio = aspectRatio.trim(),
        resolution = resolution.trim(),
        steps = steps,
        scale = scale,
        sampler = sampler.trim(),
        freeTierOnly = freeTierOnly,
        novelAiNativeProtocol = nativeProtocol,
        sfwOnly = sfwOnly,
        workflow = workflow,
        linkedStylePresetId = linkedStyleId,
        linkedDirectorMode = linkedDirectorMode,
        linkedStPresetId = linkedStId
    )

    val providerName = stringResource(providerNameRes(provider))
    val linkedStyleLabel = linkedStyleId?.let { id ->
        stylePresets.firstOrNull { it.id == id }?.let { stylePresetName(it) }
    } ?: stringResource(R.string.v1398_scheme_link_none)
    val linkedDirectorLabel = when {
        linkedDirectorMode == LinkedDirectorModes.BUILTIN -> stringResource(R.string.v139_recipe_mode_builtin)
        linkedDirectorMode == LinkedDirectorModes.ST && linkedStId != null ->
            stPresets.firstOrNull { it.id == linkedStId }?.name ?: stringResource(R.string.v1398_scheme_link_none)
        else -> stringResource(R.string.v1398_scheme_link_none)
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("scheme-editor-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = handleBack, modifier = Modifier.testTag("scheme-editor-back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.image_service_back))
            }
            Text(
                text = stringResource(R.string.v1398_scheme_editor_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }

        // Card 1: Basics + encrypted multi-key pool
        MoReadSection(title = stringResource(R.string.v1398_scheme_card_basic), icon = Icons.Outlined.Hub, tone = SemanticSlot.AI) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.v1398_scheme_name_label), maxLines = 1) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("scheme-editor-name")
                )
            }
            MoReadRowDivider(inset = 14.dp)
            MoReadRow(
                title = stringResource(R.string.pb_provider_row_title),
                subtitle = providerName,
                onClick = { showProviderPicker = true },
                modifier = Modifier.testTag("center-provider-row")
            )
            if (provider != ImageApiProvider.PIXIV) {
                MoReadRowDivider(inset = 14.dp)
                val poolEntries = preset?.id?.let { state.keyPoolByPresetId[it] }.orEmpty()
                ImageApiKeyPoolSection(
                    provider = provider,
                    entries = poolEntries,
                    hasFallbackKey = state.hasApiKey,
                    clearKeyPending = clearKeyPending,
                    rawInput = apiKey,
                    keyVisible = keyVisible,
                    onInputChange = { apiKey = it; if (it.isNotBlank()) clearKeyPending = false },
                    onToggleVisible = { keyVisible = !keyVisible },
                    onAddKeys = {
                        val toAdd = apiKey
                        if (toAdd.isNotBlank()) {
                            clearKeyPending = false
                            viewModel.addKeysToPool(toAdd, preset?.id)
                            apiKey = ""
                        }
                    },
                    onRemoveKey = { keyHash -> viewModel.removeKeyFromPool(keyHash, preset?.id) },
                    onRequestClearAll = { showDeleteKeyConfirm = true }
                )
            }
        }

        if (provider == ImageApiProvider.PIXIV) {
            PixivSchemeEditorSection(
                proxyBaseUrl = baseUrl,
                onProxyBaseUrlChange = { baseUrl = it },
                apiKeyAlias = buildDraftSettings().apiKeyAlias,
                hasSavedCookie = state.hasApiKey,
                keyRevision = state.keyRevision,
                cookieInput = apiKey,
                cookieVisible = keyVisible,
                clearCookiePending = clearKeyPending,
                onCookieInputChange = { apiKey = it; if (it.isNotBlank()) clearKeyPending = false },
                onToggleCookieVisible = { keyVisible = !keyVisible },
                onClearCookie = { showDeleteKeyConfirm = true },
                hasUnsavedConnectionChanges = baseUrl.trim() != initialSettings.baseUrl.trim() ||
                    apiKey.isNotBlank() ||
                    clearKeyPending
            )
        } else {
        // Card 2: Endpoint & model with inline "Pick model"
        MoReadSection(title = stringResource(R.string.v1398_scheme_card_endpoint), icon = Icons.Outlined.Settings, tone = SemanticSlot.AI) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(stringResource(R.string.iv2_center_settings_base_url), maxLines = 1) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("center-settings-base-url")
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text(stringResource(R.string.iv2_center_settings_model), maxLines = 1) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    trailingIcon = {
                        TextButton(
                            onClick = { viewModel.fetchModelCatalog(preset?.id, provider) },
                            enabled = !state.modelCatalog.loading,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("center-settings-fetch-models")
                        ) {
                            Text(stringResource(R.string.v1398_scheme_pick_model_btn), style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("center-settings-model")
                )
                if (!provider.requiresModel()) {
                    Text(
                        stringResource(R.string.multiprovider_center_local_model_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Card 3: Dimensions & wheel parameters
        MoReadSection(title = stringResource(R.string.v1398_scheme_card_params), icon = Icons.Outlined.Tune, tone = SemanticSlot.AI) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ProviderSizeFields(provider, size, { size = it }, aspectRatio, { aspectRatio = it }, resolution, { resolution = it })
                if (provider == ImageApiProvider.NOVELAI) {
                    val officialHost = isOfficialNovelAiHost(baseUrl)
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.iv2_center_settings_steps),
                        valueText = steps.toString(),
                        onClick = { showStepsWheel = true },
                        modifier = Modifier.testTag("scheme-editor-steps-row")
                    )
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.iv2_center_settings_scale),
                        valueText = String.format(Locale.ROOT, "%.1f", scale),
                        onClick = { showScaleWheel = true },
                        modifier = Modifier.testTag("scheme-editor-scale-row")
                    )
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.v1398_scheme_sampler_label),
                        valueText = sampler,
                        onClick = { showSamplerWheel = true },
                        modifier = Modifier.testTag("scheme-editor-sampler-row")
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.multiprovider_center_free_tier), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(stringResource(R.string.multiprovider_center_free_tier_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = freeTierOnly, onCheckedChange = { freeTierOnly = it }, modifier = Modifier.testTag("center-settings-free-tier"))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.multiprovider_center_native_protocol), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(stringResource(R.string.multiprovider_center_native_protocol_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = nativeProtocol ?: officialHost, onCheckedChange = { nativeProtocol = it }, modifier = Modifier.testTag("center-settings-native-protocol"))
                    }
                }
                if (provider == ImageApiProvider.COMFYUI) {
                    ComfyUiWorkflowField(workflow, { workflow = it })
                }
                Row(
                    Modifier.fillMaxWidth().clickable { lowFreqExpanded = !lowFreqExpanded }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.v1398_scheme_advanced_toggle),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(if (lowFreqExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                }
                if (lowFreqExpanded) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.v1398_scheme_sfw_only), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = sfwOnly, onCheckedChange = { sfwOnly = it }, modifier = Modifier.testTag("scheme-editor-sfw-only"))
                    }
                }
            }
        }

        // Card 4: Optional linked style / director
        MoReadSection(title = stringResource(R.string.v1398_scheme_card_links), icon = Icons.Outlined.Link, tone = SemanticSlot.KNOWLEDGE) {
            MoReadRow(
                title = stringResource(R.string.v1398_scheme_link_style_title),
                subtitle = linkedStyleLabel,
                onClick = { showStylePicker = true },
                modifier = Modifier.testTag("scheme-editor-link-style")
            )
            MoReadRowDivider(inset = 14.dp)
            MoReadRow(
                title = stringResource(R.string.v1398_scheme_link_director_title),
                subtitle = linkedDirectorLabel,
                onClick = { showDirectorPicker = true },
                modifier = Modifier.testTag("scheme-editor-link-director")
            )
        }
        }

        val testFile = state.testImagePath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::isFile)
        if (testFile != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth().testTag("scheme-editor-test-preview")
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.v146_scheme_test_preview_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    AsyncImage(
                        model = testFile,
                        contentDescription = stringResource(R.string.v146_scheme_test_preview_title),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                    )
                }
            }
        }

        // Sticky bottom action bar: Test + Save Scheme
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("scheme-editor-action-bar")
        ) {
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        viewModel.saveSchemeDraft(preset?.id, name, buildDraftSettings(), apiKey.takeIf(String::isNotBlank), clearKeyPending)
                        apiKey = ""
                        clearKeyPending = false
                        viewModel.testGenerate()
                    },
                    enabled = !state.isTesting,
                    modifier = Modifier.weight(1f).testTag("center-settings-test")
                ) {
                    Text(
                        stringResource(if (state.isTesting) R.string.multiprovider_center_testing else R.string.v146_scheme_test_generate_paid),
                        maxLines = 1
                    )
                }
                Button(
                    onClick = {
                        viewModel.saveSchemeDraft(preset?.id, name, buildDraftSettings(), apiKey.takeIf(String::isNotBlank), clearKeyPending)
                        apiKey = ""
                        clearKeyPending = false
                    },
                    modifier = Modifier.weight(1f).testTag("center-settings-save")
                ) {
                    Text(stringResource(R.string.v1398_scheme_save_btn))
                }
            }
        }
    }

    if (showProviderPicker) {
        ProviderPickerDialog(provider, { showProviderPicker = false }) { chosen ->
            showProviderPicker = false
            if (chosen != provider) {
                val prevDefaultHost = provider.defaultBaseUrl()
                val prevDefaultModel = provider.defaultModel()
                if (baseUrl.isBlank() || baseUrl.trim() == prevDefaultHost) baseUrl = chosen.defaultBaseUrl()
                if (model.isBlank() || model.trim() == prevDefaultModel) model = chosen.defaultModel()
                provider = chosen
                viewModel.setProvider(chosen)
            }
        }
    }
    if (showStylePicker) {
        LinkedStylePickerDialog(stylePresets, linkedStyleId, { showStylePicker = false }) {
            linkedStyleId = it; showStylePicker = false
        }
    }
    if (showDirectorPicker) {
        LinkedDirectorPickerDialog(stPresets, linkedDirectorMode, linkedStId, { showDirectorPicker = false }) { mode, stId ->
            linkedDirectorMode = mode; linkedStId = stId; showDirectorPicker = false
        }
    }
    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text(stringResource(R.string.v146_scheme_unsaved_title)) },
            text = { Text(stringResource(R.string.v146_scheme_unsaved_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnsavedDialog = false
                        viewModel.saveSchemeDraft(preset?.id, name, buildDraftSettings(), apiKey.takeIf(String::isNotBlank), clearKeyPending)
                        apiKey = ""; clearKeyPending = false; onBack()
                    },
                    modifier = Modifier.testTag("scheme-editor-unsaved-save")
                ) { Text(stringResource(R.string.v146_scheme_unsaved_save)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showUnsavedDialog = false; onBack() },
                    modifier = Modifier.testTag("scheme-editor-unsaved-discard")
                ) { Text(stringResource(R.string.v146_scheme_unsaved_discard), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
    SchemeEditorWheelsAndDialogs(
        provider = provider, freeTierOnly = freeTierOnly, steps = steps, scale = scale, sampler = sampler,
        showStepsWheel = showStepsWheel, showScaleWheel = showScaleWheel, showSamplerWheel = showSamplerWheel,
        showDeleteKeyConfirm = showDeleteKeyConfirm,
        onStepsDismiss = { showStepsWheel = false }, onStepsConfirm = { steps = it; showStepsWheel = false },
        onScaleDismiss = { showScaleWheel = false }, onScaleConfirm = { scale = it; showScaleWheel = false },
        onSamplerDismiss = { showSamplerWheel = false }, onSamplerConfirm = { sampler = it; showSamplerWheel = false },
        onDeleteKeyDismiss = { showDeleteKeyConfirm = false },
        onDeleteKeyConfirm = { showDeleteKeyConfirm = false; clearKeyPending = true; viewModel.clearApiKey() }
    )
}
