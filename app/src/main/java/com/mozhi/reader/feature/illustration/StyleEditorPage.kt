package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.media.photographicTermsWithWatercolor
import com.mozhi.reader.ai.media.removePromptWord
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.MoReadSpacing

internal fun LazyListScope.styleEditorPage(state: StudioState, actions: StudioActions) {
    val draft = state.styleEditorDraft
    item("basics") { MoReadSection {
        Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)) {
            Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                MoReadTextField(state.styleEditorName, actions.styleEditorName, Modifier.testTag("style-editor-name"),
                    label = stringResource(R.string.image_studio_template_name), placeholder = stringResource(R.string.image_studio_template_name_example),
                    isError = state.duplicateStyleName)
                if (state.duplicateStyleName) Text(stringResource(R.string.image_studio_template_duplicate), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            MoReadTextField(draft.natural, { actions.styleEditor(draft.copy(natural = it)) },
                Modifier.testTag("style-editor-description"), label = stringResource(R.string.image_studio_style_description),
                placeholder = stringResource(R.string.image_studio_style_example), singleLine = false, minLines = 2, maxLines = 5)
            MoReadTextField(draft.tags, { actions.styleEditor(draft.copy(tags = it)) },
                label = stringResource(R.string.image_studio_artist_tags), singleLine = false, maxLines = 5)
            MoReadTextField(draft.fixedPositive, { actions.styleEditor(draft.copy(fixedPositive = it)) },
                Modifier.testTag("style-editor-fixed-positive"), label = stringResource(R.string.image_preset_fixed_positive), singleLine = false, maxLines = 5)
            val conflicts = draft.photographicTermsWithWatercolor()
            if (conflicts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                Hint(stringResource(R.string.image_style_word_conflict, conflicts.joinToString(", ") { it.value }))
                Hint(stringResource(R.string.image_style_word_source, state.styleEditorName.ifBlank { draft.presetId }))
                conflicts.forEach { word ->
                    Row(Modifier.fillMaxWidth().testTag("style-word-${word.index}"), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                        Text(word.value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { actions.styleEditor(draft.copy(
                            fixedPositive = removePromptWord(draft.fixedPositive, word.index))) }) {
                            Text(stringResource(R.string.image_style_remove_word, word.value))
                        }
                    }
                }
            }
            MoReadTextField(draft.negative, { actions.styleEditor(draft.copy(negative = it)) },
                label = stringResource(R.string.image_studio_negative), singleLine = false, maxLines = 4)

        }
    } }
    item("references") { Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        StudioSectionLabel(stringResource(R.string.image_studio_style_references)) { Hint("${draft.referenceIds.size} / 3") }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            items(draft.referenceIds, key = { it }) { id ->
                ReferenceImage(id, state, primary = false, width = 104.dp, onPrimary = null,
                    onRemove = { actions.styleEditor(draft.copy(referenceIds = draft.referenceIds - id)) })
            }
            if (draft.referenceIds.size < 3) item("add") {
                AddTile(stringResource(R.string.image_studio_add_reference), Modifier.width(104.dp).aspectRatio(.75f), enabled = !state.busy) { actions.upload(true) }
            }
        }
        Hint(stringResource(R.string.image_studio_optional_style_refs), Modifier.padding(horizontal = MoReadSpacing.xs))
    } }
    item("advanced") {
        var expanded by rememberSaveable { mutableStateOf(false) }
        MoReadSection(footer = stringResource(R.string.image_studio_template_snapshot)) {
            MoReadDisclosureRow(stringResource(R.string.image_studio_advanced), stringResource(R.string.image_studio_style_advanced_hint),
                expanded, { expanded = !expanded }) {
                MoReadTextField(draft.conversionInstruction, { actions.styleEditor(draft.copy(conversionInstruction = it)) },
                    label = stringResource(R.string.image_preset_conversion), singleLine = false, maxLines = 5)
                MoReadTextField(draft.legacySystemInstruction, { actions.styleEditor(draft.copy(legacySystemInstruction = it)) },
                    label = stringResource(R.string.image_preset_legacy_rules), singleLine = false, maxLines = 5)
                MoReadTextField(draft.planningInstruction, { actions.styleEditor(draft.copy(planningInstruction = it)) },
                    label = stringResource(R.string.image_studio_planning_rules), singleLine = false, minLines = 2, maxLines = 7)
                if (draft.legacySystemInstruction.isNotBlank() || draft.conversionInstruction.isNotBlank()) {
                    var copyRules by remember { mutableStateOf(false) }
                    TextButton(onClick = { copyRules = true }) { Text(stringResource(R.string.image_studio_import_legacy_rules)) }
                    if (copyRules) {
                        var selection by remember { mutableStateOf(listOf(draft.legacySystemInstruction, draft.conversionInstruction)
                            .filter(String::isNotBlank).distinct().joinToString("\n\n")) }
                        androidx.compose.material3.AlertDialog(onDismissRequest = { copyRules = false },
                            title = { Text(stringResource(R.string.image_studio_import_legacy_rules)) },
                            text = { MoReadTextField(selection, { selection = it }, label = stringResource(R.string.image_rules_to_copy),
                                singleLine = false, minLines = 2, maxLines = 6) },
                            confirmButton = { TextButton(enabled = selection.isNotBlank(), onClick = {
                                actions.importLegacyPlannerRules(selection); copyRules = false
                            }) { Text(stringResource(R.string.image_scheme_apply)) } },
                            dismissButton = { TextButton(onClick = { copyRules = false }) { Text(stringResource(R.string.image_studio_close)) } })
                    }
                }
                MoReadSwitchRow(stringResource(R.string.image_studio_seed_toggle), draft.seed != null,
                    { actions.styleEditor(draft.copy(seed = if (it) 42 else null)) }, subtitle = stringResource(R.string.image_studio_seed_hint))
                if (draft.seed != null) MoReadTextField(draft.seed.toString(), { value ->
                    value.toLongOrNull()?.takeIf { it in 0..0xffffffffL }?.let { actions.styleEditor(draft.copy(seed = it)) }
                }, label = stringResource(R.string.image_studio_seed))
                MoReadTextField(draft.size.orEmpty(), { actions.styleEditor(draft.copy(size = it.takeIf(String::isNotBlank))) },
                    label = stringResource(R.string.image_task_size))
                MoReadTextField(draft.generation?.steps?.toString().orEmpty(), { raw ->
                    val steps = raw.toIntOrNull()?.coerceIn(1, 100)
                    actions.styleEditor(draft.copy(generation = (draft.generation ?: com.mozhi.reader.ai.media.RecipeGenerationParameters()).copy(steps = steps)))
                }, label = stringResource(R.string.image_preset_steps))
                MoReadTextField(draft.generation?.sampler.orEmpty(), { raw -> actions.styleEditor(draft.copy(generation =
                    (draft.generation ?: com.mozhi.reader.ai.media.RecipeGenerationParameters()).copy(sampler = raw.takeIf(String::isNotBlank)))) },
                    label = stringResource(R.string.image_preset_sampler))
                MoReadTextField(draft.generation?.scale?.toString().orEmpty(), { raw -> actions.styleEditor(draft.copy(generation =
                    (draft.generation ?: com.mozhi.reader.ai.media.RecipeGenerationParameters()).copy(scale = raw.toFloatOrNull()?.coerceIn(0f, 20f)))) },
                    label = stringResource(R.string.image_preset_scale))
                StudioSlider(R.string.image_studio_strength, draft.referenceStrength) { actions.styleEditor(draft.copy(referenceStrength = it)) }
                StudioSlider(R.string.image_studio_extract, draft.informationExtracted) { actions.styleEditor(draft.copy(informationExtracted = it)) }
            }
        }
    }
}
