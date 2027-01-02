package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.toSimpleState
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBar
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.components.chapterCountWheelOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderIllustrationQuickPanel(
    chapterTitle: String,
    artEmbedded: Boolean,
    onDismiss: () -> Unit,
    onSelectPassage: () -> Unit,
    onIllustrateChapter: () -> Unit,
    onOpenStudio: () -> Unit,
    onArtEmbeddedChange: () -> Unit,
    policy: IllustrationAutomationPolicy = IllustrationAutomationPolicy(),
    onPolicyChange: (IllustrationAutomationPolicy) -> Unit = {},
    tasks: List<IllustrationAutomationTask> = emptyList(),
    onCancelTask: (IllustrationAutomationTask) -> Unit = {},
    illustrationDisplayMode: IllustrationDisplayMode = IllustrationDisplayMode.NATURAL,
    onIllustrationDisplayModeChange: (IllustrationDisplayMode) -> Unit = {},
    chapterIndex: Int = 0,
    onStartBatch: (Int) -> Unit = {},
    onRetryUnfinished: () -> Unit = {},
    onRetryChapter: (Int) -> Unit = { onRetryUnfinished() },
    onReviewChapter: ((Int) -> Unit)? = null,
    stylePresets: List<StylePreset> = emptyList(),
    activeStyleId: String? = null,
    onSelectStylePreset: (String?) -> Unit = {},
    palette: ReaderPalette? = null,
    recipeState: IllustrationRecipeBarState = IllustrationRecipeBarState(),
    liveShots: List<QuickPanelShotItem> = emptyList(),
    onJumpToShot: (QuickPanelShotItem) -> Unit = {},
    onRetryShot: (QuickPanelShotItem) -> Unit = { onRetryUnfinished() },
    onSwitchBuiltinAndRetry: (QuickPanelShotItem) -> Unit = { onIllustrateChapter() },
    onToggleDirectorMode: () -> Unit = {},
    maxShotsPerChapter: Int = 0,
    onMaxShotsPerChapterChange: (Int) -> Unit = {},
    chapterTitles: Map<Int, String> = emptyMap(),
    bookId: Long = 0L,
    liveProgressMap: Map<Pair<Long, Int>, ChapterIllustrationLiveProgress> = emptyMap(),
    onClickScheme: (() -> Unit)? = null,
    onClickMode: (() -> Unit)? = null,
    onClickCharacters: (() -> Unit)? = null,
    onOpenQueue: (() -> Unit)? = null,
    autoComicStrategy: Int = 0,
    onAutoComicStrategyChange: (Int) -> Unit = {}
) {
    val ink = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    val muted = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary
    val onAccent = palette?.onAccent ?: MaterialTheme.colorScheme.onPrimary
    val hairline = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
        contentColor = ink,
        scrimColor = palette?.scrim ?: BottomSheetDefaults.ScrimColor
    ) {
        ReaderIllustrationQuickPanelContent(
            chapterTitle = chapterTitle,
            artEmbedded = artEmbedded,
            onDismiss = onDismiss,
            onSelectPassage = onSelectPassage,
            onIllustrateChapter = onIllustrateChapter,
            onOpenStudio = onOpenStudio,
            onArtEmbeddedChange = onArtEmbeddedChange,
            policy = policy,
            onPolicyChange = onPolicyChange,
            tasks = tasks,
            onCancelTask = onCancelTask,
            illustrationDisplayMode = illustrationDisplayMode,
            onIllustrationDisplayModeChange = onIllustrationDisplayModeChange,
            chapterIndex = chapterIndex,
            onStartBatch = onStartBatch,
            onRetryUnfinished = onRetryUnfinished,
            onRetryChapter = onRetryChapter,
            onReviewChapter = onReviewChapter,
            stylePresets = stylePresets,
            activeStyleId = activeStyleId,
            onSelectStylePreset = onSelectStylePreset,
            palette = palette,
            recipeState = recipeState,
            liveShots = liveShots,
            onJumpToShot = onJumpToShot,
            onRetryShot = onRetryShot,
            onSwitchBuiltinAndRetry = onSwitchBuiltinAndRetry,
            onToggleDirectorMode = onToggleDirectorMode,
            maxShotsPerChapter = maxShotsPerChapter,
            onMaxShotsPerChapterChange = onMaxShotsPerChapterChange,
            chapterTitles = chapterTitles,
            bookId = bookId,
            liveProgressMap = liveProgressMap,
            onClickScheme = onClickScheme,
            onClickMode = onClickMode, onClickCharacters = onClickCharacters, onOpenQueue = onOpenQueue,
            autoComicStrategy = autoComicStrategy, onAutoComicStrategyChange = onAutoComicStrategyChange,
            ink = ink, muted = muted, accent = accent, onAccent = onAccent, hairline = hairline
        )
    }
}

@Composable
internal fun ReaderIllustrationQuickPanelContent(
    chapterTitle: String,
    artEmbedded: Boolean,
    onDismiss: () -> Unit = {},
    onSelectPassage: () -> Unit = {},
    onIllustrateChapter: () -> Unit = {},
    onOpenStudio: () -> Unit = {},
    onArtEmbeddedChange: () -> Unit = {},
    policy: IllustrationAutomationPolicy = IllustrationAutomationPolicy(),
    onPolicyChange: (IllustrationAutomationPolicy) -> Unit = {},
    tasks: List<IllustrationAutomationTask> = emptyList(),
    onCancelTask: (IllustrationAutomationTask) -> Unit = {},
    illustrationDisplayMode: IllustrationDisplayMode = IllustrationDisplayMode.NATURAL,
    onIllustrationDisplayModeChange: (IllustrationDisplayMode) -> Unit = {},
    chapterIndex: Int = 0,
    onStartBatch: (Int) -> Unit = {},
    onRetryUnfinished: () -> Unit = {},
    onRetryChapter: (Int) -> Unit = { onRetryUnfinished() },
    onReviewChapter: ((Int) -> Unit)? = null,
    stylePresets: List<StylePreset> = emptyList(),
    activeStyleId: String? = null,
    onSelectStylePreset: (String?) -> Unit = {},
    palette: ReaderPalette? = null,
    recipeState: IllustrationRecipeBarState = IllustrationRecipeBarState(),
    liveShots: List<QuickPanelShotItem> = emptyList(),
    onJumpToShot: (QuickPanelShotItem) -> Unit = {},
    onRetryShot: (QuickPanelShotItem) -> Unit = {},
    onSwitchBuiltinAndRetry: (QuickPanelShotItem) -> Unit = {},
    onToggleDirectorMode: () -> Unit = {},
    maxShotsPerChapter: Int = 0,
    onMaxShotsPerChapterChange: (Int) -> Unit = {},
    chapterTitles: Map<Int, String> = emptyMap(),
    bookId: Long = 0L,
    liveProgressMap: Map<Pair<Long, Int>, ChapterIllustrationLiveProgress> = emptyMap(),
    onClickScheme: (() -> Unit)? = null,
    onClickMode: (() -> Unit)? = null,
    onClickCharacters: (() -> Unit)? = null,
    onOpenQueue: (() -> Unit)? = null,
    autoComicStrategy: Int = 0,
    onAutoComicStrategyChange: (Int) -> Unit = {},
    ink: Color = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface,
    muted: Color = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant,
    accent: Color = palette?.accent ?: MaterialTheme.colorScheme.primary,
    onAccent: Color = palette?.onAccent ?: MaterialTheme.colorScheme.onPrimary,
    hairline: Color = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
) {
    var showStyleRow by remember { mutableStateOf(false) }
    var showPrefetchPicker by remember { mutableStateOf(false) }
    var pendingBatchChapters by remember { mutableStateOf<Int?>(null) }
    val simple = policy.toSimpleState()
    val groupColor = if (palette != null) palette.onBackground.copy(alpha = 0.05f)
    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val pillIdle = if (palette != null) palette.onBackground.copy(alpha = 0.08f)
    else MaterialTheme.colorScheme.surface

    val resolvedRecipe = recipeState.copy(
        styleName = recipeState.styleName.ifBlank {
            stylePresets.firstOrNull { it.id == activeStyleId }?.let { stylePresetName(it) }.orEmpty()
        }
    )

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 24.dp)
            .testTag("reader-illustration-quick-panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Compact Header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.reader_illustration_panel_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ink
                )
                Text(
                    chapterTitle.ifBlank { stringResource(R.string.reader_illustration_current_chapter) },
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onOpenStudio,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.testTag("reader-illustration-open-studio")
            ) {
                Text(
                    stringResource(R.string.i18n_cleanup_illustration_center_entry),
                    style = MaterialTheme.typography.labelLarge,
                    color = accent
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-illustration-quick-close")) {
                Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close), tint = ink)
            }
        }

        // Primary 2-button action row: Draw Chapter + Select Passage
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { onStartBatch(1); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1.25f).heightIn(min = 46.dp).testTag("reader-illustration-draw-chapter")
            ) {
                Text(stringResource(R.string.v139_quick_draw_chapter), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            OutlinedButton(
                onClick = onSelectPassage,
                border = BorderStroke(1.dp, hairline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("reader-illustration-select-passage")
            ) {
                Text(stringResource(R.string.v139_quick_select_passage), color = ink, maxLines = 1)
            }
        }

        // Lightweight Recipe Bar directly beneath actions
        IllustrationRecipeBar(
            state = resolvedRecipe,
            ink = ink,
            muted = muted,
            accent = accent,
            surfaceColor = groupColor,
            borderColor = hairline,
            onClickMode = onClickMode ?: onToggleDirectorMode,
            onClickStyle = { if (stylePresets.isNotEmpty()) showStyleRow = !showStyleRow },
            onClickScheme = onClickScheme ?: onOpenStudio,
            onClickCharacters = onClickCharacters ?: onOpenStudio
        )

        AnimatedVisibility(visible = showStyleRow && stylePresets.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("reader-illustration-style-preset-row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReaderSelectableChip(
                    label = stringResource(R.string.reader_illustration_style_preset_none),
                    selected = activeStyleId == null,
                    tag = "reader-illustration-style-preset-none",
                    onClick = { onSelectStylePreset(null) }
                )
                stylePresets.forEach { preset ->
                    ReaderSelectableChip(
                        label = stylePresetName(preset),
                        selected = activeStyleId == preset.id,
                        tag = "reader-illustration-style-preset-${preset.id}",
                        onClick = { onSelectStylePreset(preset.id) }
                    )
                }
            }
        }

        // 2. Active tasks + Live Chapter Shot List right above the fold
        QuickPanelActiveTasksStrip(
            tasks = tasks, ink = ink, muted = muted, accent = accent,
            surfaceColor = groupColor, hairline = hairline, onCancelTask = onCancelTask,
            chapterTitles = chapterTitles, bookId = bookId, liveProgressMap = liveProgressMap,
            onRetryChapter = onRetryChapter, onReviewChapter = onReviewChapter ?: { onDismiss(); onOpenStudio() },
            onOpenQueue = onOpenQueue?.let { cb -> { onDismiss(); cb() } }
        )

        ReaderQuickPanelShotList(
            shots = liveShots,
            ink = ink,
            muted = muted,
            accent = accent,
            surfaceColor = groupColor,
            hairline = hairline,
            onJumpToShot = onJumpToShot,
            onRetryShot = onRetryShot,
            onSwitchBuiltinAndRetry = onSwitchBuiltinAndRetry
        )

        // 3. Collapsed Group A: Auto-illustrate, batch 3/5, wheel limits
        val autoSummary = if (simple.autoIllustrateWhileReading) {
            stringResource(R.string.v1394_quick_auto_summary_on, policy.preGenerateChapters)
        } else {
            stringResource(R.string.v1394_quick_auto_summary_off)
        }
        QuickPanelFoldSection(
            title = stringResource(R.string.v1394_quick_fold_auto_batch), summary = autoSummary,
            testTag = "reader-illustration-batch-section", ink = ink, muted = muted, hairline = hairline, surfaceColor = groupColor
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pendingBatchChapters = 3 },
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp).testTag("reader-illustration-batch-next-3")
                    ) {
                        Text(stringResource(R.string.v13911_quick_draw_next_batch, 3), style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { pendingBatchChapters = 5 },
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp).testTag("reader-illustration-batch-next-5")
                    ) {
                        Text(stringResource(R.string.v13911_quick_draw_next_batch, 5), style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.v139_quick_auto_title), style = MaterialTheme.typography.bodyLarge, color = ink)
                        Text(
                            stringResource(
                                if (simple.autoIllustrateWhileReading) R.string.v139_quick_auto_desc_on
                                else R.string.v139_quick_auto_desc_off
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = simple.autoIllustrateWhileReading,
                        onCheckedChange = { enabled ->
                            onPolicyChange(simple.copy(autoIllustrateWhileReading = enabled).toPolicy(policy))
                        },
                        modifier = Modifier.testTag("reader-illustration-prefetch-quick-switch")
                    )
                }
                AnimatedVisibility(visible = simple.autoIllustrateWhileReading) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.v139_quick_review_before_gen), style = MaterialTheme.typography.bodyMedium, color = ink)
                                Text(stringResource(R.string.v139_quick_review_before_gen_desc), style = MaterialTheme.typography.labelSmall, color = muted)
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = simple.reviewBeforeGenerating,
                                onCheckedChange = { review ->
                                    onPolicyChange(simple.copy(reviewBeforeGenerating = review).toPolicy(policy))
                                }
                            )
                        }
                        MoReadWheelSettingRow(
                            title = stringResource(R.string.v139_quick_prefetch_chapters),
                            valueText = stringResource(R.string.pb_wheel_chapters_value, policy.preGenerateChapters),
                            onClick = { showPrefetchPicker = true },
                            valueTestTag = "quick-prefetch-value",
                            containerColor = pillIdle,
                            borderColor = hairline,
                            inkColor = ink,
                            mutedColor = muted,
                            modifier = Modifier.testTag("quick-prefetch-row")
                        )
                    }
                }
                ReaderIllustrationShotLimitRow(maxShotsPerChapter, onMaxShotsPerChapterChange, ink, muted)
                ReaderComicStrategyRow(autoComicStrategy, onAutoComicStrategyChange, ink, muted)
            }
        }

        // 4. Collapsed Group B: Display & Layout Settings
        val displayLabel = stringResource(illustrationDisplayLabel(illustrationDisplayMode))
        QuickPanelFoldSection(
            title = stringResource(R.string.v139_quick_fold_display), summary = displayLabel,
            testTag = "reader-illustration-policy-section", ink = ink, muted = muted, hairline = hairline, surfaceColor = groupColor
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("reader-illustration-display-setting"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.reader_illustration_display_title), style = MaterialTheme.typography.bodyLarge, color = ink)
                        Text(
                            stringResource(
                                if (artEmbedded) R.string.reader_illustration_display_on
                                else R.string.reader_illustration_display_off
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = artEmbedded,
                        onCheckedChange = { onArtEmbeddedChange() },
                        modifier = Modifier.testTag("reader-illustration-display-switch")
                    )
                }
                IllustrationDisplayModeChips(illustrationDisplayMode, onIllustrationDisplayModeChange)
            }
        }
    }
    pendingBatchChapters?.let { chapters ->
        val perChapterCap = if (maxShotsPerChapter > 0) maxShotsPerChapter else 4
        AlertDialog(
            onDismissRequest = { pendingBatchChapters = null },
            title = { Text(stringResource(R.string.v146_batch_confirm_title)) },
            text = { Text(stringResource(R.string.v146_batch_confirm_desc, chapters, chapters * perChapterCap)) },
            confirmButton = {
                TextButton(
                    onClick = { pendingBatchChapters = null; onStartBatch(chapters); onDismiss() },
                    modifier = Modifier.testTag("reader-illustration-batch-confirm-start")
                ) { Text(stringResource(R.string.v146_batch_confirm_start)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingBatchChapters = null }) { Text(stringResource(R.string.action_cancel)) }
            },
            modifier = Modifier.testTag("reader-illustration-batch-confirm-dialog")
        )
    }
    if (showPrefetchPicker) {
        MoReadWheelPickerSheet(
            title = stringResource(R.string.pb_wheel_prefetch_title),
            options = chapterCountWheelOptions(1..10),
            selectedValue = policy.preGenerateChapters.coerceIn(1, 10),
            onDismiss = { showPrefetchPicker = false },
            onConfirm = { picked ->
                showPrefetchPicker = false
                onPolicyChange(policy.copy(preGenerateChapters = picked))
            }
        )
    }
}
