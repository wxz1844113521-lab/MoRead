package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ai.novel.workbenchSize

@Composable
internal fun WorkbenchGenerationPanel(viewModel: NovelWorkbenchViewModel, onSubmitted: () -> Unit = {}) {
    val items by viewModel.generationPlan.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val current by viewModel.imageConfig.collectAsStateWithLifecycle()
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
    Dialog(onDismissRequest = { if (!busy) viewModel.closeGeneration() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(0.94f), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(18.dp)) {
                Text(stringResource(R.string.wb_generation_panel), style = MaterialTheme.typography.titleLarge)
                Text("${selected + 1}/${items.size} · ${item.task.label}", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row {
                        TextButton(onClick = { selected-- }, enabled = selected > 0) { Text(stringResource(R.string.wb_previous_candidate)) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { selected++ }, enabled = selected < items.lastIndex) { Text(stringResource(R.string.wb_next_candidate)) }
                    }
                    Text("${workbenchKindName(item.task.kind)} · ${item.task.label} · ${item.task.chapterIndex + 1}:${item.task.charOffset}")
                    Row { Checkbox(draft.skipped, { viewModel.updateDraft(selected, draft.copy(skipped = it)) }); Text(stringResource(R.string.wb_skip_item)) }
                    if (!error.isNullOrBlank()) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    draft.original?.let { original ->
                        val unknown = stringResource(R.string.wb_not_recorded)
                        Text(stringResource(R.string.wb_original_parameters, original.model ?: unknown,
                            original.size ?: unknown, original.seed?.toString() ?: unknown,
                            original.steps?.toString() ?: unknown), style = MaterialTheme.typography.bodySmall)
                    }
                    if (!draft.knownHistory) Text(stringResource(R.string.wb_history_unknown), color = MaterialTheme.colorScheme.tertiary)
                    OutlinedTextField(draft.positive, { viewModel.updateDraft(selected, draft.copy(positive = it)) }, label = { Text(stringResource(R.string.wb_positive_prompt)) }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(draft.negative, { viewModel.updateDraft(selected, draft.copy(negative = it)) }, label = { Text(stringResource(R.string.wb_negative_prompt)) }, minLines = 2, enabled = supportsNegative, modifier = Modifier.fillMaxWidth())
                    if (!supportsNegative) Text(stringResource(R.string.wb_negative_unsupported))
                    TextButton(onClick = { viewModel.adjustPrompt(selected) }, enabled = !busy) { Text(stringResource(R.string.wb_ai_adjust)) }
                    suggestion?.takeIf { it.first == selected }?.let { (_, text) ->
                        Text(text)
                        TextButton(onClick = viewModel::acceptPromptSuggestion) { Text(stringResource(R.string.wb_adopt_suggestion)) }
                    }
                    Text(stringResource(if (draft.automaticRouting == true) R.string.image_routing_template_channel else R.string.wb_actual_channel), style = MaterialTheme.typography.titleSmall)
                    Row {
                        Switch(draft.automaticRouting == true, { viewModel.updateDraft(selected, draft.copy(automaticRouting = it, allowedPresetIds = emptyList())) })
                        Text(stringResource(R.string.image_routing_auto))
                    }
                    Row { Checkbox(draft.nsfw, { viewModel.updateDraft(selected, draft.copy(nsfw = it)) }); Text(stringResource(R.string.image_routing_nsfw_mark)) }
                    Text(stringResource(R.string.image_routing_nsfw_hint), style = MaterialTheme.typography.bodySmall)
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
                    val finalSize = effectiveCfg.workbenchSize(draft.size)
                    val supportsSampling = cfg.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) || isNovelAiDialectModel(cfg.model)
                    Text(stringResource(R.string.wb_effective_parameters) + " · " + when {
                        cfg.provider in setOf(ImageApiProvider.GEMINI, ImageApiProvider.GROK) -> "${effectiveCfg.aspectRatio.ifBlank { "auto" }} · ${effectiveCfg.resolution.ifBlank { "auto" }}"
                        finalSize.isBlank() -> stringResource(R.string.wb_size_invalid)
                        supportsSampling -> effectiveCfg.billingSummary(finalSize) + " · " + cfg.sampler.ifBlank { "auto" }
                        else -> finalSize
                    })
                    if (!supportsSampling) Text(stringResource(R.string.wb_sampling_unsupported), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(draft.count.toString(), { raw -> viewModel.updateDraft(selected, draft.copy(count = raw.toIntOrNull()?.coerceIn(1, 8) ?: 1)) }, label = { Text(stringResource(R.string.wb_count)) }, singleLine = true)
                    OutlinedTextField(draft.seed?.toString().orEmpty(), { viewModel.updateDraft(selected, draft.copy(seed = it.toLongOrNull())) }, enabled = supportsSeed, label = { Text(stringResource(R.string.wb_seed)) }, singleLine = true)
                    if (!supportsSeed) Text(stringResource(R.string.wb_seed_unsupported))
                    Row {
                        TextButton(onClick = { viewModel.saveGenerationDefault(selected, true) }) { Text(stringResource(R.string.wb_book_default)) }
                        TextButton(onClick = { viewModel.saveGenerationDefault(selected, false) }) { Text(stringResource(R.string.wb_type_default)) }
                    }
                }
                Row {
                    TextButton(onClick = viewModel::closeGeneration, enabled = !busy) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { viewModel.submitGeneration(onSubmitted) }, enabled = !busy && items.any { !it.draft.skipped && it.draft.positive.isNotBlank() }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.wb_start_generation))
                    }
                }
            }
        }
    }
}
