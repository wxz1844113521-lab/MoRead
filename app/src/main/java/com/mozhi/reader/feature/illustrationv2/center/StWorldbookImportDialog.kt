package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.ai.imports.StMacroHandling
import com.mozhi.reader.ai.imports.StWorldbookImporter
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope

@Composable
internal fun StWorldbookImportDialog(
    source: String,
    bookId: Long,
    busy: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<LoreEntry>) -> Unit = {},
    lockedScope: LoreScope? = null,
    defaultWorldbookName: String = "",
    onImportWorldbook: ((WorldbookImportPayload) -> Unit)? = null
) {
    var scope by remember(source, lockedScope) { mutableStateOf(lockedScope ?: LoreScope.BOOK) }
    val effectiveScope = lockedScope ?: scope
    var removeMacros by remember(source) { mutableStateOf(false) }
    var startDisabled by remember(source) { mutableStateOf(false) }
    val fallbackName = remember(defaultWorldbookName) { stripWorldbookFileExtension(defaultWorldbookName) }
    val invalidFallback = stringResource(R.string.st_import_invalid)
    val preview = remember(source, effectiveScope, removeMacros, fallbackName) {
        runCatching {
            StWorldbookImporter.parse(
                source = source,
                scope = effectiveScope,
                bookId = if (effectiveScope == LoreScope.BOOK) bookId else null,
                macroHandling = if (removeMacros) StMacroHandling.REMOVE else StMacroHandling.KEEP_WITH_WARNING,
                defaultWorldbookName = fallbackName
            )
        }
    }
    val parsed = preview.getOrNull()
    val errorMessage = preview.exceptionOrNull()?.let { it.message ?: invalidFallback }
    val warnings = parsed?.warnings.orEmpty()
    val entries = remember(parsed) {
        parsed?.entries.orEmpty()
            .sortedWith(compareByDescending<LoreEntry> { it.isConstant }.thenBy { it.order }.thenBy { it.id })
    }
    val unnamedWorldbook = stringResource(R.string.worldbook_unnamed)
    var worldbookName by remember(source, parsed?.worldbookName, fallbackName) {
        mutableStateOf(parsed?.worldbookName?.ifBlank { fallbackName }.orEmpty())
    }

    // Bounded Dialog + Surface avoids AlertDialog's intrinsic width measurement loop with OutlinedTextField.
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.92f),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.worldbook_import_whole_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WholeWorldbookImportSummaryBlock(
                        worldbookName = worldbookName,
                        onWorldbookNameChange = { worldbookName = it },
                        lockedScope = lockedScope,
                        scope = scope,
                        onScopeChange = { scope = it },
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
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)
                ) {
                    TextButton(enabled = !busy, onClick = onDismiss) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    TextButton(
                        enabled = !busy && entries.isNotEmpty() && preview.isSuccess,
                        modifier = Modifier.testTag("st-import-confirm"),
                        onClick = {
                            val effectiveBookId = if (effectiveScope == LoreScope.BOOK) bookId else null
                            val prepared = entries.map {
                                it.copy(scope = effectiveScope, bookId = effectiveBookId)
                            }
                            if (onImportWorldbook != null) {
                                onImportWorldbook(
                                    WorldbookImportPayload(
                                        name = worldbookName.trim().ifBlank { unnamedWorldbook },
                                        scope = effectiveScope,
                                        bookId = effectiveBookId,
                                        entries = prepared,
                                        description = parsed?.description.orEmpty(),
                                        enabled = !startDisabled
                                    )
                                )
                            } else {
                                onImport(prepared)
                            }
                        }
                    ) {
                        Text(stringResource(R.string.worldbook_import_whole_confirm, entries.size))
                    }
                }
            }
        }
    }
}
