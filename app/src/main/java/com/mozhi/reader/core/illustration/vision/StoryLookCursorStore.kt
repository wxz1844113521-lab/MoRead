package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Sidecar `story-look-cursor-v1.json`: per-book last updated chapter and the auto-tracking switch. */
class StoryLookCursorStore(private val file: File) {
    /**
     * 自动追踪默认关闭：开启后每 4 章消耗一次文本模型请求，必须由用户手动打开，
     * 避免刚进「角色」页就悄悄发请求。
     */
    @Serializable
    data class BookCursor(val lastUpdatedChapter: Int = -1, val autoEnabled: Boolean = false)

    @Serializable
    private data class CursorFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val books: Map<String, BookCursor> = emptyMap()
    )

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    fun cursor(bookId: Long): BookCursor = read().books[bookId.toString()] ?: BookCursor()

    fun setAutoEnabled(bookId: Long, enabled: Boolean): BookCursor =
        save(bookId, cursor(bookId).copy(autoEnabled = enabled))

    fun markUpdated(bookId: Long, chapterIndex: Int): BookCursor {
        val current = cursor(bookId)
        return save(bookId, current.copy(lastUpdatedChapter = maxOf(current.lastUpdatedChapter, chapterIndex)))
    }

    fun resetCursor(bookId: Long): BookCursor =
        save(bookId, cursor(bookId).copy(lastUpdatedChapter = -1))

    private fun save(bookId: Long, cursor: BookCursor): BookCursor = AtomicFileStore.withFileLock(file) {
        val snapshot = read()
        val books = snapshot.books.toMutableMap()
        books[bookId.toString()] = cursor
        write(snapshot.copy(books = books))
        cursor
    }

    private fun read(): CursorFile = runCatching {
        AtomicFileStore.readWithRecovery(file) { target ->
            json.decodeFromString(CursorFile.serializer(), target.readText(Charsets.UTF_8))
        }?.value
    }.getOrNull() ?: CursorFile()

    private fun write(value: CursorFile) {
        AtomicFileStore.writeText(file, json.encodeToString(CursorFile.serializer(), value))
    }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}