package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.io.File

/**
 * Quiet, active-chapter-only outfit prompt strip.
 * Shows no "Keep existing" button; ignoring simply leaves the current sprite active and archives on turn.
 */
@Composable
internal fun VnChapterOutfitStrip(
    outfits: List<NovelPendingOutfit>,
    handlingSignature: String?,
    onDrawOutfit: (NovelPendingOutfit) -> Unit,
    modifier: Modifier = Modifier
) {
    if (outfits.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth().testTag("vn-chapter-outfit-strip"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.vn_chapter_outfit_section), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        outfits.forEach { outfit ->
            val busy = handlingSignature == outfit.signature
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(outfit.characterName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(outfit.summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(onClick = { onDrawOutfit(outfit) }, enabled = handlingSignature == null, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(if (busy) R.string.vn_chapter_outfit_drawing else R.string.vn_chapter_outfit_draw), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Single compact paper-ink entry row opening the full-book character wardrobe drawer. */
@Composable
internal fun VnWardrobeEntryRow(
    entries: List<CharacterWardrobeEntry>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (drawnCount, undrawnCount) = remember(entries) {
        entries.sumOf { it.drawnCount } to entries.sumOf { it.undrawnCount }
    }
    val summary = when {
        entries.isEmpty() -> stringResource(R.string.vn_wardrobe_entry_empty)
        undrawnCount > 0 -> stringResource(
            R.string.vn_wardrobe_entry_summary_with_notes,
            entries.size, drawnCount, undrawnCount
        )
        else -> stringResource(R.string.vn_wardrobe_entry_summary, entries.size, drawnCount)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("vn-wardrobe-entry")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Checkroom,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.vn_wardrobe_entry_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VnCharacterWardrobeSheet(
    entries: List<CharacterWardrobeEntry>,
    handlingSignature: String?,
    onDismiss: () -> Unit,
    onDrawOutfit: (NovelPendingOutfit) -> Unit,
    onSelectPreferred: (characterKey: String, signature: String?) -> Unit,
    onPreviewImage: (String) -> Unit
) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        VnCharacterWardrobeContent(
            entries = entries,
            handlingSignature = handlingSignature,
            onDrawOutfit = onDrawOutfit,
            onSelectPreferred = onSelectPreferred,
            onPreviewImage = onPreviewImage,
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@Composable
internal fun VnCharacterWardrobeContent(
    entries: List<CharacterWardrobeEntry>,
    handlingSignature: String?,
    onDrawOutfit: (NovelPendingOutfit) -> Unit,
    onSelectPreferred: (characterKey: String, signature: String?) -> Unit,
    onPreviewImage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 20.dp)
            .testTag("vn-wardrobe-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(R.string.vn_wardrobe_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.vn_wardrobe_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (entries.isEmpty()) {
            Text(
                text = stringResource(R.string.vn_wardrobe_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 28.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(entries, key = { it.characterKey }) { entry ->
                    VnWardrobeCharacterGroup(
                        entry = entry,
                        handlingSignature = handlingSignature,
                        onDrawOutfit = onDrawOutfit,
                        onSelectPreferred = onSelectPreferred,
                        onPreviewImage = onPreviewImage
                    )
                }
            }
        }
    }
}

@Composable
private fun VnWardrobeCharacterGroup(
    entry: CharacterWardrobeEntry,
    handlingSignature: String?,
    onDrawOutfit: (NovelPendingOutfit) -> Unit,
    onSelectPreferred: (characterKey: String, signature: String?) -> Unit,
    onPreviewImage: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = entry.characterName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.isProtagonist) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(R.string.vn_wardrobe_protagonist_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.vn_wardrobe_char_count, entry.drawnCount, entry.items.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entry.preferredChoice != null) {
                TextButton(
                    onClick = { onSelectPreferred(entry.characterKey, null) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(stringResource(R.string.vn_wardrobe_reset_auto), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        entry.items.forEach { item ->
            VnWardrobeItemRow(
                item = item,
                busy = handlingSignature == item.signature,
                actionsEnabled = handlingSignature == null,
                onDraw = { onDrawOutfit(item.toPendingOutfit()) },
                onSetPreferred = {
                    val choice = if (item.isBase) StageSettings.BASE_OUTFIT_CHOICE else item.signature
                    onSelectPreferred(item.characterKey, if (item.isPreferred) null else choice)
                },
                onPreviewImage = onPreviewImage
            )
        }
    }
}

@Composable
private fun VnWardrobeItemRow(
    item: CharacterWardrobeItem,
    busy: Boolean,
    actionsEnabled: Boolean,
    onDraw: () -> Unit,
    onSetPreferred: () -> Unit,
    onPreviewImage: (String) -> Unit
) {
    val active = item.isPreferred
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (active) 1.dp else 0.5.dp,
            color = if (active) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val imageFile = item.imagePath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::isFile)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .then(if (imageFile != null) Modifier.clickable { onPreviewImage(imageFile.absolutePath) } else Modifier),
                contentAlignment = Alignment.Center
            ) {
                if (imageFile != null) {
                    AsyncImage(
                        model = imageFile,
                        contentDescription = item.summary,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (item.isDrawn) Icons.Outlined.Checkroom else Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val title = if (item.isBase) {
                    stringResource(R.string.vn_wardrobe_base_title)
                } else {
                    stringResource(R.string.vn_wardrobe_chapter_label, item.chapterIndex + 1)
                }
                val description = when {
                    item.summary.isNotBlank() -> item.summary
                    item.isBase -> stringResource(R.string.vn_wardrobe_base_desc)
                    else -> item.outfit
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (active) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.vn_wardrobe_active_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (!item.isDrawn) {
                        Text(
                            text = stringResource(R.string.vn_wardrobe_text_only),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (item.isDrawn) {
                OutlinedButton(
                    onClick = onSetPreferred,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(
                            when {
                                active -> R.string.vn_wardrobe_reset_auto
                                item.isBase -> R.string.vn_wardrobe_use_base
                                else -> R.string.vn_wardrobe_set_preferred
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onDraw,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (busy) R.string.vn_chapter_outfit_drawing else R.string.vn_chapter_outfit_draw
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
