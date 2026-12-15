package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ui.components.*
import com.mozhi.reader.ui.theme.MoReadSpacing

/** The dialog owns tentative edits. Dismissal never invokes a write callback. */
@Composable
internal fun ImageSchemePicker(state: StudioState, onDismiss: () -> Unit,
    onApply: (ImageSchemeSelection) -> Unit, initialSection: Int = 0) {
    val section = initialSection.coerceIn(0, 1)
    val initialStyle = state.recipe?.style ?: state.sessionStyle ?: state.style
    var model by remember { mutableStateOf(if (state.modelSelectionExplicit) state.selectedModelPresetId
        else state.categoryModels.presetId(state.imagePurpose)) }
    var style by remember { mutableStateOf(initialStyle) }
    var saveDefault by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(false) }
    var saveBookStyle by remember { mutableStateOf(false) }
    var saveGlobalStyle by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        modifier = Modifier.testTag("image-scheme-picker"),
        title = { Text(stringResource(if (section == 0) R.string.image_scheme_title else R.string.image_generation_preset)) },
        text = {
            Column {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                if (section == 0) {
                item { Text(stringResource(R.string.image_category_model), style = MaterialTheme.typography.titleSmall) }
                item { SchemeOption(stringResource(R.string.image_model_fallback), model == null) { model = null } }
                items(state.apiPresets, key = { "model-${it.id}" }) { preset ->
                    SchemeOption("${preset.name} · ${preset.profile.model.ifBlank { preset.provider.name }}", model == preset.id) { model = preset.id }
                }
                if (state.apiPresets.isEmpty()) item { Hint(stringResource(R.string.image_model_empty)) }
                item { Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saveDefault, { saveDefault = it })
                    Text(stringResource(R.string.image_model_save_default), style = MaterialTheme.typography.bodySmall)
                } }
                } else {
                item { Text(stringResource(R.string.image_generation_preset),
                    Modifier.padding(top = MoReadSpacing.s), style = MaterialTheme.typography.titleSmall) }
                item { SchemeOption(stringResource(R.string.image_scheme_keep_style), style == initialStyle) { style = initialStyle } }
                items(IMAGE_STYLE_PRESETS.filterNot { it.id in state.hiddenBuiltinStyleIds || state.styleTemplates.any { t -> t.id == "builtin:${it.id}" } }, key = { "style-${it.id}" }) { preset ->
                    val spec = StyleSpec(presetId = preset.id, natural = preset.natural, tags = preset.tags,
                        planningInstruction = if (preset.id == "novel-scene")
                            "Choose one visible instant from the selected passage. Preserve the passage's current actions and exact counts; do not combine separate events."
                        else "")
                    SchemeOption(styleName(preset.id), style == spec) { style = spec }
                }
                items(state.styleTemplates.filterNot { it.id.removePrefix("builtin:") in state.hiddenBuiltinStyleIds }, key = { "template-${it.id}" }) { template ->
                    val spec = remember(template.specJson) { runCatching {
                        ImageRecipeCodec.json.decodeFromString<StyleSpec>(template.specJson)
                    }.getOrNull() }
                    if (spec != null) SchemeOption(template.name, style == spec || style.sourceTemplateId == template.id) {
                        style = spec.copy(sourceTemplateId = template.id) }
                }
                if (state.hasManualPrompt) item {
                    Column {
                        Hint(stringResource(R.string.image_scheme_manual_hint))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(replace, { replace = it })
                            Text(stringResource(R.string.image_scheme_replace_prompt), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (state.bookId > 0) item { Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saveBookStyle, { saveBookStyle = it })
                    Text(stringResource(R.string.image_scheme_save_book), style = MaterialTheme.typography.bodySmall)
                } }
                item { Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saveGlobalStyle, { saveGlobalStyle = it })
                    Text(stringResource(R.string.image_scheme_save_global), style = MaterialTheme.typography.bodySmall)
                } }
                }
            }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(ImageSchemeSelection(model, style, saveDefault, replace,
            saveBookStyle, saveGlobalStyle)); onDismiss() },
            enabled = !state.busy) { Text(stringResource(R.string.image_scheme_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.image_studio_close)) } })
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun styleName(id: String): String = stringResource(when (id) {
    "watercolor" -> R.string.image_style_watercolor; "painting" -> R.string.image_style_painting
    "cel" -> R.string.image_style_cel; "ink" -> R.string.image_style_ink; "pencil" -> R.string.image_style_pencil
    "storybook" -> R.string.image_style_storybook; else -> R.string.image_style_custom
})

@Composable
private fun SchemeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.weight(1f).padding(start = MoReadSpacing.s), maxLines = 3,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}
