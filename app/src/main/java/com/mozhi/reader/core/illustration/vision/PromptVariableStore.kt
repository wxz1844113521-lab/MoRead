package com.mozhi.reader.core.illustration.vision

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Per-book `{{variable}}` overrides resolved into lore/preset prompt content at snapshot time. */
class PromptVariableStore(private val file: File) {
    private val lock = locks.computeIfAbsent(file.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    data class VariableFile(
        val schemaVersion: Int = 1,
        val global: Map<String, String> = emptyMap(),
        val books: Map<String, Map<String, String>> = emptyMap()
    )

    fun load(): VariableFile = lock.withLock { read() }

    fun forBook(bookId: Long): Map<String, String> {
        val file = load()
        return file.global + (file.books[bookId.toString()] ?: emptyMap())
    }

    fun saveForBook(bookId: Long, values: Map<String, String>) {
        if (bookId <= 0L) return
        lock.withLock {
            val current = read()
            val cleaned = values.mapValues { it.value.trim() }.filter { it.key.isNotBlank() && it.value.isNotEmpty() }
            val books = if (cleaned.isEmpty()) current.books - bookId.toString()
            else current.books + (bookId.toString() to cleaned)
            write(current.copy(books = books))
        }
    }

    private fun read(): VariableFile {
        if (!file.exists()) return VariableFile()
        return runCatching { json.decodeFromString(VariableFile.serializer(), file.readText(Charsets.UTF_8)) }
            .getOrDefault(VariableFile())
    }

    private fun write(value: VariableFile) {
        file.parentFile?.let { dir -> check(dir.isDirectory || dir.mkdirs()) { "无法创建变量目录" } }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(json.encodeToString(VariableFile.serializer(), value), Charsets.UTF_8)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}