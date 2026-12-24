package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ComicPanelPromptSupport

/** Two-state gate on Selection Direct: Direct (default) vs Draft-first spacious Chinese view. */
enum class SelectionDirectGateMode {
    DIRECT,
    DRAFT_FIRST
}

/**
 * Full-height spacious paper-ink Chinese Draft Confirm view.
 * Dedicates >60% of the main viewport to large-type, generously spaced Chinese scene editing.
 * Source excerpt and English prompts stay collapsed into minimalist single-line rows by default.
 * In multi-panel mode (2/3/4), defaults to top panel tabs + single-panel large editor with an
 * optional "Overview" toggle to read/edit all panels stacked vertically.
 */
@Composable
fun SelectionDirectDraftConfirmDialog(
    state: SelectionDirectSheetState,
    palette: ReaderPalette? = null,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onPanelModeChange: (ComicPanelMode) -> Unit,
    onChineseOverviewChange: (String) -> Unit,
    onChinesePanelChange: (Int, String) -> Unit,
    onPositiveChange: (String) -> Unit,
    onNegativeChange: (String) -> Unit,
    onQuickTweak: (String) -> Unit,
    onRedraft: () -> Unit,
    onCancelBusy: () -> Unit,
    onConfirmGenerate: () -> Unit
) {
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        SelectionDirectDraftConfirmContent(
            state = state,
            palette = palette,
            onBack = onBack,
            onClose = onClose,
            onPanelModeChange = onPanelModeChange,
            onChineseOverviewChange = onChineseOverviewChange,
            onChinesePanelChange = onChinesePanelChange,
            onPositiveChange = onPositiveChange,
            onNegativeChange = onNegativeChange,
            onQuickTweak = onQuickTweak,
            onRedraft = onRedraft,
            onCancelBusy = onCancelBusy,
            onConfirmGenerate = onConfirmGenerate
        )
    }
}

@Composable
fun SelectionDirectDraftConfirmContent(
    state: SelectionDirectSheetState,
    modifier: Modifier = Modifier,
    palette: ReaderPalette? = null,
    onBack: () -> Unit = {},
    onClose: () -> Unit = {},
    onPanelModeChange: (ComicPanelMode) -> Unit = {},
    onChineseOverviewChange: (String) -> Unit = {},
    onChinesePanelChange: (Int, String) -> Unit = { _, _ -> },
    onPositiveChange: (String) -> Unit = {},
    onNegativeChange: (String) -> Unit = {},
    onQuickTweak: (String) -> Unit = {},
    onRedraft: () -> Unit = {},
    onCancelBusy: () -> Unit = {},
    onConfirmGenerate: () -> Unit = {}
) {
    val bg = palette?.background ?: MaterialTheme.colorScheme.background
    val surface = palette?.glassStrong ?: MaterialTheme.colorScheme.surface
    val ink = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    val muted = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary
    val onAccent = palette?.onAccent ?: MaterialTheme.colorScheme.onPrimary
    val hairline = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val nsfwAccent = Color(0xFF9E3A2A)
    val primaryColor = if (state.isNsfw) nsfwAccent else accent
    val primaryOnColor = if (state.isNsfw) Color.White else onAccent

    var excerptExpanded by remember { mutableStateOf(false) }
    var enPromptExpanded by remember { mutableStateOf(false) }
    var overviewMode by remember(state.panelMode) { mutableStateOf(false) }
    var activePanelIdx by remember(state.panelMode) { mutableIntStateOf(0) }
    var panelPickerOpen by remember { mutableStateOf(false) }
    val clampedIdx = activePanelIdx.coerceIn(0, (state.panelMode.panelCount - 1).coerceAtLeast(0))
    val normalizedPanels = remember(state.panelMode, state.draftPanelsZh, state.draftChineseOverview) {
        if (state.panelMode.isMultiPanel) {
            val base = if (state.draftPanelsZh.size == state.panelMode.panelCount) state.draftPanelsZh
            else ComicPanelPromptSupport.splitComicDraftPanels(state.draftChineseOverview, state.panelMode.panelCount)
            ComicPanelPromptSupport.normalizePanelList(base, state.panelMode.panelCount)
        } else {
            listOf(state.draftChineseOverview)
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = surface,
        unfocusedContainerColor = surface,
        focusedBorderColor = primaryColor.copy(alpha = 0.55f),
        unfocusedBorderColor = hairline,
        focusedTextColor = ink,
        unfocusedTextColor = ink,
        cursorColor = primaryColor
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .testTag("selection-draft-confirm-screen")
    ) {
        // Minimal single-line top bar: Back | Title | (Overview toggle if multi-panel) | Panel format chip | Close
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp).testTag("draft-confirm-back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.sw_compare_exit), tint = ink)
            }
            Text(
                text = stringResource(R.string.sw2_draft_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (state.panelMode.isMultiPanel) {
                TextButton(
                    onClick = { overviewMode = !overviewMode },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("draft-confirm-overview-toggle")
                ) {
                    Text(
                        text = stringResource(
                            if (overviewMode) R.string.sw2_draft_single_panel_toggle
                            else R.string.sw2_draft_overview_toggle
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = primaryColor,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            ComicPanelCompactChip(
                mode = state.panelMode,
                onClick = { panelPickerOpen = true },
                ink = ink,
                accent = primaryColor,
                surfaceColor = surface,
                borderColor = hairline
            )
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp).testTag("draft-confirm-close")) {
                Icon(Icons.Outlined.Close, stringResource(R.string.sw_action_close), tint = muted)
            }
        }

        // Single-line collapsed source excerpt (default closed)
        MinimalFoldRow(
            label = stringResource(R.string.sw2_draft_fold_excerpt),
            preview = state.excerpt.replace('\n', ' ').trim(),
            expanded = excerptExpanded,
            ink = ink,
            muted = muted,
            hairline = hairline,
            tag = "draft-fold-excerpt",
            onClick = { excerptExpanded = !excerptExpanded }
        )
        AnimatedVisibility(visible = excerptExpanded) {
            Text(
                text = state.excerpt,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                color = muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }

        // Multi-panel top tabs (when multi-panel & not overview)
        if (state.panelMode.isMultiPanel && !overviewMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp)
                    .horizontalScroll(rememberScrollState())
                    .testTag("draft-panel-tabs"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(state.panelMode.panelCount) { idx ->
                    val isSelected = idx == clampedIdx
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isSelected) primaryColor.copy(alpha = 0.14f) else surface,
                        border = BorderStroke(1.dp, if (isSelected) primaryColor.copy(alpha = 0.55f) else hairline),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { activePanelIdx = idx }
                            .semantics { selected = isSelected }
                            .testTag("draft-panel-tab-$idx")
                    ) {
                        Text(
                            text = stringResource(R.string.sw2_draft_panel_tab, idx + 1),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) primaryColor else ink,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // HERO >60% viewport: Spacious large-font, wide line-height Chinese editor
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp)
        ) {
            if (!state.panelMode.isMultiPanel) {
                OutlinedTextField(
                    value = state.draftChineseOverview,
                    onValueChange = onChineseOverviewChange,
                    label = { Text(stringResource(R.string.sw2_draft_zh_label)) },
                    placeholder = { Text(stringResource(R.string.sw2_draft_zh_placeholder)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        lineHeight = 28.sp,
                        letterSpacing = 0.2.sp
                    ),
                    shape = RoundedCornerShape(18.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("draft-zh-main-editor")
                )
            } else if (!overviewMode) {
                OutlinedTextField(
                    value = normalizedPanels[clampedIdx],
                    onValueChange = { onChinesePanelChange(clampedIdx, it) },
                    label = { Text(stringResource(R.string.sw2_draft_panel_tab, clampedIdx + 1)) },
                    placeholder = { Text(stringResource(R.string.sw2_draft_panel_placeholder, clampedIdx + 1)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        lineHeight = 28.sp,
                        letterSpacing = 0.2.sp
                    ),
                    shape = RoundedCornerShape(18.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("draft-zh-panel-editor-$clampedIdx")
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    normalizedPanels.forEachIndexed { idx, text ->
                        OutlinedTextField(
                            value = text,
                            onValueChange = { onChinesePanelChange(idx, it) },
                            label = { Text(stringResource(R.string.sw2_draft_panel_tab, idx + 1)) },
                            placeholder = { Text(stringResource(R.string.sw2_draft_panel_placeholder, idx + 1)) },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                lineHeight = 25.sp
                            ),
                            minLines = 3,
                            maxLines = 6,
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("draft-zh-overview-panel-$idx")
                        )
                    }
                }
            }
        }

        // Single-line collapsed English prompt (default closed)
        MinimalFoldRow(
            label = stringResource(R.string.sw2_draft_fold_en_prompt),
            preview = state.draftPositive.replace('\n', ' ').trim(),
            expanded = enPromptExpanded,
            ink = ink,
            muted = muted,
            hairline = hairline,
            tag = "draft-fold-en-prompt",
            onClick = { enPromptExpanded = !enPromptExpanded }
        )
        AnimatedVisibility(visible = enPromptExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = state.draftPositive,
                    onValueChange = onPositiveChange,
                    label = { Text(stringResource(R.string.sw2_draft_en_positive_label)) },
                    minLines = 2,
                    maxLines = 4,
                    textStyle = MaterialTheme.typography.bodySmall,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.draftNegative,
                    onValueChange = onNegativeChange,
                    label = { Text(stringResource(R.string.sw2_draft_en_negative_label)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        DraftConfirmQuickTweakRow(!state.isDrafting && !state.isGenerating, ink, surface, hairline, onQuickTweak)
        DraftConfirmBottomBar(
            state.isDrafting, state.isGenerating, ink, hairline, primaryColor, primaryOnColor,
            onRedraft, onCancelBusy, onConfirmGenerate
        )
    }

    if (panelPickerOpen) {
        ComicPanelWheelPickerSheet(
            current = state.panelMode,
            onDismiss = { panelPickerOpen = false },
            onConfirm = { picked ->
                panelPickerOpen = false
                onPanelModeChange(picked)
            },
            containerColor = surface,
            contentColor = ink,
            mutedColor = muted,
            accentColor = primaryColor
        )
    }
}
