package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

@Composable
internal fun ImageGenerationResumeBar(busy: Boolean, onResume: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onResume, modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        .testTag("image-generation-resume"), shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.AutoAwesome, null)
            Text(stringResource(if (busy) R.string.image_studio_generation_in_background
                else R.string.image_studio_generation_ready), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.image_studio_return_to_generation), color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
        }
    }
}
