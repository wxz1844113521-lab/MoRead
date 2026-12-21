package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBar
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.ui.components.MoReadBottomSheet

data class SelectionDirectCharacterChip(
    val key: String,
    val name: String,
    val selected: Boolean = true,
    val traitsSummary: String = "",
    val wardrobeStripped: Boolean = false
)

data class SelectionDirectSheetState(
    val excerpt: String = "",
    val recipe: IllustrationRecipeBarState = IllustrationRecipeBarState(),
    val isNsfw: Boolean = false,
    val uncensoredModelName: String? = null,
    val autoSwitchedSchemeName: String? = null,
    val characters: List<SelectionDirectCharacterChip> = emptyList(),
    val draftExpanded: Boolean = false,
    val draftPositive: String = "",
    val draftNegative: String = "",
    val draftCharacterPrompts: List<String> = emptyList(),
    val draftWarning: String? = null,
    val isDrafting: Boolean = false,
    val isGenerating: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSelectionDirectSheet(
    state: SelectionDirectSheetState,
    palette: ReaderPalette? = null,
    onDismiss: () -> Unit,
    onToggleNsfw: (Boolean) -> Unit,
    onOpenUncensoredConfig: () -> Unit,
    onToggleCharacter: (String) -> Unit,
    onEditCharacter: (String) -> Unit = {},
    onDraftPositiveChange: (String) -> Unit = {},
    onDraftNegativeChange: (String) -> Unit = {},
    onDraftCharacterPromptChange: (Int, String) -> Unit = { _, _ -> },
    onClickDraftPrompt: () -> Unit,
    onClickGenerate: () -> Unit,
    onClickMode: () -> Unit = {},
    onClickStyle: () -> Unit = {},
    onClickScheme: () -> Unit = {}
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
        contentColor = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface,
        scrimColor = palette?.scrim ?: BottomSheetDefaults.ScrimColor
    ) {
        ReaderSelectionDirectContent(
            state = state,
            palette = palette,
            onDismiss = onDismiss,
            onToggleNsfw = onToggleNsfw,
            onOpenUncensoredConfig = onOpenUncensoredConfig,
            onToggleCharacter = onToggleCharacter,
            onEditCharacter = onEditCharacter,
            onDraftPositiveChange = onDraftPositiveChange,
            onDraftNegativeChange = onDraftNegativeChange,
            onDraftCharacterPromptChange = onDraftCharacterPromptChange,
            onClickDraftPrompt = onClickDraftPrompt,
            onClickGenerate = onClickGenerate,
            onClickMode = onClickMode,
            onClickStyle = onClickStyle,
            onClickScheme = onClickScheme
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
    onOpenUncensoredConfig: () -> Unit = {},
    onToggleCharacter: (String) -> Unit = {},
    onEditCharacter: (String) -> Unit = {},
    onDraftPositiveChange: (String) -> Unit = {},
    onDraftNegativeChange: (String) -> Unit = {},
    onDraftCharacterPromptChange: (Int, String) -> Unit = { _, _ -> },
    onClickDraftPrompt: () -> Unit = {},
    onClickGenerate: () -> Unit = {},
    onClickMode: () -> Unit = {},
    onClickStyle: () -> Unit = {},
    onClickScheme: () -> Unit = {}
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
    val nsfwBg = nsfwAccent.copy(alpha = 0.11f)
    val nsfwBorder = nsfwAccent.copy(alpha = 0.42f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 22.dp)
            .testTag("reader-selection-direct-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.v139_direct_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ink
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close), tint = ink)
            }
        }

        // Collapsible excerpt preview (2-3 lines default)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cardBg,
            border = BorderStroke(1.dp, hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { excerptExpanded = !excerptExpanded }
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = state.excerpt,
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    maxLines = if (excerptExpanded) 12 else 3,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(
                            if (excerptExpanded) R.string.v139_direct_excerpt_collapse
                            else R.string.v139_direct_excerpt_expand
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                    Icon(
                        if (excerptExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Shared Recipe Bar
        IllustrationRecipeBar(
            state = state.recipe.copy(
                showUncensoredChip = state.isNsfw,
                uncensoredModelName = state.uncensoredModelName,
                hasUncensoredWarning = state.isNsfw && state.uncensoredModelName.isNullOrBlank()
            ),
            ink = ink,
            muted = muted,
            accent = accent,
            surfaceColor = cardBg,
            borderColor = hairline,
            onClickMode = onClickMode,
            onClickStyle = onClickStyle,
            onClickScheme = onClickScheme,
            onClickUncensored = onOpenUncensoredConfig
        )

        // NSFW Mode Toggle Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (state.isNsfw) nsfwBg else cardBg,
            border = BorderStroke(1.dp, if (state.isNsfw) nsfwBorder else hairline),
            modifier = Modifier.fillMaxWidth().testTag("selection-direct-nsfw-card")
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.v139_direct_nsfw_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.isNsfw) nsfwAccent else ink
                        )
                        Text(
                            stringResource(
                                if (state.isNsfw) R.string.v139_direct_nsfw_desc_on
                                else R.string.v139_direct_nsfw_desc_off
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.isNsfw) nsfwAccent.copy(alpha = 0.85f) else muted
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = state.isNsfw,
                        onCheckedChange = onToggleNsfw,
                        modifier = Modifier.testTag("selection-direct-nsfw-switch")
                    )
                }
                AnimatedVisibility(visible = state.isNsfw) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val model = state.uncensoredModelName?.takeIf(String::isNotBlank)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    if (model != null) Icons.Outlined.AutoAwesome else Icons.Outlined.WarningAmber,
                                    null,
                                    tint = nsfwAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (model != null) {
                                        stringResource(R.string.v139_direct_nsfw_model_bound, model)
                                    } else {
                                        stringResource(R.string.v139_direct_nsfw_model_missing)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = nsfwAccent,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (model == null) {
                                TextButton(onClick = onOpenUncensoredConfig) {
                                    Text(
                                        stringResource(R.string.v139_direct_nsfw_go_config),
                                        color = nsfwAccent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        if (!state.autoSwitchedSchemeName.isNullOrBlank()) {
                            Text(
                                stringResource(R.string.v139_direct_nsfw_scheme_hint, state.autoSwitchedSchemeName),
                                style = MaterialTheme.typography.labelSmall,
                                color = nsfwAccent.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // Character Capsule Row
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.v139_direct_characters_title),
                style = MaterialTheme.typography.labelLarge,
                color = muted,
                fontWeight = FontWeight.Medium
            )
            if (state.characters.isEmpty()) {
                Text(
                    stringResource(R.string.v139_direct_characters_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.characters.forEach { chip ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (chip.selected) accent.copy(alpha = 0.14f) else cardBg,
                            border = BorderStroke(1.dp, if (chip.selected) accent.copy(alpha = 0.5f) else hairline),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onToggleCharacter(chip.key) }
                                .testTag("direct-char-${chip.key}")
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (chip.selected) {
                                    Icon(Icons.Outlined.Check, null, tint = accent, modifier = Modifier.size(14.dp))
                                }
                                Text(
                                    chip.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (chip.selected) accent else ink,
                                    fontWeight = FontWeight.Medium
                                )
                                if (chip.wardrobeStripped && state.isNsfw) {
                                    Text(
                                        stringResource(R.string.v139_direct_wardrobe_stripped),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = nsfwAccent
                                    )
                                }
                                Icon(
                                    Icons.Outlined.Edit,
                                    null,
                                    tint = muted,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onEditCharacter(chip.key) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Expandable "Draft Prompt First" editor
        AnimatedVisibility(visible = state.draftExpanded) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardBg,
                border = BorderStroke(1.dp, hairline),
                modifier = Modifier.fillMaxWidth().testTag("selection-direct-draft-editor")
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.v139_direct_draft_section_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ink
                    )
                    OutlinedTextField(
                        value = state.draftPositive,
                        onValueChange = onDraftPositiveChange,
                        label = { Text(stringResource(R.string.v139_direct_draft_positive)) },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.draftNegative,
                        onValueChange = onDraftNegativeChange,
                        label = { Text(stringResource(R.string.v139_direct_draft_negative)) },
                        minLines = 2,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    state.draftCharacterPrompts.forEachIndexed { idx, slot ->
                        OutlinedTextField(
                            value = slot,
                            onValueChange = { onDraftCharacterPromptChange(idx, it) },
                            label = { Text(stringResource(R.string.v139_direct_draft_character_slot, idx + 1)) },
                            minLines = 1,
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!state.draftWarning.isNullOrBlank()) {
                        Text(
                            state.draftWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = nsfwAccent
                        )
                    }
                }
            }
        }

        // Bottom dual buttons
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onClickDraftPrompt,
                enabled = !state.isDrafting && !state.isGenerating,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, hairline),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("selection-direct-draft-btn")
            ) {
                if (state.isDrafting) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.v139_direct_drafting))
                } else {
                    Text(stringResource(R.string.v139_direct_action_draft))
                }
            }
            Button(
                onClick = onClickGenerate,
                enabled = !state.isDrafting && !state.isGenerating,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isNsfw) nsfwAccent else accent,
                    contentColor = if (state.isNsfw) Color.White else onAccent
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("selection-direct-generate-btn")
            ) {
                if (state.isGenerating) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = onAccent)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.v139_direct_generating))
                } else {
                    Text(
                        stringResource(
                            if (state.draftExpanded) R.string.v139_direct_action_generate_from_draft
                            else R.string.v139_direct_action_generate
                        ),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
