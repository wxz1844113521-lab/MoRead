package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.CharacterVisualAnchor
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterHubViewModel
import java.io.File

/** Selectable character option shown inside the compact gallery anchor-picker dialog. */
internal data class GalleryAnchorCandidate(
    val characterKey: String,
    val name: String,
    val currentAnchorPath: String? = null,
    val isInImageCast: Boolean = false
) {
    fun isLockedTo(imagePath: String): Boolean {
        val current = currentAnchorPath?.takeIf(String::isNotBlank) ?: return false
        return CharacterAnchorStore.normalizePath(current) == CharacterAnchorStore.normalizePath(imagePath)
    }
}

/**
 * Builds the character list for the gallery "Set as face-lock reference" picker.
 * Prefers non-narrator cards from [cards], surfaces characters tagged on [item] first,
 * and falls back gracefully to raw [galleryCastLabels] when cards haven't been created yet.
 */
internal fun buildGalleryAnchorCandidates(
    item: IllustrationEntity,
    cards: List<UnifiedCharacterCard>,
    anchors: Map<String, CharacterVisualAnchor>,
    galleryCastLabels: List<String> = emptyList()
): List<GalleryAnchorCandidate> {
    val itemCast = extractGalleryCastLabels(item).toSet()
    val result = mutableListOf<GalleryAnchorCandidate>()
    val seenKeys = mutableSetOf<String>()
    val seenNames = mutableSetOf<String>()
    cards.filterNot { it.isNarrator }.forEach { card ->
        val cleanName = card.name.trim().ifBlank { card.characterKey }
        val inCast = card.characterKey in itemCast || cleanName in itemCast
        val existingAnchor = anchors[card.characterKey]?.imagePath
        result += GalleryAnchorCandidate(
            characterKey = card.characterKey,
            name = cleanName,
            currentAnchorPath = existingAnchor,
            isInImageCast = inCast
        )
        seenKeys += card.characterKey
        seenNames += cleanName
    }
    (itemCast + galleryCastLabels).map(String::trim).filter(String::isNotEmpty).distinct().forEach { token ->
        if (token in seenKeys || token in seenNames) return@forEach
        result += GalleryAnchorCandidate(
            characterKey = token,
            name = token,
            currentAnchorPath = anchors[token]?.imagePath,
            isInImageCast = token in itemCast
        )
        seenKeys += token
        seenNames += token
    }
    return result.sortedWith(
        compareByDescending<GalleryAnchorCandidate> { it.isInImageCast }
            .thenBy { it.name.lowercase() }
    )
}

/** Returns normalized image paths currently pinned by any character in [anchors]. */
internal fun activeAnchorNormalizedPaths(anchors: Map<String, CharacterVisualAnchor>): Set<String> =
    anchors.values
        .mapNotNull { entry ->
            entry.imagePath.takeIf { File(it).isFile }?.let(CharacterAnchorStore::normalizePath)
        }
        .toSet()

/** Optional Hilt bridge so gallery actions sync immediately with the Characters tab without changing screen signatures. */
@Composable
internal fun rememberGalleryAnchorHubCards(bookId: Long): Pair<List<UnifiedCharacterCard>, (() -> Unit)?> {
    val owner = LocalViewModelStoreOwner.current
    val hasHiltOwner = !LocalInspectionMode.current &&
        owner is HasDefaultViewModelProviderFactory &&
        owner.defaultViewModelProviderFactory.javaClass.name.contains("HiltViewModelFactory")
    val hubVm: UnifiedCharacterHubViewModel? = if (hasHiltOwner) {
        hiltViewModel<UnifiedCharacterHubViewModel>()
    } else null
    LaunchedEffect(hubVm, bookId) {
        if (hubVm != null && bookId > 0L) hubVm.open(bookId)
    }
    val cards = hubVm?.state?.collectAsStateWithLifecycle()?.value?.cards.orEmpty()
    val refresh: (() -> Unit)? = hubVm?.let { vm -> { vm.refresh() } }
    return cards to refresh
}

/** Quiet paper-ink badge overlaid on gallery thumbnails that serve as an active face-lock anchor. */
@Composable
internal fun GalleryAnchorCardBadge(
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.56f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.PushPin,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(11.dp)
            )
            Text(
                text = stringResource(R.string.v141_anchor_gallery_badge),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

/** Quiet inline notice bar shown after pinning a gallery illustration as a character's visual anchor. */
@Composable
internal fun GalleryAnchorNoticeBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (isError) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().testTag("gallery-anchor-notice-banner")
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.i18n_cleanup_got_it))
            }
        }
    }
}

/** Compact character picker dialog opened from a gallery illustration's "Set as face-lock ref" action. */
@Composable
internal fun GalleryAnchorPickerDialog(
    imagePath: String,
    candidates: List<GalleryAnchorCandidate>,
    onPick: (GalleryAnchorCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    val thumbFile = remember(imagePath) { imagePath.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::isFile) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.v141_anchor_picker_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("gallery-anchor-picker-title")
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().testTag("gallery-anchor-picker-dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.size(width = 40.dp, height = 52.dp).clip(RoundedCornerShape(8.dp))
                    ) {
                        if (thumbFile != null) {
                            AsyncImage(
                                model = thumbFile,
                                contentDescription = stringResource(R.string.v141_anchor_thumb_cd),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.CenterFocusStrong,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.v141_anchor_picker_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.v141_anchor_picker_nsfw_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                if (candidates.isEmpty()) {
                    Text(
                        text = stringResource(R.string.v141_anchor_picker_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        candidates.forEach { candidate ->
                            val isCurrent = candidate.isLockedTo(imagePath)
                            val hasOther = !isCurrent && !candidate.currentAnchorPath.isNullOrBlank()
                            Surface(
                                onClick = { onPick(candidate) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = if (isCurrent) 1.dp else 0.5.dp,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("gallery-anchor-candidate-${candidate.characterKey}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = candidate.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (candidate.isInImageCast || isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isCurrent) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.v141_anchor_picker_current_image),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = stringResource(
                                                if (hasOther) R.string.v141_anchor_picker_has_other
                                                else R.string.v141_anchor_picker_unlocked
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("gallery-anchor-picker-cancel")
            ) {
                Text(stringResource(R.string.v141_anchor_picker_cancel))
            }
        }
    )
}
