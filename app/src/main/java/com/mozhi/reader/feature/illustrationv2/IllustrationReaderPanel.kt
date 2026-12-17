package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadTextField
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IllustrationReaderSheet(state: IllustrationReaderState, actions: IllustrationActions,
    onDismiss: () -> Unit) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        IllustrationReaderPanel(state, actions, Modifier.fillMaxWidth().heightIn(max = 640.dp))
    }
}

@Composable
fun IllustrationReaderPanel(state: IllustrationReaderState, actions: IllustrationActions,
    modifier: Modifier = Modifier, scrollable: Boolean = true) {
    val contentModifier = if (scrollable) modifier.verticalScroll(rememberScrollState()) else modifier
    Column(contentModifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.iv2_short_panel), style = MaterialTheme.typography.titleLarge)
            TextButton(actions::onOpenStoryboard) { Text(stringResource(R.string.iv2_storyboard)) }
        }
        if (state.pendingSuggestions > 0) {
            MoReadSection {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.iv2_pending_suggestions_banner, state.pendingSuggestions),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(actions::onOpenCharacterInbox) {
                        Text(stringResource(R.string.iv2_pending_suggestions_action))
                    }
                }
            }
        }
        MoReadSection(title = stringResource(R.string.iv2_selected_excerpts)) {
            if (state.sourceExcerpts.isEmpty()) Text(stringResource(R.string.iv2_empty_excerpts),
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.sourceExcerpts.forEach { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                style = MaterialTheme.typography.bodyMedium) }
        }
        MoReadSection(title = stringResource(R.string.iv2_character_outfit)) {
            IllustrationLink(state.castSummary.ifBlank { stringResource(R.string.iv2_choose_character) },
                stringResource(R.string.iv2_appearance_outfit_scene), actions::onOpenCharacters)
        }
        IllustrationRules(state.rules, actions)
        MoReadSection(title = stringResource(R.string.iv2_generation_settings)) {
            SettingsSummary(state.settings, actions)
        }
        Text(stringResource(R.string.iv2_request_cost_note),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp).testTag("iv2-request-cost-note"))
        if (state.notices.isNotEmpty()) IllustrationNotices(state.notices)
        MoReadSection {
            MoReadTextField(value = state.instruction, onValueChange = actions::onInstructionChange,
                label = stringResource(R.string.iv2_instruction),
                placeholder = stringResource(R.string.iv2_instruction_placeholder),
                singleLine = false, minLines = 2)
        }
        IllustrationFooter(stringResource(R.string.iv2_analyze), state.canAnalyze,
            "iv2-analyze", actions::onAnalyze,
            if (state.busy) stringResource(R.string.iv2_busy) else null)
    }
}

@Composable
internal fun SettingsSummary(settings: GenerationSettingsSummary, actions: IllustrationActions) {
    Column {
        IllustrationLink(settings.scheme.ifBlank { stringResource(R.string.iv2_scheme) },
            listOf(settings.model, settings.dimensions, stringResource(R.string.iv2_candidate_count, settings.candidatesPerShot))
                .filter(String::isNotBlank).joinToString(" · "), actions::onOpenSettings)
        TextButton(onClick = { actions.onAdvancedExpanded(!settings.advancedExpanded) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
            Text(stringResource(if (settings.advancedExpanded) R.string.iv2_advanced_hide else R.string.iv2_advanced_show))
        }
        if (settings.advancedExpanded) {
            if (settings.advanced.isEmpty()) Text(stringResource(R.string.iv2_advanced_empty),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            settings.advanced.forEach { (name, value) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) { Text(name); Text(value) }
            }
        }
    }
}
