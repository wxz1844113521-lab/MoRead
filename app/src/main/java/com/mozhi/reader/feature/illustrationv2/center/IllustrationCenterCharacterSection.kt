package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryState
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel

private data class CharacterEdit(
    val outfit: Boolean,
    val id: String?,
    val name: String,
    val detail: String,
    val enabled: Boolean
)

@Composable
internal fun IllustrationCenterCharacterSection(
    center: IllustrationCenterState,
    state: ReaderCharacterLibraryState,
    viewModel: ReaderCharacterLibraryViewModel
) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    var edit by remember { mutableStateOf<CharacterEdit?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(state.busy, state.error, saving) {
        if (saving && !state.busy) {
            if (state.error == null) edit = null
            saving = false
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(stringResource(R.string.iv2_center_characters_title), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            if (state.error != null) Text(state.error, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.nai_analysis_title), style = MaterialTheme.typography.titleSmall)
                    if (state.analysis.analyzedThroughChapter >= 0) Text(
                        stringResource(R.string.nai_analysis_status, state.analysis.analyzedThroughChapter + 1,
                            state.analysis.backlogChapters.size), style = MaterialTheme.typography.bodySmall)
                    else Text(stringResource(R.string.nai_analysis_none), style = MaterialTheme.typography.bodySmall)
                    if (state.pendingCount > 0) Text(stringResource(R.string.nai_analysis_paused, state.pendingCount),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    state.analysisNote?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TextButton(enabled = state.ready && !state.busy && !state.analyzing,
                        onClick = viewModel::checkAnalysis, modifier = Modifier.testTag("nai-analysis-check")) {
                        Text(stringResource(R.string.nai_analysis_check))
                    }
                }
            }
        }
        if (state.suggestions.isNotEmpty()) item {
            Text(stringResource(R.string.iv2_center_characters_inbox, state.suggestions.size),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        items(state.suggestions, key = { "suggestion-${it.id}" }) { suggestion ->
            SuggestionCard(suggestion, state.busy, viewModel)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nai_library_appearance), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = CharacterEdit(false, null, "", "", true) },
                    modifier = Modifier.testTag("center-add-character")) {
                    Text(stringResource(R.string.iv2_center_characters_add))
                }
            }
        }
        if (state.characters.isEmpty()) item {
            Text(stringResource(R.string.nai_library_empty_characters), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.characters, key = { "character-${it.characterKey}" }) { character ->
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(character.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(enabled = !state.busy, onClick = {
                            edit = CharacterEdit(false, character.characterKey, character.name,
                                character.appearance, character.appearanceLocked)
                        }) { Text(stringResource(R.string.iv2_center_characters_edit)) }
                    }
                    Text(character.appearance.ifBlank { stringResource(R.string.nai_library_no_appearance) },
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(if (character.appearanceLocked && character.confirmed)
                        R.string.nai_library_locked else R.string.nai_library_unlocked),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (character.appearanceLocked) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.iv2_center_outfits_title), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = CharacterEdit(true, null, "", "", true) },
                    modifier = Modifier.testTag("center-add-outfit")) {
                    Text(stringResource(R.string.iv2_center_characters_add_outfit))
                }
            }
        }
        if (state.outfits.isEmpty()) item {
            Text(stringResource(R.string.nai_library_empty_outfits), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.outfits, key = { "outfit-${it.id}" }) { outfit ->
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(outfit.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(enabled = !state.busy, onClick = {
                            edit = CharacterEdit(true, outfit.id, outfit.name, outfit.description, outfit.enabled)
                        }) { Text(stringResource(R.string.iv2_center_characters_edit)) }
                    }
                    Text(outfit.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    edit?.let { selected ->
        CharacterEditDialog(selected, state.busy, state.error,
            onDismiss = { if (!state.busy) edit = null },
            onSave = { name, detail, enabled ->
                if (selected.outfit) viewModel.saveOutfit(selected.id, name, detail, enabled)
                else viewModel.saveCharacter(selected.id, name, detail, enabled)
                saving = true
            })
    }
}

@Composable
private fun SuggestionCard(suggestion: CharacterSuggestion, busy: Boolean,
    viewModel: ReaderCharacterLibraryViewModel) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(suggestion.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(stringResource(if (suggestion.field == SuggestionFields.APPEARANCE)
                    R.string.nai_suggestion_field_appearance else R.string.nai_suggestion_field_description),
                    style = MaterialTheme.typography.labelMedium)
            }
            if (suggestion.characterKey == null) Text(stringResource(R.string.nai_suggestion_new_character),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            if (suggestion.oldValue.isNotBlank()) Text(stringResource(R.string.nai_suggestion_old, suggestion.oldValue),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.nai_suggestion_new, suggestion.newValue),
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.nai_suggestion_source, suggestion.sourceChapterStart + 1,
                suggestion.sourceChapterEnd + 1), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { viewModel.reviewSuggestion(suggestion.id, true) },
                    modifier = Modifier.testTag("nai-suggestion-accept-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_accept))
                }
                TextButton(enabled = !busy, onClick = { viewModel.reviewSuggestion(suggestion.id, false) },
                    modifier = Modifier.testTag("nai-suggestion-reject-${suggestion.id}")) {
                    Text(stringResource(R.string.nai_suggestion_reject))
                }
            }
        }
    }
}

@Composable
private fun CharacterEditDialog(edit: CharacterEdit, busy: Boolean, error: String?, onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit) {
    var name by remember(edit) { mutableStateOf(edit.name) }
    var detail by remember(edit) { mutableStateOf(edit.detail) }
    var enabled by remember(edit) { mutableStateOf(edit.enabled) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(if (edit.outfit) R.string.nai_library_outfits else R.string.nai_library_appearance)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, enabled = !busy,
                    label = { Text(stringResource(R.string.nai_library_name)) }, singleLine = true)
                OutlinedTextField(detail, { detail = it }, enabled = !busy, minLines = 4,
                    label = { Text(stringResource(if (edit.outfit) R.string.nai_library_outfit_detail else R.string.nai_library_fixed_detail)) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(enabled, { enabled = it }, enabled = !busy)
                    Text(stringResource(if (edit.outfit) R.string.nai_library_enabled else R.string.nai_library_confirm_lock))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank() && detail.isNotBlank(),
                onClick = { onSave(name, detail, enabled) }) { Text(stringResource(R.string.nai_library_save)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}
