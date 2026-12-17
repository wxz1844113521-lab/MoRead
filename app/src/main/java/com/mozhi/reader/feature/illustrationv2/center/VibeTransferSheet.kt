package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.VibeReferenceItem
import com.mozhi.reader.core.illustration.vision.VibeTransferStore
import com.mozhi.reader.core.illustration.vision.vibeKey
import java.io.File
import java.util.Locale

/**
 * Full Vibe Transfer editor: selected references with enabled toggle, remove and the two
 * NovelAI weights, plus a horizontal gallery picker limited to [VibeTransferStore.MAX_ITEMS].
 */
@Composable
internal fun VibeTransferSheet(
    references: List<VibeReferenceItem>,
    gallery: List<IllustrationEntity>,
    onAdd: (IllustrationEntity) -> Unit,
    onRemove: (VibeReferenceItem) -> Unit,
    onToggle: (VibeReferenceItem, Boolean) -> Unit,
    onInformationExtractedChange: (VibeReferenceItem, Float) -> Unit,
    onReferenceStrengthChange: (VibeReferenceItem, Float) -> Unit,
    onCommitChanges: () -> Unit,
    onDismiss: () -> Unit
) {
    val galleryTargets = remember(gallery) { gallery.filter { it.imagePath.isNotBlank() }.take(60) }
    val selectedKeys = references.map { it.vibeKey }.toSet()
    val selectedPaths = references.map { it.imagePath.trim() }.filter { it.isNotEmpty() }.toSet()
    val canAddMore = references.size < VibeTransferStore.MAX_ITEMS

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 680.dp).padding(vertical = 12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.advanced_vibe_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    stringResource(R.string.advanced_vibe_dialog_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.advanced_vibe_selected_title, references.size, VibeTransferStore.MAX_ITEMS),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (references.isEmpty()) {
                    Text(
                        stringResource(R.string.advanced_vibe_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    references.forEachIndexed { index, item ->
                        val galleryMatch = gallery.firstOrNull {
                            it.imagePath.trim() == item.imagePath.trim() || "gallery:${it.id}" == item.assetId
                        }
                        val label = galleryMatch?.let { entity ->
                            entity.displayName.trim().ifBlank { entity.sourceText.trim() }
                                .takeIf { it.isNotBlank() }?.take(24)
                        } ?: File(item.imagePath).name.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.advanced_vibe_item_fallback, index + 1)
                        VibeReferenceCard(
                            item = item,
                            index = index,
                            label = label,
                            onRemove = { onRemove(item) },
                            onToggle = { onToggle(item, it) },
                            onInformationExtractedChange = { onInformationExtractedChange(item, it) },
                            onReferenceStrengthChange = { onReferenceStrengthChange(item, it) },
                            onCommitChanges = onCommitChanges
                        )
                    }
                }
                Text(
                    stringResource(R.string.advanced_vibe_gallery_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (galleryTargets.isEmpty()) {
                    Text(
                        stringResource(R.string.advanced_vibe_gallery_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (!canAddMore) {
                        Text(
                            stringResource(R.string.advanced_vibe_gallery_limit, VibeTransferStore.MAX_ITEMS),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().height(108.dp)
                    ) {
                        items(galleryTargets, key = { it.id }) { entity ->
                            val selected = "gallery:${entity.id}" in selectedKeys ||
                                entity.imagePath.trim() in selectedPaths
                            GalleryVibeOption(
                                entity = entity,
                                selected = selected,
                                enabled = !selected && canAddMore,
                                onClick = { onAdd(entity) }
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("advanced-vibe-close")) {
                        Text(stringResource(R.string.advanced_vibe_close))
                    }
                }
            }
        }
    }
}

@Composable
private fun VibeReferenceCard(
    item: VibeReferenceItem,
    index: Int,
    label: String,
    onRemove: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onInformationExtractedChange: (Float) -> Unit,
    onReferenceStrengthChange: (Float) -> Unit,
    onCommitChanges: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("advanced-vibe-item-$index")
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val file = File(item.imagePath)
                if (file.isFile) {
                    AsyncImage(
                        model = file,
                        contentDescription = stringResource(R.string.advanced_vibe_thumb_desc),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp))
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(if (item.enabled) R.string.advanced_vibe_enabled else R.string.advanced_vibe_disabled),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = item.enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("advanced-vibe-enabled-$index")
                )
                TextButton(onClick = onRemove, modifier = Modifier.testTag("advanced-vibe-remove-$index")) {
                    Text(stringResource(R.string.advanced_vibe_remove))
                }
            }
            VibeWeightSlider(
                label = stringResource(
                    R.string.advanced_vibe_info_label,
                    formatVibeValue(item.informationExtracted)
                ),
                value = item.informationExtracted,
                tag = "advanced-vibe-info-$index",
                onValueChange = onInformationExtractedChange,
                onValueChangeFinished = onCommitChanges
            )
            VibeWeightSlider(
                label = stringResource(
                    R.string.advanced_vibe_strength_label,
                    formatVibeValue(item.referenceStrength)
                ),
                value = item.referenceStrength,
                tag = "advanced-vibe-strength-$index",
                onValueChange = onReferenceStrengthChange,
                onValueChangeFinished = onCommitChanges
            )
        }
    }
}

@Composable
private fun VibeWeightSlider(
    label: String,
    value: Float,
    tag: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..1f,
            modifier = Modifier.fillMaxWidth().testTag(tag)
        )
    }
}

@Composable
private fun GalleryVibeOption(
    entity: IllustrationEntity,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val file = File(entity.imagePath)
    val summary = entity.displayName.trim().takeIf { it.isNotEmpty() }
        ?: entity.sourceText.trim().take(24).takeIf { it.isNotEmpty() }
    Box(
        modifier = Modifier.size(104.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .testTag("advanced-vibe-gallery-${entity.id}")
    ) {
        if (file.isFile) {
            AsyncImage(
                model = file,
                contentDescription = summary ?: stringResource(R.string.advanced_vibe_add_desc),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
        if (selected) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.advanced_vibe_selected_badge),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else if (!enabled) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
    }
}

private fun formatVibeValue(value: Float): String =
    String.format(Locale.ROOT, "%.2f", value.coerceIn(0f, 1f))