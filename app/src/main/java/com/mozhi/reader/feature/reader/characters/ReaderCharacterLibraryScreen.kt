package com.mozhi.reader.feature.reader.characters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.ui.components.MoReadSecondaryPage

private data class LibraryEdit(val outfit: Boolean, val id: String?, val name: String, val detail: String, val enabled: Boolean)

@Composable
fun ReaderCharacterLibraryScreen(
    bookId: Long,
    chapterIndex: Int,
    onBack: () -> Unit,
    viewModel: ReaderCharacterLibraryViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<LibraryEdit?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(bookId, chapterIndex) { viewModel.open(bookId, chapterIndex) }
    LaunchedEffect(state.busy, state.error, saving) {
        if (saving && !state.busy) {
            if (state.error == null) edit = null
            saving = false
        }
    }
    MoReadSecondaryPage(title = stringResource(R.string.nai_library_title), onBack = onBack) {
        item {
            Text(stringResource(R.string.nai_library_hint), style = MaterialTheme.typography.bodyMedium)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.nai_analysis_title), style = MaterialTheme.typography.titleMedium)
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
        item { AnalysisSettingsSection(state, viewModel) }
        item {
            Text(stringResource(R.string.nai_suggestions_title), style = MaterialTheme.typography.titleMedium)
            if (state.suggestions.isEmpty()) Text(stringResource(R.string.nai_suggestions_empty),
                style = MaterialTheme.typography.bodySmall)
        }
        items(state.suggestions, key = { "suggestion-${it.id}" }) { suggestion ->
            SuggestionRow(suggestion, state.busy, viewModel)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = LibraryEdit(false, null, "", "", true) }) {
                    Text(stringResource(R.string.nai_library_add_character))
                }
                OutlinedButton(enabled = state.ready && !state.busy,
                    onClick = { edit = LibraryEdit(true, null, "", "", true) }) {
                    Text(stringResource(R.string.nai_library_add_outfit))
                }
            }
        }
        item { Text(stringResource(R.string.nai_library_appearance), style = MaterialTheme.typography.titleMedium) }
        if (state.characters.isEmpty()) item { Text(stringResource(R.string.nai_library_empty_characters)) }
        items(state.characters, key = { "character-${it.characterKey}" }) { character ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(character.name, style = MaterialTheme.typography.titleSmall)
                Text(character.appearance.ifBlank { stringResource(R.string.nai_library_no_appearance) },
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(if (character.appearanceLocked && character.confirmed)
                    R.string.nai_library_locked else R.string.nai_library_unlocked),
                    style = MaterialTheme.typography.labelMedium)
                TextButton(enabled = !state.busy, onClick = {
                    edit = LibraryEdit(false, character.characterKey, character.name, character.appearance, character.appearanceLocked)
                }) { Text(stringResource(R.string.nai_library_edit)) }
            }
        }
        item { Text(stringResource(R.string.nai_library_outfits), style = MaterialTheme.typography.titleMedium) }
        if (state.outfits.isEmpty()) item { Text(stringResource(R.string.nai_library_empty_outfits)) }
        items(state.outfits, key = { "outfit-${it.id}" }) { outfit ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(outfit.name, style = MaterialTheme.typography.titleSmall)
                Text(outfit.description, style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = !state.busy, onClick = {
                    edit = LibraryEdit(true, outfit.id, outfit.name, outfit.description, outfit.enabled)
                }) { Text(stringResource(R.string.nai_library_edit)) }
            }
        }
    }
    edit?.let { selected ->
        LibraryEditDialog(selected, state.busy, state.error,
            onDismiss = { if (!state.busy) edit = null },
            onSave = { name, detail, enabled ->
                if (selected.outfit) viewModel.saveOutfit(selected.id, name, detail, enabled)
                else viewModel.saveCharacter(selected.id, name, detail, enabled)
                saving = true
            })
    }
}

@Composable
private fun AnalysisSettingsSection(state: ReaderCharacterLibraryState, viewModel: ReaderCharacterLibraryViewModel) {
    var globalEnabled by remember(state.settings) { mutableStateOf(state.settings.enabled) }
    var globalMobile by remember(state.settings) { mutableStateOf(state.settings.allowMobileNetwork) }
    val override = state.bookOverride
    var useOverride by remember(override) { mutableStateOf(override != null) }
    var bookEnabled by remember(override) { mutableStateOf(override?.enabled ?: state.settings.enabled) }
    var bookMobile by remember(override) { mutableStateOf(override?.allowMobileNetwork ?: state.settings.allowMobileNetwork) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.nai_analysis_settings_global), style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(globalEnabled, { globalEnabled = it; viewModel.setGlobalSettings(it, globalMobile) },
                enabled = !state.busy, modifier = Modifier.testTag("nai-analysis-enabled"))
            Text(stringResource(R.string.nai_analysis_enabled))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(globalMobile, { globalMobile = it; viewModel.setGlobalSettings(globalEnabled, it) },
                enabled = !state.busy, modifier = Modifier.testTag("nai-analysis-mobile"))
            Text(stringResource(R.string.nai_analysis_mobile))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(useOverride, {
                useOverride = it
                viewModel.setBookOverride(it, bookEnabled, bookMobile)
            }, enabled = !state.busy, modifier = Modifier.testTag("nai-analysis-book-override"))
            Text(stringResource(R.string.nai_analysis_book_override))
        }
        if (useOverride) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(bookEnabled, { bookEnabled = it; viewModel.setBookOverride(true, it, bookMobile) }, enabled = !state.busy)
                Text(stringResource(R.string.nai_analysis_enabled))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(bookMobile, { bookMobile = it; viewModel.setBookOverride(true, bookEnabled, it) }, enabled = !state.busy)
                Text(stringResource(R.string.nai_analysis_mobile))
            }
        }
    }
}

@Composable
private fun SuggestionRow(suggestion: CharacterSuggestion, busy: Boolean,
    viewModel: ReaderCharacterLibraryViewModel) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
        Text(stringResource(R.string.nai_suggestion_source, suggestion.sourceChapterStart + 1, suggestion.sourceChapterEnd + 1),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun LibraryEditDialog(edit: LibraryEdit, busy: Boolean, error: String?, onDismiss: () -> Unit,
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
        confirmButton = { TextButton(enabled = !busy && name.isNotBlank() && detail.isNotBlank(),
            onClick = { onSave(name, detail, enabled) }) { Text(stringResource(R.string.nai_library_save)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) } }
    )
}
