package com.mozhi.reader.feature.illustrationv2.host

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi

@Composable
internal fun IllustrationPromptEditor(shot: IllustrationShotUi, onDismiss: () -> Unit,
    onSave: (String, String, List<String>) -> Unit) {
    var positive by remember(shot.id) { mutableStateOf(shot.positive) }
    var negative by remember(shot.id) { mutableStateOf(shot.negative) }
    var characters by remember(shot.id) { mutableStateOf(shot.characterFields.map { it.second }) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.iv2_host_edit_prompt)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(positive, { positive = it }, label = { Text(stringResource(R.string.iv2_positive)) })
            OutlinedTextField(negative, { negative = it }, label = { Text(stringResource(R.string.iv2_negative)) })
            shot.characterFields.forEachIndexed { index, field ->
                OutlinedTextField(characters[index], { text -> characters = characters.mapIndexed { current, old ->
                    if (current == index) text else old
                } }, label = { Text(field.first) })
            }
        } },
        confirmButton = { TextButton({ onSave(positive, negative, characters) }) { Text(stringResource(R.string.iv2_host_save_prompt)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.iv2_host_cancel)) } })
}
