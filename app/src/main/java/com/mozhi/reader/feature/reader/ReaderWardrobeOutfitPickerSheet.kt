package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import com.mozhi.reader.ai.media.UnifiedOutfitReader
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.io.File

/**
 * Compact paper-ink bottom sheet for one-tap outfit swapping from the book's character wardrobe.
 * Strictly locks the original illustration's art style preset and permanent face/reference traits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderWardrobeOutfitPickerSheet(
    entries: List<CharacterWardrobeEntry>,
    matchedCharacterKeys: Set<String> = emptySet(),
    palette: ReaderPalette,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onAiFreeSwap: () -> Unit,
    onSelectOutfit: (CharacterWardrobeItem) -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        ReaderWardrobeOutfitPickerContent(
            entries = entries,
            matchedCharacterKeys = matchedCharacterKeys,
            palette = palette,
            busy = busy,
            onDismiss = onDismiss,
            onAiFreeSwap = onAiFreeSwap,
            onSelectOutfit = onSelectOutfit,
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@Composable
internal fun ReaderWardrobeOutfitPickerContent(
    entries: List<CharacterWardrobeEntry>,
    matchedCharacterKeys: Set<String> = emptySet(),
    palette: ReaderPalette,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onAiFreeSwap: () -> Unit,
    onSelectOutfit: (CharacterWardrobeItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp)
            .testTag("reader-wardrobe-outfit-picker"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.wardrobe_picker_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.wardrobe_picker_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("reader-wardrobe-picker-close")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.wardrobe_picker_close),
                    tint = palette.onBackground
                )
            }
        }

        if (busy) {
            Text(
                text = stringResource(R.string.wardrobe_picker_busy),
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
                modifier = Modifier.testTag("reader-wardrobe-picker-busy")
            )
        }

        AiFreeSwapCard(
            palette = palette,
            enabled = !busy,
            onClick = onAiFreeSwap
        )

        if (entries.isEmpty()) {
            Text(
                text = stringResource(R.string.v146_wardrobe_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .testTag("reader-wardrobe-empty-hint")
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(entries, key = { it.characterKey }) { entry ->
                    WardrobePickerCharacterSection(
                        entry = entry,
                        matched = entry.characterKey in matchedCharacterKeys,
                        palette = palette,
                        enabled = !busy,
                        onSelectOutfit = onSelectOutfit
                    )
                }
            }
        }
    }
}

@Composable
private fun AiFreeSwapCard(
    palette: ReaderPalette,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = palette.accentContainer.copy(alpha = if (palette.isDark) 0.72f else 0.85f),
        border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.35f)),
        contentColor = palette.onBackground,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader-wardrobe-ai-free-swap")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = stringResource(R.string.wardrobe_picker_ai_free_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.wardrobe_picker_ai_free_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun WardrobePickerCharacterSection(
    entry: CharacterWardrobeEntry,
    matched: Boolean,
    palette: ReaderPalette,
    enabled: Boolean,
    onSelectOutfit: (CharacterWardrobeItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = entry.characterName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (matched) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.accent.copy(alpha = if (palette.isDark) 0.2f else 0.12f)
                ) {
                    Text(
                        text = stringResource(R.string.wardrobe_picker_matched_tag),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        entry.items.forEach { item ->
            WardrobePickerOutfitRow(
                item = item,
                palette = palette,
                enabled = enabled,
                onClick = { onSelectOutfit(item) }
            )
        }
    }
}

@Composable
private fun WardrobePickerOutfitRow(
    item: CharacterWardrobeItem,
    palette: ReaderPalette,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val active = item.isPreferred
    val isStudio = item.characterKey == UnifiedOutfitReader.STUDIO_CHARACTER_KEY
    val imageFile = item.imagePath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::isFile)
    val title = when {
        isStudio -> item.title.ifBlank { item.summary.ifBlank { item.outfit } }
        item.isBase -> stringResource(R.string.wardrobe_picker_base_label)
        else -> stringResource(R.string.wardrobe_picker_chapter_source, item.chapterIndex + 1)
    }
    val description = when {
        isStudio -> item.summary.takeIf { it.isNotBlank() && it != title } ?: item.outfit
        item.summary.isNotBlank() -> item.summary
        item.isBase && item.outfit.isBlank() -> stringResource(R.string.wardrobe_picker_base_desc)
        else -> item.outfit
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (active) {
            palette.accentContainer.copy(alpha = if (palette.isDark) 0.45f else 0.55f)
        } else {
            palette.onBackground.copy(alpha = if (palette.isDark) 0.055f else 0.035f)
        },
        border = BorderStroke(
            width = if (active) 1.dp else 0.5.dp,
            color = if (active) palette.accent.copy(alpha = 0.55f) else palette.glassBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader-wardrobe-item-${item.characterKey}-${item.signature}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.onBackground.copy(alpha = 0.07f)),
                contentAlignment = Alignment.Center
            ) {
                if (imageFile != null) {
                    AsyncImage(
                        model = imageFile,
                        contentDescription = description,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (isStudio || item.isDrawn) Icons.Outlined.Checkroom else Icons.Outlined.Description,
                        contentDescription = null,
                        tint = if (isStudio || item.isDrawn) palette.accent.copy(alpha = 0.85f) else palette.muted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (active) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = stringResource(R.string.wardrobe_picker_current_tag),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1
                            )
                        }
                    } else if (isStudio) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.12f)
                        ) {
                            Text(
                                text = stringResource(R.string.v146_wardrobe_studio_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    } else if (!item.isDrawn) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = palette.onBackground.copy(alpha = 0.08f)
                        ) {
                            Text(
                                text = stringResource(R.string.wardrobe_picker_undrawn_tag),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.muted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
