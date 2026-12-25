package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryOrganizerAndCleanupTest {

    private fun illustration(
        id: Long,
        bookId: Long = 7L,
        chapterIndex: Int? = 0,
        charOffset: Int? = 120,
        anchor: String = "{\"p\":3}",
        castKeys: String = "[]",
        favorite: Boolean = false,
        createdAt: Long = id * 1_000L,
        imagePath: String = "/tmp/img_$id.png"
    ) = IllustrationEntity(
        id = id,
        bookId = bookId,
        chapterIndex = chapterIndex,
        charOffset = charOffset,
        textAnchorJson = anchor,
        castKeys = castKeys,
        prompt = "test prompt $id",
        imagePath = imagePath,
        favorite = favorite,
        createdAt = createdAt
    )

    @Test
    fun filtersByFavoritesChapterAndCharacterWithJsonOverrides() {
        val items = listOf(
            illustration(1, chapterIndex = 0, castKeys = "[\"Lin Wan\",\"Gu Shen\"]", favorite = false),
            illustration(2, chapterIndex = 0, castKeys = "[\"Lin Wan\"]", favorite = true),
            illustration(3, chapterIndex = 1, castKeys = "[\"Gu Shen\"]", favorite = false),
            illustration(4, chapterIndex = 1, castKeys = "[\"Lin Wan\",\"Gu Shen\"]", favorite = true)
        )
        // Override: star item 1, unstar item 2.
        val overrides = mapOf(1L to true, 2L to false)

        val starred = filterGalleryItems(
            items,
            GalleryFilterState(album = GalleryAlbumFilter.FAVORITES),
            overrides
        )
        assertEquals(listOf(1L, 4L), starred.map { it.id })

        val ch1Gu = filterGalleryItems(
            items,
            GalleryFilterState(chapterIndex = 1, castKey = "Gu Shen"),
            overrides
        )
        assertEquals(listOf(3L, 4L), ch1Gu.map { it.id })

        val ch0StarredLin = filterGalleryItems(
            items,
            GalleryFilterState(album = GalleryAlbumFilter.FAVORITES, chapterIndex = 0, castKey = "Lin Wan"),
            overrides
        )
        assertEquals(listOf(1L), ch0StarredLin.map { it.id })

        assertEquals(listOf(0, 1), collectGalleryChapters(items))
        assertEquals(listOf("Lin Wan", "Gu Shen"), collectGalleryCasts(items))
        assertEquals(2, countGalleryFavorites(items, overrides))
    }

    @Test
    fun favoritesStorePersistsAcrossInstancesAndRecoversFromCorruption() {
        val dir = Files.createTempDirectory("gallery-fav-test").toFile()
        try {
            val file = File(dir, "favorites-v1.json")
            val store1 = GalleryFavoritesStore.forFile(file)
            val roomStarred = illustration(10, favorite = true)
            val roomNormal = illustration(11, favorite = false)

            store1.setFavorite(bookId = 7L, illustrationId = 11L, favorite = true)
            store1.setFavorite(bookId = 7L, illustrationId = 10L, favorite = false)

            val reloaded = GalleryFavoritesStore.forFile(file)
            assertTrue(reloaded.isFavorite(7L, roomNormal))
            assertFalse(reloaded.isFavorite(7L, roomStarred))

            reloaded.setFavorites(7L, listOf(12L, 13L), true)
            assertEquals(true, reloaded.favoritesForBook(7L)[12L])
            assertEquals(true, reloaded.favoritesForBook(7L)[13L])

            // Removing deleted IDs keeps unrelated entries intact (and rotates the backup to include 13L).
            val afterRemove = reloaded.removeIds(7L, listOf(11L, 12L))
            assertFalse(11L in afterRemove)
            assertFalse(12L in afterRemove)
            assertEquals(true, afterRemove[13L])

            // Simulate corruption in primary file; backup file should recover the prior valid snapshot cleanly.
            file.writeText("{not-valid-json", Charsets.UTF_8)
            val recovered = GalleryFavoritesStore.forFile(file).favoritesForBook(7L)
            assertEquals(true, recovered[11L])
            assertEquals(false, recovered[10L])
            assertEquals(true, recovered[13L])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun staleCleanupProtectsActiveVersionFavoritesAndUnanchoredAssets() {
        val items = listOf(
            // Slot A (chapter 0, offset 100): 1 (old unstarred), 2 (old Room-starred), 3 (old JSON-starred), 4 (newest active)
            illustration(1, chapterIndex = 0, charOffset = 100, favorite = false, createdAt = 1000L),
            illustration(2, chapterIndex = 0, charOffset = 100, favorite = true, createdAt = 2000L),
            illustration(3, chapterIndex = 0, charOffset = 100, favorite = false, createdAt = 3000L),
            illustration(4, chapterIndex = 0, charOffset = 100, favorite = false, createdAt = 4000L),
            // Slot B (chapter 1, offset 200): tie on createdAt -> higher id (11) stays active; 10 is stale.
            illustration(10, chapterIndex = 1, charOffset = 200, favorite = false, createdAt = 5000L),
            illustration(11, chapterIndex = 1, charOffset = 200, favorite = false, createdAt = 5000L),
            // Slot C (chapter 1, offset 300): single version -> active, never stale.
            illustration(20, chapterIndex = 1, charOffset = 300, favorite = false, createdAt = 6000L),
            // Unanchored book-level assets -> never treated as stale.
            illustration(30, chapterIndex = null, charOffset = null, anchor = "", favorite = false, createdAt = 100L),
            illustration(31, chapterIndex = 2, charOffset = null, anchor = "", favorite = true, createdAt = 200L)
        )
        val overrides = mapOf(3L to true)
        val sizes = mapOf(
            "/tmp/img_1.png" to 1_500_000L,
            "/tmp/img_10.png" to 500_000L
        )
        val summary = analyzeStaleGalleryImages(items, overrides) { path -> sizes[path] ?: 0L }

        assertEquals(listOf(1L, 10L), summary.candidates.map { it.id }.sorted())
        assertEquals(2_000_000L, summary.estimatedBytes)
        assertEquals(3, summary.protectedActiveCount)
        assertEquals(3, summary.protectedFavoriteCount)
        assertFalse(summary.candidates.any { it.id in setOf(2L, 3L, 4L, 11L, 20L, 30L, 31L) })
    }

    @Test
    fun staleCleanupAllowsDeletingOldVersionAfterUserExplicitlyUnstarsIt() {
        val old = illustration(1, chapterIndex = 0, charOffset = 50, favorite = true, createdAt = 100L)
        val latest = illustration(2, chapterIndex = 0, charOffset = 50, favorite = false, createdAt = 200L)

        // Still starred in Room -> protected.
        assertTrue(analyzeStaleGalleryImages(listOf(old, latest)).isEmpty)

        // Explicitly unstarred via JSON store -> now eligible for cleanup.
        val afterUnstar = analyzeStaleGalleryImages(listOf(old, latest), mapOf(1L to false))
        assertEquals(listOf(1L), afterUnstar.candidates.map { it.id })
    }

    @Test
    fun formatsStorageSizesCleanly() {
        assertEquals("0 B", formatGalleryStorageSize(-10L))
        assertEquals("512 B", formatGalleryStorageSize(512L))
        assertEquals("4 KB", formatGalleryStorageSize(4096L))
        assertEquals("2.5 MB", formatGalleryStorageSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.5 GB", formatGalleryStorageSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
