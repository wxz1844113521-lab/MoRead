package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.LookTimelinePoint
import com.mozhi.reader.core.illustration.vision.lookTimeline
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel

private data class CharacterMergeAction(
    val sourceKey: String,
    val sourceName: String,
    val targetKey: String,
    val targetName: String,
    val duplicate: Boolean = false
)

private data class CharacterTimelineGroup(
    val key: String,
    val name: String,
    val points: List<LookTimelinePoint>
)

private fun mergeActions(state: ReaderCharacterLibraryState): List<CharacterMergeAction> {
    val byKey = state.characters.associateBy { it.characterKey }
    val suggested = state.aliasMergeSuggestions.mapNotNull { suggestion ->
        val target = byKey[suggestion.canonicalKey] ?: return@mapNotNull null
        val source = state.characters.firstOrNull { it.name.trim() == suggestion.alias } ?: return@mapNotNull null
        if (source.characterKey == target.characterKey) return@mapNotNull null
        if (aliasTokens(target.aliases).contains(suggestion.alias)) return@mapNotNull null
        CharacterMergeAction(source.characterKey, source.name, target.characterKey, target.name)
    }
    val duplicates = state.characters.groupBy { it.name.trim() }.filter { it.key.isNotEmpty() && it.value.size > 1 }
        .flatMap { (_, group) ->
            group.drop(1).map { CharacterMergeAction(it.characterKey, it.name, group.first().characterKey, group.first().name, duplicate = true) }
        }
    return (suggested + duplicates).distinctBy { it.sourceKey to it.targetKey }
}

/**
 * Compact DNA 2.0 alert strip: duplicate-name / shared-alias conflicts plus one-tap merge with
 * a confirmation dialog that clearly states who stays canonical and whose aliases and looks move.
 */
@Composable
internal fun CharacterDnaAlerts(state: ReaderCharacterLibraryState, viewModel: ReaderCharacterLibraryViewModel) {
    val actions = remember(state.aliasMergeSuggestions, state.characters) { mergeActions(state) }
    var pending by remember { mutableStateOf<CharacterMergeAction?>(null) }
    if (state.dnaConflicts.isEmpty() && actions.isEmpty() && state.mergeNote == null) return
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth().testTag("character-dna-suggestions")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.dnaConflicts.isNotEmpty() || actions.isNotEmpty()) {
                Text(stringResource(R.string.character_dna2_alerts_title), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
            }
            state.mergeNote?.let { note ->
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.testTag("character-dna-merge-note"))
            }
            state.dnaConflicts.forEach { conflict ->
                Text("⚠ $conflict", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            actions.forEach { action ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val line = if (action.duplicate) {
                        stringResource(R.string.character_dna2_merge_duplicate_suggestion, action.sourceName)
                    } else {
                        stringResource(R.string.character_dna2_merge_suggestion, action.sourceName, action.targetName)
                    }
                    Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(enabled = !state.busy, onClick = { pending = action },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier.testTag("character-alias-merge-${action.targetKey}-${action.sourceName}")) {
                        Text(stringResource(R.string.character_dna2_merge_action),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    pending?.let { action ->
        AlertDialog(onDismissRequest = { if (!state.busy) pending = null },
            title = { Text(stringResource(R.string.character_dna2_merge_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.character_dna2_merge_confirm_keep, action.targetName),
                        style = MaterialTheme.typography.bodyMedium)
                    if (action.duplicate) {
                        Text(stringResource(R.string.character_dna2_merge_confirm_take_duplicate, action.targetName),
                            style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(stringResource(R.string.character_dna2_merge_confirm_take, action.sourceName, action.targetName),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(stringResource(R.string.character_dna2_merge_confirm_note),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = {
                    pending = null
                    viewModel.mergeCharacters(action.sourceKey, action.targetKey)
                }, modifier = Modifier.testTag("character-dna-merge-confirm")) {
                    Text(stringResource(R.string.character_dna2_merge_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }, modifier = Modifier.testTag("character-dna-merge-cancel")) {
                    Text(stringResource(R.string.character_dna2_merge_cancel))
                }
            })
    }
}

/** Vertical look timeline grouped by character, used by the outfits tab. */
@Composable
internal fun CharacterDnaLookTimeline(state: ReaderCharacterLibraryState, chapterTitles: Map<Int, String>) {
    val groups = remember(state.characters, state.looks) {
        state.characters.mapNotNull { character ->
            val points = lookTimeline(state.looks, character.characterKey)
            if (points.isEmpty()) null else CharacterTimelineGroup(character.characterKey, character.name, points)
        }
    }
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("character-dna-timeline")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.character_dna2_timeline_title), style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
            if (groups.isEmpty()) {
                Text(stringResource(R.string.character_dna2_timeline_empty), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            groups.forEach { group ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(group.name, style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                    group.points.forEachIndexed { index, point ->
                        TimelineRow(point, chapterTitles, isLast = index == group.points.lastIndex)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineRow(point: LookTimelinePoint, chapterTitles: Map<Int, String>, isLast: Boolean) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(12.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.tertiary, CircleShape))
            if (!isLast) {
                Box(Modifier.padding(top = 2.dp).width(2.dp).weight(1f)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(1.dp)))
            }
        }
        val naturalText = point.natural.ifBlank { stringResource(R.string.character_dna2_timeline_not_filled) }
        val titled = chapterTitleLabel(chapterTitles[point.sinceChapter])
        val label = if (titled != null) {
            stringResource(R.string.character_dna2_timeline_point_titled, titled, naturalText, point.referenceCount)
        } else {
            stringResource(R.string.character_dna2_timeline_point, point.sinceChapter + 1, naturalText, point.referenceCount)
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(bottom = if (isLast) 0.dp else 8.dp))
    }
}