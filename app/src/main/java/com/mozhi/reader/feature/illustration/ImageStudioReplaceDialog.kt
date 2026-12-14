package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.io.File

/** 正文已有插图被替换前的并排确认弹窗：左旧右新，确认后才写回正文引用。 */
@Composable
internal fun ReplaceImageConfirmDialog(
    current: IllustrationEntity,
    result: IllustrationEntity,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.image_studio_replace_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                Text(stringResource(R.string.image_studio_replace_confirm_hint),
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                    ReplacePreview(
                        label = stringResource(R.string.image_studio_replace_old),
                        path = current.imagePath,
                        modifier = Modifier.weight(1f)
                    )
                    ReplacePreview(
                        label = stringResource(R.string.image_studio_replace_new),
                        path = result.imagePath,
                        modifier = Modifier.weight(1f)
                    )
                }
                val excerpt = current.sourceText.ifBlank { current.prompt }
                if (excerpt.isNotBlank()) {
                    Text(excerpt, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("replace-confirm")) {
                Text(stringResource(R.string.image_studio_replace_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.image_studio_cancel))
            }
        }
    )
}

@Composable
private fun ReplacePreview(label: String, path: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(
            model = File(path),
            contentDescription = label,
            modifier = Modifier.fillMaxWidth().height(120.dp)
                .clip(moReadMetrics().fieldShape)
                .background(fieldContainerColor()),
            contentScale = ContentScale.Crop
        )
    }
}
