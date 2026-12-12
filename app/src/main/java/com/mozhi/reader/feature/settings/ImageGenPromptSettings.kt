package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.ui.components.CommittedDrafts

/** Legacy values remain an archive for migration and old tasks, never a second editor. */
@Composable
internal fun ImageGenPromptSettingsCard(
    @Suppress("UNUSED_PARAMETER") settings: ImageApiSettings,
    @Suppress("UNUSED_PARAMETER") drafts: CommittedDrafts,
    @Suppress("UNUSED_PARAMETER") afterDrafts: (() -> Unit) -> Unit,
    @Suppress("UNUSED_PARAMETER") viewModel: ImageGenSettingsViewModel
) {
    Text(stringResource(R.string.image_service_creative_moved),
        Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
