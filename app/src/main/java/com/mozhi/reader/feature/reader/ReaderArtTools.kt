package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ReaderArtTools(onEdit: () -> Unit, onRemove: suspend (Boolean) -> Unit, onSetCover: (() -> Unit)? = null) {
    var delete by remember { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.inline_edit)) }
            TextButton(onClick = { delete = false }) { Text(stringResource(R.string.inline_detach)) }
            onSetCover?.let { cover ->
                TextButton(onClick = cover, modifier = Modifier.testTag("reader-art-set-cover")) {
                    Text(stringResource(R.string.reader_set_as_cover))
                }
            }
        }
        TextButton(onClick = { delete = true }, modifier = Modifier.testTag("reader-art-delete")) {
            Text(stringResource(R.string.inline_delete), color = MaterialTheme.colorScheme.error)
        }
    }
    delete?.let { permanent ->
        val close = { if (!saving) { delete = null; failed = false } }
        val label = stringResource(if (permanent) R.string.inline_delete else R.string.inline_detach)
        AlertDialog(onDismissRequest = close, title = { Text(label) }, text = {
            Text(stringResource(when { failed -> R.string.image_studio_operation_failed
                permanent -> R.string.inline_delete_hint
                else -> R.string.inline_detach_hint }))
        }, confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    try { onRemove(permanent); delete = null }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { failed = true }
                    finally { saving = false }
                }
            }) { Text(label) }
        }, dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.inline_cancel)) } })
    }
}
