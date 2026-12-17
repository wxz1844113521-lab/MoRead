package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import com.mozhi.reader.ai.stpreset.StPresetDocument

@Composable
internal fun LoreEntryDialog(
    entry: LoreEntry,
    isNew: Boolean,
    currentBookId: Long,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (LoreEntry) -> Unit
) {
    var title by remember(entry.id) { mutableStateOf(entry.title) }
    var content by remember(entry.id) { mutableStateOf(entry.content) }
    var scope by remember(entry.id) { mutableStateOf(entry.scope) }
    var isConstant by remember(entry.id) { mutableStateOf(entry.isConstant) }
    var enabled by remember(entry.id) { mutableStateOf(entry.enabled) }
    var keysText by remember(entry.id) { mutableStateOf(entry.keys.joinToString(", ")) }
    var secondaryKeysText by remember(entry.id) {
        mutableStateOf(entry.secondaryKeys.joinToString(", "))
    }
    var useRegex by remember(entry.id) { mutableStateOf(entry.useRegex) }
    var logic by remember(entry.id) { mutableStateOf(entry.selectiveLogic) }
    var orderText by remember(entry.id) { mutableStateOf(entry.order.toString()) }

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
        isConstant = isConstant,
        enabled = enabled,
        keys = keys,
        secondaryKeys = secondaryKeys,
        selectiveLogic = logic,
        useRegex = useRegex,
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
internal fun DirectorPresetDialog(
    preset: DirectorPreset,
    busy: Boolean,
    error: String?,
    notice: String? = null,
    onDismiss: () -> Unit,
    onSave: (DirectorPreset) -> Unit
) {
    var name by remember(preset.id) { mutableStateOf(preset.name) }
    var targetType by remember(preset.id) { mutableStateOf(preset.targetModelType) }
    var systemPrompt by remember(preset.id) { mutableStateOf(preset.systemPrompt) }
    var prefill by remember(preset.id) { mutableStateOf(preset.prefill) }
    var temperatureText by remember(preset.id) { mutableStateOf(preset.temperature?.toString().orEmpty()) }
    var topPText by remember(preset.id) { mutableStateOf(preset.topP?.toString().orEmpty()) }
    var maxTokensText by remember(preset.id) { mutableStateOf(preset.maxTokens?.toString().orEmpty()) }
    var qualityPrefix by remember(preset.id) { mutableStateOf(preset.qualityPrefix) }
    var negativePrompt by remember(preset.id) { mutableStateOf(preset.negativePrompt) }

    val temperature = if (temperatureText.isBlank()) null else temperatureText.trim().toFloatOrNull()
    val topP = if (topPText.isBlank()) null else topPText.trim().toFloatOrNull()
    val maxTokens = if (maxTokensText.isBlank()) null else maxTokensText.trim().toIntOrNull()
    val temperatureInvalid = temperatureText.isNotBlank() && (temperature == null || temperature !in 0f..2f)
    val topPInvalid = topPText.isNotBlank() && (topP == null || topP !in 0f..1f)
    val maxTokensInvalid = maxTokensText.isNotBlank() && (maxTokens == null || maxTokens <= 0)
    val canSave = !busy && name.isNotBlank() && systemPrompt.isNotBlank() &&
        !temperatureInvalid && !topPInvalid && !maxTokensInvalid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.director_preset_edit_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                error?.takeIf(String::isNotBlank)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                notice?.takeIf(String::isNotBlank)?.let {
                    Text(it, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    stringResource(
                        if (preset.builtIn) R.string.director_preset_builtin_badge
                        else R.string.director_preset_custom_badge
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.director_preset_field_name)) },
                    modifier = Modifier.fillMaxWidth().testTag("director-field-name")
                )
                Text(
                    stringResource(R.string.director_preset_field_type),
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DirectorModelType.entries.forEach { option ->
                        FilterChip(
                            selected = targetType == option,
                            enabled = !busy,
                            onClick = { targetType = option },
                            label = { Text(directorTypeLabel(option)) },
                            modifier = Modifier.testTag("director-type-${option.name}")
                        )
                    }
                }
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    enabled = !busy,
                    minLines = 5,
                    label = { Text(stringResource(R.string.director_preset_field_system)) },
                    modifier = Modifier.fillMaxWidth().testTag("director-field-system")
                )
                OutlinedTextField(
                    value = prefill,
                    onValueChange = { prefill = it },
                    enabled = !busy,
                    label = { Text(stringResource(R.string.director_preset_field_prefill)) },
                    supportingText = { Text(stringResource(R.string.director_preset_prefill_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("director-field-prefill")
                )
                OutlinedTextField(
                    value = temperatureText,
                    onValueChange = { temperatureText = it },
                    enabled = !busy,
                    singleLine = true,
                    isError = temperatureInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.director_preset_field_temperature)) },
                    supportingText = if (temperatureInvalid) {
                        { Text(stringResource(R.string.director_preset_temperature_range)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("director-field-temperature")
                )
                OutlinedTextField(
                    value = topPText,
                    onValueChange = { topPText = it },
                    enabled = !busy,
                    singleLine = true,
                    isError = topPInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.director_preset_field_top_p)) },
                    supportingText = if (topPInvalid) {
                        { Text(stringResource(R.string.director_preset_top_p_range)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("director-field-top-p")
                )
                OutlinedTextField(
                    value = maxTokensText,
                    onValueChange = { maxTokensText = it },
                    enabled = !busy,
                    singleLine = true,
                    isError = maxTokensInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.director_preset_field_max_tokens)) },
                    supportingText = if (maxTokensInvalid) {
                        { Text(stringResource(R.string.director_preset_max_tokens_range)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("director-field-max-tokens")
                )
                OutlinedTextField(
                    value = qualityPrefix,
                    onValueChange = { qualityPrefix = it },
                    enabled = !busy,
                    minLines = 2,
                    label = { Text(stringResource(R.string.director_preset_field_quality)) },
                    supportingText = { Text(stringResource(R.string.director_preset_quality_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("director-field-quality")
                )
                OutlinedTextField(
                    value = negativePrompt,
                    onValueChange = { negativePrompt = it },
                    enabled = !busy,
                    minLines = 3,
                    label = { Text(stringResource(R.string.director_preset_field_negative)) },
                    supportingText = { Text(stringResource(R.string.director_preset_negative_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("director-field-negative")
                )
                if (name.isBlank() || systemPrompt.isBlank()) {
                    Text(
                        stringResource(R.string.director_preset_required),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        preset.copy(
                            name = name.trim(),
                            targetModelType = targetType,
                            systemPrompt = systemPrompt.trim(),
                            prefill = prefill.trim(),
                            temperature = temperature,
                            topP = topP,
                            maxTokens = maxTokens,
                            qualityPrefix = qualityPrefix.trim(),
                            negativePrompt = negativePrompt.trim()
                        )
                    )
                },
                modifier = Modifier.testTag("director-preset-save")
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
internal fun StPresetImportReviewDialog(
    document: StPresetDocument,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.st_import_review_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                error?.takeIf(String::isNotBlank)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    stringResource(R.string.st_import_route_multi_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.testTag("st-import-review-route")
                )
                Text(
                    stringResource(R.string.st_import_route_multi_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.st_import_review_name, document.name),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    stringResource(
                        R.string.st_import_review_entries,
                        document.enabledEntries.size,
                        document.entries.size
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = onConfirm,
                modifier = Modifier.testTag("st-import-review-confirm")
            ) {
                Text(stringResource(R.string.st_import_review_confirm))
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
    onChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun splitLoreKeys(raw: String): List<String> =
    raw.split(',', '，', '\n', '\r').map(String::trim).filter(String::isNotBlank).distinct()
