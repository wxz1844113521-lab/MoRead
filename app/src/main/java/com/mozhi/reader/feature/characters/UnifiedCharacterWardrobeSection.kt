package com.mozhi.reader.feature.characters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import java.io.File

internal data class ResolvedWardrobeBinding(
    val entry: CharacterWardrobeEntry?,
    val handlingSignature: String?,
    val onSelectOutfit: ((characterKey: String, signature: String?) -> Unit)?,
    val onDrawOutfit: ((NovelPendingOutfit) -> Unit)?
)

/**
 * Resolves live wardrobe state & actions for [UnifiedCharacterDetailSheet].
 * When callers don't pass explicit callbacks, automatically binds to the enclosing Hilt
 * [UnifiedCharacterHubViewModel] without requiring changes in unrelated feature modules.
 */
@Composable
internal fun rememberLiveWardrobeBinding(
    card: UnifiedCharacterCard?,
    wardrobeEntry: CharacterWardrobeEntry?,
    wardrobeHandlingSignature: String?,
    onSelectWardrobeOutfit: ((characterKey: String, signature: String?) -> Unit)?,
    onDrawWardrobeOutfit: ((NovelPendingOutfit) -> Unit)?
): ResolvedWardrobeBinding {
    val autoBind = remember(card?.characterKey, card?.isNarrator, wardrobeEntry, onSelectWardrobeOutfit, onDrawWardrobeOutfit) {
        wardrobeEntry == null && onSelectWardrobeOutfit == null && onDrawWardrobeOutfit == null &&
            card != null && !card.isNarrator
    }
    val owner = LocalViewModelStoreOwner.current
    val hasHiltOwner = !LocalInspectionMode.current &&
        owner is HasDefaultViewModelProviderFactory &&
        owner.defaultViewModelProviderFactory.javaClass.name.contains("HiltViewModelFactory")
    val hubVm: UnifiedCharacterHubViewModel? = if (autoBind && hasHiltOwner) {
        hiltViewModel<UnifiedCharacterHubViewModel>()
    } else null
    val hubState = hubVm?.state?.collectAsStateWithLifecycle()?.value
    val liveEntry = when {
        wardrobeEntry != null -> wardrobeEntry
        card != null && hubState != null -> matchWardrobeEntryForCard(card, hubState.wardrobeEntries) ?: card.wardrobeEntry
        else -> card?.wardrobeEntry
    }
    val liveHandling = wardrobeHandlingSignature ?: hubState?.wardrobeHandlingSignature
    val liveSelect = onSelectWardrobeOutfit ?: hubVm?.let { vm ->
        { key: String, sig: String? -> vm.selectWardrobeOutfit(key, sig) }
    }
    val liveDraw = onDrawWardrobeOutfit ?: hubVm?.let { vm ->
        { pending: NovelPendingOutfit -> vm.drawWardrobeOutfit(pending) }
    }
    return ResolvedWardrobeBinding(liveEntry, liveHandling, liveSelect, liveDraw)
}

/**
 * Compact paper-ink wardrobe section embedded in the unified character detail sheet.
 * Displays drawn outfit sprites with one-tap wearing switch, quietly tucks text-only undrawn
 * outfits beneath with a lightweight Draw button, and notes intimate-chapter auto-skip behavior.
 */
@Composable
fun UnifiedCharacterWardrobeSection(
    entry: CharacterWardrobeEntry?,
    handlingSignature: String? = null,
    busy: Boolean = false,
    onSelectOutfit: ((characterKey: String, signature: String?) -> Unit)? = null,
    onDrawOutfit: ((NovelPendingOutfit) -> Unit)? = null,
    onPreviewImage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val drawnItems = remember(entry?.items) { entry?.items.orEmpty().filter { it.isDrawn } }
    val undrawnItems = remember(entry?.items) { entry?.items.orEmpty().filterNot { it.isDrawn } }

    PaperInkCard(
        title = stringResource(R.string.wc_section_title),
        trailing = if (entry != null && entry.items.isNotEmpty()) {
            {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.wc_section_count, entry.drawnCount, entry.items.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (entry.preferredChoice != null && onSelectOutfit != null) {
                        TextButton(
                            onClick = { onSelectOutfit(entry.characterKey, null) },
                            enabled = !busy && handlingSignature == null,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp).testTag("unified-wardrobe-reset-auto")
                        ) {
                            Text(stringResource(R.string.wc_reset_auto), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        } else null
    ) {
        Column(
            modifier = modifier.fillMaxWidth().testTag("unified-wardrobe-section"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (entry == null || entry.items.isEmpty()) {
                Text(
                    text = stringResource(R.string.wc_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                drawnItems.forEach { item ->
                    WardrobeDrawnOutfitRow(
                        item = item,
                        enabled = !busy && handlingSignature == null,
                        onSelect = onSelectOutfit?.let { callback ->
                            { callback(entry.characterKey, item.signature) }
                        },
                        onPreviewImage = onPreviewImage
                    )
                }

                if (undrawnItems.isNotEmpty()) {
                    if (drawnItems.isNotEmpty()) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.wc_undrawn_header, undrawnItems.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    undrawnItems.forEach { item ->
                        WardrobeUndrawnOutfitRow(
                            item = item,
                            busy = handlingSignature == item.signature,
                            enabled = !busy && handlingSignature == null,
                            onDraw = onDrawOutfit?.let { callback -> { callback(item.toPendingOutfit()) } }
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.wc_intimate_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp).testTag("unified-wardrobe-intimate-hint")
            )
        }
    }
}

@Composable
private fun WardrobeDrawnOutfitRow(
    item: CharacterWardrobeItem,
    enabled: Boolean,
    onSelect: (() -> Unit)?,
    onPreviewImage: (String) -> Unit
) {
    val file = remember(item.imagePath) { item.imagePath?.takeIf(String::isNotBlank)?.let(::File) }
    val hasValidFile = file != null && file.isFile
    val title = if (item.isBase) {
        stringResource(R.string.wc_base_title)
    } else {
        item.summary.ifBlank { item.outfit }
    }
    val subtitle = if (item.isBase) {
        stringResource(R.string.wc_base_desc)
    } else {
        stringResource(R.string.wc_chapter_label, item.chapterIndex + 1)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (item.isPreferred) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (item.isPreferred) 1.dp else 0.5.dp,
            color = if (item.isPreferred) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
            }
        ),
        modifier = Modifier.fillMaxWidth().testTag("unified-wardrobe-item-${item.signature}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier
                    .size(width = 38.dp, height = 50.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable(enabled = hasValidFile) { file?.absolutePath?.let(onPreviewImage) }
            ) {
                if (hasValidFile && file != null) {
                    AsyncImage(
                        model = file,
                        contentDescription = stringResource(R.string.wc_thumb_preview_desc),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Checkroom,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (item.isPreferred) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = stringResource(R.string.wc_active_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            } else if (onSelect != null) {
                OutlinedButton(
                    onClick = onSelect,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp).testTag("unified-wardrobe-wear-${item.signature}")
                ) {
                    Text(
                        text = stringResource(if (item.isBase) R.string.wc_use_base else R.string.wc_wear_action),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun WardrobeUndrawnOutfitRow(
    item: CharacterWardrobeItem,
    busy: Boolean,
    enabled: Boolean,
    onDraw: (() -> Unit)?
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)),
        modifier = Modifier.fillMaxWidth().testTag("unified-wardrobe-undrawn-${item.signature}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier.size(width = 34.dp, height = 34.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.summary.ifBlank { item.outfit },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.wc_chapter_label, item.chapterIndex + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
                    maxLines = 1
                )
            }
            if (onDraw != null) {
                FilledTonalButton(
                    onClick = onDraw,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp).testTag("unified-wardrobe-draw-${item.signature}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = stringResource(if (busy) R.string.wc_drawing_action else R.string.wc_draw_action),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
