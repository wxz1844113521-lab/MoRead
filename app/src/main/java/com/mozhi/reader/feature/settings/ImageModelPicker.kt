package com.mozhi.reader.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.requiresModel
import com.mozhi.reader.ui.components.CommittedTextFieldState
import com.mozhi.reader.ui.components.committedDraft
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.components.MoReadBottomSheet

@Composable
internal fun ImageModelField(settings: ImageApiSettings, draft: CommittedTextFieldState, loading: Boolean, onFetch: () -> Unit) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = draft.value, onValueChange = draft::edit,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        label = { Text(stringResource(R.string.image_model_label)) },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        supportingText = { Text(stringResource(if (settings.provider.requiresModel())
            R.string.image_model_manual_hint else R.string.image_gen_model_local_hint)) },
        trailingIcon = {
            TextButton(onClick = onFetch, enabled = !loading, modifier = Modifier.testTag("image-fetch-models")) {
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.image_model_fetch))
            }
        },
        singleLine = true, modifier = Modifier.fillMaxWidth().committedDraft(draft)
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ImageModelCatalogDialog(state: ImageModelCatalogState, currentModel: String,
    onSelect: (String) -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val candidates = remember(state.models, query) { state.models.filter { it.contains(query.trim(), ignoreCase = true) } }
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.image_model_choose), style = MaterialTheme.typography.titleLarge)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    state.loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text(stringResource(R.string.image_model_loading))
                    }
                    state.error != null -> Text(state.localizedError?.asString()
                        ?: state.error.ifBlank { stringResource(R.string.image_model_failed) })
                    else -> {
                        Text(stringResource(R.string.image_model_catalog_hint), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.image_model_search)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (candidates.isEmpty()) Text(stringResource(R.string.image_model_no_match))
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).testTag("image-model-catalog")) {
                            items(candidates, key = { it }) { model ->
                                Row(Modifier.fillMaxWidth().clickable { onSelect(model) }.padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(model, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (model == currentModel) Text(stringResource(R.string.image_model_current),
                                        Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.primary)
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
            if (!state.loading) TextButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.image_model_retry)) }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.image_model_close)) }
        }
    }
}
