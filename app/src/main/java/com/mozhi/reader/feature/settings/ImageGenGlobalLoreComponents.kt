package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.imports.StMacroHandling
import com.mozhi.reader.ai.imports.StWorldbookImporter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.feature.illustrationv2.center.WORLDBOOK_SHEET_PREVIEW_LIMIT
import com.mozhi.reader.feature.illustrationv2.center.WholeWorldbookImportPreviewRow
import com.mozhi.reader.feature.illustrationv2.center.WholeWorldbookImportSummaryBlock
import com.mozhi.reader.feature.illustrationv2.center.WorldbookImportPayload
import com.mozhi.reader.feature.illustrationv2.center.WorldbookLightBadge
import com.mozhi.reader.feature.illustrationv2.center.stripWorldbookFileExtension
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow

@Composable
internal fun GlobalLoreEntryRow(
    entry: LoreEntry,
    groupEnabled: Boolean,
    busy: Boolean,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onToggleConstant: () -> Unit,
    onDelete: () -> Unit
) {
    val badge = if (entry.isConstant) {
        stringResource(R.string.v134_lore_constant_badge)
    } else if (entry.keys.isEmpty()) {
        stringResource(R.string.worldbook_entry_no_keys)
    } else {
        stringResource(R.string.v134_lore_trigger_badge, entry.keys.size)
    }
    val preview = if (!entry.isConstant && entry.keys.isNotEmpty()) {
        entry.keys.take(4).joinToString(" / ")
    } else {
        entry.content.replace(Regex("\\s+"), " ").trim().take(60)
    }
    val dimmed = !groupEnabled || !entry.enabled
    MoReadRow(
        title = entry.title.ifBlank { stringResource(R.string.v134_lore_unnamed) },
        subtitle = if (preview.isBlank()) badge else "$badge · $preview",
        onClick = if (!busy) onEdit else null,
        trailing = {
            WorldbookLightBadge(
                isConstant = entry.isConstant,
                dimmed = dimmed,
                busy = busy,
                onToggle = onToggleConstant,
                modifier = Modifier.testTag("global-lore-light-${entry.id}")
            )
            Switch(
                checked = entry.enabled,
                onCheckedChange = onToggle,
                enabled = !busy,
                modifier = Modifier.testTag("global-lore-enabled-${entry.id}")
            )
            IconButton(
                enabled = !busy,
                onClick = onDelete,
                modifier = Modifier.size(40.dp).testTag("global-lore-delete-${entry.id}")
            ) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.visual_lore_delete_confirm),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        modifier = Modifier
            .alpha(if (groupEnabled) 1f else 0.6f)
            .testTag("global-lore-row-${entry.id}")
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlobalWorldbookImportSheet(
    source: String,
    defaultFileName: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onImportPayload: (WorldbookImportPayload) -> Unit
) {
    var removeMacros by remember(source) { mutableStateOf(false) }
    var startDisabled by remember(source) { mutableStateOf(false) }
    val fallbackName = remember(defaultFileName) { stripWorldbookFileExtension(defaultFileName) }
    val parsed = remember(source, removeMacros, fallbackName) {
        runCatching {
            StWorldbookImporter.parse(
                source = source,
                scope = LoreScope.GLOBAL,
                bookId = null,
                macroHandling = if (removeMacros) StMacroHandling.REMOVE else StMacroHandling.KEEP_WITH_WARNING,
                defaultWorldbookName = fallbackName
            )
        }
    }
    val preview = parsed.getOrNull()
    val invalidFallback = stringResource(R.string.st_import_invalid)
    val errorMessage = parsed.exceptionOrNull()?.let { it.message ?: invalidFallback }
    val warnings = preview?.warnings.orEmpty()
    val entries = remember(preview) {
        preview?.entries.orEmpty()
            .sortedWith(compareByDescending<LoreEntry> { it.isConstant }.thenBy { it.order }.thenBy { it.id })
    }
    val unnamedWorldbook = stringResource(R.string.worldbook_unnamed)
    var worldbookName by remember(source, preview?.worldbookName, fallbackName) {
        mutableStateOf(preview?.worldbookName?.ifBlank { fallbackName }.orEmpty())
    }

    MoReadBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 8.dp).padding(bottom = 16.dp)
                .testTag("global-lore-import-sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.worldbook_import_whole_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            WholeWorldbookImportSummaryBlock(
                worldbookName = worldbookName,
                onWorldbookNameChange = { worldbookName = it },
                lockedScope = LoreScope.GLOBAL,
                scope = LoreScope.GLOBAL,
                onScopeChange = {},
                removeMacros = removeMacros,
                onRemoveMacrosChange = { removeMacros = it },
                startDisabled = startDisabled,
                onStartDisabledChange = { startDisabled = it },
                errorMessage = errorMessage,
                warnings = warnings,
                entries = entries,
                busy = busy
            )
            entries.take(WORLDBOOK_SHEET_PREVIEW_LIMIT).forEach { entry ->
                WholeWorldbookImportPreviewRow(entry)
            }
            if (entries.size > WORLDBOOK_SHEET_PREVIEW_LIMIT) {
                Text(
                    stringResource(R.string.st_import_preview_limit, WORLDBOOK_SHEET_PREVIEW_LIMIT),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("global-lore-import-cancel")
                ) { Text(stringResource(R.string.common_cancel)) }
                Button(
                    onClick = {
                        onImportPayload(
                            WorldbookImportPayload(
                                name = worldbookName.trim().ifBlank { unnamedWorldbook },
                                scope = LoreScope.GLOBAL,
                                bookId = null,
                                entries = entries.map { it.copy(scope = LoreScope.GLOBAL, bookId = null) },
                                description = preview?.description.orEmpty(),
                                enabled = !startDisabled
                            )
                        )
                    },
                    enabled = !busy && entries.isNotEmpty() && parsed.isSuccess,
                    modifier = Modifier.weight(1f).testTag("global-lore-import-confirm")
                ) { Text(stringResource(R.string.worldbook_import_whole_confirm, entries.size)) }
            }
        }
    }
}
