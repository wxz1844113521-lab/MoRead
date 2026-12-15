package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.worldbook.EffectiveWorldbookSnapshot
import com.mozhi.reader.ai.worldbook.WorldbookDocument
import com.mozhi.reader.ai.worldbook.WorldbookEffectiveEngine
import com.mozhi.reader.ai.worldbook.WorldbookEntry
import com.mozhi.reader.ai.worldbook.WorldbookStage
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.worldbook.WorldbookBindingChoice
import com.mozhi.reader.feature.worldbook.WorldbookScreenActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

@Composable
internal fun IllustrationCenterWorldbookSection(
    center: IllustrationCenterState,
    state: IllustrationHostState,
    viewModel: NovelAiIllustrationViewModel
) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.takeBytes(4 * 1024 * 1024 + 1)
                        require(bytes.size <= 4 * 1024 * 1024) { context.getString(R.string.worldbook_import_too_large) }
                        bytes.toString(Charsets.UTF_8)
                    } ?: error(context.getString(R.string.worldbook_import_read_failed))
                }
                viewModel.importWorldbook(text, uri.lastPathSegment?.substringAfterLast('/') ?: "worldbook.json")
            } catch (error: Exception) { viewModel.reportError(error.message.orEmpty()) }
        }
    }
    val worldbook = state.worldbook
    val actions = WorldbookScreenActions(
        importWorldbook = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) },
        selectWorldbook = { id -> viewModel.worldbookAction { viewModel.refreshWorldbook(id) } },
        mountWorldbook = { id -> viewModel.worldbookAction { viewModel.runtime.worldbooks.setMounted(center.bookId.toString(), id) } },
        setEntryEnabled = { id, enabled -> viewModel.worldbookEdit { doc -> viewModel.runtime.worldbooks.setEntryEnabled(doc, id, enabled) } },
        setEntryStage = { id, stage -> viewModel.worldbookEdit { doc -> viewModel.runtime.worldbooks.setEntryStage(doc, id, stage) } },
        setUseAsConstant = { id, constant -> viewModel.worldbookEdit { doc -> viewModel.runtime.worldbooks.setUseAsConstant(doc, id, constant) } },
        bindVariable = { id, variable, value -> viewModel.worldbookEdit { doc -> viewModel.runtime.worldbooks.bindVariable(doc, id, variable, value) } },
        clearVariable = { id, variable -> viewModel.worldbookEdit { doc -> viewModel.runtime.worldbooks.bindVariable(doc, id, variable, null) } },
        recoverBackup = { viewModel.worldbookAction { viewModel.runtime.worldbooks.recoverFromBackup() } },
        refreshPreview = { viewModel.worldbookAction { viewModel.refreshWorldbook() } }
    )
    var previewMode by remember(worldbook.selectedId) { mutableStateOf(false) }
    val selected = worldbook.library.documents.firstOrNull { it.id == worldbook.selectedId }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.iv2_center_worldbook_title), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f))
                OutlinedButton(onClick = actions.importWorldbook, modifier = Modifier.testTag("center-worldbook-import")) {
                    Text(stringResource(R.string.iv2_center_worldbook_import))
                }
            }
        }
        worldbook.error?.let { error -> item { CenterBanner(error, error = true) } }
        if (worldbook.library.warning != null) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CenterBanner(worldbook.library.warning, error = true)
                TextButton(onClick = actions.recoverBackup) { Text(stringResource(R.string.worldbook_recover)) }
            }
        }
        if (worldbook.library.documents.isEmpty()) item {
            Text(stringResource(R.string.worldbook_empty), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(worldbook.library.documents, key = { it.id }) { document ->
            val mounted = worldbook.library.mountedByBook[worldbook.bookId] == document.id
            WorldbookDocumentCard(document, mounted, document.id == worldbook.selectedId,
                onSelect = { actions.selectWorldbook(document.id) },
                onMount = { actions.mountWorldbook(if (mounted) null else document.id) })
        }
        if (selected != null) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { previewMode = false }) {
                    Text(stringResource(R.string.iv2_center_worldbook_edit))
                }
                OutlinedButton(onClick = { previewMode = true; actions.refreshPreview() }) {
                    Text(stringResource(R.string.iv2_center_worldbook_preview))
                }
                TextButton(onClick = actions.refreshPreview) {
                    Text(stringResource(R.string.iv2_center_worldbook_refresh))
                }
            }
        }
        if (selected != null && !previewMode) {
            item {
                Text(stringResource(R.string.iv2_center_worldbook_entries, selected.entries.size),
                    style = MaterialTheme.typography.titleSmall)
            }
            items(selected.entries, key = { "entry-${it.id}" }) { entry ->
                WorldbookEntryCard(entry, worldbook.bindingChoices, actions)
            }
        }
        if (selected != null && previewMode) {
            worldbook.preview?.let { preview ->
                item { WorldbookPreview(preview) }
            }
        }
    }
}

@Composable
private fun WorldbookDocumentCard(document: WorldbookDocument, mounted: Boolean, selected: Boolean,
    onSelect: () -> Unit, onMount: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(document.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (mounted) Text(stringResource(R.string.iv2_center_worldbook_mounted),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Text(document.sourceName, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onSelect, modifier = Modifier.testTag("center-worldbook-select-${document.id}")) {
                    Text(stringResource(R.string.iv2_center_worldbook_select))
                }
                TextButton(onClick = onMount) {
                    Text(stringResource(if (mounted) R.string.iv2_center_worldbook_unmount else R.string.iv2_center_worldbook_mount))
                }
            }
        }
    }
}

@Composable
private fun WorldbookEntryCard(entry: WorldbookEntry, choices: List<WorldbookBindingChoice>,
    actions: WorldbookScreenActions) {
    var stageMenu by remember(entry.id) { mutableStateOf(false) }
    var showSource by remember(entry.id) { mutableStateOf(false) }
    var showText by remember(entry.id) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleSmall)
            Text(entry.content, style = MaterialTheme.typography.bodySmall,
                maxLines = if (showText) Int.MAX_VALUE else 4)
            TextButton(onClick = { showText = !showText }) {
                Text(stringResource(R.string.worldbook_full_text))
            }
            Text(stringResource(if (entry.sourceEnabled) R.string.worldbook_original_enabled
                else R.string.worldbook_original_disabled), style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(stringResource(R.string.worldbook_source_switch), style = MaterialTheme.typography.labelSmall)
                    Switch(checked = entry.enabled, onCheckedChange = { actions.setEntryEnabled(entry.id, it) },
                        modifier = Modifier.testTag("worldbook-switch-${entry.id}"))
                }
                Column {
                    TextButton(onClick = { stageMenu = true },
                        modifier = Modifier.testTag("worldbook-stage-${entry.id}")) {
                        Text(stringResource(R.string.worldbook_stage, worldbookStageLabel(entry.stage)))
                    }
                    DropdownMenu(expanded = stageMenu, onDismissRequest = { stageMenu = false }) {
                        WorldbookStage.entries.forEach { stage ->
                            DropdownMenuItem(text = { Text(worldbookStageLabel(stage)) }, onClick = {
                                stageMenu = false
                                actions.setEntryStage(entry.id, stage)
                            })
                        }
                    }
                }
            }
            if ((entry.rawFields["constant"] as? JsonPrimitive)?.booleanOrNull != true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.iv2_center_worldbook_constant), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f))
                    Switch(checked = entry.useAsConstant,
                        onCheckedChange = { actions.setUseAsConstant(entry.id, it) })
                }
            }
            WorldbookEffectiveEngine.variables(entry.content).forEach { variable ->
                OutlinedTextField(
                    value = entry.variableBindings[variable].orEmpty(),
                    onValueChange = { actions.bindVariable(entry.id, variable, it) },
                    label = { Text(stringResource(R.string.iv2_center_worldbook_bind, variable)) },
                    modifier = Modifier.fillMaxWidth().testTag("worldbook-variable-${entry.id}-$variable"),
                    singleLine = false
                )
                choices.forEach { choice ->
                    TextButton(onClick = { actions.bindVariable(entry.id, variable, choice.value) }) {
                        Text(choice.label)
                    }
                }
                TextButton(onClick = { actions.clearVariable(entry.id, variable) }) {
                    Text(stringResource(R.string.iv2_center_worldbook_clear))
                }
            }
            TextButton(onClick = { showSource = !showSource }) {
                Text(stringResource(R.string.worldbook_original_fields))
            }
            if (showSource) Text(entry.rawFields.toString(), style = MaterialTheme.typography.bodySmall)
            if (entry.warnings.isNotEmpty()) Text(entry.warnings.joinToString("\n"),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WorldbookPreview(preview: EffectiveWorldbookSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        preview.blockers.forEach { CenterBanner(it, error = true) }
        preview.warnings.distinct().forEach { CenterBanner(it, error = false) }
        preview.rules.forEach { rule ->
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${rule.sourceOrder + 1}. ${rule.title}", style = MaterialTheme.typography.titleSmall)
                    Text(worldbookStageLabel(rule.stage), style = MaterialTheme.typography.labelSmall)
                    Text(rule.renderedText, style = MaterialTheme.typography.bodySmall)
                    if (rule.unresolvedVariables.isNotEmpty()) Text(
                        stringResource(R.string.worldbook_unresolved, rule.unresolvedVariables.joinToString(", ")),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(stringResource(R.string.worldbook_fingerprint, preview.fingerprint.take(16)),
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun worldbookStageLabel(stage: WorldbookStage): String = stringResource(when (stage) {
    WorldbookStage.PLANNING -> R.string.worldbook_stage_planning
    WorldbookStage.POSITIVE -> R.string.worldbook_stage_positive
    WorldbookStage.NEGATIVE -> R.string.worldbook_stage_negative
    WorldbookStage.CHARACTER -> R.string.worldbook_stage_character
    WorldbookStage.UNSUPPORTED -> R.string.worldbook_stage_unsupported
})

private fun java.io.InputStream.takeBytes(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (output.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
