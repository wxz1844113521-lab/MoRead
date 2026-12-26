package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.imports.StWorldbookImportPreview
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope

data class WorldbookImportPayload(
    val name: String,
    val scope: LoreScope,
    val bookId: Long?,
    val entries: List<LoreEntry>,
    val description: String = "",
    val enabled: Boolean = true
)

internal val WorldbookBlueLightColor = Color(0xFF2563EB)
internal val WorldbookGreenLightColor = Color(0xFF16A34A)
internal const val WORLDBOOK_SHEET_PREVIEW_LIMIT = 50

internal fun stripWorldbookFileExtension(fileName: String): String {
    val trimmed = fileName.trim()
    val lower = trimmed.lowercase()
    return when {
        lower.endsWith(".json") -> trimmed.dropLast(5).trim()
        lower.endsWith(".txt") -> trimmed.dropLast(4).trim()
        else -> trimmed
    }
}

@Composable
internal fun WholeWorldbookImportSummaryBlock(
    worldbookName: String,
    onWorldbookNameChange: (String) -> Unit,
    lockedScope: LoreScope?,
    scope: LoreScope,
    onScopeChange: (LoreScope) -> Unit,
    removeMacros: Boolean,
    onRemoveMacrosChange: (Boolean) -> Unit,
    startDisabled: Boolean,
    onStartDisabledChange: (Boolean) -> Unit,
    previewResult: Result<StWorldbookImportPreview>,
    entries: List<LoreEntry>,
    busy: Boolean
) {
    Text(
        stringResource(R.string.worldbook_import_whole_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    OutlinedTextField(
        value = worldbookName,
        onValueChange = onWorldbookNameChange,
        enabled = !busy,
        singleLine = true,
        label = { Text(stringResource(R.string.worldbook_name_label)) },
        placeholder = { Text(stringResource(R.string.worldbook_unnamed)) },
        modifier = Modifier.fillMaxWidth().testTag("worldbook-import-name")
    )
    if (lockedScope == null) {
        Text(stringResource(R.string.st_import_worldbook_scope), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = scope == LoreScope.BOOK,
                onClick = { onScopeChange(LoreScope.BOOK) },
                label = { Text(stringResource(R.string.visual_lore_scope_book)) },
                modifier = Modifier.testTag("st-import-scope-book")
            )
            FilterChip(
                selected = scope == LoreScope.GLOBAL,
                onClick = { onScopeChange(LoreScope.GLOBAL) },
                label = { Text(stringResource(R.string.visual_lore_scope_global)) },
                modifier = Modifier.testTag("st-import-scope-global")
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = removeMacros, onCheckedChange = onRemoveMacrosChange, enabled = !busy)
        Text(stringResource(R.string.st_import_remove_macros), style = MaterialTheme.typography.bodySmall)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = startDisabled,
            onCheckedChange = onStartDisabledChange,
            enabled = !busy,
            modifier = Modifier.testTag("worldbook-import-start-disabled")
        )
        Text(stringResource(R.string.worldbook_import_start_disabled), style = MaterialTheme.typography.bodySmall)
    }
    previewResult.exceptionOrNull()?.let {
        Text(
            it.message ?: stringResource(R.string.st_import_invalid),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
    }
    previewResult.getOrNull()?.warnings?.forEach {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
    if (entries.isNotEmpty()) {
        val constantCount = entries.count { it.isConstant }
        val triggeredCount = entries.size - constantCount
        val enabledCount = entries.count { it.enabled }
        val disabledCount = entries.size - enabledCount
        Text(
            stringResource(
                R.string.worldbook_import_stats,
                entries.size,
                constantCount,
                triggeredCount,
                enabledCount,
                disabledCount
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.worldbook_import_preview_header),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun WholeWorldbookImportPreviewRow(entry: LoreEntry) {
    val accent = if (entry.isConstant) WorldbookBlueLightColor else WorldbookGreenLightColor
    val statusText = stringResource(
        if (entry.enabled) R.string.worldbook_import_entry_enabled_tag
        else R.string.worldbook_import_entry_disabled_tag
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (entry.enabled) 1f else 0.6f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(8.dp).background(accent, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.title.ifBlank { stringResource(R.string.visual_lore_unnamed) },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val detail = if (!entry.isConstant && entry.keys.isNotEmpty()) {
                entry.keys.take(4).joinToString(" / ")
            } else {
                entry.content.replace(Regex("\\s+"), " ").trim().take(80)
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = if (entry.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
