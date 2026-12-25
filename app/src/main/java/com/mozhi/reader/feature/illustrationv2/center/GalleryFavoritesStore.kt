package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Lightweight app-private JSON store for gallery star/favorite overrides.
 * Persists to `files/gallery/favorites-v1.json` via [AtomicFileStore] with zero Room schema changes.
 */
internal class GalleryFavoritesStore(private val file: File?) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }
    private val memoryLock = Any()
    private var memoryState = FavoritesFile()

    @Serializable
    private data class FavoritesFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val books: Map<String, Map<String, Boolean>> = emptyMap()
    )

    fun favoritesForBook(bookId: Long): Map<Long, Boolean> {
        if (bookId <= 0L) return emptyMap()
        return read().books[bookId.toString()].orEmpty().mapNotNull { (rawId, starred) ->
            rawId.toLongOrNull()?.let { it to starred }
        }.toMap()
    }

    fun isFavorite(bookId: Long, item: IllustrationEntity): Boolean =
        favoritesForBook(bookId)[item.id] ?: item.favorite

    fun setFavorite(bookId: Long, illustrationId: Long, favorite: Boolean): Map<Long, Boolean> =
        setFavorites(bookId, listOf(illustrationId), favorite)

    fun setFavorites(bookId: Long, illustrationIds: Collection<Long>, favorite: Boolean): Map<Long, Boolean> {
        if (bookId <= 0L || illustrationIds.isEmpty()) return favoritesForBook(bookId)
        return withLock {
            val current = readUnlocked()
            val bookKey = bookId.toString()
            val updatedBook = current.books[bookKey].orEmpty().toMutableMap()
            illustrationIds.forEach { id ->
                if (id > 0L) updatedBook[id.toString()] = favorite
            }
            val nextBooks = current.books.toMutableMap()
            if (updatedBook.isEmpty()) nextBooks.remove(bookKey) else nextBooks[bookKey] = updatedBook
            writeUnlocked(current.copy(books = nextBooks))
            updatedBook.mapNotNull { (rawId, starred) ->
                rawId.toLongOrNull()?.let { it to starred }
            }.toMap()
        }
    }

    /** Removes persisted override entries for deleted illustration IDs so the file stays compact. */
    fun removeIds(bookId: Long, illustrationIds: Collection<Long>): Map<Long, Boolean> {
        if (bookId <= 0L || illustrationIds.isEmpty()) return favoritesForBook(bookId)
        val targets = illustrationIds.map(Long::toString).toSet()
        return withLock {
            val current = readUnlocked()
            val bookKey = bookId.toString()
            val existing = current.books[bookKey] ?: return@withLock emptyMap()
            val remaining = existing.filterKeys { it !in targets }
            if (remaining.size == existing.size) {
                return@withLock existing.mapNotNull { (rawId, starred) ->
                    rawId.toLongOrNull()?.let { it to starred }
                }.toMap()
            }
            val nextBooks = current.books.toMutableMap()
            if (remaining.isEmpty()) nextBooks.remove(bookKey) else nextBooks[bookKey] = remaining
            writeUnlocked(current.copy(books = nextBooks))
            remaining.mapNotNull { (rawId, starred) ->
                rawId.toLongOrNull()?.let { it to starred }
            }.toMap()
        }
    }

    private fun <T> withLock(block: () -> T): T {
        val target = file ?: return synchronized(memoryLock) { block() }
        return AtomicFileStore.withFileLock(target) { block() }
    }

    private fun read(): FavoritesFile {
        val target = file ?: return synchronized(memoryLock) { memoryState }
        return AtomicFileStore.withFileLock(target) { readUnlocked() }
    }

    private fun readUnlocked(): FavoritesFile {
        val target = file ?: return memoryState
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(target) { actual ->
                json.decodeFromString(FavoritesFile.serializer(), actual.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: FavoritesFile()
        val sanitizedBooks = loaded.books.mapNotNull { (bookKey, entries) ->
            if (bookKey.toLongOrNull()?.let { it > 0L } != true) return@mapNotNull null
            val validEntries = entries.filterKeys { it.toLongOrNull()?.let { id -> id > 0L } == true }
            if (validEntries.isEmpty()) null else bookKey to validEntries
        }.toMap()
        return FavoritesFile(schemaVersion = SCHEMA_VERSION, books = sanitizedBooks)
    }

    private fun writeUnlocked(value: FavoritesFile) {
        val target = file
        if (target == null) {
            memoryState = value.copy(schemaVersion = SCHEMA_VERSION)
            return
        }
        val payload = json.encodeToString(
            FavoritesFile.serializer(),
            value.copy(schemaVersion = SCHEMA_VERSION)
        )
        AtomicFileStore.writeText(target, payload)
    }

    companion object {
        const val SCHEMA_VERSION = 1
        private const val DEFAULT_RELATIVE_PATH = "gallery/favorites-v1.json"

        fun forContext(context: Context): GalleryFavoritesStore =
            GalleryFavoritesStore(File(context.filesDir, DEFAULT_RELATIVE_PATH))

        fun forFile(file: File): GalleryFavoritesStore = GalleryFavoritesStore(file)

        fun inMemory(): GalleryFavoritesStore = GalleryFavoritesStore(null)
    }
}
