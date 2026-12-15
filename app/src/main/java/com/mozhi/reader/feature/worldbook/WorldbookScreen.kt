package com.mozhi.reader.feature.worldbook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.worldbook.*
import com.mozhi.reader.core.worldbook.WorldbookLibrary
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

data class WorldbookScreenState(
    val bookId: String,
    val library: WorldbookLibrary,
    val selectedId: String? = null,
    val preview: EffectiveWorldbookSnapshot? = null,
    val error: String? = null,
    val bindingChoices: List<WorldbookBindingChoice> = emptyList()
)

data class WorldbookBindingChoice(val id: String, val label: String, val value: String)

data class WorldbookScreenActions(
    val importWorldbook: () -> Unit = {},
    val selectWorldbook: (String) -> Unit = {},
    val mountWorldbook: (String?) -> Unit = {},
    val setEntryEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val setEntryStage: (String, WorldbookStage) -> Unit = { _, _ -> },
    val setUseAsConstant: (String, Boolean) -> Unit = { _, _ -> },
    val bindVariable: (String, String, String) -> Unit = { _, _, _ -> },
    val clearVariable: (String, String) -> Unit = { _, _ -> },
    val recoverBackup: () -> Unit = {},
    val refreshPreview: () -> Unit = {}
)

@Composable
fun WorldbookScreen(state: WorldbookScreenState, actions: WorldbookScreenActions, onBack: () -> Unit) {
    var showPreview by remember(state.selectedId) { mutableStateOf(false) }
    val selected = state.library.documents.firstOrNull { it.id == state.selectedId }
    MoReadSecondaryPage(
        title = stringResource(R.string.worldbook_title),
        subtitle = stringResource(R.string.worldbook_subtitle),
        onBack = onBack
    ) {
        item {
            TextButton(onClick = actions.importWorldbook) { Text(stringResource(R.string.worldbook_import)) }
        }
        state.error?.let { message -> item { WarningCard(message) } }
        if (state.library.warning != null) item {
            WarningCard(state.library.warning)
            TextButton(onClick = actions.recoverBackup) { Text(stringResource(R.string.worldbook_recover)) }
        }
        if (state.library.documents.isEmpty()) {
            item { Text(stringResource(R.string.worldbook_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.library.documents, key = WorldbookDocument::id) { document ->
            val mounted = state.library.mountedByBook[state.bookId] == document.id
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { actions.selectWorldbook(document.id) }) {
                            Text(document.name, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(document.sourceName, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TextButton(onClick = { actions.mountWorldbook(if (mounted) null else document.id) }) {
                                Text(stringResource(if (mounted) R.string.worldbook_unmount else R.string.worldbook_mount))
                            }
                            if (document.id == state.selectedId) TextButton(onClick = {
                                showPreview = true
                                actions.refreshPreview()
                            }) {
                                Text(stringResource(R.string.worldbook_refresh_preview))
                            }
                        }
                    }
                }
            }
        }
        if (selected != null) {
            item {
                TextButton(onClick = { showPreview = !showPreview; if (showPreview) actions.refreshPreview() }) {
                    Text(stringResource(if (showPreview) R.string.worldbook_edit_rules else R.string.worldbook_effective_preview))
                }
            }
            if (!showPreview) items(selected.entries, key = { "entry-${it.id}" }) { entry ->
                WorldbookEntryCard(entry, state.bindingChoices, actions)
            }
        }
        state.preview?.takeIf { showPreview }?.let { preview ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.worldbook_effective_preview), style = MaterialTheme.typography.titleLarge)
                    if (preview.blockers.isNotEmpty()) preview.blockers.forEach { WarningCard(it) }
                    preview.warnings.distinct().forEach { WarningCard(it) }
                }
            }
            items(preview.rules, key = { "preview-${it.id}" }) { rule ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${rule.sourceOrder + 1}. ${rule.title}", style = MaterialTheme.typography.titleSmall)
                                Text(rule.stage.label())
                                Text(rule.renderedText, style = MaterialTheme.typography.bodyMedium)
                                if (rule.unresolvedVariables.isNotEmpty()) {
                                    Text(stringResource(R.string.worldbook_unresolved,
                                        rule.unresolvedVariables.joinToString(", ")), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
            }
            item {
                    Text(stringResource(R.string.worldbook_fingerprint, preview.fingerprint.take(16)),
                        style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun WorldbookEntryCard(entry: WorldbookEntry, choices: List<WorldbookBindingChoice>, actions: WorldbookScreenActions) {
    var stageMenu by remember(entry.id) { mutableStateOf(false) }
    var showSource by remember(entry.id) { mutableStateOf(false) }
    var showText by remember(entry.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium)
                Text(entry.content, style = MaterialTheme.typography.bodyMedium, maxLines = if (showText) Int.MAX_VALUE else 4)
                TextButton(onClick = { showText = !showText }) { Text(stringResource(R.string.worldbook_full_text)) }
                Text(stringResource(if (entry.sourceEnabled) R.string.worldbook_original_enabled else R.string.worldbook_original_disabled),
                    style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        Text(stringResource(R.string.worldbook_source_switch))
                        Switch(checked = entry.enabled, onCheckedChange = { actions.setEntryEnabled(entry.id, it) },
                            modifier = Modifier.testTag("worldbook-switch-${entry.id}"))
                    }
                    Column {
                        TextButton(onClick = { stageMenu = true }, modifier = Modifier.testTag("worldbook-stage-${entry.id}")) {
                            Text(stringResource(R.string.worldbook_stage, entry.stage.label()))
                        }
                        DropdownMenu(expanded = stageMenu, onDismissRequest = { stageMenu = false }) {
                            WorldbookStage.entries.forEach { stage ->
                                DropdownMenuItem(text = { Text(stage.label()) }, onClick = {
                                    stageMenu = false
                                    actions.setEntryStage(entry.id, stage)
                                })
                            }
                        }
                    }
                }
                if ((entry.rawFields["constant"] as? JsonPrimitive)?.booleanOrNull != true) {
                    Text(stringResource(R.string.worldbook_constant_confirmation))
                    Switch(checked = entry.useAsConstant,
                        onCheckedChange = { actions.setUseAsConstant(entry.id, it) })
                }
                WorldbookEffectiveEngine.variables(entry.content).forEach { variable ->
                    OutlinedTextField(
                        value = entry.variableBindings[variable].orEmpty(),
                        onValueChange = { actions.bindVariable(entry.id, variable, it) },
                        label = { Text(stringResource(R.string.worldbook_bind_variable, variable)) },
                        modifier = Modifier.fillMaxWidth().testTag("worldbook-variable-${entry.id}-$variable"),
                        singleLine = false
                    )
                    choices.forEach { choice ->
                        TextButton(onClick = { actions.bindVariable(entry.id, variable, choice.value) }) {
                            Text(choice.label)
                        }
                    }
                    TextButton(onClick = { actions.clearVariable(entry.id, variable) }) {
                        Text(stringResource(R.string.worldbook_clear_binding))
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
}

@Composable
private fun WarningCard(message: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun WorldbookStage.label(): String = stringResource(when (this) {
    WorldbookStage.PLANNING -> R.string.worldbook_stage_planning
    WorldbookStage.POSITIVE -> R.string.worldbook_stage_positive
    WorldbookStage.NEGATIVE -> R.string.worldbook_stage_negative
    WorldbookStage.CHARACTER -> R.string.worldbook_stage_character
    WorldbookStage.UNSUPPORTED -> R.string.worldbook_stage_unsupported
})
