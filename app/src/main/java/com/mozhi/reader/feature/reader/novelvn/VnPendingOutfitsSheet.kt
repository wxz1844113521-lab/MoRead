package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ui.components.MoReadBottomSheet

/** Orders pending outfits with the active chapter first, keeping chapter order inside each group. */
internal fun sortPendingOutfitsForChapter(
    outfits: List<NovelPendingOutfit>,
    currentChapterIndex: Int
): List<NovelPendingOutfit> = outfits.sortedWith(
    compareBy<NovelPendingOutfit> { if (it.chapterIndex == currentChapterIndex) 0 else 1 }
        .thenBy { kotlin.math.abs(it.chapterIndex - currentChapterIndex) }
        .thenBy { it.chapterIndex }
)

/** Single compact paper-ink row in the VN control panel summarizing pending outfit changes. */
@Composable
internal fun VnPendingOutfitsEntryRow(
    outfits: List<NovelPendingOutfit>,
    currentChapterIndex: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentChapterCount = remember(outfits, currentChapterIndex) {
        outfits.count { it.chapterIndex == currentChapterIndex }
    }
    val summary = if (currentChapterCount > 0) {
        stringResource(R.string.vn_outfit_entry_summary_current, currentChapterCount)
    } else {
        stringResource(R.string.vn_outfit_entry_summary_other)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("vn-pending-outfits-entry")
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
                    text = stringResource(R.string.vn_outfit_entry_title, outfits.size),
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
internal fun VnPendingOutfitsSheet(
    outfits: List<NovelPendingOutfit>,
    currentChapterIndex: Int,
    handlingSignature: String?,
    onDismiss: () -> Unit,
    onConfirmOutfit: (NovelPendingOutfit) -> Unit,
    onIgnoreOutfit: (NovelPendingOutfit) -> Unit,
    onIgnoreAllOutfits: () -> Unit
) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        VnPendingOutfitsContent(
            outfits = outfits,
            currentChapterIndex = currentChapterIndex,
            handlingSignature = handlingSignature,
            onConfirmOutfit = onConfirmOutfit,
            onIgnoreOutfit = onIgnoreOutfit,
            onIgnoreAllOutfits = onIgnoreAllOutfits,
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@Composable
internal fun VnPendingOutfitsContent(
    outfits: List<NovelPendingOutfit>,
    currentChapterIndex: Int,
    handlingSignature: String?,
    onConfirmOutfit: (NovelPendingOutfit) -> Unit,
    onIgnoreOutfit: (NovelPendingOutfit) -> Unit,
    onIgnoreAllOutfits: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ordered = remember(outfits, currentChapterIndex) {
        sortPendingOutfitsForChapter(outfits, currentChapterIndex)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 20.dp)
            .testTag("vn-pending-outfits-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(R.string.vn_outfit_sheet_title, ordered.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.vn_outfit_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (ordered.isNotEmpty()) {
            Button(
                onClick = onIgnoreAllOutfits,
                enabled = handlingSignature == null,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 11.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vn-outfit-ignore-all-button")
            ) {
                Icon(Icons.Outlined.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.vn_outfit_ignore_all),
                    fontWeight = FontWeight.SemiBold
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ordered, key = { it.signature }) { pending ->
                    VnPendingOutfitCard(
                        pending = pending,
                        isCurrentChapter = pending.chapterIndex == currentChapterIndex,
                        busy = handlingSignature == pending.signature,
                        actionsEnabled = handlingSignature == null,
                        onConfirm = { onConfirmOutfit(pending) },
                        onIgnore = { onIgnoreOutfit(pending) }
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.vn_outfit_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        }
    }
}

@Composable
private fun VnPendingOutfitCard(
    pending: NovelPendingOutfit,
    isCurrentChapter: Boolean,
    busy: Boolean,
    actionsEnabled: Boolean,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isCurrentChapter) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 0.5.dp,
            color = if (isCurrentChapter) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = pending.characterName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isCurrentChapter) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = stringResource(R.string.vn_outfit_chapter_current_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.vn_outfit_chapter_label, pending.chapterIndex + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = pending.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onConfirm,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(
                            if (busy) R.string.vn_outfit_generating else R.string.vn_outfit_generate_new
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = onIgnore,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.vn_outfit_keep_existing),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
