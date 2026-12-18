package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persists the `<ledger>` continuity summary emitted by each chapter's ST storyboard, keyed by
 * bookId + chapterIndex, so the next chapter can inject the two most recent ledgers.
 */
class ChapterLedgerStore(private val file: File) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    private data class ChapterLedgerFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val books: Map<String, Map<String, String>> = emptyMap()
    )

    fun ledger(bookId: Long, chapterIndex: Int): String {
        if (chapterIndex < 0) return ""
        return read().books[bookId.toString()]?.get(chapterIndex.toString()).orEmpty()
    }

    /** Saves this chapter's ledger; a blank value clears any stale ledger for the same chapter. */
    fun save(bookId: Long, chapterIndex: Int, ledger: String) {
        if (chapterIndex < 0) return
        AtomicFileStore.withFileLock(file) {
            val snapshot = read()
            val bookKey = bookId.toString()
            val chapterKey = chapterIndex.toString()
            val updatedBook = snapshot.books[bookKey].orEmpty().toMutableMap()
            val trimmed = ledger.trim()
            if (trimmed.isEmpty()) {
                if (!updatedBook.containsKey(chapterKey)) return@withFileLock
                updatedBook.remove(chapterKey)
            } else {
                if (updatedBook[chapterKey] == trimmed) return@withFileLock
                updatedBook[chapterKey] = trimmed
            }
            val books = snapshot.books.toMutableMap()
            if (updatedBook.isEmpty()) books.remove(bookKey) else books[bookKey] = updatedBook
            write(snapshot.copy(books = books))
        }
    }

    /** Returns (chapterIndex - 1 ledger, chapterIndex - 2 ledger), missing entries as empty strings. */
    fun previousLedgers(bookId: Long, chapterIndex: Int): Pair<String, String> {
        val chapters = read().books[bookId.toString()].orEmpty()
        val previous = chapters[(chapterIndex - 1).toString()].orEmpty()
        val previousPrev = chapters[(chapterIndex - 2).toString()].orEmpty()
        return previous to previousPrev
    }

    fun clear(bookId: Long, chapterIndex: Int): Boolean = AtomicFileStore.withFileLock(file) {
        val snapshot = read()
        val bookKey = bookId.toString()
        val chapterKey = chapterIndex.toString()
        val book = snapshot.books[bookKey] ?: return@withFileLock false
        if (chapterKey !in book) return@withFileLock false
        val updatedBook = book.toMutableMap().apply { remove(chapterKey) }
        val books = snapshot.books.toMutableMap()
        if (updatedBook.isEmpty()) books.remove(bookKey) else books[bookKey] = updatedBook
        write(snapshot.copy(books = books))
        true
    }

    fun clearForBook(bookId: Long): Boolean = AtomicFileStore.withFileLock(file) {
        val snapshot = read()
        val bookKey = bookId.toString()
        if (bookKey !in snapshot.books) return@withFileLock false
        write(snapshot.copy(books = snapshot.books - bookKey))
        true
    }

    private fun read(): ChapterLedgerFile {
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(file) { target ->
                json.decodeFromString(ChapterLedgerFile.serializer(), target.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: ChapterLedgerFile()
        val books = loaded.books.mapValues { (_, chapters) ->
            chapters.mapNotNull { (index, text) ->
                val parsedIndex = index.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
                val trimmed = text.trim()
                if (trimmed.isEmpty()) null else parsedIndex.toString() to trimmed
            }.toMap()
        }
        return ChapterLedgerFile(SCHEMA_VERSION, books)
    }

    private fun write(value: ChapterLedgerFile) {
        val payload = json.encodeToString(ChapterLedgerFile.serializer(), value.copy(schemaVersion = SCHEMA_VERSION))
        AtomicFileStore.writeText(file, payload)
    }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}