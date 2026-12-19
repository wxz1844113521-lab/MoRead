package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationPolicyCard
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import com.mozhi.reader.ui.components.MoReadBottomSheet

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
    stylePresets: List<StylePreset> = emptyList(),
    activeStyleId: String? = null,
    onSelectStylePreset: (String?) -> Unit = {},
    palette: ReaderPalette? = null
) {
    var showPrefetchConfirm by remember { mutableStateOf(false) }
    var batchCount by remember { mutableStateOf(1) }
    val chapterNeedsRetry = tasks.any { task ->
        task.chapterIndex == chapterIndex && task.status in setOf(
            IllustrationAutomationTask.Status.FAILED,
            IllustrationAutomationTask.Status.PAUSED,
            IllustrationAutomationTask.Status.UNKNOWN_RESULT,
            IllustrationAutomationTask.Status.CANCELLED
        )
    }
    val ink = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    val muted = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary
    val onAccent = palette?.onAccent ?: MaterialTheme.colorScheme.onPrimary
    val groupColor = if (palette != null) palette.onBackground.copy(alpha = 0.05f)
    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val pillIdle = if (palette != null) palette.onBackground.copy(alpha = 0.08f)
    else MaterialTheme.colorScheme.surface
    val hairline = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
        contentColor = ink,
        scrimColor = palette?.scrim ?: BottomSheetDefaults.ScrimColor
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp)
                .testTag("reader-illustration-quick-panel"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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

            // Layer 1: primary background drawing card.
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = groupColor,
                border = BorderStroke(1.dp, hairline),
                modifier = Modifier.fillMaxWidth().testTag("reader-illustration-batch-section")
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.reader_illustration_batch_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ink
                        )
                        Text(
                            stringResource(R.string.reader_illustration_batch_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BatchCountPill(
                            selected = batchCount == 1,
                            label = stringResource(R.string.reader_illustration_batch_count_1),
                            tag = "reader-illustration-batch-count-1",
                            accent = accent,
                            onAccent = onAccent,
                            idle = pillIdle,
                            muted = muted,
                            hairline = hairline,
                            onClick = { batchCount = 1 },
                            modifier = Modifier.weight(1f)
                        )
                        BatchCountPill(
                            selected = batchCount == 3,
                            label = stringResource(R.string.reader_illustration_batch_count_n, 3),
                            tag = "reader-illustration-batch-count-3",
                            accent = accent,
                            onAccent = onAccent,
                            idle = pillIdle,
                            muted = muted,
                            hairline = hairline,
                            onClick = { batchCount = 3 },
                            modifier = Modifier.weight(1f)
                        )
                        BatchCountPill(
                            selected = batchCount == 5,
                            label = stringResource(R.string.reader_illustration_batch_count_n, 5),
                            tag = "reader-illustration-batch-count-5",
                            accent = accent,
                            onAccent = onAccent,
                            idle = pillIdle,
                            muted = muted,
                            hairline = hairline,
                            onClick = { batchCount = 5 },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = { onStartBatch(batchCount); onDismiss() },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .testTag("reader-illustration-batch-start")
                    ) {
                        Text(stringResource(R.string.reader_illustration_batch_start), fontWeight = FontWeight.SemiBold)
                    }
                    if (chapterNeedsRetry) {
                        OutlinedButton(
                            onClick = { onRetryUnfinished(); onDismiss() },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
                            modifier = Modifier.fillMaxWidth().testTag("reader-illustration-retry-unfinished")
                        ) {
                            Text(stringResource(R.string.reader_illustration_retry_unfinished),
                                maxLines = 2, textAlign = TextAlign.Center)
                        }
                    }
                }
            }

            // Layer 2: equal-width secondary entry points and style presets.
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSelectPassage,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, hairline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                        .testTag("reader-illustration-select-passage")
                ) {
                    Text(
                        stringResource(R.string.reader_illustration_select_passage),
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                OutlinedButton(
                    onClick = onIllustrateChapter,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, hairline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                        .testTag("reader-illustration-whole-chapter")
                ) {
                    Text(
                        stringResource(R.string.reader_illustration_whole_chapter),
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            if (stylePresets.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(R.string.reader_illustration_style_preset_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = muted,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier.weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .testTag("reader-illustration-style-preset-row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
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
            }

            // Layer 3: low-frequency display and automation configuration folded by default.
            val modeLabel = stringResource(when (policy.mode) {
                IllustrationAutomationMode.MANUAL -> R.string.illustration_automation_mode_manual
                IllustrationAutomationMode.SMART_ASSISTED -> R.string.illustration_automation_mode_smart
                IllustrationAutomationMode.AUTO_ILLUSTRATION -> R.string.illustration_automation_mode_auto
                IllustrationAutomationMode.IMMERSIVE -> R.string.illustration_automation_mode_immersive
            })
            val activeTaskCount = tasks.count { it.status.isResumable() }
            val prefetchEnabled = policy.mode != IllustrationAutomationMode.MANUAL &&
                (policy.mode != IllustrationAutomationMode.IMMERSIVE || policy.immersiveAuthorized)
            val displayLabel = stringResource(illustrationDisplayLabel(illustrationDisplayMode))
            val foldSummary = buildList {
                add(displayLabel)
                add(stringResource(
                    if (prefetchEnabled) R.string.reader_illustration_fold_summary_prefetch_on
                    else R.string.reader_illustration_fold_summary_manual
                ))
                if (tasks.isNotEmpty()) add(stringResource(R.string.ui_r3_task_count, tasks.size))
            }.joinToString(" · ")
            QuickPanelFoldSection(
                title = stringResource(R.string.reader_illustration_fold_title),
                summary = foldSummary,
                testTag = "reader-illustration-policy-section",
                ink = ink,
                muted = muted,
                hairline = hairline
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().testTag("reader-illustration-display-setting"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.reader_illustration_display_title),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                stringResource(
                                    if (artEmbedded) R.string.reader_illustration_display_on
                                    else R.string.reader_illustration_display_off
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = artEmbedded,
                            onCheckedChange = { onArtEmbeddedChange() },
                            modifier = Modifier.testTag("reader-illustration-display-switch")
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.reader_illustration_style_title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        IllustrationDisplayModeChips(illustrationDisplayMode, onIllustrationDisplayModeChange)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().testTag("reader-illustration-prefetch-quick-row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.reader_illustration_prefetch_quick_title),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                if (prefetchEnabled) {
                                    stringResource(
                                        R.string.reader_illustration_prefetch_quick_summary_on,
                                        modeLabel,
                                        policy.preGenerateChapters,
                                        activeTaskCount
                                    )
                                } else {
                                    stringResource(R.string.reader_illustration_prefetch_quick_summary_off)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = prefetchEnabled,
                            onCheckedChange = { enable ->
                                when {
                                    !enable -> onPolicyChange(
                                        policy.copy(
                                            mode = IllustrationAutomationMode.MANUAL,
                                            immersiveAuthorized = false
                                        )
                                    )
                                    policy.immersiveAuthorized -> onPolicyChange(
                                        policy.copy(
                                            mode = IllustrationAutomationMode.IMMERSIVE,
                                            immersiveAuthorized = true,
                                            preGenerateChapters = policy.preGenerateChapters.coerceAtLeast(1)
                                        )
                                    )
                                    else -> showPrefetchConfirm = true
                                }
                            },
                            modifier = Modifier.testTag("reader-illustration-prefetch-quick-switch")
                        )
                    }
                    IllustrationAutomationPolicyCard(
                        policy = policy,
                        onPolicyChange = onPolicyChange,
                        tasks = tasks,
                        onOpenTasks = onOpenStudio,
                        onCancelTask = onCancelTask,
                        onCancelAllTasks = { list -> list.forEach(onCancelTask) },
                        showTitle = false
                    )
                }
            }
        }
    }
    if (showPrefetchConfirm) {
        AlertDialog(
            onDismissRequest = { showPrefetchConfirm = false },
            title = { Text(stringResource(R.string.reader_illustration_prefetch_confirm_title)) },
            text = { Text(stringResource(R.string.reader_illustration_prefetch_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPrefetchConfirm = false
                        onPolicyChange(
                            policy.copy(
                                mode = IllustrationAutomationMode.IMMERSIVE,
                                immersiveAuthorized = true,
                                preGenerateChapters = policy.preGenerateChapters.coerceAtLeast(1)
                            )
                        )
                    },
                    modifier = Modifier.testTag("reader-illustration-prefetch-confirm")
                ) { Text(stringResource(R.string.reader_illustration_prefetch_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showPrefetchConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}