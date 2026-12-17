package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
 * 精简版 / 专家版提示词规则面板：简易模式只保留一句状态；专家模式展开六层说明、冲突检查与变量编辑。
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

    Column(Modifier.fillMaxWidth().testTag("center-rule-panel"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
        Text(stringResource(R.string.vision_rules_summary_compact, active.size, constants, triggered),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (expert) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PromptLayer.entries.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { layer ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(layer.label, style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium)
                                Text(layerDescription(layer), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            val conflicts = remember(entries) { PromptRuleEngine.detectLoreConflicts(entries) }
            if (conflicts.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.vision_rules_conflicts_title), style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium)
                    Text("· " + stringResource(R.string.vision_rules_no_conflict), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.vision_rules_conflicts_title), style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium)
                    conflicts.forEach { issue ->
                        Text("· $issue", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Text(stringResource(R.string.vision_rules_variables_title), style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium)
            OutlinedTextField(
                value = variablesText,
                onValueChange = { variablesText = it; savedHint = false },
                modifier = Modifier.fillMaxWidth().testTag("center-rule-variables"),
                minLines = 2,
                shape = RoundedCornerShape(10.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                placeholder = { Text(stringResource(R.string.vision_rules_variables_empty), style = MaterialTheme.typography.labelSmall) }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                if (savedHint) {
                    Text(stringResource(R.string.vision_rules_variables_saved), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
                }
                TextButton(onClick = {
                    runCatching { store.saveForBook(center.bookId, PromptVariables.parseAssignments(variablesText)) }
                    savedHint = true
                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.testTag("center-rule-variables-save")) {
                    Text(stringResource(R.string.vision_rules_variables_save), style = MaterialTheme.typography.labelMedium)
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