package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

/**
 * Compact paper-ink filter strip for the gallery: one quiet single row containing
 * an All/Starred toggle, a Chapter dropdown, a Character dropdown, and a clear trigger.
 */
@Composable
internal fun GalleryOrganizerFilterBar(
    filter: GalleryFilterState,
    chapters: List<Int>,
    casts: List<String>,
    chapterTitles: Map<Int, String>,
    favoriteCount: Int,
    onFilterChange: (GalleryFilterState) -> Unit,
    modifier: Modifier = Modifier
) {
    var chapterExpanded by remember { mutableStateOf(false) }
    var castExpanded by remember { mutableStateOf(false) }
    val outline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, outline),
        modifier = modifier.fillMaxWidth().testTag("gallery-organizer-filter-bar")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AlbumToggleSegment(
                label = stringResource(R.string.v140_gallery_filter_all),
                selected = filter.album == GalleryAlbumFilter.ALL,
                tag = "gallery-filter-all",
                onClick = { onFilterChange(filter.copy(album = GalleryAlbumFilter.ALL)) }
            )
            AlbumToggleSegment(
                label = if (favoriteCount > 0) {
                    stringResource(R.string.v140_gallery_filter_favorites_count, favoriteCount)
                } else {
                    stringResource(R.string.v140_gallery_filter_favorites)
                },
                selected = filter.album == GalleryAlbumFilter.FAVORITES,
                tag = "gallery-filter-favorite",
                onClick = { onFilterChange(filter.copy(album = GalleryAlbumFilter.FAVORITES)) }
            )
            Spacer(Modifier.weight(1f))
            Box {
                val chapterLabel = filter.chapterIndex?.let { index ->
                    chapterTitleLabel(chapterTitles[index])
                        ?: stringResource(R.string.i18n_cleanup_chapter_option, index + 1)
                } ?: stringResource(R.string.v140_gallery_filter_chapter)
                CompactFilterDropdownTrigger(
                    label = chapterLabel,
                    active = filter.chapterIndex != null,
                    tag = "gallery-filter-chapter-menu",
                    onClick = { chapterExpanded = true }
                )
                DropdownMenu(
                    expanded = chapterExpanded,
                    onDismissRequest = { chapterExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.v140_gallery_filter_all_chapters)) },
                        onClick = {
                            onFilterChange(filter.copy(chapterIndex = null))
                            chapterExpanded = false
                        },
                        modifier = Modifier.testTag("gallery-filter-chapter-all")
                    )
                    chapters.forEach { chapter ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    chapterTitleLabel(chapterTitles[chapter])
                                        ?: stringResource(R.string.i18n_cleanup_chapter_number, chapter + 1)
                                )
                            },
                            onClick = {
                                onFilterChange(filter.copy(chapterIndex = chapter))
                                chapterExpanded = false
                            },
                            modifier = Modifier.testTag("gallery-filter-chapter-$chapter")
                        )
                    }
                }
            }
            if (casts.isNotEmpty()) {
                Box {
                    CompactFilterDropdownTrigger(
                        label = filter.castKey ?: stringResource(R.string.v140_gallery_filter_character),
                        active = filter.castKey != null,
                        tag = "gallery-cast-menu",
                        onClick = { castExpanded = true }
                    )
                    DropdownMenu(
                        expanded = castExpanded,
                        onDismissRequest = { castExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.v140_gallery_filter_all_characters)) },
                            onClick = {
                                onFilterChange(filter.copy(castKey = null))
                                castExpanded = false
                            },
                            modifier = Modifier.testTag("gallery-cast-all")
                        )
                        casts.forEach { cast ->
                            DropdownMenuItem(
                                text = { Text(cast) },
                                onClick = {
                                    onFilterChange(filter.copy(castKey = cast))
                                    castExpanded = false
                                },
                                modifier = Modifier.testTag("gallery-cast-$cast")
                            )
                        }
                    }
                }
            }
            if (filter.hasActiveFilter) {
                IconButton(
                    onClick = { onFilterChange(GalleryFilterState()) },
                    modifier = Modifier.size(28.dp).testTag("gallery-filter-reset")
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.v140_gallery_filter_reset_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumToggleSegment(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)) else null,
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = Modifier.testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun CompactFilterDropdownTrigger(
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Icon(
            Icons.Outlined.KeyboardArrowDown,
            contentDescription = null,
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

/** Quiet paper-ink strip shown only when superseded, unstarred history images can be cleaned safely. */
@Composable
internal fun GalleryStaleCleanupBanner(
    summary: StaleGallerySummary,
    onRequestClean: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (summary.isEmpty) return
    val sizeLabel = remember(summary.estimatedBytes) { formatGalleryStorageSize(summary.estimatedBytes) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth().testTag("gallery-stale-cleanup-banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.DeleteSweep,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = stringResource(R.string.v140_gallery_stale_summary, summary.count, sizeLabel),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        R.string.v140_gallery_stale_protected,
                        summary.protectedActiveCount,
                        summary.protectedFavoriteCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onRequestClean,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("gallery-stale-clean-button")
            ) {
                Text(
                    text = stringResource(R.string.v140_gallery_stale_clean_short),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
internal fun GalleryStaleCleanupDialog(
    summary: StaleGallerySummary,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val sizeLabel = remember(summary.estimatedBytes) { formatGalleryStorageSize(summary.estimatedBytes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.v140_gallery_stale_dialog_title),
                modifier = Modifier.testTag("gallery-stale-dialog-title")
            )
        },
        text = {
            Text(
                text = stringResource(
                    R.string.v140_gallery_stale_dialog_body,
                    summary.count,
                    sizeLabel,
                    summary.protectedActiveCount,
                    summary.protectedFavoriteCount
                ),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("gallery-stale-dialog-confirm")
            ) {
                Text(
                    text = stringResource(R.string.v140_gallery_stale_dialog_confirm),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("gallery-stale-dialog-cancel")
            ) {
                Text(stringResource(R.string.v140_gallery_stale_dialog_cancel))
            }
        }
    )
}

@Composable
internal fun GalleryOrganizerFilteredEmpty(
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Outlined.StarBorder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = stringResource(R.string.v140_gallery_filtered_empty_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.v140_gallery_filtered_empty_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            OutlinedButton(
                onClick = onReset,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.padding(top = 4.dp).testTag("gallery-filtered-empty-reset")
            ) {
                Text(stringResource(R.string.v140_gallery_filter_reset_action))
            }
        }
    }
}
