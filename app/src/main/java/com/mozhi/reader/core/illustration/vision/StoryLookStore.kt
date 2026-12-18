package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Distinguishes durable appearance details from story-driven outfit changes. */
@Serializable
enum class StoryLookKind { LOOK, OUTFIT }

@Serializable
data class StoryLookTag(
    val en: String,
    val zh: String = "",
    val kind: StoryLookKind = StoryLookKind.LOOK
)

/** Incremental appearance delta accumulated for one character across chapters. */
@Serializable
data class StoryLookPatch(
    val characterKey: String,
    val add: List<StoryLookTag> = emptyList(),
    val drop: List<String> = emptyList(),
    val note: String = "",
    val updatedChapter: Int = 0,
    val updatedAt: Long = 0L
)

/** Case-, underscore- and whitespace-insensitive tag token used for add/drop matching. */
internal fun normalizeStoryLookToken(token: String): String = token.trim().lowercase()
    .replace('_', ' ').replace(Regex("\\s+"), " ").trim()

private fun splitAppearanceTokens(value: String): List<String> = value
    .split(',', '，', '、', ';', '；', '\n', '\r')
    .map { it.trim() }
    .filter { it.isNotEmpty() }

/**
 * Pure delta application: removes `patch.drop` tags from [baseAppearance], then appends missing
 * English tags from `patch.add`. When [fixedOutfit] is true or [isNsfw] is true, OUTFIT additions
 * are skipped so locked costumes are never overwritten and nudity scenes never gain clothes.
 */
fun applyStoryLookPatch(
    baseAppearance: String,
    patch: StoryLookPatch?,
    fixedOutfit: Boolean,
    isNsfw: Boolean
): String {
    if (patch == null) return baseAppearance
    val dropKeys = patch.drop.map(::normalizeStoryLookToken).filter { it.isNotEmpty() }.toSet()
    val kept = splitAppearanceTokens(baseAppearance).filterNot { normalizeStoryLookToken(it) in dropKeys }
        .toMutableList()
    val present = kept.mapTo(mutableSetOf()) { normalizeStoryLookToken(it) }
    patch.add.forEach { tag ->
        if (tag.kind == StoryLookKind.OUTFIT && (fixedOutfit || isNsfw)) return@forEach
        val en = tag.en.trim()
        if (en.isEmpty()) return@forEach
        val key = normalizeStoryLookToken(en)
        if (key.isNotEmpty() && present.add(key)) kept += en
    }
    return kept.joinToString(", ")
}

/**
 * Persists per-book character story look patches in files/nai-vision/story-look-v1.json.
 * Layout: bookId -> characterKey -> [StoryLookPatch]; writes go through [AtomicFileStore].
 */
class StoryLookStore(private val file: File) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    private data class StoryLookFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val books: Map<String, Map<String, StoryLookPatch>> = emptyMap()
    )

    fun patchesForBook(bookId: Long): Map<String, StoryLookPatch> = read().books[bookId.toString()].orEmpty()

    fun patch(bookId: Long, characterKey: String): StoryLookPatch? {
        val key = characterKey.trim()
        if (key.isEmpty()) return null
        return read().books[bookId.toString()]?.get(key)
    }

    /** Creates or replaces the patch for one character; server-stamps [StoryLookPatch.updatedAt]. */
    fun savePatch(bookId: Long, patch: StoryLookPatch): StoryLookPatch = AtomicFileStore.withFileLock(file) {
        require(patch.characterKey.isNotBlank()) { "角色标识不能为空" }
        val key = patch.characterKey.trim()
        val snapshot = read()
        val books = snapshot.books.toMutableMap()
        val book = books[bookId.toString()].orEmpty().toMutableMap()
        val previousStamp = book[key]?.updatedAt ?: 0L
        val stamp = maxOf(System.currentTimeMillis(), previousStamp + 1L, patch.updatedAt)
        val saved = patch.copy(characterKey = key, updatedAt = stamp)
        book[key] = saved
        books[bookId.toString()] = book
        write(snapshot.copy(books = books))
        saved
    }

    /** Clears one character's patch so its base appearance applies again. */
    fun clearForCharacter(bookId: Long, characterKey: String): Boolean = AtomicFileStore.withFileLock(file) {
        val snapshot = read()
        val bookKey = bookId.toString()
        val book = snapshot.books[bookKey] ?: return@withFileLock false
        val key = characterKey.trim()
        if (key !in book) return@withFileLock false
        val updatedBook = book.toMutableMap().apply { remove(key) }
        val books = snapshot.books.toMutableMap()
        if (updatedBook.isEmpty()) books.remove(bookKey) else books[bookKey] = updatedBook
        write(snapshot.copy(books = books))
        true
    }

    /** Clears every story look patch for one book. */
    fun clearForBook(bookId: Long): Boolean = AtomicFileStore.withFileLock(file) {
        val snapshot = read()
        val bookKey = bookId.toString()
        if (bookKey !in snapshot.books) return@withFileLock false
        write(snapshot.copy(books = snapshot.books - bookKey))
        true
    }

    private fun read(): StoryLookFile {
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(file) { target ->
                json.decodeFromString(StoryLookFile.serializer(), target.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: StoryLookFile()
        val books = loaded.books.mapValues { (_, patches) ->
            patches.filterKeys { it.isNotBlank() }.mapValues { (key, patch) -> patch.copy(characterKey = key) }
        }
        return StoryLookFile(SCHEMA_VERSION, books)
    }

    private fun write(value: StoryLookFile) {
        val payload = json.encodeToString(StoryLookFile.serializer(), value.copy(schemaVersion = SCHEMA_VERSION))
        AtomicFileStore.writeText(file, payload)
    }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}