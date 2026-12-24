package com.mozhi.reader.feature.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.reader.engine.ReaderPageImage

internal data class ReaderIllustrationViewerVersion(
    val id: String,
    val path: String
)

internal data class ReaderIllustrationViewerImage(
    val id: String,
    val versions: List<ReaderIllustrationViewerVersion>
)

internal data class ReaderIllustrationViewerState(
    val images: List<ReaderIllustrationViewerImage>,
    val initialImageId: String,
    val initialVersionId: String? = null
)

internal data class ReaderIllustrationViewerSlot(
    val imageId: String,
    val versionId: String,
    val versionIndex: Int,
    val versionCount: Int
)

internal data class ReaderIllustrationViewerPlan(
    val paths: List<String>,
    val initialIndex: Int,
    val slots: List<ReaderIllustrationViewerSlot> = emptyList()
)

internal fun resolveReaderIllustrationViewer(state: ReaderIllustrationViewerState): ReaderIllustrationViewerPlan {
    val flattened = state.images.flatMap { image ->
        val versions = image.versions.filter { it.path.isNotBlank() }
        versions.mapIndexed { versionIndex, version ->
            Triple(image.id, version, ReaderIllustrationViewerSlot(
                image.id, version.id, versionIndex, versions.size
            ))
        }
    }
    if (flattened.isEmpty()) return ReaderIllustrationViewerPlan(emptyList(), 0)

    val selectedIndex = flattened.indexOfFirst { (imageId, version, _) ->
        imageId == state.initialImageId && version.id == state.initialVersionId
    }.takeIf { it >= 0 }
        ?: flattened.indexOfFirst { (imageId, _, _) -> imageId == state.initialImageId }.takeIf { it >= 0 }
        ?: 0
    return ReaderIllustrationViewerPlan(
        flattened.map { it.second.path },
        selectedIndex,
        flattened.map { it.third }
    )
}

internal fun isViewerSlotRedrawing(slot: ReaderIllustrationViewerSlot?, redrawingIds: Set<String>): Boolean {
    if (slot == null || redrawingIds.isEmpty()) return false
    return slot.versionId in redrawingIds || slot.imageId in redrawingIds
}

internal suspend fun resolveViewerTargetArt(
    visibleIllustrations: List<IllustrationEntity>,
    imageId: String,
    versionId: String,
    path: String,
    fallbackChapterIndex: Int,
    loadVersions: suspend (IllustrationEntity) -> List<IllustrationEntity>
): Pair<ReaderPageImage, IllustrationEntity?> {
    val targetVersionId = versionId.toLongOrNull()
    val targetImageId = imageId.toLongOrNull()

    var art = visibleIllustrations.firstOrNull { targetVersionId != null && it.id == targetVersionId }
        ?: visibleIllustrations.firstOrNull { targetImageId != null && it.id == targetImageId }

    val groupArt = visibleIllustrations.firstOrNull { targetImageId != null && it.id == targetImageId }
    if (targetVersionId != null && art?.id != targetVersionId && groupArt != null) {
        val versions = runCatching { loadVersions(groupArt) }.getOrDefault(emptyList())
        versions.firstOrNull { it.id == targetVersionId }?.let { art = it }
    }

    if (art == null && path.isNotBlank()) {
        art = visibleIllustrations.firstOrNull { it.imagePath == path }
        if (art == null) {
            for (item in visibleIllustrations.filter { it.chapterIndex == fallbackChapterIndex }) {
                val versions = runCatching { loadVersions(item) }.getOrDefault(emptyList())
                val matched = versions.firstOrNull {
                    (targetVersionId != null && it.id == targetVersionId) || it.imagePath == path
                }
                if (matched != null) {
                    art = matched
                    break
                }
            }
        }
    }

    val finalArt = art
    val pageImage = ReaderPageImage(
        imagePath = finalArt?.imagePath ?: path,
        chapterIndex = finalArt?.chapterIndex ?: fallbackChapterIndex,
        charOffset = finalArt?.charOffset ?: 0,
        altText = finalArt?.sourceText.orEmpty(),
        illustrationId = finalArt?.id ?: targetVersionId ?: targetImageId,
        sourceOffset = finalArt?.charOffset
    )
    return pageImage to finalArt
}

internal fun resolveRefreshedViewerSelection(
    newImages: List<ReaderIllustrationViewerImage>,
    activeImageId: String,
    activeVersionId: String?,
    previousImages: List<ReaderIllustrationViewerImage>
): Pair<String, String>? {
    if (newImages.isEmpty()) return null
    val sameGroup = newImages.firstOrNull { it.id == activeImageId }
    if (sameGroup != null) {
        val keepVersion = sameGroup.versions.firstOrNull { it.id == activeVersionId }?.id
            ?: sameGroup.versions.lastOrNull()?.id
            ?: sameGroup.id
        return sameGroup.id to keepVersion
    }
    if (activeVersionId != null) {
        val containingVersion = newImages.firstOrNull { img -> img.versions.any { it.id == activeVersionId } }
        if (containingVersion != null) {
            val prevCount = previousImages.firstOrNull { it.id == activeImageId }?.versions?.size ?: 0
            val targetVersion = if (containingVersion.versions.size > prevCount) {
                containingVersion.id
            } else {
                activeVersionId
            }
            return containingVersion.id to targetVersion
        }
    }
    val oldIds = previousImages.mapTo(mutableSetOf()) { it.id }
    val replacement = newImages.firstOrNull { it.id !in oldIds }
    if (replacement != null) {
        return replacement.id to (replacement.versions.lastOrNull()?.id ?: replacement.id)
    }
    val fallback = newImages.first()
    return fallback.id to (fallback.versions.lastOrNull()?.id ?: fallback.id)
}

@Composable
internal fun ViewerRedrawBadge(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.56f),
        modifier = modifier.testTag("reader-viewer-redraw-badge")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = stringResource(R.string.reader_art_inline_redrawing),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
internal fun ViewerMiniStep(symbol: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Text(
        symbol,
        color = Color.White.copy(alpha = if (enabled) 0.95f else 0.35f),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .testTag(tag)
    )
}

@Composable
internal fun ViewerPillAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = Color.White.copy(alpha = if (enabled) 0.95f else 0.4f)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
    }
}

/** Compact top-right compare pill shown only when the current shot has >= 2 versions. */
@Composable
internal fun ViewerCompareEntryButton(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.5f),
        modifier = modifier.testTag("reader-viewer-compare-btn")
    ) {
        Text(
            text = stringResource(R.string.sw_compare_entry, count),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

/** Ephemeral bottom capsule shown for 4 seconds after an in-place redraw finishes. */
@Composable
internal fun ViewerNewReadyComparePill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = Color(0xFF1C1C1E).copy(alpha = 0.86f),
        modifier = modifier.testTag("reader-viewer-new-ready-pill")
    ) {
        Text(
            text = stringResource(R.string.sw_compare_new_ready_pill),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
