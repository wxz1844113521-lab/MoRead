package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.ShotRuleOverride
import com.mozhi.reader.ai.worldbook.EffectiveWorldbookRule
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RuleOverrideDialog(
    shot: IllustrationShotUi,
    rules: List<EffectiveWorldbookRule>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (ShotRuleOverride) -> Unit
) {
    val enabled = remember(shot.id) { mutableStateMapOf<String, Boolean?>() }
    val variables = remember(shot.id) { mutableStateMapOf<String, String>() }
    LaunchedEffect(shot.id) {
        shot.ruleOverride.entryEnabled.forEach { (id, value) -> enabled[id] = value }
        shot.ruleOverride.variables.forEach { (ruleId, bindings) ->
            bindings.forEach { (name, value) -> variables["$ruleId::$name"] = value }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.iv2_rule_override)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.iv2_host_rule_override_note), style = MaterialTheme.typography.bodySmall)
                if (rules.isEmpty()) Text(stringResource(R.string.iv2_host_rule_override_empty))
                rules.forEach { rule ->
                    Text(rule.title, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(null to R.string.iv2_rule_override_inherit, true to R.string.iv2_rule_override_on,
                            false to R.string.iv2_rule_override_off).forEach { (value, label) ->
                            FilterChip(selected = enabled[rule.id] == value, enabled = !busy,
                                onClick = { enabled[rule.id] = value },
                                label = { Text(stringResource(label)) })
                        }
                    }
                    rule.unresolvedVariables.forEach { variable ->
                        OutlinedTextField(variables["${rule.id}::$variable"].orEmpty(),
                            { variables["${rule.id}::$variable"] = it },
                            enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text("$variable · " + stringResource(R.string.iv2_rule_override_variables)) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val override = ShotRuleOverride(
                    entryEnabled = enabled.filterValues { it != null }.mapValues { it.value!! },
                    variables = variables.filterValues { it.isNotBlank() }.entries
                        .groupBy({ it.key.substringBefore("::") }, { it.key.substringAfter("::") to it.value })
                        .mapValues { it.value.toMap() }
                )
                onSave(override)
            }) { Text(stringResource(R.string.iv2_rule_override_save)) }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = { onSave(ShotRuleOverride()) }) {
                    Text(stringResource(R.string.iv2_rule_override_clear))
                }
                TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.iv2_host_cancel)) }
            }
        })
}
