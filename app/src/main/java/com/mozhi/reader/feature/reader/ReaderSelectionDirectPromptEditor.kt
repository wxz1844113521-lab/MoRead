package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState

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
    val highFidelity: Boolean = false,
    val uncensoredModelName: String? = null,
    val autoSwitchedSchemeName: String? = null,
    val promptModelLabel: String = "",
    val characters: List<SelectionDirectCharacterChip> = emptyList(),
    val draftExpanded: Boolean = false,
    val draftPositive: String = "",
    val draftNegative: String = "",
    val draftCharacterPrompts: List<String> = emptyList(),
    val draftWarning: String? = null,
    val isDrafting: Boolean = false,
    val isGenerating: Boolean = false,
    val gateMode: SelectionDirectGateMode = SelectionDirectGateMode.DIRECT,
    val panelMode: com.mozhi.reader.ai.media.ComicPanelMode = com.mozhi.reader.ai.media.ComicPanelMode.SINGLE,
    val draftConfirmOpen: Boolean = false,
    val draftChineseOverview: String = "",
    val draftPanelsZh: List<String> = emptyList(),
    val quickModifier: String = ""
)

/**
 * Compact prompt draft editor for [ReaderSelectionDirectSheet]:
 * exposes one clean scene prompt field by default and folds negative + character slots
 * under a single collapsible row so the bottom action buttons always stay on screen.
 */
@Composable
internal fun ReaderSelectionDirectPromptEditor(
    positive: String,
    negative: String,
    characterPrompts: List<String>,
    promptModelLabel: String,
    draftWarning: String?,
    ink: Color,
    muted: Color,
    accent: Color,
    nsfwAccent: Color,
    surfaceColor: Color,
    hairline: Color,
    onPositiveChange: (String) -> Unit,
    onNegativeChange: (String) -> Unit,
    onCharacterPromptChange: (Int, String) -> Unit,
    onClearDraft: () -> Unit = {},
    onRedraft: () -> Unit = {}
) {
    var advancedExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier.fillMaxWidth().testTag("selection-direct-draft-editor")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = promptModelLabel.ifBlank { stringResource(R.string.v139_direct_draft_positive) },
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(
                        onClick = onClearDraft,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            stringResource(R.string.v139_direct_draft_clear),
                            style = MaterialTheme.typography.labelSmall,
                            color = muted
                        )
                    }
                    TextButton(
                        onClick = onRedraft,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            stringResource(R.string.v139_direct_action_redraft),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent
                        )
                    }
                }
            }

            OutlinedTextField(
                value = positive,
                onValueChange = onPositiveChange,
                label = { Text(stringResource(R.string.v139_direct_draft_positive)) },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("selection-direct-positive-input")
            )

            val advancedLabel = if (characterPrompts.isNotEmpty()) {
                stringResource(R.string.v139_direct_draft_advanced_summary, characterPrompts.size)
            } else {
                stringResource(R.string.v139_direct_draft_advanced_negative_only)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { advancedExpanded = !advancedExpanded }
                    .padding(vertical = 4.dp, horizontal = 2.dp)
                    .testTag("selection-direct-advanced-toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = advancedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = ink.copy(alpha = 0.78f),
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    if (advancedExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = muted,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = advancedExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = negative,
                        onValueChange = onNegativeChange,
                        label = { Text(stringResource(R.string.v139_direct_draft_negative)) },
                        minLines = 2,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    characterPrompts.forEachIndexed { idx, slot ->
                        OutlinedTextField(
                            value = slot,
                            onValueChange = { onCharacterPromptChange(idx, it) },
                            label = { Text(stringResource(R.string.v139_direct_draft_character_slot, idx + 1)) },
                            minLines = 1,
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (!draftWarning.isNullOrBlank()) {
                Text(
                    text = draftWarning,
                    style = MaterialTheme.typography.bodySmall,
                    color = nsfwAccent
                )
            }
        }
    }
}

@Composable
internal fun DirectChip(
    text: String,
    highlight: Boolean,
    warning: Boolean,
    ink: Color,
    muted: Color,
    accent: Color,
    warningColor: Color,
    surfaceColor: Color,
    borderColor: Color,
    tag: String,
    onClick: () -> Unit
) {
    val bg = when {
        warning -> warningColor.copy(alpha = 0.10f)
        highlight -> accent.copy(alpha = 0.11f)
        else -> surfaceColor
    }
    val stroke = when {
        warning -> warningColor.copy(alpha = 0.45f)
        highlight -> accent.copy(alpha = 0.35f)
        else -> borderColor
    }
    val textColor = when {
        warning -> warningColor
        highlight -> accent
        else -> ink.takeIf { text.isNotBlank() } ?: muted
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, stroke),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (warning) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(warningColor))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (highlight || warning) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
