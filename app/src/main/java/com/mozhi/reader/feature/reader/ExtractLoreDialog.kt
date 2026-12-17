package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.VisualLoreExtractor
import com.mozhi.reader.ai.lorebook.VisualLoreInput
import com.mozhi.reader.ai.lorebook.VisualLoreItem
import com.mozhi.reader.core.lorebook.LoreRepository
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lets the selection toolbar open the lore extraction dialog without changing the pane call sites:
 * the toolbar arms this bridge and invokes the existing image callback, whose selection text/range
 * are then routed into lore extraction instead of illustration generation.
 */
internal class LoreExtractActionBridge {
    private var armed = false

    fun arm() {
        armed = true
    }

    fun disarm() {
        armed = false
    }

    fun consume(): Boolean {
        val value = armed
        armed = false
        return value
    }
}

internal val LocalLoreExtractActionBridge = staticCompositionLocalOf<LoreExtractActionBridge?> { null }

/** Editable row of the extraction form; keys stay as a comma-separated user string until save. */
internal data class EditableLoreItem(
    val title: String = "",
    val keysText: String = "",
    val content: String = "",
    val isConstant: Boolean = false
)

internal fun splitLoreKeyInput(raw: String): List<String> =
    raw.split(Regex("[,，、;；\\n]+"))
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinct()

internal fun normalizedLoreKeys(title: String, keysText: String): List<String> =
    (listOf(title.trim()) + splitLoreKeyInput(keysText))
        .filter(String::isNotBlank)
        .distinct()

internal fun invalidEditableLoreIndexes(items: List<EditableLoreItem>): List<Int> =
    items.mapIndexedNotNull { index, item ->
        if (item.title.isBlank() || item.content.isBlank()) index else null
    }

internal fun editableLoreToEntry(
    item: EditableLoreItem,
    bookId: Long,
    index: Int,
    id: String = "ai-" + UUID.randomUUID().toString()
): LoreEntry? {
    val title = item.title.trim()
    val content = item.content.trim()
    if (title.isBlank() || content.isBlank()) return null
    return LoreEntry(
        id = id,
        title = title,
        scope = LoreScope.BOOK,
        bookId = bookId,
        isConstant = item.isConstant,
        enabled = true,
        keys = normalizedLoreKeys(title, item.keysText),
        order = 100 + index,
        content = content,
        source = LoreSource.AI_EXTRACT
    )
}

private sealed interface ExtractLorePhase {
    data object Loading : ExtractLorePhase
    data class Error(val message: String) : ExtractLorePhase
    data class Editing(
        val items: List<EditableLoreItem>,
        val saving: Boolean = false,
        val saveError: String? = null
    ) : ExtractLorePhase
    data class Saved(val count: Int) : ExtractLorePhase
}

/**
 * Select-text / chapter extraction flow: loading -> retryable error -> editable structured form
 * -> saved confirmation. Saving always writes BOOK-scoped AI_EXTRACT entries to [repository].
 */
@Composable
internal fun ExtractLoreDialog(
    input: VisualLoreInput,
    bookId: Long,
    extractor: VisualLoreExtractor,
    repository: LoreRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var attempt by remember(input) { mutableStateOf(0) }
    var phase by remember(input) { mutableStateOf<ExtractLorePhase>(ExtractLorePhase.Loading) }

    val emptySelectionMessage = stringResource(R.string.extract_lore_empty_selection)
    val failedMessage = stringResource(R.string.extract_lore_load_failed)
    val emptyResultMessage = stringResource(R.string.extract_lore_empty_result)

    LaunchedEffect(input, attempt) {
        phase = ExtractLorePhase.Loading
        if (input.selection.isBlank()) {
            phase = ExtractLorePhase.Error(emptySelectionMessage)
            return@LaunchedEffect
        }
        phase = try {
            val items = extractor.extract(input)
            if (items.isEmpty()) {
                ExtractLorePhase.Error(emptyResultMessage)
            } else {
                ExtractLorePhase.Editing(items.map { item: VisualLoreItem ->
                    EditableLoreItem(
                        title = item.title,
                        keysText = item.keys.joinToString(", "),
                        content = item.content,
                        isConstant = item.isConstant
                    )
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ExtractLorePhase.Error(error.message?.takeIf(String::isNotBlank) ?: failedMessage)
        }
    }

    val saving = (phase as? ExtractLorePhase.Editing)?.saving == true
    val startSave: (ExtractLorePhase.Editing) -> Unit = { editing ->
        if (!editing.saving && invalidEditableLoreIndexes(editing.items).isEmpty()) {
            phase = editing.copy(saving = true, saveError = null)
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val entries = editing.items.mapIndexedNotNull { index, item ->
                            editableLoreToEntry(item, bookId, index)
                        }
                        entries.forEach { repository.upsert(it) }
                        entries.size
                    }
                }
                phase = result.fold(
                    onSuccess = { count -> ExtractLorePhase.Saved(count) },
                    onFailure = { error ->
                        ExtractLorePhase.Editing(
                            items = editing.items,
                            saving = false,
                            saveError = context.getString(
                                R.string.extract_lore_save_failed,
                                error.message?.takeIf(String::isNotBlank) ?: error.javaClass.simpleName
                            )
                        )
                    }
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving && phase !is ExtractLorePhase.Saved) onDismiss() },
        modifier = Modifier.testTag("extract-lore-dialog"),
        title = { Text(stringResource(R.string.extract_lore_title)) },
        text = {
            when (val current = phase) {
                ExtractLorePhase.Loading -> Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    Text(
                        stringResource(R.string.extract_lore_loading),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.extract_lore_loading_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                is ExtractLorePhase.Error -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        current.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("extract-lore-error")
                    )
                }
                is ExtractLorePhase.Editing -> ExtractLoreForm(
                    items = current.items,
                    saving = current.saving,
                    saveError = current.saveError,
                    onItemChange = { index, updated ->
                        phase = current.copy(
                            items = current.items.toMutableList().also { it[index] = updated },
                            saveError = null
                        )
                    }
                )
                is ExtractLorePhase.Saved -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.extract_lore_saved_feedback, current.count),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("extract-lore-saved")
                    )
                    Text(
                        stringResource(R.string.extract_lore_saved_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            when (val current = phase) {
                ExtractLorePhase.Loading -> Unit
                is ExtractLorePhase.Error -> TextButton(
                    onClick = { attempt += 1 },
                    modifier = Modifier.testTag("extract-lore-retry")
                ) { Text(stringResource(R.string.extract_lore_retry)) }
                is ExtractLorePhase.Editing -> {
                    val canSave = !current.saving && invalidEditableLoreIndexes(current.items).isEmpty()
                    TextButton(
                        enabled = canSave,
                        onClick = { startSave(current) },
                        modifier = Modifier.testTag("extract-lore-save")
                    ) {
                        Text(stringResource(if (current.saving) R.string.extract_lore_saving else R.string.extract_lore_save))
                    }
                }
                is ExtractLorePhase.Saved -> TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("extract-lore-done")
                ) { Text(stringResource(R.string.extract_lore_done)) }
            }
        },
        dismissButton = {
            when (phase) {
                ExtractLorePhase.Loading -> TextButton(onClick = onDismiss, modifier = Modifier.testTag("extract-lore-cancel")) {
                    Text(stringResource(R.string.extract_lore_cancel))
                }
                is ExtractLorePhase.Error -> TextButton(onClick = onDismiss, modifier = Modifier.testTag("extract-lore-close")) {
                    Text(stringResource(R.string.extract_lore_close))
                }
                is ExtractLorePhase.Editing -> TextButton(
                    enabled = !saving,
                    onClick = onDismiss,
                    modifier = Modifier.testTag("extract-lore-cancel")
                ) { Text(stringResource(R.string.extract_lore_cancel)) }
                is ExtractLorePhase.Saved -> Unit
            }
        }
    )
}

@Composable
private fun ExtractLoreForm(
    items: List<EditableLoreItem>,
    saving: Boolean,
    saveError: String?,
    onItemChange: (Int, EditableLoreItem) -> Unit
) {
    val invalidIndexes = remember(items) { invalidEditableLoreIndexes(items) }
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            stringResource(R.string.extract_lore_source_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.extract_lore_count, items.size),
            style = MaterialTheme.typography.labelMedium
        )
        if (saveError != null) {
            Text(
                saveError,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("extract-lore-save-error")
            )
        }
        items.forEachIndexed { index, item ->
            Text(
                stringResource(R.string.extract_lore_entry_header, index + 1),
                style = MaterialTheme.typography.titleSmall
            )
            OutlinedTextField(
                value = item.title,
                onValueChange = { onItemChange(index, item.copy(title = it)) },
                enabled = !saving,
                singleLine = true,
                label = { Text(stringResource(R.string.extract_lore_field_title)) },
                modifier = Modifier.fillMaxWidth().testTag("extract-lore-title-$index")
            )
            OutlinedTextField(
                value = item.keysText,
                onValueChange = { onItemChange(index, item.copy(keysText = it)) },
                enabled = !saving,
                label = { Text(stringResource(R.string.extract_lore_field_keys)) },
                supportingText = { Text(stringResource(R.string.extract_lore_field_keys_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("extract-lore-keys-$index")
            )
            OutlinedTextField(
                value = item.content,
                onValueChange = { onItemChange(index, item.copy(content = it)) },
                enabled = !saving,
                minLines = 3,
                label = { Text(stringResource(R.string.extract_lore_field_content)) },
                supportingText = { Text(stringResource(R.string.extract_lore_field_content_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("extract-lore-content-$index")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f).padding(vertical = 2.dp)) {
                    Text(
                        stringResource(R.string.extract_lore_field_constant),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        stringResource(R.string.extract_lore_field_constant_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = item.isConstant,
                    onCheckedChange = { onItemChange(index, item.copy(isConstant = it)) },
                    enabled = !saving,
                    modifier = Modifier.testTag("extract-lore-constant-$index")
                )
            }
            if (index in invalidIndexes) {
                Text(
                    stringResource(R.string.extract_lore_invalid_entry, index + 1),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("extract-lore-invalid-$index")
                )
            }
            if (index < items.lastIndex) HorizontalDivider()
        }
        if (invalidIndexes.isNotEmpty()) {
            Text(
                stringResource(R.string.extract_lore_validation_required),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}