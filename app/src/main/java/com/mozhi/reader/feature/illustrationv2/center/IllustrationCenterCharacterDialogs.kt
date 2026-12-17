package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File

internal data class CharacterEdit(
    val outfit: Boolean,
    val id: String?,
    val name: String,
    val detail: String,
    val enabled: Boolean,
    val aliases: String = ""
)

internal data class LookEdit(
    val characterKey: String,
    val name: String,
    val chapter: String,
    val existing: LookSpec? = null
)

internal fun aliasTokens(raw: String?): List<String> =
    raw.orEmpty().split('，', ',', '、', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookEditDialog(
    edit: LookEdit,
    busy: Boolean,
    error: String?,
    existingChapters: Set<Int>,
    referenceOptions: List<IllustrationEntity>,
    onDismiss: () -> Unit,
    onSave: (Int, String, String, String) -> Unit
) {
    var chapter by remember(edit) { mutableStateOf(edit.chapter) }
    var natural by remember(edit) { mutableStateOf(edit.existing?.natural.orEmpty()) }
    var tags by remember(edit) { mutableStateOf(edit.existing?.tags.orEmpty()) }
    var selectedRefs by remember(edit) { mutableStateOf(edit.existing?.referenceIds.orEmpty()) }
    val isEdit = edit.existing != null
    val chapterIndex = chapter.toIntOrNull()
    val ownChapter = edit.existing?.let { it.sinceChapter + 1 }
    val overwrite = chapterIndex != null && chapterIndex != ownChapter && (chapterIndex - 1) in existingChapters
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isEdit) R.string.i18n_cleanup_look_edit_prefix else R.string.i18n_cleanup_look_add_prefix) + " · " + edit.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(chapter, { input -> chapter = input.filter(Char::isDigit).take(5) },
                    enabled = !busy && !isEdit, singleLine = true, label = { Text(stringResource(R.string.i18n_cleanup_look_start_chapter_label)) },
                    modifier = Modifier.testTag("character-look-chapter"))
                if (overwrite) {
                    Text(stringResource(R.string.i18n_cleanup_look_overwrite_warning, chapterIndex ?: 0),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(natural, { natural = it }, enabled = !busy, minLines = 3,
                    label = { Text(stringResource(R.string.i18n_cleanup_look_description_hint)) },
                    modifier = Modifier.testTag("character-look-natural"))
                OutlinedTextField(tags, { tags = it }, enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.i18n_cleanup_look_tags_hint)) },
                    modifier = Modifier.testTag("character-look-tags"))
                Text(stringResource(R.string.i18n_cleanup_look_reference_picker_label), style = MaterialTheme.typography.labelLarge)
                if (referenceOptions.isEmpty()) {
                    Text(stringResource(R.string.i18n_cleanup_look_reference_empty),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        referenceOptions.take(18).forEachIndexed { _, art ->
                            val token = art.id.toString()
                            val chosen = token in selectedRefs
                            Surface(onClick = {
                                selectedRefs = if (chosen) selectedRefs - token
                                else if (selectedRefs.size < 3) selectedRefs + token else selectedRefs
                            }, enabled = !busy && (chosen || selectedRefs.size < 3), shape = RoundedCornerShape(10.dp),
                                color = if (chosen) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = androidx.compose.foundation.BorderStroke(
                                    if (chosen) 2.dp else 1.dp,
                                    if (chosen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                modifier = Modifier.testTag("character-look-ref-$token")) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(4.dp)) {
                                    AsyncImage(model = File(art.imagePath), contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(60.dp).clip(RoundedCornerShape(8.dp)))
                                    Text(stringResource(R.string.i18n_cleanup_chapter_number, (art.chapterIndex ?: 0) + 1) + if (chosen) " ✓" else "",
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && chapterIndex != null && chapterIndex >= 1 && natural.isNotBlank(),
                onClick = { onSave(chapterIndex!! - 1, natural, tags, selectedRefs.joinToString(",")) },
                modifier = Modifier.testTag("character-look-save")) {
                Text(stringResource(if (overwrite) R.string.i18n_cleanup_look_overwrite_action else if (isEdit) R.string.i18n_cleanup_save_changes else R.string.i18n_cleanup_save_look))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}

@Composable
internal fun CharacterEditDialog(edit: CharacterEdit, busy: Boolean, error: String?, onDismiss: () -> Unit,
    onSave: (String, String, Boolean, String) -> Unit) {
    var name by remember(edit) { mutableStateOf(edit.name) }
    var detail by remember(edit) { mutableStateOf(edit.detail) }
    var enabled by remember(edit) { mutableStateOf(edit.enabled) }
    var aliases by remember(edit) { mutableStateOf(edit.aliases) }
    AlertDialog(onDismissRequest = onDismiss,
        title = {
            Text(stringResource(when {
                edit.outfit -> if (edit.id == null) R.string.i18n_cleanup_add_outfit else R.string.i18n_cleanup_edit_outfit
                else -> if (edit.id == null) R.string.i18n_cleanup_add_character else R.string.i18n_cleanup_edit_character
            }))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, enabled = !busy,
                    label = { Text(stringResource(R.string.nai_library_name)) }, singleLine = true)
                if (!edit.outfit) OutlinedTextField(aliases, { aliases = it }, enabled = !busy,
                    label = { Text(stringResource(R.string.i18n_cleanup_character_aliases_hint)) }, singleLine = true,
                    modifier = Modifier.testTag("character-edit-aliases"))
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
                onClick = { onSave(name, detail, enabled, aliases) }) { Text(stringResource(R.string.i18n_cleanup_save)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        })
}