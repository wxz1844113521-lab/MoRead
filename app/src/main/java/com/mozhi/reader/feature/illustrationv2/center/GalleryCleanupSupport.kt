package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File
import java.util.Locale

private val CAST_TOKEN_REGEX = Regex("\"([^\"]+)\"")

internal enum class GalleryAlbumFilter { ALL, FAVORITES }

internal data class GalleryFilterState(
    val album: GalleryAlbumFilter = GalleryAlbumFilter.ALL,
    val chapterIndex: Int? = null,
    val castKey: String? = null
) {
    val hasActiveFilter: Boolean
        get() = album != GalleryAlbumFilter.ALL || chapterIndex != null || castKey != null
}

internal data class StaleGallerySummary(
    val candidates: List<IllustrationEntity> = emptyList(),
    val estimatedBytes: Long = 0L,
    val protectedActiveCount: Int = 0,
    val protectedFavoriteCount: Int = 0
) {
    val count: Int get() = candidates.size
    val isEmpty: Boolean get() = candidates.isEmpty()
}

private data class GallerySlotKey(
    val chapterIndex: Int,
    val charOffset: Int?,
    val anchorKey: String
)

internal fun extractGalleryCastLabels(item: IllustrationEntity): List<String> =
    CAST_TOKEN_REGEX.findAll(item.castKeys)
        .map { it.groupValues[1].trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

internal fun collectGalleryChapters(items: List<IllustrationEntity>): List<Int> =
    items.mapNotNull { it.chapterIndex }.distinct().sorted()

internal fun collectGalleryCasts(items: List<IllustrationEntity>, limit: Int = 16): List<String> =
    items.flatMap(::extractGalleryCastLabels).distinct().take(limit)

internal fun effectiveGalleryFavorite(
    item: IllustrationEntity,
    favoriteOverrides: Map<Long, Boolean>
): Boolean = favoriteOverrides[item.id] ?: item.favorite

internal fun applyFavoriteOverrides(
    items: List<IllustrationEntity>,
    favoriteOverrides: Map<Long, Boolean>
): List<IllustrationEntity> = if (favoriteOverrides.isEmpty()) items else {
    items.map { item ->
        val override = favoriteOverrides[item.id]
        if (override != null && override != item.favorite) item.copy(favorite = override) else item
    }
}

internal fun countGalleryFavorites(
    items: List<IllustrationEntity>,
    favoriteOverrides: Map<Long, Boolean>
): Int = items.count { effectiveGalleryFavorite(it, favoriteOverrides) }

internal fun filterGalleryItems(
    items: List<IllustrationEntity>,
    filter: GalleryFilterState,
    favoriteOverrides: Map<Long, Boolean> = emptyMap()
): List<IllustrationEntity> = items.filter { item ->
    val albumMatch = filter.album == GalleryAlbumFilter.ALL ||
        effectiveGalleryFavorite(item, favoriteOverrides)
    val chapterMatch = filter.chapterIndex == null || item.chapterIndex == filter.chapterIndex
    val castMatch = filter.castKey == null || filter.castKey in extractGalleryCastLabels(item)
    albumMatch && chapterMatch && castMatch
}

private fun slotKeyFor(item: IllustrationEntity): GallerySlotKey? {
    val chapter = item.chapterIndex ?: return null
    val anchor = item.textAnchorJson.trim()
    val offset = item.charOffset
    // Book-level or unanchored images never share a replaceable slot, preventing accidental deletion.
    if (offset == null && anchor.isEmpty()) return null
    return GallerySlotKey(chapterIndex = chapter, charOffset = offset, anchorKey = anchor)
}

/**
 * Identifies superseded draft/history images within the same paragraph slot while strictly
 * protecting:
 * 1) the latest active version in every slot (highest `createdAt`, tie-broken by highest `id`),
 * 2) every starred favorite image (whether starred in Room or in [GalleryFavoritesStore]),
 * 3) every unanchored book-level illustration.
 */
internal fun analyzeStaleGalleryImages(
    items: List<IllustrationEntity>,
    favoriteOverrides: Map<Long, Boolean> = emptyMap(),
    fileSizeProvider: (String) -> Long = ::defaultGalleryAssetBytes
): StaleGallerySummary {
    if (items.isEmpty()) return StaleGallerySummary()
    val slotted = linkedMapOf<GallerySlotKey, MutableList<IllustrationEntity>>()
    var unanchoredFavorites = 0
    items.forEach { item ->
        val slot = slotKeyFor(item)
        if (slot == null) {
            if (effectiveGalleryFavorite(item, favoriteOverrides)) unanchoredFavorites++
        } else {
            slotted.getOrPut(slot) { mutableListOf() }.add(item)
        }
    }
    val candidates = mutableListOf<IllustrationEntity>()
    var protectedActive = 0
    var protectedFavorites = unanchoredFavorites
    slotted.values.forEach { group ->
        val ordered = group.sortedWith(compareByDescending<IllustrationEntity> { it.createdAt }.thenByDescending { it.id })
        val active = ordered.first()
        protectedActive++
        if (effectiveGalleryFavorite(active, favoriteOverrides)) {
            protectedFavorites++
        }
        ordered.drop(1).forEach { older ->
            if (effectiveGalleryFavorite(older, favoriteOverrides)) {
                protectedFavorites++
            } else {
                candidates.add(older)
            }
        }
    }
    val estimatedBytes = candidates.sumOf { item -> fileSizeProvider(item.imagePath).coerceAtLeast(0L) }
    return StaleGallerySummary(
        candidates = candidates,
        estimatedBytes = estimatedBytes,
        protectedActiveCount = protectedActive,
        protectedFavoriteCount = protectedFavorites
    )
}

internal fun defaultGalleryAssetBytes(imagePath: String): Long {
    if (imagePath.isBlank()) return 0L
    val main = File(imagePath).takeIf { it.isFile }?.length() ?: 0L
    val sidecar = File("$imagePath.recipe.json").takeIf { it.isFile }?.length() ?: 0L
    return main + sidecar
}

internal fun formatGalleryStorageSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 ->
        String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 ->
        String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024L ->
        String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "${bytes.coerceAtLeast(0L)} B"
}
