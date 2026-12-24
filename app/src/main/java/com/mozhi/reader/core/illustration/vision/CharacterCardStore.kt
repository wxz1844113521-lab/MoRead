package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Per-character unified card metadata stored outside Room so legacy databases remain untouched
 * (zero schema/version bump). Keeps permanent traits, default outfit, explicit clear flag,
 * up to 3 reference image IDs/paths, and gender in sync across illustration and audiobook views.
 */
@Serializable
data class CharacterCardMeta(
    val characterKey: String,
    val permanentAppearance: String = "",
    val defaultOutfit: String = "",
    val outfitCleared: Boolean = false,
    val referenceIds: List<String> = emptyList(),
    val gender: String = GENDER_UNSPECIFIED,
    val updatedAt: Long = 0L
) {
    val sanitizedRefs: List<String>
        get() = referenceIds.map(String::trim).filter(String::isNotEmpty).distinct().take(MAX_REFERENCE_IMAGES)

    companion object {
        const val MAX_REFERENCE_IMAGES = 3
        const val GENDER_UNSPECIFIED = "UNSPECIFIED"
        const val GENDER_MALE = "MALE"
        const val GENDER_FEMALE = "FEMALE"
    }
}

/**
 * Persists unified character card metadata in `files/nai-vision/character-cards-v1.json`.
 * All writes use [AtomicFileStore] with file locking for safe concurrent access.
 */
class CharacterCardStore(private val file: File?) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }
    private val memoryLock = Any()
    private var memoryState = CharacterCardFile()

    @Serializable
    private data class CharacterCardFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val books: Map<String, Map<String, CharacterCardMeta>> = emptyMap()
    )

    fun cardsForBook(bookId: Long): Map<String, CharacterCardMeta> = read().books[bookId.toString()].orEmpty()

    fun card(bookId: Long, characterKey: String): CharacterCardMeta? {
        val key = characterKey.trim()
        if (key.isEmpty()) return null
        return read().books[bookId.toString()]?.get(key)
    }

    fun saveCard(bookId: Long, meta: CharacterCardMeta): CharacterCardMeta = withLock {
        val key = meta.characterKey.trim()
        require(key.isNotEmpty()) { "characterKey must not be blank" }
        val snapshot = readUnlocked()
        val bookKey = bookId.toString()
        val bookMap = snapshot.books[bookKey].orEmpty().toMutableMap()
        val previousStamp = bookMap[key]?.updatedAt ?: 0L
        val stamp = maxOf(System.currentTimeMillis(), previousStamp + 1L, meta.updatedAt)
        val saved = meta.copy(
            characterKey = key,
            permanentAppearance = meta.permanentAppearance.trim(),
            defaultOutfit = if (meta.outfitCleared) "" else meta.defaultOutfit.trim(),
            referenceIds = meta.sanitizedRefs,
            gender = meta.gender.ifBlank { CharacterCardMeta.GENDER_UNSPECIFIED },
            updatedAt = stamp
        )
        bookMap[key] = saved
        val nextBooks = snapshot.books.toMutableMap().apply { put(bookKey, bookMap) }
        writeUnlocked(snapshot.copy(books = nextBooks))
        saved
    }

    /**
     * Records an automatically extracted appearance update without clobbering user's explicit
     * outfit clear flag. Always splits into permanent traits and default outfit.
     */
    fun applyExtractedAppearance(bookId: Long, characterKey: String, rawAppearance: String): CharacterCardMeta {
        val split = CharacterAppearanceSplitter.split(rawAppearance)
        val existing = card(bookId, characterKey)
        val keepCleared = existing?.outfitCleared == true
        return saveCard(
            bookId,
            (existing ?: CharacterCardMeta(characterKey = characterKey)).copy(
                permanentAppearance = split.permanentAppearance.ifBlank { existing?.permanentAppearance.orEmpty() },
                defaultOutfit = if (keepCleared) "" else split.defaultOutfit.ifBlank { existing?.defaultOutfit.orEmpty() },
                outfitCleared = keepCleared
            )
        )
    }

    fun deleteCard(bookId: Long, characterKey: String): Boolean = withLock {
        val snapshot = readUnlocked()
        val bookKey = bookId.toString()
        val bookMap = snapshot.books[bookKey] ?: return@withLock false
        val key = characterKey.trim()
        if (key !in bookMap) return@withLock false
        val updated = bookMap.toMutableMap().apply { remove(key) }
        val nextBooks = snapshot.books.toMutableMap()
        if (updated.isEmpty()) nextBooks.remove(bookKey) else nextBooks[bookKey] = updated
        writeUnlocked(snapshot.copy(books = nextBooks))
        true
    }

    fun mergeCards(bookId: Long, sourceKey: String, targetKey: String): CharacterCardMeta? = withLock {
        val snapshot = readUnlocked()
        val bookKey = bookId.toString()
        val bookMap = snapshot.books[bookKey]?.toMutableMap() ?: return@withLock null
        val source = bookMap[sourceKey] ?: return@withLock null
        val target = bookMap[targetKey]
        val merged = if (target == null) {
            source.copy(characterKey = targetKey, updatedAt = System.currentTimeMillis())
        } else {
            val refs = (target.sanitizedRefs + source.sanitizedRefs).distinct().take(CharacterCardMeta.MAX_REFERENCE_IMAGES)
            val perm = target.permanentAppearance.ifBlank { source.permanentAppearance }
            val cleared = target.outfitCleared
            val outfit = if (cleared) "" else target.defaultOutfit.ifBlank { source.defaultOutfit }
            target.copy(
                permanentAppearance = perm,
                defaultOutfit = outfit,
                outfitCleared = cleared,
                referenceIds = refs,
                gender = target.gender.takeUnless { it == CharacterCardMeta.GENDER_UNSPECIFIED } ?: source.gender,
                updatedAt = maxOf(System.currentTimeMillis(), target.updatedAt + 1L)
            )
        }
        bookMap[targetKey] = merged
        bookMap.remove(sourceKey)
        writeUnlocked(snapshot.copy(books = snapshot.books + (bookKey to bookMap)))
        merged
    }

    private fun <T> withLock(block: () -> T): T {
        val target = file ?: return synchronized(memoryLock) { block() }
        return AtomicFileStore.withFileLock(target) { block() }
    }

    private fun read(): CharacterCardFile {
        val target = file ?: return synchronized(memoryLock) { memoryState }
        return AtomicFileStore.withFileLock(target) { readUnlocked() }
    }

    private fun readUnlocked(): CharacterCardFile {
        val target = file ?: return memoryState
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(target) { actual ->
                json.decodeFromString(CharacterCardFile.serializer(), actual.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: CharacterCardFile()
        val normalized = loaded.books.mapValues { (_, entries) ->
            entries.filterKeys { it.isNotBlank() }.mapValues { (key, meta) ->
                meta.copy(characterKey = key, referenceIds = meta.sanitizedRefs)
            }
        }
        return CharacterCardFile(SCHEMA_VERSION, normalized)
    }

    private fun writeUnlocked(value: CharacterCardFile) {
        val target = file
        if (target == null) {
            memoryState = value.copy(schemaVersion = SCHEMA_VERSION)
            return
        }
        val payload = json.encodeToString(CharacterCardFile.serializer(), value.copy(schemaVersion = SCHEMA_VERSION))
        AtomicFileStore.writeText(target, payload)
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun inMemory(): CharacterCardStore = CharacterCardStore(null)
    }
}
