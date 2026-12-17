package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.VisionMemoryCategory
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry

internal fun LazyListScope.illustrationCenterMemoryItems(
    memory: VisionMemoryState,
    memoryViewModel: VisionMemoryViewModel?,
    memoryCategory: VisionMemoryCategory?,
    onCategoryChange: (VisionMemoryCategory?) -> Unit,
    memoryManage: Boolean,
    onManageToggle: (Boolean) -> Unit,
    selectedMemory: Set<String>,
    onSelectedMemoryChange: (Set<String>) -> Unit,
    onAddMemory: () -> Unit,
    onEditMemory: (VisionMemoryEntry?) -> Unit,
    onDeleteMemory: (VisionMemoryEntry) -> Unit,
    onDeleteMemories: (List<VisionMemoryEntry>) -> Unit
) {
    val filteredMemory = if (memoryCategory == null) memory.entries
        else memory.entries.filter { it.category == memoryCategory }
    val selectedEntries = memory.entries.filter { it.id in selectedMemory }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.vision_memory_title), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            memory.extractNote?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary) }
            Text(stringResource(R.string.vision_memory_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = memoryViewModel != null && !memory.extracting,
                    onClick = { memoryViewModel?.extractFromRecentChapters() },
                    modifier = Modifier.weight(1f).testTag("vision-memory-extract")) {
                    Text(stringResource(if (memory.extracting) R.string.i18n_cleanup_extracting else R.string.i18n_cleanup_extract_memory_from_chapter), maxLines = 1)
                }
                OutlinedButton(enabled = memoryViewModel != null,
                    onClick = onAddMemory,
                    modifier = Modifier.weight(1f).testTag("vision-memory-add")) {
                    Text(stringResource(R.string.vision_memory_add), maxLines = 1)
                }
            }
        }
    }
    memory.error?.let { message -> item {
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    } }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = memoryCategory == null, onClick = { onCategoryChange(null) },
                    label = { Text(stringResource(R.string.i18n_cleanup_all)) }, modifier = Modifier.testTag("vision-memory-filter-all"))
                VisionMemoryCategory.entries.forEach { category ->
                    FilterChip(selected = memoryCategory == category, onClick = { onCategoryChange(category) },
                        label = { Text(categoryLabel(category)) },
                        modifier = Modifier.testTag("vision-memory-filter-${category.name}"))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.i18n_cleanup_memory_total_count, filteredMemory.size), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { onManageToggle(!memoryManage) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("vision-memory-manage-toggle")) {
                    Text(stringResource(if (memoryManage) R.string.i18n_cleanup_done else R.string.i18n_cleanup_manage))
                }
            }
            if (memoryManage) {
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.i18n_cleanup_selected_count, selectedMemory.size), style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f))
                        TextButton(enabled = selectedMemory.isNotEmpty() && memoryViewModel != null,
                            onClick = {
                                memoryViewModel?.setEnabled(selectedEntries, true)
                                onSelectedMemoryChange(emptySet())
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("vision-memory-batch-enable")) { Text(stringResource(R.string.i18n_cleanup_enable)) }
                        TextButton(enabled = selectedMemory.isNotEmpty() && memoryViewModel != null,
                            onClick = {
                                memoryViewModel?.setEnabled(selectedEntries, false)
                                onSelectedMemoryChange(emptySet())
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("vision-memory-batch-disable")) { Text(stringResource(R.string.i18n_cleanup_disable)) }
                        TextButton(enabled = selectedMemory.isNotEmpty(),
                            onClick = { onDeleteMemories(selectedEntries) },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("vision-memory-batch-delete")) {
                            Text(stringResource(R.string.vision_memory_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    if (filteredMemory.isEmpty()) item {
        Text(stringResource(R.string.vision_memory_empty), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    items(filteredMemory, key = { "memory-${it.id}" }) { entry ->
        val card: @Composable () -> Unit = {
            VisionMemoryCard(entry,
                onToggleLock = { memoryViewModel?.setLocked(entry, !entry.locked) },
                onToggleEnabled = { memoryViewModel?.setEnabled(entry, !entry.enabled) },
                onEdit = { onEditMemory(entry) },
                onDelete = { onDeleteMemory(entry) })
        }
        if (memoryManage) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = entry.id in selectedMemory,
                    onCheckedChange = {
                        onSelectedMemoryChange(if (entry.id in selectedMemory) selectedMemory - entry.id
                        else selectedMemory + entry.id)
                    },
                    modifier = Modifier.testTag("vision-memory-select-${entry.id}"))
                Box(Modifier.weight(1f)) { card() }
            }
        } else card()
    }
}