package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.*

internal fun LazyListScope.workshopHome(
    state: StudioState,
    actions: StudioActions,
    onGenerate: (StudioBookChoice, ImagePurpose) -> Unit
) {
    item("category-model") {
        var category by rememberSaveable { mutableStateOf(ImageModelCategory.CG) }
        var chooseModel by remember { mutableStateOf(false) }
        val purpose = when (category) {
            ImageModelCategory.BACKGROUND -> ImagePurpose.BACKGROUND
            ImageModelCategory.SPRITE -> ImagePurpose.SPRITE
            ImageModelCategory.CG -> ImagePurpose.CG
        }
        val selectedModelId = state.categoryModels.presetIds[category]
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ImageModelCategory.entries.forEach { value ->
                    FilterChip(category == value, { category = value },
                        label = { Text(categoryLabel(value), maxLines = 2) }, modifier = Modifier.weight(1f))
                }
            }
            Hint(stringResource(R.string.image_workflow_category_hint))
            val model = state.apiPresets.firstOrNull { it.id == selectedModelId }
            ListItem(headlineContent = { Text(stringResource(R.string.image_category_model)) },
                supportingContent = { Text(model?.let { "${it.name} · ${it.profile.model}" }
                    ?: stringResource(R.string.image_model_fallback), maxLines = 3, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.clickable { chooseModel = true })
            TextButton(onClick = actions.settings) { Text(stringResource(R.string.drawing_workshop_tab_api)) }
            Text(stringResource(R.string.image_workflow_books), style = MaterialTheme.typography.titleMedium)
            if (state.books.isEmpty()) Hint(stringResource(R.string.image_workflow_books_empty))
            state.books.forEach { book ->
                ListItem(headlineContent = { Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !state.loading) { onGenerate(book, purpose) })
            }
        }
        if (chooseModel) AlertDialog(onDismissRequest = { chooseModel = false },
            title = { Text(stringResource(R.string.image_category_model)) },
            text = { androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 400.dp)) {
                item { Row(Modifier.fillMaxWidth().clickable {
                    actions.setCategoryModel(category, null); chooseModel = false
                }.defaultMinSize(minHeight = 48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = selectedModelId == null, onClick = null)
                    Text(stringResource(R.string.image_model_fallback), Modifier.weight(1f)) } }
                items(state.apiPresets, key = { it.id }) { preset ->
                    Row(Modifier.fillMaxWidth().clickable {
                        actions.setCategoryModel(category, preset.id); chooseModel = false
                    }.defaultMinSize(minHeight = 48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        RadioButton(selected = preset.id == selectedModelId, onClick = null)
                        Text("${preset.name} · ${preset.profile.model}", Modifier.weight(1f), maxLines = 3,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                if (state.apiPresets.isEmpty()) item { Hint(stringResource(R.string.image_model_empty)) }
            } },
            confirmButton = {}, dismissButton = { TextButton(onClick = { chooseModel = false }) {
                Text(stringResource(R.string.image_studio_close)) } })
    }
}

@Composable
private fun categoryLabel(category: ImageModelCategory): String = stringResource(when (category) {
    ImageModelCategory.BACKGROUND -> R.string.image_purpose_background
    ImageModelCategory.SPRITE -> R.string.image_purpose_sprite
    ImageModelCategory.CG -> R.string.image_purpose_cg
})

internal fun LazyListScope.workshopAdvanced(onOpen: (DrawingWorkshopTab) -> Unit) {
    item { Hint(stringResource(R.string.image_workflow_advanced_hint)) }
    item { ListItem(headlineContent = { Text(stringResource(R.string.drawing_workshop_tab_materials)) },
        modifier = Modifier.clickable { onOpen(DrawingWorkshopTab.MATERIALS) }) }
    item { ListItem(headlineContent = { Text(stringResource(R.string.drawing_workshop_sub_lexicon)) },
        modifier = Modifier.clickable { onOpen(DrawingWorkshopTab.LEXICON) }) }
    item { ListItem(headlineContent = { Text(stringResource(R.string.image_workflow_backup)) },
        modifier = Modifier.clickable { onOpen(DrawingWorkshopTab.PRESETS) }) }
}
