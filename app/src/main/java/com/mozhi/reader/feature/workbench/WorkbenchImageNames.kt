package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity

/** Never derives a display name from English generation prompts. */
@Composable
internal fun workbenchImageName(image: IllustrationEntity, state: WorkbenchBookState): String {
    if (image.displayName.isNotBlank()) return image.displayName
    val uses = state.uses.filter { it.illustrationId == image.id }
    val use = uses.firstOrNull { it.current } ?: uses.firstOrNull()
    val asset = state.stageAssets.firstOrNull { it.illustrationId == image.id }
    val person = state.characters.firstOrNull { it.characterKey == (use?.characterKey?.takeIf(String::isNotBlank) ?: asset?.name) }
    val kind = use?.purpose ?: asset?.kind
    val chapter = use?.chapterIndex ?: image.chapterIndex
    val label = listOfNotNull(person?.name ?: asset?.takeIf { it.kind == "BACKGROUND" }?.name ?: chapter?.let { n -> state.chapters.firstOrNull { it.chapterIndex == n }?.title },
        kind?.let { workbenchKindName(it) }).joinToString(" · ")
    return label.ifBlank { stringResource(R.string.wb_image_fallback, image.id) }
}

@Composable
internal fun SavedImageActions(image: IllustrationEntity, title: String, viewModel: NovelWorkbenchViewModel) {
    var rename by remember(image.id) { mutableStateOf(false) }
    var details by remember(image.id) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { rename = true }) { Text(stringResource(R.string.wb_rename_image)) }
        TextButton(onClick = { details = !details }) { Text(stringResource(R.string.wb_image_details)) }
    }
    if (details) {
        Text(stringResource(R.string.wb_image_details_hint), style = MaterialTheme.typography.bodySmall)
        Text(image.prompt, style = MaterialTheme.typography.bodySmall, maxLines = 12, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { viewModel.editRegenerate(image.id) }) { Text(stringResource(R.string.wb_edit_regenerate)) }
    }
    if (rename) RenameImageDialog(title, onDismiss = { rename = false }) { name ->
        viewModel.renameImage(image, name) { rename = false }
    }
}

@Composable
internal fun RenameImageDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(initial) { mutableStateOf(initial.take(80)) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.94f).heightIn(max = 400.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.wb_rename_image), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { if (it.length <= 80 && '\n' !in it && '\r' !in it) name = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.wb_image_name)) },
                        supportingText = { Text("${name.length}/80") })
                    Text(stringResource(R.string.wb_name_hint), style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.common_save)) }
                }
            }
        }
    }
}
