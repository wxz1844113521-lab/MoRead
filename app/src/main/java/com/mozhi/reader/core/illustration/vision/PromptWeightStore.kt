package com.mozhi.reader.core.illustration.vision

import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class WeightedTag(val tag: String, val weight: Float = 1f)

@Serializable
private data class PromptWeightFile(val books: Map<String, List<WeightedTag>> = emptyMap())

/** Per-book prompt token weights rendered as NovelAI `(tag:weight)` syntax. Stored in files/nai-vision/prompt-weights-v1.json. */
class PromptWeightStore(private val file: File) {
    private val lock = ReentrantLock()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun forBook(bookId: Long): List<WeightedTag> = lock.withLock { read().books[bookId.toString()].orEmpty() }

    fun saveForBook(bookId: Long, tags: List<WeightedTag>) = lock.withLock {
        val cleaned = tags.mapNotNull { item ->
            val tag = item.tag.trim()
            if (tag.isEmpty()) null else WeightedTag(tag, item.weight.coerceIn(0.1f, 2f))
        }.distinctBy { it.tag.lowercase() }.take(32)
        val next = read().books.toMutableMap()
        if (cleaned.isEmpty()) next.remove(bookId.toString()) else next[bookId.toString()] = cleaned
        write(PromptWeightFile(next))
    }

    private fun read(): PromptWeightFile = runCatching {
        if (!file.isFile) PromptWeightFile() else json.decodeFromString<PromptWeightFile>(file.readText())
    }.getOrDefault(PromptWeightFile())

    private fun write(value: PromptWeightFile) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(value))
    }

    companion object {
        /** Renders tags as `(tag:1.2)`; weight 1.0 emits the bare tag. */
        fun render(tags: List<WeightedTag>): String = tags.filter { it.tag.isNotBlank() }.joinToString(", ") {
            val w = it.weight.coerceIn(0.1f, 2f)
            if (kotlin.math.abs(w - 1f) < 0.01f) it.tag else "(${it.tag}:${"%.2f".format(java.util.Locale.ROOT, w)})"
        }
    }
}