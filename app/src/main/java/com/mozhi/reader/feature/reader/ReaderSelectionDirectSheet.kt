package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSelectionDirectSheet(
    state: SelectionDirectSheetState,
    palette: ReaderPalette? = null,
    onDismiss: () -> Unit,
    onToggleNsfw: (Boolean) -> Unit,
    onToggleHighFidelity: (Boolean) -> Unit = {},
    onOpenUncensoredConfig: () -> Unit,
    onToggleCharacter: (String) -> Unit,
    onEditCharacter: (String) -> Unit = {},
    onDraftPositiveChange: (String) -> Unit = {},
    onDraftNegativeChange: (String) -> Unit = {},
    onDraftCharacterPromptChange: (Int, String) -> Unit = { _, _ -> },
    onClearDraft: () -> Unit = {},
    onClickDraftPrompt: () -> Unit,
    onClickGenerate: () -> Unit,
    onClickMode: () -> Unit = {},
    onClickStyle: () -> Unit = {},
    onClickScheme: () -> Unit = {},
    onSelectGateMode: (SelectionDirectGateMode) -> Unit = {},
    onSelectPanelMode: (com.mozhi.reader.ai.media.ComicPanelMode) -> Unit = {},
    onCancelBusy: () -> Unit = {},
    errorMessage: String? = null
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
        contentColor = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface,
        scrimColor = palette?.scrim ?: BottomSheetDefaults.ScrimColor
    ) {
        ReaderSelectionDirectContent(
            state = state, palette = palette, onDismiss = onDismiss,
            onToggleNsfw = onToggleNsfw, onToggleHighFidelity = onToggleHighFidelity,
            onOpenUncensoredConfig = onOpenUncensoredConfig, onToggleCharacter = onToggleCharacter,
            onEditCharacter = onEditCharacter, onDraftPositiveChange = onDraftPositiveChange,
            onDraftNegativeChange = onDraftNegativeChange, onDraftCharacterPromptChange = onDraftCharacterPromptChange,
            onClearDraft = onClearDraft, onClickDraftPrompt = onClickDraftPrompt,
            onClickGenerate = onClickGenerate, onClickMode = onClickMode,
            onClickStyle = onClickStyle, onClickScheme = onClickScheme,
            onSelectGateMode = onSelectGateMode, onSelectPanelMode = onSelectPanelMode, onCancelBusy = onCancelBusy,
            errorMessage = errorMessage
        )
    }
}

@Composable
fun ReaderSelectionDirectContent(
    state: SelectionDirectSheetState,
    modifier: Modifier = Modifier,
    palette: ReaderPalette? = null,
    onDismiss: () -> Unit = {},
    onToggleNsfw: (Boolean) -> Unit = {},
    onToggleHighFidelity: (Boolean) -> Unit = {},
    onOpenUncensoredConfig: () -> Unit = {},
    onToggleCharacter: (String) -> Unit = {},
    onEditCharacter: (String) -> Unit = {},
    onDraftPositiveChange: (String) -> Unit = {},
    onDraftNegativeChange: (String) -> Unit = {},
    onDraftCharacterPromptChange: (Int, String) -> Unit = { _, _ -> },
    onClearDraft: () -> Unit = {},
    onClickDraftPrompt: () -> Unit = {},
    onClickGenerate: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onClickMode: () -> Unit = {},
    onClickStyle: () -> Unit = {},
    onClickScheme: () -> Unit = {},
    onSelectGateMode: (SelectionDirectGateMode) -> Unit = {},
    onSelectPanelMode: (com.mozhi.reader.ai.media.ComicPanelMode) -> Unit = {},
    onCancelBusy: () -> Unit = {},
    errorMessage: String? = null
) {
    var excerptExpanded by remember { mutableStateOf(false) }
    val ink = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    val muted = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary
    val onAccent = palette?.onAccent ?: MaterialTheme.colorScheme.onPrimary
    val hairline = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val cardBg = if (palette != null) palette.onBackground.copy(alpha = 0.05f)
    else MaterialTheme.colorScheme.surfaceContainerLow
    val nsfwAccent = Color(0xFF9E3A2A)
    val warningColor = Color(0xFFB53B2C)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 18.dp)
            .testTag("reader-selection-direct-sheet"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Single-row light header: Title + compact NSFW & High-Fidelity capsule toggles + Close
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.v139_direct_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ink
                )
                HeaderTogglePill(
                    label = stringResource(R.string.v139_direct_nsfw_pill),
                    active = state.isNsfw,
                    activeColor = nsfwAccent,
                    muted = muted,
                    surfaceColor = cardBg,
                    borderColor = hairline,
                    tag = "selection-direct-nsfw-switch",
                    onClick = { onToggleNsfw(!state.isNsfw) }
                )
                HeaderTogglePill(
                    label = stringResource(R.string.v139_direct_high_fidelity_pill),
                    active = state.highFidelity,
                    activeColor = accent,
                    muted = muted,
                    surfaceColor = cardBg,
                    borderColor = hairline,
                    tag = "selection-direct-high-fidelity-switch",
                    onClick = { onToggleHighFidelity(!state.highFidelity) }
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close), tint = ink)
            }
        }

        // Restrained dual-gate toggle: Direct (default) vs Draft-first spacious Chinese confirm
        SelectionDirectGateToggle(
            mode = state.gateMode, onSelect = onSelectGateMode,
            ink = ink, muted = muted, accent = if (state.isNsfw) nsfwAccent else accent,
            surfaceColor = cardBg, borderColor = hairline
        )

        // Scrollable middle body so bottom action buttons always stay anchored
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 2. Slim left-bar quote (max 2 lines by default; tap quote itself to expand/collapse)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { excerptExpanded = !excerptExpanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (state.isNsfw) nsfwAccent.copy(alpha = 0.55f) else accent.copy(alpha = 0.45f))
                )
                Text(
                    text = state.excerpt,
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    maxLines = if (excerptExpanded) 12 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // 3. Single-row compact recipe chips: [Style] · [Scheme] · (when NSFW: [Uncensored])
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("illustration-recipe-bar"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val styleLabel = state.recipe.styleName.ifBlank { stringResource(R.string.v139_recipe_style_unset) }
                    val schemeLabel = state.recipe.schemeName.ifBlank { stringResource(R.string.v139_recipe_scheme_unset) }
                    DirectChip(
                        text = styleLabel,
                        highlight = state.recipe.styleName.isNotBlank(),
                        warning = state.recipe.hasStyleWarning || state.recipe.styleName.isBlank(),
                        ink = ink, muted = muted, accent = accent, warningColor = warningColor,
                        surfaceColor = cardBg, borderColor = hairline,
                        tag = "recipe-chip-style",
                        onClick = onClickStyle
                    )
                    DirectChip(
                        text = schemeLabel,
                        highlight = false,
                        warning = state.recipe.hasSchemeWarning || state.recipe.schemeName.isBlank(),
                        ink = ink, muted = muted, accent = accent, warningColor = warningColor,
                        surfaceColor = cardBg, borderColor = hairline,
                        tag = "recipe-chip-scheme",
                        onClick = onClickScheme
                    )
                    if (state.isNsfw) {
                        val uncensored = state.uncensoredModelName?.takeIf(String::isNotBlank)
                        DirectChip(
                            text = uncensored ?: stringResource(R.string.v139_recipe_uncensored_unset),
                            highlight = uncensored != null,
                            warning = uncensored == null,
                            ink = ink, muted = muted, accent = nsfwAccent, warningColor = warningColor,
                            surfaceColor = cardBg, borderColor = hairline,
                            tag = "recipe-chip-uncensored",
                            onClick = onOpenUncensoredConfig
                        )
                    }
                }
                if (state.isNsfw) {
                    val model = state.uncensoredModelName?.takeIf(String::isNotBlank)
                    val switched = state.autoSwitchedSchemeName?.takeIf(String::isNotBlank)
                    val hintText = when {
                        model == null -> stringResource(R.string.v139_direct_nsfw_hint_missing)
                        switched != null -> stringResource(R.string.v139_direct_nsfw_hint_switched, switched)
                        else -> stringResource(R.string.v139_direct_nsfw_hint_ready, model)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = model == null, onClick = onOpenUncensoredConfig)
                            .padding(horizontal = 2.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            if (model == null) Icons.Outlined.WarningAmber else Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = if (model == null) warningColor else nsfwAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = hintText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (model == null) warningColor else nsfwAccent.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (state.highFidelity) {
                    Text(
                        text = stringResource(R.string.v139_direct_high_fidelity_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = accent.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }

            // 4. Clean character capsule row (no big section heading, >= 32.dp edit hotspot, no cluttered badge)
            if (state.characters.isEmpty()) {
                Text(
                    text = stringResource(R.string.v139_direct_characters_empty),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.characters.forEach { chip ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (chip.selected) accent.copy(alpha = 0.14f) else cardBg,
                            border = BorderStroke(1.dp, if (chip.selected) accent.copy(alpha = 0.5f) else hairline),
                            modifier = Modifier.testTag("direct-char-${chip.key}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 10.dp, end = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onToggleCharacter(chip.key) }
                                        .padding(vertical = 6.dp, horizontal = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (chip.selected) {
                                        Icon(Icons.Outlined.Check, null, tint = accent, modifier = Modifier.size(14.dp))
                                    }
                                    Text(
                                        text = chip.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (chip.selected) accent else ink,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .clickable { onEditCharacter(chip.key) }
                                        .testTag("direct-char-edit-${chip.key}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = stringResource(R.string.v139_direct_edit_character_cd),
                                        tint = muted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Single-line paper-ink frame format wheel entry (no FilterChip wall)
            ComicPanelSettingRow(
                mode = state.panelMode, onSelect = onSelectPanelMode,
                ink = ink, muted = muted, accent = if (state.isNsfw) nsfwAccent else accent,
                surfaceColor = cardBg, borderColor = hairline,
                pickerContainerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
                testTag = "selection-direct-panel-format-row"
            )

            // 5. Streamlined prompt editor
            AnimatedVisibility(visible = state.draftExpanded) {
                ReaderSelectionDirectPromptEditor(
                    positive = state.draftPositive,
                    negative = state.draftNegative,
                    characterPrompts = state.draftCharacterPrompts,
                    promptModelLabel = state.promptModelLabel.ifBlank { state.uncensoredModelName.orEmpty() },
                    draftWarning = state.draftWarning,
                    ink = ink,
                    muted = muted,
                    accent = accent,
                    nsfwAccent = nsfwAccent,
                    surfaceColor = cardBg,
                    hairline = hairline,
                    onPositiveChange = onDraftPositiveChange,
                    onNegativeChange = onDraftNegativeChange,
                    onCharacterPromptChange = onDraftCharacterPromptChange,
                    onClearDraft = onClearDraft,
                    onRedraft = onClickDraftPrompt
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = warningColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, warningColor.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth().testTag("selection-direct-error-banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = warningColor, modifier = Modifier.size(16.dp))
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = warningColor, modifier = Modifier.weight(1f))
                }
            }
        }

        // 6. Pinned bottom dual action buttons (clean cancel while busy)
        val draftFirst = state.gateMode == SelectionDirectGateMode.DRAFT_FIRST
        val busy = state.isDrafting || state.isGenerating
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (busy) {
                OutlinedButton(
                    onClick = onCancelBusy, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, hairline),
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("selection-direct-cancel-btn")
                ) {
                    Text(stringResource(if (state.isDrafting) R.string.sw2_gate_cancel_draft else R.string.sw2_gate_cancel_gen), color = ink)
                }
            } else if (!draftFirst) {
                OutlinedButton(
                    onClick = onClickDraftPrompt, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, hairline),
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("selection-direct-draft-btn")
                ) {
                    Text(stringResource(if (state.draftExpanded) R.string.v139_direct_action_redraft else R.string.v139_direct_action_draft))
                }
            }
            Button(
                onClick = if (draftFirst) onClickDraftPrompt else onClickGenerate,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isNsfw) nsfwAccent else accent,
                    contentColor = if (state.isNsfw) Color.White else onAccent
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1.3f).heightIn(min = 46.dp).testTag(if (draftFirst) "selection-direct-draft-btn" else "selection-direct-generate-btn")
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = if (state.isNsfw) Color.White else onAccent)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (state.isDrafting) R.string.v139_direct_drafting else R.string.v139_direct_generating))
                } else {
                    Text(
                        stringResource(
                            when {
                                draftFirst -> R.string.sw2_gate_action_draft
                                state.draftExpanded -> R.string.v139_direct_action_generate_from_draft
                                else -> R.string.sw2_gate_action_generate
                            }
                        ),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
