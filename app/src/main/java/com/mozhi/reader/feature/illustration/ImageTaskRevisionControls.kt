package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ui.theme.MoReadSpacing

@Composable
internal fun ImageTaskRevisionControls(
    prompt: String,
    advice: String,
    imageToImage: Boolean,
    supportsImageToImage: Boolean,
    onPrompt: (String) -> Unit,
    onAdvice: (String) -> Unit,
    onMode: (Boolean) -> Unit,
    enabled: Boolean = true,
    onRewrite: suspend (String, String) -> String
) {
    val scope = rememberCoroutineScope()
    var rewriting by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.testTag("image-task-revision-controls"),
        verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = !imageToImage, onClick = { onMode(false) }, enabled = enabled && !rewriting)
            Text(stringResource(R.string.image_edit_mode_prompt), Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge)
            RadioButton(selected = imageToImage, onClick = { onMode(true) },
                enabled = enabled && !rewriting && supportsImageToImage)
            Text(stringResource(R.string.image_edit_mode_image), Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = if (supportsImageToImage) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
        }
        if (!supportsImageToImage) Text(stringResource(R.string.image_edit_unavailable), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = advice, onValueChange = { onAdvice(it.take(2_000)) },
            enabled = enabled && !rewriting, label = { Text(stringResource(R.string.image_edit_advice)) },
            minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
        if (!imageToImage && advice.isNotBlank()) TextButton(enabled = enabled && !rewriting, onClick = {
            rewriting = true
            error = null
            scope.launch {
                try {
                    onPrompt(onRewrite(prompt, advice))
                    onAdvice("")
                    preview = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.localizedMessage.orEmpty()
                } finally {
                    rewriting = false
                }
            }
        }) { Text(stringResource(if (rewriting) R.string.image_edit_prompt_working else R.string.image_edit_rewrite_action)) }
        error?.let { Text(it.ifBlank { stringResource(R.string.reader_image_generate_failed) }, color = MaterialTheme.colorScheme.error) }
        val promptField: @Composable () -> Unit = {
            OutlinedTextField(value = prompt, onValueChange = { onPrompt(it.take(8_000)) },
                enabled = enabled && !rewriting, label = { Text(stringResource(R.string.image_studio_prompt)) },
                minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
        }
        if (preview) promptField() else TaskDisclosure(stringResource(R.string.image_studio_prompt), "image-task-edit-prompt-toggle") {
            promptField()
        }
    }
}

@Composable
internal fun RedrawStrength(strength: Float, onChange: (Float) -> Unit) {
    Text(stringResource(R.string.image_redraw_strength, (strength * 100).toInt()))
    Slider(value = strength, onValueChange = onChange, valueRange = 0f..1f)
}
