package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.VisionMemoryCategory
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry
import com.mozhi.reader.core.illustration.vision.VisionMemorySource
import com.mozhi.reader.core.illustration.vision.parseAliases
import com.mozhi.reader.core.illustration.vision.parseTraits

@Composable
internal fun VisionMemoryCard(
    entry: VisionMemoryEntry,
    onToggleLock: () -> Unit,
    onToggleEnabled: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            var menuOpen by remember(entry.id) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                if (entry.locked) Text(stringResource(R.string.vision_memory_locked_badge),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                Text(categoryLabel(entry.category), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            if (entry.traits.isNotEmpty()) Text(entry.traits.joinToString("，"),
                style = MaterialTheme.typography.bodySmall)
            val meta = buildList {
                add(stringResource(R.string.vision_memory_source) + "：" + sourceLabel(entry.source))
                add(chapterRangeLabel(entry))
                if (entry.aliases.isNotEmpty()) add(stringResource(R.string.vision_memory_aliases).substringBefore("（") +
                    "：" + entry.aliases.joinToString("、"))
            }.joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onEdit, modifier = Modifier.testTag("vision-memory-edit-${entry.id}")) {
                    Text(stringResource(R.string.iv2_center_characters_edit))
                }
                Spacer(Modifier.weight(1f))
                Text(stringResource(if (entry.enabled) R.string.i18n_cleanup_enable else R.string.i18n_cleanup_disable), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Switch(checked = entry.enabled, onCheckedChange = { onToggleEnabled() },
                    modifier = Modifier.testTag("vision-memory-enabled-${entry.id}"))
                Box {
                    TextButton(onClick = { menuOpen = true }) { Text(stringResource(R.string.i18n_cleanup_more_menu)) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (entry.locked) R.string.vision_memory_unlock else R.string.vision_memory_lock)) },
                            onClick = { menuOpen = false; onToggleLock() },
                            modifier = Modifier.testTag("vision-memory-lock-${entry.id}"))
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error) },
                            onClick = { menuOpen = false; onDelete() },
                            modifier = Modifier.testTag("vision-memory-delete-${entry.id}"))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VisionMemoryEditDialog(
    initial: VisionMemoryEntry?,
    bookId: Long,
    onDismiss: () -> Unit,
    onSave: (VisionMemoryEntry) -> Unit
) {
    var category by remember(initial) { mutableStateOf(initial?.category ?: VisionMemoryCategory.SCENE) }
    var source by remember(initial) { mutableStateOf(initial?.source ?: VisionMemorySource.USER) }
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var aliases by remember(initial) { mutableStateOf(initial?.aliases?.joinToString("，").orEmpty()) }
    var traits by remember(initial) { mutableStateOf(initial?.traits?.joinToString("，").orEmpty()) }
    var fromChapter by remember(initial) { mutableStateOf(initial?.fromChapter?.toString().orEmpty()) }
    var toChapter by remember(initial) { mutableStateOf(initial?.toChapter?.toString().orEmpty()) }
    var locked by remember(initial) { mutableStateOf(initial?.locked ?: false) }
    var enabled by remember(initial) { mutableStateOf(initial?.enabled ?: true) }
    var reference by remember(initial) { mutableStateOf(initial?.referenceImagePath.orEmpty()) }
    var error by remember(initial) { mutableStateOf<String?>(null) }
    val fromValue = fromChapter.trim().takeIf(String::isNotEmpty)?.toIntOrNull()
    val toValue = toChapter.trim().takeIf(String::isNotEmpty)?.toIntOrNull()
    val fromValid = fromChapter.isBlank() || fromValue != null
    val toValid = toChapter.isBlank() || toValue != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.vision_memory_add else R.string.vision_memory_edit)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.vision_memory_category), style = MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    VisionMemoryCategory.entries.forEach { value ->
                        FilterChip(selected = category == value, onClick = { category = value },
                            label = { Text(categoryLabel(value)) },
                            modifier = Modifier.testTag("vision-memory-category-${value.name}"))
                    }
                }
                Text(stringResource(R.string.vision_memory_source), style = MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    VisionMemorySource.entries.forEach { value ->
                        FilterChip(selected = source == value, onClick = { source = value },
                            label = { Text(sourceLabel(value)) },
                            modifier = Modifier.testTag("vision-memory-source-${value.name}"))
                    }
                }
                OutlinedTextField(name, { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.vision_memory_name)) },
                    modifier = Modifier.fillMaxWidth().testTag("vision-memory-name"))
                OutlinedTextField(aliases, { aliases = it }, singleLine = true,
                    label = { Text(stringResource(R.string.vision_memory_aliases)) },
                    modifier = Modifier.fillMaxWidth().testTag("vision-memory-aliases"))
                OutlinedTextField(traits, { traits = it }, minLines = 3,
                    label = { Text(stringResource(R.string.vision_memory_traits)) },
                    modifier = Modifier.fillMaxWidth().testTag("vision-memory-traits"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fromChapter, { fromChapter = it.filter(Char::isDigit).take(4) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.vision_memory_from_chapter)) },
                        modifier = Modifier.weight(1f).testTag("vision-memory-from"))
                    OutlinedTextField(toChapter, { toChapter = it.filter(Char::isDigit).take(4) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.vision_memory_to_chapter)) },
                        modifier = Modifier.weight(1f).testTag("vision-memory-to"))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(locked, { locked = it }, modifier = Modifier.testTag("vision-memory-locked"))
                    Text(stringResource(R.string.vision_memory_locked), style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(enabled, { enabled = it })
                    Text(stringResource(R.string.vision_memory_enabled), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(reference, { reference = it }, singleLine = true,
                    label = { Text(stringResource(R.string.vision_memory_reference)) },
                    modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmedName = name.trim()
                    if (trimmedName.isEmpty()) {
                        error = null
                        return@TextButton
                    }
                    if (!fromValid || !toValid || (fromValue != null && toValue != null && fromValue > toValue)) {
                        error = null
                        return@TextButton
                    }
                    onSave(
                        VisionMemoryEntry(
                            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                            bookId = bookId,
                            category = category,
                            name = trimmedName,
                            aliases = parseAliases(aliases),
                            traits = parseTraits(traits),
                            referenceImagePath = reference.trim(),
                            source = source,
                            fromChapter = fromValue,
                            toChapter = toValue,
                            locked = locked,
                            enabled = enabled,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                },
                enabled = name.isNotBlank() && fromValid && toValid,
                modifier = Modifier.testTag("vision-memory-save")
            ) { Text(stringResource(R.string.vision_memory_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

@Composable
internal fun categoryLabel(category: VisionMemoryCategory): String = stringResource(
    when (category) {
        VisionMemoryCategory.CHARACTER -> R.string.vision_memory_cat_character
        VisionMemoryCategory.SCENE -> R.string.vision_memory_cat_scene
        VisionMemoryCategory.ITEM -> R.string.vision_memory_cat_item
        VisionMemoryCategory.WORLD -> R.string.vision_memory_cat_world
    }
)

@Composable
private fun sourceLabel(source: VisionMemorySource): String = stringResource(
    when (source) {
        VisionMemorySource.NOVEL_TEXT -> R.string.vision_memory_source_text
        VisionMemorySource.AI_INFERRED -> R.string.vision_memory_source_ai
        VisionMemorySource.USER -> R.string.vision_memory_source_user
    }
)

@Composable
private fun chapterRangeLabel(entry: VisionMemoryEntry): String {
    val from = entry.fromChapter
    val to = entry.toChapter
    return when {
        from == null && to == null -> stringResource(R.string.vision_memory_chapter_all)
        from != null && to != null -> stringResource(R.string.vision_memory_chapter_range, from + 1, to + 1)
        from != null -> stringResource(R.string.vision_memory_chapter_from, from + 1)
        else -> stringResource(R.string.vision_memory_chapter_range, 1, (to ?: 0) + 1)
    }
}