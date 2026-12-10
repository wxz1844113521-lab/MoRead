package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.io.File

/**
 * 统一生成面板（Image Playground 式「预填 + 确认」）：选段、出场、画风都已填好，用户只做确认。
 * 设置区是一张卡里的三行「标签 · 值」，生成后原地换成候选横滑 + 三个动作。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenerationPanel(state: StudioState, actions: StudioActions, modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState()) {
    var castPicker by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var editingSource by rememberSaveable { mutableStateOf(false) }
    var lookPicker by remember { mutableStateOf(false) }
    val result = state.result
    val progress = state.generationProgress
    val showResults = result != null || state.busy || progress.slots.isNotEmpty()
    val activeChannels = remember(progress.slots) {
        progress.slots.map { it.channelName }.filter(String::isNotBlank).distinct()
    }
    val parallelNow = progress.running.coerceAtLeast(if (state.busy) 1 else 0)
    Column(modifier.testTag("image-generation-panel")) {
        Row(Modifier.fillMaxWidth().padding(start = MoReadSpacing.xl, end = MoReadSpacing.s).height(56.dp).testTag("image-panel-header"),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (state.portrait) R.string.image_studio_portrait else R.string.image_studio_generate), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            // 结果的次要动作放在顶栏（与系统图片查看器一致），正文只留「重来 / 调整」两件主动作。
            if (result != null && !state.busy) ResultMenus(state, result, actions) { lookPicker = true }
            IconButton(onClick = actions.close) { Icon(Icons.Outlined.Close, stringResource(R.string.image_studio_close)) }
        }
        // 固定高度的阶段卡片：准备配方、请求槽位、写入候选时正文列表不跳动。
        if (showResults) Column(
            Modifier.fillMaxWidth().padding(horizontal = MoReadSpacing.xl, vertical = MoReadSpacing.s)
                .testTag("image-panel-progress"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)
        ) {
            val stageText = when (progress.stage) {
                GenerationStage.Preparing -> stringResource(R.string.image_studio_generation_preparing)
                GenerationStage.Requesting -> progress.currentSlot?.let { slot ->
                    stringResource(R.string.image_studio_generation_requesting, slot + 1, progress.total)
                } ?: stringResource(R.string.image_studio_generation_preparing)
                GenerationStage.Persisting -> progress.currentSlot?.let { slot ->
                    stringResource(R.string.image_studio_generation_persisting, slot + 1, progress.total)
                } ?: stringResource(R.string.image_studio_generation_preparing)
                GenerationStage.Finished -> stringResource(R.string.image_studio_generation_finished)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                if (state.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(stageText, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (progress.total > 0) Text(
                    if (progress.running > 1) {
                        stringResource(
                            R.string.image_studio_generation_concurrent_summary,
                            progress.succeeded,
                            progress.running,
                            progress.waiting,
                            progress.failed
                        )
                    } else {
                        stringResource(
                            R.string.image_studio_generation_slot_summary,
                            progress.succeeded,
                            progress.failed,
                            progress.waiting
                        )
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LinearProgressIndicator(progress = { progress.fraction }, Modifier.fillMaxWidth().height(3.dp))
            if (activeChannels.size > 1) Hint(
                stringResource(
                    R.string.image_studio_generation_channels_summary,
                    activeChannels.size,
                    parallelNow
                ),
                Modifier.testTag("image-generation-channel-summary")
            )
            if (progress.currentSlot != null && progress.total > 0) Hint(
                stringResource(
                    R.string.image_studio_generation_current,
                    progress.currentSlot + 1,
                    progress.total
                )
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("image-panel-list"), state = listState,
            contentPadding = PaddingValues(horizontal = MoReadSpacing.xl, vertical = MoReadSpacing.s),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)) {
            state.error?.let { error -> item("error") { MoReadSection(footer = stringResource(R.string.image_studio_error_hint)) {
                Row(Modifier.padding(MoReadSpacing.l), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                    Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                    Text(error.asString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            } } }
            if (!state.configured && !state.loading) item("service") { MoReadSection {
                MoReadNavRow(stringResource(R.string.image_studio_no_service), actions.settings, subtitle = stringResource(R.string.image_studio_settings), icon = Icons.Outlined.Settings)
            } } else if (state.configured) item("service-active") { MoReadSection {
                MoReadNavRow(
                    title = stringResource(R.string.image_studio_current_backend, state.backend),
                    onClick = actions.settings,
                    subtitle = state.billingSummary.ifBlank { stringResource(R.string.image_studio_billing_hint) },
                    icon = Icons.Outlined.Tune
                )
            } }
            if (showResults) resultItems(state, actions)
            else {
                item("source") { SceneCard(state, editingSource, { editingSource = !editingSource }, actions) }
                item("routing") { ImageContentControls(
                    if (state.portrait) com.mozhi.reader.core.media.ImagePurpose.SPRITE else state.imagePurpose,
                    state.nsfw || state.recipe?.nsfw == true, actions.imagePurpose, actions.nsfw, !state.busy) }
                item("settings") { MoReadSection {
                    PanelRow(stringResource(R.string.image_studio_cast)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                            state.selectedCast.forEach { key ->
                                val person = state.people.firstOrNull { it.identity == key }
                                CastChip(person?.name ?: key, visibleLook(state.looks, key, state.chapterIndex)?.referenceIds?.firstOrNull(), state) { actions.cast(key) }
                            }
                            Box(Modifier.size(36.dp).clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                .clickable { castPicker = true }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Add, stringResource(R.string.image_studio_add_cast), Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (state.selectedCast.isEmpty()) Hint(stringResource(R.string.image_studio_cast_empty), Modifier.padding(top = MoReadSpacing.xs))
                    }
                    MoReadRowDivider(inset = MoReadSpacing.l)
                    val style = state.recipe?.style ?: state.style
                    PanelRow(stringResource(R.string.image_studio_style_short), onClick = actions.openStyle) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                            StyleThumbnail(style, state, Modifier.size(36.dp).clip(moReadMetrics().fieldShape))
                            Text(selectedStyleName(state, style), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    MoReadRowDivider(inset = MoReadSpacing.l)
                    PanelRow(stringResource(R.string.image_studio_format)) {
                        val labels = listOf(stringResource(R.string.image_studio_portrait_size), stringResource(R.string.image_studio_square_size),
                            stringResource(R.string.image_studio_landscape_size))
                        MoReadSegmented(listOf(0, 1, 2), state.sizeIndex, actions.size) { labels[it] }
                    }
                    MoReadRowDivider(inset = MoReadSpacing.l)
                    val notices = referenceNoticeTexts(state.referencePlan, state.capabilities, state.count) +
                        listOfNotNull(stringResource(R.string.image_studio_no_look).takeIf { state.currentLooks.any { it.referenceIds.isEmpty() } })
                    MoReadSwitchRow(stringResource(R.string.image_studio_use_references), state.useReferences, actions.references,
                        subtitle = notices.joinToString("\n").ifBlank { null })
                } }
                item("advanced") { MoReadSection {
                    MoReadDisclosureRow(stringResource(R.string.image_studio_advanced),
                        stringResource(R.string.image_studio_panel_advanced_summary, state.count), advanced, { advanced = !advanced }) {
                        Text(stringResource(R.string.image_studio_count), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MoReadSegmented(listOf(1, 2, 4), state.count, actions.count) { it.toString() }
                        // 正向提示词直接绑定草稿：若回填自动结果，用户清空输入会被立刻还原，脏标记也会失真。
                        MoReadTextField(state.promptOverride, actions.prompt, Modifier.testTag("prompt-positive"),
                            label = stringResource(R.string.image_studio_prompt), singleLine = false, minLines = 4)
                        if (state.tagSuggestions.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                                state.tagSuggestions.forEach { entry ->
                                    Column(Modifier.clip(CircleShape).background(fieldContainerColor())
                                        .clickable { actions.insertTag(entry.tag) }
                                        .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                        .testTag("tag-suggestion-${entry.tag}")) {
                                        Text(entry.label.ifBlank { entry.tag },
                                            style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        if (entry.label.isNotBlank()) {
                                            Text(entry.tag, style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = actions.openLexicon,
                            modifier = Modifier.testTag("prompt-manage-lexicon")) {
                            Icon(Icons.Outlined.Bookmarks, null, Modifier.size(16.dp))
                            Text(stringResource(R.string.image_studio_lexicon_manage),
                                Modifier.padding(start = MoReadSpacing.xs))
                        }
                        MoReadTextField(state.negativeOverride, actions.negative, Modifier.testTag("prompt-negative"),
                            label = stringResource(R.string.image_studio_negative), singleLine = false, minLines = 2)
                        if (state.hasManualPrompt) Hint(stringResource(R.string.image_studio_prompt_edited))
                        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                            MoReadButton(stringResource(R.string.image_studio_regenerate), actions.regeneratePrompt, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Refresh,
                                enabled = !state.busy && state.source.isNotBlank() && state.configured)
                            MoReadButton(stringResource(R.string.image_studio_open_prompts), actions.openPrompts, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Bookmarks)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                            MoReadButton(stringResource(R.string.image_studio_save_prompt), { actions.savePrompt(false) }, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, enabled = !state.busy && state.promptOverride.isNotBlank())
                            MoReadButton(stringResource(R.string.image_studio_favorite_prompt), { actions.savePrompt(true) }, Modifier.weight(1f),
                                style = MoReadButtonStyle.Tonal, enabled = !state.busy && state.promptOverride.isNotBlank())
                        }
                    }
                } }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = MoReadSpacing.xl, vertical = MoReadSpacing.m).testTag("image-panel-footer"),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            when {
                state.busy -> MoReadButton(stringResource(R.string.image_studio_cancel), actions.cancel, Modifier.fillMaxWidth(), style = MoReadButtonStyle.Tonal)
                result != null -> MoReadButton(stringResource(if (state.portrait) R.string.image_studio_set_look else if (result.id == 0L) R.string.image_studio_keep else R.string.image_studio_kept),
                    actions.keep, Modifier.fillMaxWidth(), icon = if (state.portrait) Icons.Outlined.Face else Icons.Outlined.Collections,
                    enabled = state.portrait || result.id == 0L)
                else -> MoReadButton(stringResource(R.string.image_studio_generate_count, state.count), { actions.generate(false) }, Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.AutoAwesome, enabled = !state.loading && state.configured && state.source.isNotBlank())
            }
        }
    }
    if (castPicker || lookPicker) AlertDialog(onDismissRequest = { castPicker = false; lookPicker = false },
        title = { Text(stringResource(if (lookPicker) R.string.image_studio_set_look else R.string.image_studio_add_cast)) },
        text = { LazyColumn(Modifier.heightIn(max = 440.dp)) {
            if (state.people.isEmpty()) item { Hint(stringResource(R.string.image_studio_empty_people)) }
            items(state.people, key = { it.identity }) { person ->
                Row(Modifier.fillMaxWidth().clip(moReadMetrics().rowShape)
                    .clickable { if (lookPicker) { actions.asLook(person.identity); lookPicker = false } else actions.cast(person.identity) }
                    .padding(vertical = MoReadSpacing.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                    CharacterAvatar(person.name, visibleLook(state.looks, person.identity, state.chapterIndex)?.referenceIds?.firstOrNull(), state, size = 40.dp)
                    Text(person.name, Modifier.weight(1f))
                    if (!lookPicker) Checkbox(person.identity in state.selectedCast, onCheckedChange = { actions.cast(person.identity) })
                }
            }
        } }, confirmButton = { TextButton(onClick = { castPicker = false; lookPicker = false }) { Text(stringResource(R.string.image_studio_done)) } })
    // 手改过的提示词不能被 AI 结果静默覆盖：先由用户决定保留还是采用。
    if (state.regenerateConfirm) AlertDialog(onDismissRequest = actions.dismissRegenerateConfirm,
        title = { Text(stringResource(R.string.image_studio_regenerate_title)) },
        text = { Text(stringResource(R.string.image_studio_regenerate_hint)) },
        confirmButton = { TextButton(onClick = { actions.confirmRegenerate(true) }) {
            Text(stringResource(R.string.image_studio_regenerate_adopt))
        } },
        dismissButton = { TextButton(onClick = { actions.confirmRegenerate(false) }) {
            Text(stringResource(R.string.image_studio_regenerate_keep))
        } })
    if (state.billingConfirm) AlertDialog(
        onDismissRequest = actions.dismissBillingConfirm,
        title = { Text(stringResource(R.string.image_billing_confirm_title)) },
        text = {
            Text(stringResource(R.string.image_billing_confirm_message, state.billingConfirmMessage))
        },
        confirmButton = {
            TextButton(onClick = actions.confirmBillingAndGenerate) {
                Text(stringResource(R.string.image_billing_confirm_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = actions.dismissBillingConfirm) {
                Text(stringResource(R.string.image_billing_confirm_cancel))
            }
        }
    )
}

/** 左侧窄标签 + 右侧内容的设置行；同一张卡里上下对齐成一条标签轴。 */
@Composable
private fun PanelRow(label: String, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .defaultMinSize(minHeight = moReadMetrics().rowMinHeight).padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.m),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(52.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), content = content)
    }
}

@Composable
private fun CastChip(name: String, reference: String?, state: StudioState, remove: () -> Unit) {
    Row(Modifier.height(36.dp).clip(CircleShape).background(fieldContainerColor()).clickable(onClick = remove)
        .padding(start = 4.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        CharacterAvatar(name, reference, state, size = 28.dp)
        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Icon(Icons.Outlined.Close, stringResource(R.string.image_studio_remove), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 选段引用：默认只读、像书摘；点「编辑」原地变成输入框。 */
@Composable
private fun SceneCard(state: StudioState, editing: Boolean, toggle: () -> Unit, actions: StudioActions) {
    MoReadSection {
        Column(Modifier.padding(start = MoReadSpacing.l, end = MoReadSpacing.xs, top = MoReadSpacing.l, bottom = MoReadSpacing.xs)) {
            Column(Modifier.padding(end = MoReadSpacing.m), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                Text(stringResource(R.string.image_studio_select_mode), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val modeLabels = listOf(stringResource(R.string.image_studio_select_character),
                    stringResource(R.string.image_studio_select_segment))
                MoReadSegmented(listOf(StudioSelectMode.CHARACTER, StudioSelectMode.SEGMENT), state.selectMode, actions.selectMode) {
                    modeLabels[if (it == StudioSelectMode.SEGMENT) 1 else 0]
                }
            }
            if (state.selectMode == StudioSelectMode.SEGMENT) SegmentPicker(state, actions)
            else if (state.selectedParagraphs.isNotEmpty()) {
                // 从选段切回选字时保留已选内容，但提醒用户这里是精确选区，可继续拖动调整。
                Row(Modifier.padding(top = MoReadSpacing.s, end = MoReadSpacing.m), verticalAlignment = Alignment.CenterVertically) {
                    Hint(stringResource(R.string.image_studio_selected_paragraphs, state.selectedParagraphs.size), Modifier.weight(1f))
                    TextButton(onClick = actions.clearParagraphs) { Text(stringResource(R.string.image_studio_clear_selection)) }
                }
            }
            Box(Modifier.padding(end = MoReadSpacing.m)) {
                if (state.selectMode == StudioSelectMode.SEGMENT) {
                    if (state.source.isBlank()) Hint(stringResource(R.string.image_studio_segment_source_hint))
                    else Text(state.source, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                } else if (editing || state.source.isBlank()) MoReadTextField(state.source, actions.source,
                    placeholder = stringResource(R.string.image_studio_scene), singleLine = false, minLines = 3)
                else Text(state.source, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint(stringResource(R.string.image_studio_chapter, state.chapterIndex + 1), Modifier.weight(1f))
                if (state.selectMode == StudioSelectMode.CHARACTER) TextButton(onClick = toggle) {
                    Icon(if (editing) Icons.Outlined.Check else Icons.Outlined.Edit, null, Modifier.size(16.dp))
                    Text(stringResource(if (editing) R.string.image_studio_done else R.string.image_studio_edit), Modifier.padding(start = MoReadSpacing.xs))
                }
            }
        }
    }
}

/**
 * 自然段点选：选中集合只是序号，正文与锚点仍按章节 UTF-16 偏移计算，
 * 因此字号、分页、是否插入插图都不会影响最终取到的原文。
 */
@Composable
private fun SegmentPicker(state: StudioState, actions: StudioActions) {
    Column(Modifier.padding(top = MoReadSpacing.m, end = MoReadSpacing.m),
        verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Hint(stringResource(R.string.image_studio_selected_paragraphs, state.selectedParagraphs.size), Modifier.weight(1f))
            if (state.selectedParagraphs.isNotEmpty()) TextButton(onClick = actions.clearParagraphs) {
                Text(stringResource(R.string.image_studio_clear_selection))
            }
        }
        Hint(stringResource(R.string.image_studio_segment_hint))
        when {
            state.paragraphs.isEmpty() -> Hint(stringResource(R.string.image_studio_segment_source_hint))
            else -> Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                state.paragraphs.forEachIndexed { index, span ->
                    val selected = index in state.selectedParagraphs
                    val text = state.chapterBody.substring(span.start.coerceIn(0, state.chapterBody.length),
                        span.end.coerceIn(0, state.chapterBody.length)).trim()
                    if (text.isEmpty()) return@forEachIndexed
                    Row(Modifier.fillMaxWidth().testTag("segment-$index")
                        .clip(moReadMetrics().rowShape)
                        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else fieldContainerColor())
                        .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, moReadMetrics().rowShape)
                            else Modifier)
                        .clickable { actions.toggleParagraph(index) }
                        .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s),
                        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                        Icon(if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                            Modifier.padding(top = 2.dp).size(16.dp),
                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.resultItems(state: StudioState, actions: StudioActions) {
    item("candidates") {
        LazyRow(Modifier.fillParentMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            val slots = state.generationProgress.slots
            val visibleSlots = if (slots.isEmpty()) {
                (0 until state.count).map { index ->
                    GenerationSlot(index, state.recipe ?: ImageRecipe(), GenerationSlotStatus.Pending)
                }
            } else {
                slots
            }
            items(visibleSlots, key = { it.index }) { slot ->
                val candidate = slot.candidate
                val candidateIndex = candidate?.let { image ->
                    state.candidates.indexOfFirst { it.imagePath == image.imagePath }
                } ?: -1
                val selected = candidate != null && candidateIndex == state.selectedCandidate && state.candidates.size > 1
                // 候选卡按所选画幅占位，解码完成前后尺寸不变；Fit 保证挑图时看得到整张。
                val (width, ratio) = when (state.sizeIndex) { 1 -> 272.dp to 1f; 2 -> 300.dp to 1.5f; else -> 236.dp to .75f }
                Box(Modifier.width(width).aspectRatio(ratio).clip(moReadMetrics().cardShape).background(fieldContainerColor())
                    .border(studioCardBorder(selected), moReadMetrics().cardShape)
                    .clickable(enabled = candidate != null) {
                        if (candidateIndex >= 0) actions.select(candidateIndex)
                    }
                    .testTag("generation-slot-${slot.index}")) {
                    if (candidate != null) AsyncImage(File(candidate.imagePath), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else if (slot.status == GenerationSlotStatus.Failed) Column(
                        Modifier.fillMaxSize().padding(MoReadSpacing.m),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                        Text(
                            slot.error.ifBlank { stringResource(R.string.image_studio_generation_slot_failed) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { actions.retryGenerationSlot(slot.index) }, enabled = !state.busy) {
                            Text(stringResource(R.string.image_studio_retry_slot))
                        }
                    } else if (slot.status == GenerationSlotStatus.Cancelled) Column(
                        Modifier.fillMaxSize().padding(MoReadSpacing.m),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Outlined.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Hint(stringResource(R.string.image_studio_generation_slot_cancelled))
                    } else if (slot.status == GenerationSlotStatus.Running || state.busy) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Outlined.Image,
                            null,
                            Modifier.align(Alignment.Center).size(28.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) Box(Modifier.align(Alignment.TopEnd).padding(MoReadSpacing.s).size(24.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    if (slot.channelName.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            modifier = Modifier.align(Alignment.BottomStart)
                                .padding(MoReadSpacing.s)
                                .testTag("generation-slot-channel-${slot.index}")
                        ) {
                            Text(
                                slot.channelName,
                                Modifier.padding(horizontal = MoReadSpacing.s, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
    val result = state.result ?: return
    item("recipe") {
        val recipe = state.recipe ?: ImageRecipeCodec.decode(result.recipeJson)
        val cast = recipe?.cast?.joinToString(" · ") { it.name }.orEmpty()
        val style = recipe?.style?.let { selectedStyleName(state, it) }.orEmpty()
        Hint(if (cast.isBlank()) style else stringResource(R.string.image_studio_result_summary, style, cast), Modifier.fillMaxWidth())
    }
    item("result-actions") {
        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            MoReadButton(stringResource(R.string.image_studio_reroll), { actions.generate(true) }, Modifier.weight(1f),
                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Refresh, enabled = !state.busy)
            MoReadButton(stringResource(R.string.image_studio_adjust), actions.adjust, Modifier.weight(1f),
                style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Tune, enabled = !state.busy)
        }
    }
}

@Composable
private fun ResultMenus(state: StudioState, result: com.mozhi.reader.core.database.entity.IllustrationEntity, actions: StudioActions, pickLook: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    ImageExportActions(result.imagePath, menuTrigger = { enabled, _, open ->
        IconButton(onClick = open, enabled = enabled) { Icon(Icons.Outlined.Download, stringResource(R.string.image_studio_export)) }
    })
    Box {
        IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.image_studio_more)) }
        MoReadDropdownMenu(more, { more = false }) {
            if (!state.portrait) MoReadMenuItem(stringResource(R.string.image_studio_set_look), { more = false; pickLook() }, icon = Icons.Outlined.Face)
            MoReadMenuItem(stringResource(R.string.image_studio_as_style), { more = false; actions.asStyle() }, icon = Icons.Outlined.Palette)
            MoReadMenuItem(stringResource(R.string.image_studio_as_cover), { more = false; actions.asCover(result.imagePath) }, icon = Icons.Outlined.Book)
            if (state.personas.isNotEmpty()) MoReadMenuItem(stringResource(R.string.image_studio_as_avatar), { more = false; avatar = true },
                icon = Icons.Outlined.AccountCircle)
            if (result.id != 0L) MoReadMenuItem(stringResource(R.string.image_studio_delete), { more = false; deleting = true },
                icon = Icons.Outlined.Delete, destructive = true)
        }
    }
    if (avatar) AvatarPickerDialog(state, { avatar = false }) { id -> avatar = false; actions.asAvatar(result.imagePath, id) }
    if (deleting) DeleteIllustrationDialog({ deleting = false }) { deleting = false; actions.delete(result); actions.close() }
}

@Composable
internal fun referenceNoticeTexts(plan: ReferencePlan, capabilities: ImageCapabilities, count: Int): List<String> = buildList {
    plan.notices.forEach { notice -> add(stringResource(when (notice) {
        ReferenceNotice.TEXT_ONLY -> R.string.image_studio_text_only
        ReferenceNotice.PRIMARY_CHARACTER_ONLY -> R.string.image_studio_primary_only
        ReferenceNotice.REFERENCE_LIMIT -> R.string.image_studio_ref_limit
        ReferenceNotice.VIBE_WITHOUT_CHARACTER -> R.string.image_studio_vibe_exclusive
        ReferenceNotice.SEED_UNSUPPORTED -> R.string.image_studio_seed_hint
    })) }
    if (plan.extraCostPerImage > 0) add(stringResource(R.string.image_studio_extra_cost, plan.extraCostPerImage * count))
    if (capabilities.vibe && plan.references.any { it.kind == ReferenceKind.STYLE }) add(stringResource(R.string.image_studio_vibe_cost))
}

@Composable
internal fun ReferenceNotices(plan: ReferencePlan, capabilities: ImageCapabilities, count: Int) {
    referenceNoticeTexts(plan, capabilities, count).forEach { Hint(it) }
}
