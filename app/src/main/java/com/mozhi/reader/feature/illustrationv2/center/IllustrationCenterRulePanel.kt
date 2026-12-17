package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.PromptLayer
import com.mozhi.reader.ai.director.PromptRuleEngine
import com.mozhi.reader.ai.director.PromptVariables
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.core.illustration.vision.PromptVariableStore
import java.io.File

private const val RULES_PREFS = "center_rule_panel"
private const val KEY_EXPERT = "expert"

/**
 * Simple / Expert prompt-rule panel: layer overview, conflict check and per-book `{{variable}}` editor.
 * Sits at the top of the lore section without taking over the existing entry list.
 */
@Composable
internal fun IllustrationCenterRulePanel(
    center: IllustrationCenterState,
    entries: List<LoreEntry>,
    directorName: String
) {
    if (!center.hasBook) return
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(RULES_PREFS, Context.MODE_PRIVATE) }
    var expert by remember(prefs) { mutableStateOf(prefs.getBoolean(KEY_EXPERT, false)) }
    val store = remember(context) { PromptVariableStore(File(context.filesDir, "nai-vision/prompt-vars-v1.json")) }
    var variablesText by remember(center.bookId) {
        mutableStateOf(PromptVariables.formatAssignments(store.forBook(center.bookId)))
    }
    var savedHint by remember(center.bookId) { mutableStateOf(false) }
    val active = entries.filter { it.enabled && (it.scope == com.mozhi.reader.ai.lorebook.LoreScope.GLOBAL || it.bookId == center.bookId) }
    val constants = active.count { it.isConstant }
    val triggered = active.size - constants

    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("center-rule-panel")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.vision_rules_title), style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                FilterChip(selected = !expert, onClick = {
                    expert = false; prefs.edit().putBoolean(KEY_EXPERT, false).apply()
                }, label = { Text(stringResource(R.string.vision_rules_mode_simple)) },
                    modifier = Modifier.testTag("center-rule-mode-simple"))
                FilterChip(selected = expert, onClick = {
                    expert = true; prefs.edit().putBoolean(KEY_EXPERT, true).apply()
                }, label = { Text(stringResource(R.string.vision_rules_mode_expert)) },
                    modifier = Modifier.testTag("center-rule-mode-expert"))
            }
            Text(stringResource(R.string.vision_rules_summary, directorName.ifBlank { "—" }, active.size, constants, triggered),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (expert) {
                Text(stringResource(R.string.vision_rules_layers_title), style = MaterialTheme.typography.labelLarge)
                PromptLayer.entries.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { layer ->
                            Surface(shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = androidx.compose.foundation.BorderStroke(1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                                modifier = Modifier.weight(1f)) {
                                Column(Modifier.fillMaxWidth().padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(layer.label, style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium)
                                    Text(layerDescription(layer), style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                val conflicts = remember(entries) { PromptRuleEngine.detectLoreConflicts(entries) }
                Text(stringResource(R.string.vision_rules_conflicts_title), style = MaterialTheme.typography.labelLarge)
                if (conflicts.isEmpty()) {
                    Text(stringResource(R.string.vision_rules_no_conflict), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    conflicts.forEach { issue ->
                        Text("· $issue", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Text(stringResource(R.string.vision_rules_variables_title), style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                value = variablesText,
                onValueChange = { variablesText = it; savedHint = false },
                modifier = Modifier.fillMaxWidth().testTag("center-rule-variables"),
                minLines = 2,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                placeholder = { Text(stringResource(R.string.vision_rules_variables_empty), style = MaterialTheme.typography.bodySmall) }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (savedHint) {
                    Text(stringResource(R.string.vision_rules_variables_saved), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
                }
                OutlinedButton(onClick = {
                    runCatching { store.saveForBook(center.bookId, PromptVariables.parseAssignments(variablesText)) }
                    savedHint = true
                }, modifier = Modifier.testTag("center-rule-variables-save")) {
                    Text(stringResource(R.string.vision_rules_variables_save))
                }
            }
        }
    }
}

@Composable
private fun layerDescription(layer: PromptLayer): String = stringResource(when (layer) {
    PromptLayer.GLOBAL -> R.string.vision_rules_layer_global
    PromptLayer.STYLE_PRESET -> R.string.vision_rules_layer_style
    PromptLayer.BOOK_LORE -> R.string.vision_rules_layer_lore
    PromptLayer.CHARACTER_DNA -> R.string.vision_rules_layer_character
    PromptLayer.CHAPTER_STATE -> R.string.vision_rules_layer_chapter
    PromptLayer.SHOT_OVERRIDE -> R.string.vision_rules_layer_shot
})