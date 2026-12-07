package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageArtItem
import com.mozhi.reader.ai.novel.NovelStageArtState
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.datastore.PageTurnAnimation
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.datastore.chineseConversionModeFor

@Composable
internal fun BehaviorPage(
    settings: ReaderSettings,
    palette: ReaderPalette,
    actions: ReaderBehaviorActions
) {
    TypographySwitchRow(
        "阅读时保持亮屏",
        "适合长时间连读",
        settings.keepScreenOn,
        palette,
        actions.onKeepScreenOnChange
    )
    TypographySwitchRow(
        "完全沉浸",
        "阅读时隐藏系统状态栏",
        settings.immersiveReading,
        palette,
        actions.onImmersiveReadingChange
    )
    TypographySwitchRow(
        androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.reader_behavior_tap_speak),
        androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.reader_behavior_tap_speak_hint),
        settings.tapSentenceToSpeak,
        palette,
        actions.onTapSentenceToSpeakChange
    )
    TypographySwitchRow(
        androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.reader_behavior_tap_dialogue_only),
        androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.reader_behavior_tap_dialogue_only_hint),
        settings.tapDialogueOnly,
        palette,
        actions.onTapDialogueOnlyChange
    )
    val tapPreset = (settings.tapZones ?: com.mozhi.reader.core.datastore.ReaderTapZones()).preset
    TypographyNavRow(
        title = androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.reader_tap_zones_entry),
        summary = androidx.compose.ui.res.stringResource(when (tapPreset) {
            com.mozhi.reader.core.datastore.ReaderTapPreset.STANDARD -> com.mozhi.reader.R.string.tap_preset_standard
            com.mozhi.reader.core.datastore.ReaderTapPreset.FULL_SCREEN_NEXT -> com.mozhi.reader.R.string.tap_preset_full_next
            com.mozhi.reader.core.datastore.ReaderTapPreset.LEFT_HAND -> com.mozhi.reader.R.string.tap_preset_left_hand
            com.mozhi.reader.core.datastore.ReaderTapPreset.TOP_BOTTOM -> com.mozhi.reader.R.string.tap_preset_top_bottom
            null -> com.mozhi.reader.R.string.reader_tap_zones_custom
        }),
        palette = palette,
        onClick = actions.onOpenTapZones
    )
    ReaderKeySettingsControl(settings, palette, actions)
    SelectionToolbarSettings(settings.selectionToolbarFirstRow, palette, actions.onSelectionToolbarFirstRowChange)
}

/** 选区工具栏：任意操作都可以选择放在第一排，未选的收进「更多」。 */
@Composable
private fun SelectionToolbarSettings(firstRow: Set<String>, palette: ReaderPalette, onChange: (Set<String>) -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.selection_toolbar_settings_title),
            style = MaterialTheme.typography.titleSmall, color = palette.onBackground)
        Text(androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.selection_toolbar_settings_hint),
            style = MaterialTheme.typography.bodySmall, color = palette.muted)
        com.mozhi.reader.core.datastore.SelectionToolbarItems.ALL.forEach { id ->
            val inFirstRow = id in firstRow
            TypographySwitchRow(
                selectionToolLabel(id),
                androidx.compose.ui.res.stringResource(
                    if (inFirstRow) com.mozhi.reader.R.string.selection_toolbar_show_first_row
                    else com.mozhi.reader.R.string.selection_toolbar_in_more
                ),
                inFirstRow,
                palette
            ) { checked ->
                onChange(if (checked) firstRow + id else firstRow - id)
            }
        }
        androidx.compose.material3.OutlinedButton(
            onClick = {
                onChange(com.mozhi.reader.core.datastore.SelectionToolbarItems.PRIMARY.toSet())
            },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            shape = com.mozhi.reader.ui.theme.MoReadTokens.CapsuleShape
        ) {
            Text(
                androidx.compose.ui.res.stringResource(
                    com.mozhi.reader.R.string.selection_toolbar_restore_default
                )
            )
        }
    }
}

/**
 * 翻页页：一级页那张大卡的落点。
 *
 * 翻页动画与「上下滚动」是互斥的同一件事（滚动模式下动画不生效），因此摆在同一组里
 * 五选一，而不是像改造前那样「四颗动画 chip + 一颗上下 chip」挤在一行、看不出互斥关系。
 */
@Composable
internal fun PageTurnPage(
    settings: ReaderSettings,
    palette: ReaderPalette,
    actions: ReaderBehaviorActions
) {
    WidePageLayoutControl(settings, palette, actions)
    val paginated = settings.pageMode == PageMode.PAGINATED
    Text("翻页方式", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    PageTurnAnimation.entries.forEach { animation ->
        TypographyChoiceRow(
            title = animation.shortLabel() + "翻页",
            summary = animation.turnDescription(),
            selected = paginated && settings.pageTurnAnimation == animation,
            palette = palette
        ) {
            actions.onPageModeChange(PageMode.PAGINATED)
            actions.onAnimationChange(animation)
        }
    }
    TypographyChoiceRow(
        title = "上下滚动",
        summary = "像网页一样连续滚动，不分页",
        selected = !paginated,
        palette = palette
    ) { actions.onPageModeChange(PageMode.SCROLL) }

    if (paginated && settings.pageTurnAnimation == PageTurnAnimation.MODERN_SIMULATION) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            TypographyStepper("背面文字透明度", "${((1f - settings.modernBackTextOpacity) * 100).toInt()}%",
                1f - settings.modernBackTextOpacity, 0f..1f, .05f, palette,
                onValueChange = { actions.onModernBackTextOpacityChange(1f - it) })
            TypographyStepper("卷曲半径", "${(settings.modernCurlRadiusScale * 100).toInt()}%",
                settings.modernCurlRadiusScale, .6f..1.8f, .1f, palette,
                onValueChange = actions.onModernCurlRadiusScaleChange)
        } else Text("GPU 着色器需要 Android 13 及以上；当前设备使用原有仿真。",
            style = MaterialTheme.typography.bodySmall, color = palette.muted)
    }

    HorizontalDivider(color = palette.glassBorder)
    ReaderKeySettingsControl(settings, palette, actions)
}

@Composable
internal fun WidePageLayoutControl(
    settings: ReaderSettings,
    palette: ReaderPalette,
    actions: ReaderBehaviorActions
) {
    if (com.mozhi.reader.ui.rememberMoReadWindowWidth() != com.mozhi.reader.ui.MoReadWindowWidth.EXPANDED) return
    val paginated = settings.pageMode == PageMode.PAGINATED
    Text("宽屏排版", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.mozhi.reader.core.datastore.WidePageLayout.entries.forEach { layout ->
            TypographyToggleButton(
                text = if (layout == com.mozhi.reader.core.datastore.WidePageLayout.SINGLE) "单页" else "双页",
                selected = settings.widePageLayout == layout,
                palette = palette,
                enabled = paginated
            ) { actions.onWidePageLayoutChange(layout) }
        }
    }
    Text(
        text = when {
            !paginated -> "滚动始终单栏"
            settings.widePageLayout == com.mozhi.reader.core.datastore.WidePageLayout.DUAL && !actions.spreadActive ->
                "当前宽度不足，暂按单页显示"
            actions.spreadActive -> "双页 · 当前生效，仿真以书脊为轴翻动单张书页"
            else -> "阅读区至少 720dp 时可用双页；宽度变化会保留阅读位置"
        },
        style = MaterialTheme.typography.labelSmall,
        color = palette.muted
    )
}

/**
 * 更多设置页：设一次就不再动的项。
 *
 * 它是一级页那两张大卡里的兜底出口 —— 一级页只留高频控件，低频项集中到这里，
 * 而不是把每一类都提升成一级页底部的一颗胶囊。
 */
@Composable
internal fun MoreSettingsPage(
    settings: ReaderSettings,
    bookId: Long,
    palette: ReaderPalette,
    actions: ReaderLayoutActions,
    stageSettings: StageSettings,
    novelStageStatus: NovelStageStatus?,
    onOpenPage: (TypographySecondaryPage) -> Unit
) {
    Text("显示", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    TypographySwitchRow(
        "显示页眉",
        "页面顶部一行小字，内容在「排版 · 页眉页脚」里选",
        settings.showHeader,
        palette,
        actions.onShowHeaderChange
    )
    TypographySwitchRow(
        "显示页脚",
        "页面底部一行小字，内容在「排版 · 页眉页脚」里选",
        settings.showFooter,
        palette,
        actions.onShowFooterChange
    )
    TypographySwitchRow(
        "两端对齐",
        "正文左右两端拉齐，行末不参差",
        settings.textJustification,
        palette,
        actions.onTextJustificationChange
    )

    HorizontalDivider(color = palette.glassBorder)
    Text("视觉小说与生图", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    val pendingOutfitsCount = novelStageStatus?.pendingOutfits?.size ?: 0
    val novelSummary = buildList {
        add(if (stageSettings.novelMarking) "自动整理开" else "自动整理关")
        add("背景:${stageSettings.novelBackgroundMode.shortLabel()}")
        add("立绘:${stageSettings.novelSpriteMode.shortLabel()}")
        add(if (stageSettings.novelCg) "CG开" else "CG关")
        if (pendingOutfitsCount > 0) add("待确认新服装 $pendingOutfitsCount")
    }.joinToString(" · ")
    TypographyNavRow(
        title = "视觉小说与生图",
        summary = novelSummary,
        palette = palette
    ) { onOpenPage(TypographySecondaryPage.NOVEL_STAGE) }

    HorizontalDivider(color = palette.glassBorder)
    Text("其他", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    TypographyNavRow(
        title = "繁简转换",
        summary = when (settings.chineseConversionModeFor(bookId)) {
            ChineseConversionMode.OFF -> "已关闭"
            ChineseConversionMode.TW2SP -> "简体 · 大陆用语"
            ChineseConversionMode.S2TWP -> "繁体 · 台湾用语"
        },
        palette = palette
    ) { onOpenPage(TypographySecondaryPage.CHINESE_CONVERSION) }
    TypographyNavRow(
        title = "阅读交互",
        summary = listOfNotNull(
            "保持亮屏".takeIf { settings.keepScreenOn },
            "完全沉浸".takeIf { settings.immersiveReading },
            "按键翻页".takeIf { settings.volumeKeysPageTurn }
        ).joinToString(" · ").ifBlank { "全部关闭" },
        palette = palette
    ) { onOpenPage(TypographySecondaryPage.BEHAVIOR) }
}

@Composable
internal fun NovelStageSettingsPage(
    palette: ReaderPalette,
    actions: ReaderLayoutActions,
    stageSettings: StageSettings,
    novelStageStatus: NovelStageStatus?,
    novelStageConfig: ReaderViewModel.NovelStageConfigState?,
    novelMarking: Boolean = false,
    novelArt: Boolean = false,
    onOpenImageStudio: () -> Unit = {},
    onOpenAiServices: () -> Unit = {},
    onOpenImageGenSettings: () -> Unit = {},
    chapterCount: Int = 0,
    currentChapterIndex: Int = 0
) {
    Text("本章演出状态", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    NovelStageStatusCard(
        status = novelStageStatus,
        marking = stageSettings.novelMarking,
        config = novelStageConfig,
        markingWorking = novelMarking,
        artWorking = novelArt,
        chapterCount = chapterCount,
        currentChapterIndex = currentChapterIndex,
        palette = palette,
        onOpenImageStudio = onOpenImageStudio,
        onOpenAiServices = onOpenAiServices,
        onOpenImageGenSettings = onOpenImageGenSettings,
        onRefreshArt = actions.onNovelArtRetry,
        onRetrySingleArt = actions.onNovelSingleArtRetry,
        onRetryFailedArt = actions.onNovelFailedArtRetry,
        onCancelArt = actions.onNovelArtCancel,
        onRetry = actions.onNovelRetry,
        onBatchMark = actions.onNovelBatchMark,
        onBatchStop = actions.onNovelBatchStop
    )

    val pendingOutfits = novelStageStatus?.pendingOutfits.orEmpty()
    if (pendingOutfits.isNotEmpty()) {
        HorizontalDivider(color = palette.glassBorder)
        Text("新服装待确认", style = MaterialTheme.typography.labelMedium, color = palette.accent)
        Text(
            "同一角色已有立绘；检测到新服装描述时默认保留原立绘，不自动扣生图额度。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted
        )
        pendingOutfits.forEach { pending ->
            NovelPendingOutfitCard(
                pending = pending,
                busy = novelArt,
                palette = palette,
                onConfirm = { actions.onConfirmNovelOutfit(pending) },
                onIgnore = { actions.onIgnoreNovelOutfit(pending) }
            )
        }
    }

    HorizontalDivider(color = palette.glassBorder)
    Text("出图控制", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    NovelArtModeSelectorRow(
        title = "地点背景生成",
        summary = "普通正文阅读默认不生成地点背景，仅独立视觉小说模式生成",
        mode = stageSettings.novelBackgroundMode,
        palette = palette,
        onChange = actions.onNovelBackgroundModeChange
    )
    NovelArtModeSelectorRow(
        title = "角色立绘生成",
        summary = "同角色跨章复用一套立绘；可设为仅视觉小说模式生成",
        mode = stageSettings.novelSpriteMode,
        palette = palette,
        onChange = actions.onNovelSpriteModeChange
    )
    TypographySwitchRow(
        "章节 CG",
        "整理后挑最值得画的一幕，生成后嵌进正文并进图库",
        stageSettings.novelCg,
        palette,
        actions.onNovelCgChange
    )
    TypographySwitchRow(
        "提前补画素材",
        "预整理章也按以上开关提前补画素材；关闭则翻到当章再画",
        stageSettings.novelPregenerateArt,
        palette,
        actions.onNovelPregenerateArtChange
    )

    HorizontalDivider(color = palette.glassBorder)
    Text("章节整理与叠加", style = MaterialTheme.typography.labelMedium, color = palette.muted)
    TypographySwitchRow(
        "小说整理",
        "翻到哪章整理哪章，并提前整理后续章节",
        stageSettings.novelMarking,
        palette,
        actions.onNovelMarkingChange
    )
    NovelStageChoiceRow(
        title = "提前整理",
        summary = "整理当前章之后几章",
        value = stageSettings.novelAhead,
        palette = palette
    ) { actions.onNovelAheadChange(it) }
    NovelStageChoiceRow(
        title = "同时整理",
        summary = "最多同时跑几章",
        value = stageSettings.novelParallel,
        palette = palette,
        from = 1,
        to = 4
    ) { actions.onNovelParallelChange(it) }
    TypographySwitchRow(
        "正文轻量叠加层",
        "在普通阅读正文上轻叠说话人与地点行；完整背景与立绘请进入独立视觉小说模式",
        stageSettings.novelOverlay,
        palette,
        actions.onNovelOverlayChange
    )
}

@Composable
private fun NovelPendingOutfitCard(
    pending: NovelPendingOutfit,
    busy: Boolean,
    palette: ReaderPalette,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.glass,
        border = BorderStroke(0.5.dp, palette.glassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                "${pending.characterName} · ${pending.outfit}",
                style = MaterialTheme.typography.titleSmall,
                color = palette.onBackground
            )
            if (pending.summary.isNotBlank()) {
                Text(
                    pending.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onConfirm, enabled = !busy) {
                    Text("生成新服装立绘")
                }
                TextButton(onClick = onIgnore, enabled = !busy) {
                    Text("沿用现有立绘")
                }
            }
        }
    }
}

@Composable
private fun NovelArtModeSelectorRow(
    title: String,
    summary: String,
    mode: NovelArtMode,
    palette: ReaderPalette,
    onChange: (NovelArtMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Text(summary, style = MaterialTheme.typography.labelSmall, color = palette.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                NovelArtMode.OFF to "关闭",
                NovelArtMode.VISUAL_NOVEL_ONLY to "仅视觉小说",
                NovelArtMode.ALWAYS to "全部模式"
            ).forEach { (choice, label) ->
                SegChip(
                    text = label,
                    selected = mode == choice,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = { onChange(choice) }
                )
            }
        }
    }
}

private fun NovelArtMode.shortLabel(): String = when (this) {
    NovelArtMode.OFF -> "关"
    NovelArtMode.VISUAL_NOVEL_ONLY -> "视觉小说"
    NovelArtMode.ALWAYS -> "全开"
}

@Composable
private fun NovelStageStatusCard(
    status: NovelStageStatus?,
    marking: Boolean,
    config: ReaderViewModel.NovelStageConfigState?,
    markingWorking: Boolean,
    artWorking: Boolean,
    chapterCount: Int,
    currentChapterIndex: Int,
    palette: ReaderPalette,
    onOpenImageStudio: () -> Unit,
    onOpenAiServices: () -> Unit,
    onOpenImageGenSettings: () -> Unit,
    onRefreshArt: () -> Unit,
    onRetrySingleArt: (String, String, String?, String?) -> Unit,
    onRetryFailedArt: () -> Unit,
    onCancelArt: () -> Unit,
    onRetry: () -> Unit,
    onBatchMark: (Int, Int, Boolean) -> Unit,
    onBatchStop: () -> Unit
) {
    var showBatchDialog by remember { mutableStateOf(false) }

    NovelStageArtBoard(
        status = status,
        marking = marking,
        markingWorking = markingWorking,
        artWorking = artWorking,
        markingModel = config?.markingModel,
        imageModel = config?.imageModel,
        billingSummary = config?.billingSummary,
        onRefreshArt = onRefreshArt,
        onRetrySingleArt = onRetrySingleArt,
        onRetryFailedArt = onRetryFailedArt,
        onCancelArt = onCancelArt,
        onRetryMark = onRetry,
        onOpenBatchDialog = { if (chapterCount > 0) showBatchDialog = true },
        onBatchStop = onBatchStop,
        onOpenImageStudio = onOpenImageStudio,
        onOpenAiServices = onOpenAiServices,
        onOpenImageGenSettings = onOpenImageGenSettings
    )

    if (showBatchDialog && chapterCount > 0) {
        NovelBatchMarkDialog(
            chapterCount = chapterCount,
            currentChapterIndex = currentChapterIndex,
            onDismiss = { showBatchDialog = false },
            onConfirm = { startIdx, endIdx, generateArt ->
                showBatchDialog = false
                onBatchMark(startIdx, endIdx, generateArt)
            }
        )
    }
}

@Composable
private fun NovelBatchMarkDialog(
    chapterCount: Int,
    currentChapterIndex: Int,
    onDismiss: () -> Unit,
    onConfirm: (startChapterIndex: Int, endChapterIndex: Int, generateArt: Boolean) -> Unit
) {
    val defaultStart = (currentChapterIndex + 1).coerceIn(1, chapterCount)
    val defaultEnd = (defaultStart + 9).coerceIn(defaultStart, chapterCount)
    var startText by remember { mutableStateOf(defaultStart.toString()) }
    var endText by remember { mutableStateOf(defaultEnd.toString()) }
    var includeArt by remember { mutableStateOf(false) }
    val startNum = startText.toIntOrNull()
    val endNum = endText.toIntOrNull()
    val valid = startNum != null && endNum != null &&
        startNum in 1..chapterCount && endNum in startNum..chapterCount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量整理章节") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "共 $chapterCount 章，仅整理尚未完成或正文已更新的章节，已整理章节自动跳过。",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it.filter(Char::isDigit) },
                        label = { Text("起始章") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it.filter(Char::isDigit) },
                        label = { Text("结束章") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("同时补画背景与立绘", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "关闭时只整理文本与角色；翻到章节再自动出图更省额度",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = includeArt, onCheckedChange = { includeArt = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val s = (startNum!! - 1).coerceIn(0, chapterCount - 1)
                    val e = (endNum!! - 1).coerceIn(s, chapterCount - 1)
                    onConfirm(s, e, includeArt)
                }
            ) { Text("开始整理") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun NovelStageChoiceRow(
    title: String,
    summary: String,
    value: Int,
    palette: ReaderPalette,
    from: Int = 0,
    to: Int = 3,
    onChange: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(summary, style = MaterialTheme.typography.labelSmall, color = palette.muted)
            }
            Text(
                value.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (from..to).forEach { choice ->
                SegChip(
                    text = choice.toString(),
                    selected = value == choice,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = { onChange(choice) }
                )
            }
        }
    }
}

@Composable
internal fun ChineseConversionPage(
    mode: ChineseConversionMode,
    palette: ReaderPalette,
    onChange: (ChineseConversionMode) -> Unit
) {
    listOf(
        Triple(ChineseConversionMode.OFF, "关闭", "显示书籍原文"),
        Triple(ChineseConversionMode.TW2SP, "简体（大陆用语）", "繁体转简体并改写地区词"),
        Triple(ChineseConversionMode.S2TWP, "繁体（台湾用语）", "简体转台湾正体并改写地区词")
    ).forEach { (value, title, summary) ->
        TypographyChoiceRow(
            title = title,
            summary = summary,
            selected = value == mode,
            palette = palette,
            onClick = { onChange(value) }
        )
    }
    Text(
        "仅改变阅读显示并记住本书选择，不生成新文件。开启后请关闭转换再编辑原文。",
        style = MaterialTheme.typography.bodySmall,
        color = palette.muted,
        modifier = Modifier.padding(top = 12.dp)
    )
}

private fun PageTurnAnimation.turnDescription(): String = when (this) {
    PageTurnAnimation.MODERN_SIMULATION -> "随手势斜向卷页、背面透字、纸边高光与书脊阴影"
    PageTurnAnimation.SIMULATION -> "带折页与投影的翻书效果"
    PageTurnAnimation.COVER -> "新页从边缘覆盖上来"
    PageTurnAnimation.SLIDE -> "两页一起横向平移"
    PageTurnAnimation.NONE -> "直接切换，最省电"
}

internal fun PageTurnAnimation.shortLabel(): String = when (this) {
    PageTurnAnimation.MODERN_SIMULATION -> "现代仿真"
    PageTurnAnimation.SIMULATION -> "仿真"
    PageTurnAnimation.COVER -> "覆盖"
    PageTurnAnimation.SLIDE -> "平移"
    PageTurnAnimation.NONE -> "无"
}
