package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ai.novel.workbenchSize
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkbenchGenerationPanel(viewModel: NovelWorkbenchViewModel, onSubmitted: () -> Unit = {}) {
    val items by viewModel.generationPlan.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val current by viewModel.imageConfig.collectAsStateWithLifecycle()
    val templates by viewModel.creativeTemplates.collectAsStateWithLifecycle()
    val categories by viewModel.categoryModels.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val suggestion by viewModel.promptSuggestion.collectAsStateWithLifecycle()
    if (items.isEmpty()) return
    var selected by remember(items.map { it.task.id }) { mutableIntStateOf(0) }
    val item = items[selected.coerceIn(items.indices)]
    val draft = item.draft
    val preset = presets.firstOrNull { it.id == draft.presetId }
    val resolved by produceState<com.mozhi.reader.ai.media.ImageGenerationChannel?>(null, draft.presetId, current, presets) { value = viewModel.generationChannel(draft.presetId) }
    val cfg = resolved?.resolved?.settings ?: preset?.let { p -> p.profile.let { profile -> ImageApiSettings(p.provider, profile.baseUrl, profile.model,
        steps = profile.steps, sampler = profile.sampler, scale = profile.scale, freeTierOnly = profile.freeTierOnly, aspectRatio = profile.aspectRatio, resolution = profile.resolution) } } ?: current
    val effectiveCfg = cfg.copy(aspectRatio = draft.aspectRatio.ifBlank { cfg.aspectRatio }, resolution = draft.resolution.ifBlank { cfg.resolution })
    val supportsNegative = cfg.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) || isNovelAiDialectModel(cfg.model)
    val supportsSeed = resolved?.resolved?.client?.capabilities?.seed ?: (cfg.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) || isNovelAiDialectModel(cfg.model))
    val supportsImageToImage = resolved?.resolved?.client?.capabilities?.imageToImage
        ?: (preset?.provider == ImageApiProvider.GEMINI || preset?.provider == ImageApiProvider.GROK)
    val acceptedAdvice = remember(items.map { it.task.id }) { mutableStateMapOf<String, String>() }
    var showScheme by remember(selected) { mutableStateOf(false) }
    var schemeSection by remember(selected) { mutableIntStateOf(0) }
    var zoomPath by remember(selected, draft.sourceImagePath) { mutableStateOf<String?>(null) }
    MoReadBottomSheet(onDismissRequest = { if (!busy) viewModel.closeGeneration() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Surface(Modifier.fillMaxWidth().heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .88f)) {
            Column(Modifier.padding(horizontal = 18.dp).imePadding()) {
                Text(stringResource(R.string.wb_generation_panel), style = MaterialTheme.typography.titleLarge)
                Text("${selected + 1}/${items.size} · ${item.task.label}", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (items.size > 1) Row {
                        TextButton(onClick = { selected-- }, enabled = selected > 0) { Text(stringResource(R.string.wb_previous_candidate)) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { selected++ }, enabled = selected < items.lastIndex) { Text(stringResource(R.string.wb_next_candidate)) }
                    }
                    if (items.size > 1) Row { Checkbox(draft.skipped, { viewModel.updateDraft(selected, draft.copy(skipped = it)) }); Text(stringResource(R.string.wb_skip_item)) }
                    if (!error.isNullOrBlank()) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { schemeSection = 0; showScheme = true }, modifier = Modifier.weight(1f)) {
                            Text(listOf(stringResource(R.string.image_scheme_title), preset?.name ?: cfg.model)
                                .filter(String::isNotBlank).joinToString(" · "), maxLines = 1)
                        }
                        OutlinedButton(onClick = { schemeSection = 1; showScheme = true }, modifier = Modifier.weight(1f)) {
                            Text(listOf(stringResource(R.string.image_generation_preset), draft.creativeStyle?.presetId.orEmpty())
                                .filter(String::isNotBlank).joinToString(" · "), maxLines = 1)
                        }
                    }
                    GenerationDisclosure(stringResource(R.string.wb_flow_size_count, effectiveCfg.workbenchSize(draft.size).ifBlank { effectiveCfg.aspectRatio }, draft.count), "generation-size", item.task.id) {
                    val sizes = cfg.sizeOptions()
                    if (sizes.isNotEmpty()) {
                        Text(stringResource(R.string.wb_size))
                        Row {
                            sizes.take(3).forEach { size -> TextButton(onClick = { viewModel.updateDraft(selected, draft.copy(size = size)) }) { Text(size) } }
                        }
                        OutlinedTextField(draft.size, { viewModel.updateDraft(selected, draft.copy(size = it)) }, singleLine = true, label = { Text(stringResource(R.string.wb_size)) })
                    } else {
                        Row { cfg.provider.aspectRatioOptions().take(4).forEach { ratio -> TextButton(onClick = {
                            viewModel.updateDraft(selected, draft.copy(aspectRatio = ratio))
                        }) { Text(ratio) } } }
                        OutlinedTextField(draft.aspectRatio.ifBlank { cfg.aspectRatio }, { viewModel.updateDraft(selected, draft.copy(aspectRatio = it)) }, label = { Text(stringResource(R.string.wb_aspect_ratio)) })
                        Row { cfg.provider.resolutionOptions().forEach { resolution -> TextButton(onClick = {
                            viewModel.updateDraft(selected, draft.copy(resolution = resolution))
                        }) { Text(resolution.ifBlank { "auto" }) } } }
                    }
                    OutlinedTextField(draft.count.toString(), { raw -> viewModel.updateDraft(selected, draft.copy(count = raw.toIntOrNull()?.coerceIn(1, 8) ?: 1)) }, label = { Text(stringResource(R.string.wb_count)) }, singleLine = true)
                    }
                    GenerationDisclosure(stringResource(R.string.wb_flow_prompts), "generation-prompts", item.task.id) {
                    OutlinedTextField(draft.positive, { viewModel.updateDraft(selected, draft.copy(positive = it)) }, label = { Text(stringResource(R.string.wb_positive_prompt)) }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    if (supportsNegative) OutlinedTextField(draft.negative, { viewModel.updateDraft(selected, draft.copy(negative = it)) }, label = { Text(stringResource(R.string.wb_negative_prompt)) }, minLines = 2, enabled = supportsNegative, modifier = Modifier.fillMaxWidth())
                    if (!supportsNegative) Text(stringResource(R.string.wb_negative_unsupported))
                    }
                    OutlinedTextField(
                        value = draft.revisionAdvice,
                        onValueChange = { viewModel.updateDraft(selected, draft.copy(revisionAdvice = it.take(2_000))) },
                        label = { Text(stringResource(R.string.wb_flow_advice)) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (draft.sourceImagePath != null) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        RadioButton(
                            selected = !draft.imageToImage,
                            onClick = { viewModel.updateDraft(selected, draft.copy(imageToImage = false)) },
                            enabled = !busy
                        )
                        Text(stringResource(R.string.image_edit_mode_prompt), modifier = Modifier.clickable {
                            viewModel.updateDraft(selected, draft.copy(imageToImage = false))
                        })
                        RadioButton(
                            selected = draft.imageToImage,
                            onClick = { viewModel.updateDraft(selected, draft.copy(imageToImage = true, automaticRouting = false)) },
                            enabled = !busy && supportsImageToImage
                        )
                        Text(stringResource(R.string.image_edit_mode_image), color = if (supportsImageToImage)
                            MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
                            modifier = Modifier.clickable(enabled = !busy && supportsImageToImage) {
                                viewModel.updateDraft(selected, draft.copy(imageToImage = true, automaticRouting = false))
                            })
                    }
                    if (draft.imageToImage && resolved?.resolved?.client?.capabilities?.supportsRedrawStrength == true)
                        com.mozhi.reader.feature.illustration.RedrawStrength(draft.editStrength) { viewModel.updateDraft(selected, draft.copy(editStrength = it)) }
                    if (!draft.imageToImage && draft.revisionAdvice.isNotBlank()) {
                        if (acceptedAdvice[item.task.id] != draft.revisionAdvice) Text(stringResource(R.string.wb_flow_advice_pending), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { viewModel.adjustPrompt(selected, draft.revisionAdvice) },
                            enabled = !busy && draft.revisionAdvice.isNotBlank()) {
                            Text(stringResource(R.string.image_edit_rewrite_action))
                        }
                    }
                    suggestion?.takeIf { it.first == selected }?.let { (_, text) ->
                        Text(text)
                        TextButton(onClick = { acceptedAdvice[item.task.id] = draft.revisionAdvice; viewModel.acceptPromptSuggestion() }) { Text(stringResource(R.string.wb_adopt_suggestion)) }
                    }
                    if (draft.sourceImagePath != null) {
                        val sourcePath = draft.sourceImagePath
                        Box(Modifier.fillMaxWidth().heightIn(max = 72.dp).clickable { zoomPath = sourcePath }) {
                            coil3.compose.AsyncImage(
                                model = sourcePath,
                                contentDescription = stringResource(R.string.image_edit_mode_image),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 72.dp)
                            )
                        }
                        if (!supportsImageToImage) Text(stringResource(R.string.image_edit_unavailable), color = MaterialTheme.colorScheme.error)
                    }
                    GenerationDisclosure(stringResource(R.string.wb_flow_advanced), "generation-advanced", item.task.id) {
                    Text(stringResource(if (draft.automaticRouting == true) R.string.image_routing_template_channel else R.string.wb_actual_channel), style = MaterialTheme.typography.titleSmall)
                    Row {
                        Switch(draft.automaticRouting == true, { viewModel.updateDraft(selected, draft.copy(automaticRouting = it, allowedPresetIds = emptyList())) }, enabled = !draft.imageToImage)
                        Text(stringResource(R.string.image_routing_auto))
                    }
                    Row { Checkbox(draft.nsfw, { viewModel.updateDraft(selected, draft.copy(nsfw = it)) }); Text(stringResource(R.string.image_routing_nsfw_mark)) }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { menu = true }) { Text("${preset?.name ?: stringResource(R.string.wb_active_channel)} · ${cfg.model}") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.wb_active_channel) + " · " + (if (current.configured) current.model else resolved?.resolved?.label.orEmpty())) }, onClick = { viewModel.updateDraft(selected, draft.copy(presetId = null, allowedPresetIds = emptyList(), aspectRatio = "", resolution = "")); menu = false })
                            presets.forEach { p -> DropdownMenuItem(text = { Text("${p.name} · ${p.profile.model}") }, onClick = {
                                viewModel.updateDraft(selected, draft.copy(presetId = p.id, allowedPresetIds = emptyList(), aspectRatio = "", resolution = "")); menu = false
                            }) }
                        }
                    }
                    Text(stringResource(if (draft.automaticRouting == true) R.string.image_routing_pool_hint else R.string.wb_pool_hint), style = MaterialTheme.typography.bodySmall)
                    presets.filter { draft.automaticRouting == true || (it.profile.model == cfg.model && it.provider == cfg.provider) }.forEach { p ->
                        Row { Checkbox(p.id in draft.allowedPresetIds, { checked -> viewModel.updateDraft(selected,
                            draft.copy(allowedPresetIds = if (checked) (draft.allowedPresetIds + p.id).distinct() else draft.allowedPresetIds - p.id)) }); Text(p.name) }
                    }
                    val finalSize = effectiveCfg.workbenchSize(draft.size)
                    val supportsSampling = cfg.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) || isNovelAiDialectModel(cfg.model)
                    Text(stringResource(R.string.wb_effective_parameters) + " · " + when {
                        cfg.provider in setOf(ImageApiProvider.GEMINI, ImageApiProvider.GROK) -> "${effectiveCfg.aspectRatio.ifBlank { "auto" }} · ${effectiveCfg.resolution.ifBlank { "auto" }}"
                        finalSize.isBlank() -> stringResource(R.string.wb_size_invalid)
                        supportsSampling -> effectiveCfg.billingSummary(finalSize) + " · " + cfg.sampler.ifBlank { "auto" }
                        else -> finalSize
                    })
                    if (!supportsSampling) Text(stringResource(R.string.wb_sampling_unsupported), style = MaterialTheme.typography.bodySmall)
                    if (supportsSeed) OutlinedTextField(draft.seed?.toString().orEmpty(), { viewModel.updateDraft(selected, draft.copy(seed = it.toLongOrNull())) }, enabled = supportsSeed, label = { Text(stringResource(R.string.wb_seed)) }, singleLine = true)

                    draft.original?.let { original ->
                        val unknown = stringResource(R.string.wb_not_recorded)
                        Text(stringResource(R.string.wb_original_parameters, original.model ?: unknown,
                            original.size ?: unknown, original.seed?.toString() ?: unknown,
                            original.steps?.toString() ?: unknown), style = MaterialTheme.typography.bodySmall)
                    }
                    if (!draft.knownHistory) Text(stringResource(R.string.wb_history_unknown))
                    Row {
                        TextButton(onClick = { viewModel.saveGenerationDefault(selected, true) }) { Text(stringResource(R.string.wb_book_default)) }
                        TextButton(onClick = { viewModel.saveGenerationDefault(selected, false) }) { Text(stringResource(R.string.wb_type_default)) }
                    }
                    }
                    Text(stringResource(R.string.wb_flow_task_only), style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    TextButton(onClick = viewModel::closeGeneration, enabled = !busy) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { viewModel.submitGeneration(onSubmitted) }, enabled = !busy && items.any { !it.draft.skipped && it.draft.positive.isNotBlank() } && items.all { it.draft.skipped || it.draft.imageToImage || it.draft.revisionAdvice.isBlank() || acceptedAdvice[it.task.id] == it.draft.revisionAdvice }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.wb_start_generation))
                    }
                }
            }
        }
    }
    if (showScheme) com.mozhi.reader.feature.illustration.ImageSchemePicker(
        com.mozhi.reader.feature.illustration.StudioState(bookId = item.task.bookId,
            imagePurpose = ImagePurpose.fromTask(item.task.kind), style = draft.creativeStyle ?: com.mozhi.reader.ai.media.StyleSpec(),
            apiPresets = presets, styleTemplates = templates, categoryModels = categories,
            selectedModelPresetId = draft.presetId, modelSelectionExplicit = true, promptOverride = draft.positive, promptDirty = true),
        { showScheme = false }, { choice -> viewModel.applyGenerationScheme(selected, choice) }, schemeSection)
    zoomPath?.let { path ->
        com.mozhi.reader.feature.illustration.ImageZoomDialog(path) { zoomPath = null }
    }
}
