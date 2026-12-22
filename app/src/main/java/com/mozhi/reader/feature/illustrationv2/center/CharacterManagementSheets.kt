package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CharacterAnalysisBottomSheet(
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel,
    onDismiss: () -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("character-analysis-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.v1394_char_menu_analysis), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.character_quiet_auto_apply_title), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.character_quiet_auto_apply_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = state.autoApplyNonCriticalSuggestions,
                    onCheckedChange = viewModel::setAutoApplyNonCritical,
                    enabled = state.ready && !state.busy,
                    modifier = Modifier.testTag("character-quiet-auto-apply")
                )
            }
            val status = state.analysisNote ?: if (state.analysis.analyzedThroughChapter >= 0)
                stringResource(R.string.nai_analysis_status, state.analysis.analyzedThroughChapter + 1, state.analysis.backlogChapters.size)
            else stringResource(R.string.nai_analysis_none)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    enabled = state.ready && !state.busy && !state.analyzing,
                    onClick = viewModel::checkAnalysis,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.testTag("nai-analysis-check")
                ) {
                    Text(stringResource(R.string.nai_analysis_check), style = MaterialTheme.typography.labelMedium)
                }
            }
            CharacterSuggestionInbox(
                suggestions = state.suggestions,
                characters = state.characters,
                busy = state.busy,
                onRejectAll = { viewModel.reviewAllSuggestions(false) },
                onAcceptAll = { viewModel.reviewAllSuggestions(true, lockAppearance = true) },
                onReject = { viewModel.reviewSuggestion(it.id, false) },
                onAccept = { viewModel.reviewSuggestion(it.id, true) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CharacterStoryLookBottomSheet(
    state: CharacterStoryLookUiState,
    onToggleAuto: (Boolean) -> Unit,
    onUpdateNow: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("character-story-look-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.v1394_char_menu_story_look), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            CharacterStoryLookStatusBar(
                state = state,
                onToggleAuto = onToggleAuto,
                onUpdateNow = onUpdateNow,
                onClearAll = onClearAll
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CharacterOutfitsBottomSheet(
    state: ReaderCharacterLibraryState,
    chapterTitles: Map<Int, String>,
    onAddOutfit: () -> Unit,
    onEditOutfit: (StudioMaterialEntity) -> Unit,
    onToggleOutfit: (StudioMaterialEntity, Boolean) -> Unit,
    onDeleteOutfit: (StudioMaterialEntity) -> Unit,
    onDismiss: () -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("character-outfits-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.iv2_center_outfits_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                OutlinedButton(enabled = state.ready && !state.busy, onClick = onAddOutfit, modifier = Modifier.testTag("center-add-outfit")) {
                    Text(stringResource(R.string.iv2_center_characters_add_outfit))
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            if (state.outfits.isEmpty()) {
                Text(stringResource(R.string.nai_library_empty_outfits), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                state.outfits.forEach { outfit ->
                    OutfitCard(
                        outfit = outfit,
                        busy = state.busy,
                        onToggleEnabled = { onToggleOutfit(outfit, it) },
                        onEdit = { onEditOutfit(outfit) },
                        onDelete = { onDeleteOutfit(outfit) }
                    )
                }
            }
            CharacterDnaLookTimeline(state, chapterTitles)
        }
    }
}
