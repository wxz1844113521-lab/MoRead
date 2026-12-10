package com.mozhi.reader.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImagePurpose

@Composable
fun imagePurposeLabel(purpose: ImagePurpose): String = stringResource(when (purpose) {
    ImagePurpose.GENERAL -> R.string.image_purpose_general
    ImagePurpose.BACKGROUND -> R.string.image_purpose_background
    ImagePurpose.SPRITE -> R.string.image_purpose_sprite
    ImagePurpose.CG -> R.string.image_purpose_cg
    ImagePurpose.INLINE -> R.string.image_purpose_inline
})

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageContentControls(purpose: ImagePurpose, nsfw: Boolean, onPurpose: (ImagePurpose) -> Unit,
    onNsfw: (Boolean) -> Unit, enabled: Boolean = true) {
    Column {
        Text(stringResource(R.string.image_routing_purpose), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ImagePurpose.entries.forEach { value -> FilterChip(selected = purpose == value,
                onClick = { onPurpose(value) }, enabled = enabled, label = { Text(imagePurposeLabel(value)) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(nsfw, onNsfw, enabled = enabled)
            Text(stringResource(R.string.image_routing_nsfw_mark))
        }
        Text(stringResource(R.string.image_routing_nsfw_hint), style = MaterialTheme.typography.bodySmall)
    }
}
