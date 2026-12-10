package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageStorageQuality
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.theme.MoReadSpacing
import java.io.File

/**
 * 储存页：把出图落盘格式与元数据写入放到工作台里，和上游的「图像储存」对齐。
 *
 * 这里只改「以后生成的新图」；已有作品不会被批量重编码，避免误伤用户素材。
 */
internal fun LazyListScope.storagePage(state: StudioState, actions: StudioActions) {
    item("storage-quality") { StorageQualitySection(state, actions) }
    item("storage-usage") { StorageUsageSection(state) }
}

@Composable
fun GlobalImageStorageSection(
    viewModel: ImageStudioViewModel = hiltViewModel(key = "drawing-workshop-global")
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.enter(0L, StudioEntry())
    }
    StorageQualitySection(
        state = state,
        actions = StudioActions(
            storageQuality = viewModel::storageQuality,
            storageWriteParameters = viewModel::storageWriteParameters,
            clearStorageNotice = viewModel::clearStorageNotice
        )
    )
}

@Composable
internal fun StorageQualitySection(state: StudioState, actions: StudioActions) {
    MoReadSection(
        title = stringResource(R.string.image_studio_storage_title),
        icon = Icons.Outlined.PhotoLibrary,
        footer = stringResource(R.string.image_studio_storage_hint)
    ) {
        Column(
            Modifier.padding(MoReadSpacing.l),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
        ) {
            Text(
                stringResource(R.string.image_studio_storage_quality_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ImageStorageQuality.entries.forEach { quality ->
                StorageQualityRow(
                    quality = quality,
                    selected = quality == state.storageSettings.quality,
                    onClick = { actions.storageQuality(quality) }
                )
            }
            MoReadSwitchRow(
                title = stringResource(R.string.image_studio_storage_params),
                subtitle = stringResource(R.string.image_studio_storage_params_hint),
                checked = state.storageSettings.writeParameters,
                onCheckedChange = actions.storageWriteParameters,
                modifier = Modifier.testTag("storage-write-parameters")
            )
            state.storageNotice?.let { notice ->
                Text(
                    notice.asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun StorageQualityRow(
    quality: ImageStorageQuality,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = MoReadSpacing.s)
            .testTag("storage-quality-${quality.name.lowercase()}"),
        horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
    ) {
        Text(
            if (selected) "●" else "○",
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column {
            Text(
                stringResource(quality.labelRes()),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                stringResource(quality.detailRes()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun ImageStorageQuality.labelRes(): Int = when (this) {
    ImageStorageQuality.ORIGINAL -> R.string.image_studio_storage_quality_original
    ImageStorageQuality.PNG -> R.string.image_studio_storage_quality_png
    ImageStorageQuality.WEBP_HIGH -> R.string.image_studio_storage_quality_webp_high
    ImageStorageQuality.WEBP_MEDIUM -> R.string.image_studio_storage_quality_webp_medium
    ImageStorageQuality.JPEG_HIGH -> R.string.image_studio_storage_quality_jpeg_high
    ImageStorageQuality.JPEG_MEDIUM -> R.string.image_studio_storage_quality_jpeg_medium
}

private fun ImageStorageQuality.detailRes(): Int = when (this) {
    ImageStorageQuality.ORIGINAL -> R.string.image_studio_storage_quality_original_hint
    ImageStorageQuality.PNG -> R.string.image_studio_storage_quality_png_hint
    ImageStorageQuality.WEBP_HIGH -> R.string.image_studio_storage_quality_webp_high_hint
    ImageStorageQuality.WEBP_MEDIUM -> R.string.image_studio_storage_quality_webp_medium_hint
    ImageStorageQuality.JPEG_HIGH -> R.string.image_studio_storage_quality_jpeg_high_hint
    ImageStorageQuality.JPEG_MEDIUM -> R.string.image_studio_storage_quality_jpeg_medium_hint
}

@Composable
private fun StorageUsageSection(state: StudioState) {
    val formats = remember(state.gallery) { StudioWorkbench.storageByFormat(state.gallery) }
    val total = remember(state.gallery) {
        state.gallery.sumOf { item -> runCatching { File(item.imagePath).length() }.getOrDefault(0L) }
    }
    MoReadSection(title = stringResource(R.string.image_studio_storage_usage)) {
        Column(
            Modifier.padding(MoReadSpacing.l),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
        ) {
            Text(
                stringResource(R.string.image_studio_storage_total, StudioWorkbench.formatBytes(total)),
                style = MaterialTheme.typography.bodyMedium
            )
            if (formats.isEmpty()) {
                Text(
                    stringResource(R.string.image_studio_storage_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                formats.forEach { (format, count) ->
                    Text(
                        "$format · $count",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
