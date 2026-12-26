package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import com.mozhi.reader.ui.components.MoReadBottomSheet

@Composable
internal fun LoreEntryDialog(
    entry: LoreEntry,
    isNew: Boolean,
    currentBookId: Long,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (LoreEntry) -> Unit,
    worldbooks: List<LoreWorldbook> = emptyList()
) {
    var title by remember(entry.id) { mutableStateOf(entry.title) }
    var content by remember(entry.id) { mutableStateOf(entry.content) }
    var scope by remember(entry.id) { mutableStateOf(entry.scope) }
    var worldbookId by remember(entry.id) { mutableStateOf(entry.worldbookId) }
    var isConstant by remember(entry.id) { mutableStateOf(entry.isConstant) }
    var enabled by remember(entry.id) { mutableStateOf(entry.enabled) }
    var keysText by remember(entry.id) { mutableStateOf(entry.keys.joinToString(", ")) }
    var secondaryKeysText by remember(entry.id) {
        mutableStateOf(entry.secondaryKeys.joinToString(", "))
    }
    var useRegex by remember(entry.id) { mutableStateOf(entry.useRegex) }
    var preventRecursion by remember(entry.id) { mutableStateOf(entry.preventRecursion) }
    var excludeRecursion by remember(entry.id) { mutableStateOf(entry.excludeRecursion) }
    var logic by remember(entry.id) { mutableStateOf(entry.selectiveLogic) }
    var orderText by remember(entry.id) { mutableStateOf(entry.order.toString()) }

    val availableWorldbooks = remember(worldbooks, scope, currentBookId) {
        worldbooks.filter { wb ->
            wb.scope == scope && (scope == LoreScope.GLOBAL || wb.bookId == currentBookId)
        }
    }
    val effectiveWorldbookId = worldbookId?.takeIf { id -> availableWorldbooks.any { it.id == id } }
    val keys = remember(keysText) { splitLoreKeys(keysText) }
    val secondaryKeys = remember(secondaryKeysText) { splitLoreKeys(secondaryKeysText) }
    val order = orderText.trim().toIntOrNull()
    val bookReady = currentBookId > 0L
    val hasContent = title.isNotBlank() || content.isNotBlank()
    val draft = entry.copy(
        title = title.trim(),
        content = content.trim(),
        scope = scope,
        bookId = if (scope == LoreScope.BOOK) currentBookId else null,
        worldbookId = effectiveWorldbookId,
        isConstant = isConstant,
        enabled = enabled,
        keys = keys,
        secondaryKeys = secondaryKeys,
        selectiveLogic = logic,
        useRegex = useRegex,
        preventRecursion = preventRecursion,
        excludeRecursion = excludeRecursion,
        order = order ?: entry.order
    )
    val warnings = remember(draft) { LoreMatcher.validate(listOf(draft)) }
    val canSave = !busy && hasContent && order != null && (scope == LoreScope.GLOBAL || bookReady)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(
                if (isNew) R.string.visual_lore_editor_new else R.string.visual_lore_editor_edit
            ))
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                error?.takeIf(String::isNotBlank)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.visual_lore_field_title)) },
                    modifier = Modifier.fillMaxWidth().testTag("lore-field-title")
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    enabled = !busy,
                    minLines = 4,
                    label = { Text(stringResource(R.string.visual_lore_field_content)) },
                    supportingText = { Text(stringResource(R.string.visual_lore_field_content_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("lore-field-content")
                )
                Text(stringResource(R.string.visual_lore_field_scope), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = scope == LoreScope.BOOK,
                        enabled = !busy && bookReady,
                        onClick = { scope = LoreScope.BOOK },
                        label = { Text(stringResource(R.string.visual_lore_scope_book)) },
                        modifier = Modifier.testTag("lore-scope-book")
                    )
                    FilterChip(
                        selected = scope == LoreScope.GLOBAL,
                        enabled = !busy,
                        onClick = { scope = LoreScope.GLOBAL },
                        label = { Text(stringResource(R.string.visual_lore_scope_global)) },
                        modifier = Modifier.testTag("lore-scope-global")
                    )
                }
                if (scope == LoreScope.BOOK && !bookReady) {
                    Text(
                        stringResource(R.string.visual_lore_scope_book_needs_book),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (availableWorldbooks.isNotEmpty()) {
                    Text(
                        stringResource(R.string.worldbook_field_group),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = effectiveWorldbookId == null,
                            enabled = !busy,
                            onClick = { worldbookId = null },
                            label = { Text(stringResource(R.string.worldbook_standalone_title)) },
                            modifier = Modifier.testTag("lore-worldbook-standalone")
                        )
                        availableWorldbooks.forEach { wb ->
                            FilterChip(
                                selected = effectiveWorldbookId == wb.id,
                                enabled = !busy,
                                onClick = { worldbookId = wb.id },
                                label = { Text(wb.name.ifBlank { stringResource(R.string.worldbook_unnamed) }) },
                                modifier = Modifier.testTag("lore-worldbook-${wb.id}")
                            )
                        }
                    }
                }
                CheckRow(
                    checked = isConstant,
                    enabled = !busy,
                    label = stringResource(R.string.visual_lore_field_constant),
                    onChange = { isConstant = it }
                )
                CheckRow(
                    checked = enabled,
                    enabled = !busy,
                    label = stringResource(R.string.visual_lore_field_enabled),
                    onChange = { enabled = it }
                )
                if (!isConstant) {
                    OutlinedTextField(
                        value = keysText,
                        onValueChange = { keysText = it },
                        enabled = !busy,
                        label = { Text(stringResource(R.string.visual_lore_field_keys)) },
                        supportingText = { Text(stringResource(R.string.visual_lore_field_keys_hint)) },
                        modifier = Modifier.fillMaxWidth().testTag("lore-field-keys")
                    )
                    OutlinedTextField(
                        value = secondaryKeysText,
                        onValueChange = { secondaryKeysText = it },
                        enabled = !busy,
                        label = { Text(stringResource(R.string.visual_lore_field_secondary_keys)) },
                        modifier = Modifier.fillMaxWidth().testTag("lore-field-secondary-keys")
                    )
                    CheckRow(
                        checked = useRegex,
                        enabled = !busy,
                        label = stringResource(R.string.visual_lore_field_use_regex),
                        onChange = { useRegex = it }
                    )
                    if (useRegex) {
                        Text(
                            stringResource(R.string.visual_lore_field_regex_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        stringResource(R.string.visual_lore_field_logic),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SelectiveLogic.entries.forEach { option ->
                            FilterChip(
                                selected = logic == option,
                                enabled = !busy,
                                onClick = { logic = option },
                                label = { Text(loreLogicLabel(option)) },
                                modifier = Modifier.testTag("lore-logic-${option.name}")
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.worldbook_field_recursion_section),
                    style = MaterialTheme.typography.labelMedium
                )
                CheckRow(
                    checked = preventRecursion,
                    enabled = !busy,
                    label = stringResource(R.string.worldbook_field_prevent_recursion),
                    onChange = { preventRecursion = it },
                    modifier = Modifier.testTag("lore-field-prevent-recursion")
                )
                if (!isConstant) {
                    CheckRow(
                        checked = excludeRecursion,
                        enabled = !busy,
                        label = stringResource(R.string.worldbook_field_exclude_recursion),
                        onChange = { excludeRecursion = it },
                        modifier = Modifier.testTag("lore-field-exclude-recursion")
                    )
                }
                OutlinedTextField(
                    value = orderText,
                    onValueChange = { orderText = it },
                    enabled = !busy,
                    singleLine = true,
                    isError = order == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.visual_lore_field_order)) },
                    supportingText = if (order == null) {
                        { Text(stringResource(R.string.visual_lore_order_invalid)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("lore-field-order")
                )
                if (!hasContent) {
                    Text(
                        stringResource(R.string.visual_lore_save_requires_content),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (warnings.isNotEmpty()) {
                    Text(
                        stringResource(R.string.visual_lore_validation_title),
                        style = MaterialTheme.typography.labelMedium
                    )
                    warnings.take(5).forEach {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!isNew) {
                    Text(
                        stringResource(R.string.visual_lore_source, loreSourceLabel(entry.source)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (entry.macroWarnings.isNotEmpty()) {
                    Text(
                        stringResource(R.string.visual_lore_macro_warnings, entry.macroWarnings.size),
                        style = MaterialTheme.typography.labelMedium
                    )
                    entry.macroWarnings.take(5).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = { onSave(draft) },
                modifier = Modifier.testTag("lore-save")
            ) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
private fun CheckRow(
    checked: Boolean,
    enabled: Boolean,
    label: String,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun splitLoreKeys(raw: String): List<String> =
    raw.split(',', '，', '\n', '\r').map(String::trim).filter(String::isNotBlank).distinct()
