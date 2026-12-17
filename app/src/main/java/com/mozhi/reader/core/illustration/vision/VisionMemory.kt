package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/** Four visual memory categories: characters, scenes, items and the world itself. */
@Serializable
enum class VisionMemoryCategory { CHARACTER, SCENE, ITEM, WORLD }

/** Where a memory fact came from. AI-inferred details must stay distinguishable from the novel text. */
@Serializable
enum class VisionMemorySource { NOVEL_TEXT, AI_INFERRED, USER }

@Serializable
data class VisionMemoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val bookId: Long,
    val category: VisionMemoryCategory = VisionMemoryCategory.SCENE,
    val name: String,
    val aliases: List<String> = emptyList(),
    val traits: List<String> = emptyList(),
    val referenceImagePath: String = "",
    val source: VisionMemorySource = VisionMemorySource.USER,
    val fromChapter: Int? = null,
    val toChapter: Int? = null,
    val locked: Boolean = false,
    val enabled: Boolean = true,
    val updatedAt: Long = 0
) {
    /** Names and aliases used both for matching chapter text and as lorebook trigger keys. */
    val triggerKeys: List<String>
        get() = (listOf(name) + aliases).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** One-line description injected into the director prompt. */
    fun promptContent(): String = buildString {
        append(name)
        val details = traits.map { it.trim() }.filter { it.isNotEmpty() }
        if (details.isNotEmpty()) append("：").append(details.joinToString("，"))
        if (locked) append("（已锁定特征）")
    }

    fun matches(text: String, chapterIndex: Int?): Boolean {
        if (!enabled) return false
        if (chapterIndex != null) {
            val start = fromChapter ?: 0
            if (chapterIndex < start) return false
            val end = toChapter
            if (end != null && chapterIndex > end) return false
        }
        return triggerKeys.any { text.contains(it) }
    }
}

@Serializable
data class VisionMemoryFile(
    val schemaVersion: Int = 1,
    val entries: List<VisionMemoryEntry> = emptyList()
)

/**
 * Private JSON store for visual memory. Mirrors DirectorPresetStore's atomic write + backup strategy;
 * one file per app keeps memory portable across books while entries carry their bookId.
 */
class VisionMemoryStore(private val file: File) {
    private val backupFile = File(file.parentFile, file.name.removeSuffix(".json") + ".backup.json")
    private val lock = locks.computeIfAbsent(file.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    fun load(): VisionMemoryFile = lock.withLock { read() }

    fun entries(bookId: Long): List<VisionMemoryEntry> = load().entries
        .filter { it.bookId == bookId }
        .sortedWith(compareBy({ it.category.ordinal }, { it.name }))

    fun upsert(entry: VisionMemoryEntry): VisionMemoryFile = lock.withLock {
        require(entry.bookId > 0) { "视觉记忆缺少书籍" }
        require(entry.name.isNotBlank()) { "视觉记忆名称不能为空" }
        val current = read()
        val exists = current.entries.any { it.id == entry.id }
        val normalized = entry.copy(updatedAt = System.currentTimeMillis())
        val entries = if (exists) current.entries.map { if (it.id == entry.id) normalized else it }
        else current.entries + normalized
        val updated = current.copy(entries = entries)
        write(updated)
        updated
    }

    fun delete(bookId: Long, id: String): VisionMemoryFile = lock.withLock {
        val current = read()
        val updated = current.copy(entries = current.entries.filterNot { it.bookId == bookId && it.id == id })
        write(updated)
        updated
    }

    fun replaceBook(bookId: Long, entries: List<VisionMemoryEntry>): VisionMemoryFile = lock.withLock {
        val current = read()
        require(entries.all { it.bookId == bookId }) { "视觉记忆书籍不匹配" }
        val updated = current.copy(entries = current.entries.filterNot { it.bookId == bookId } + entries)
        write(updated)
        updated
    }

    private fun read(): VisionMemoryFile {
        val stored = if (file.exists()) runCatching { decode() }.getOrNull() else null
        return stored ?: VisionMemoryFile()
    }

    private fun decode(): VisionMemoryFile {
        require(file.length() <= 8L * 1024 * 1024) { "视觉记忆文件超过上限" }
        val parsed = json.decodeFromString(VisionMemoryFile.serializer(), file.readText(Charsets.UTF_8))
        require(parsed.schemaVersion == 1) { "不支持视觉记忆 schemaVersion=${parsed.schemaVersion}" }
        return parsed
    }

    private fun write(value: VisionMemoryFile) {
        file.parentFile?.let { dir -> check(dir.isDirectory || dir.mkdirs()) { "无法创建视觉记忆目录" } }
        if (file.exists()) runCatching { file.copyTo(backupFile, overwrite = true) }
        val temporary = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temporary).use { output ->
            output.write(json.encodeToString(VisionMemoryFile.serializer(), value).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}

/** Remembers which books already completed (or explicitly dismissed) the 「智绘阅读」 onboarding. */
class VisionSetupStore(private val file: File) {
    private val lock = locks.computeIfAbsent(file.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    data class SetupFile(val schemaVersion: Int = 1, val initializedBooks: List<Long> = emptyList())

    fun isInitialized(bookId: Long): Boolean = lock.withLock { read().initializedBooks.contains(bookId) }

    fun markInitialized(bookId: Long) {
        if (bookId <= 0) return
        lock.withLock {
            val current = read()
            if (current.initializedBooks.contains(bookId)) return@withLock
            write(current.copy(initializedBooks = current.initializedBooks + bookId))
        }
    }

    fun reset(bookId: Long) {
        lock.withLock {
            val current = read()
            write(current.copy(initializedBooks = current.initializedBooks.filterNot { it == bookId }))
        }
    }

    private fun read(): SetupFile {
        if (!file.exists()) return SetupFile()
        return runCatching { json.decodeFromString(SetupFile.serializer(), file.readText(Charsets.UTF_8)) }
            .getOrDefault(SetupFile())
    }

    private fun write(value: SetupFile) {
        file.parentFile?.let { dir -> check(dir.isDirectory || dir.mkdirs()) { "无法创建智绘设置目录" } }
        file.writeText(json.encodeToString(SetupFile.serializer(), value), Charsets.UTF_8)
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}

/** Picks enabled memories that apply to [chapterIndex] and are triggered by [text], capped for prompt budget. */
fun matchVisionMemories(
    entries: List<VisionMemoryEntry>,
    text: String,
    chapterIndex: Int,
    limit: Int = 8
): List<VisionMemoryEntry> {
    if (text.isBlank() || limit <= 0) return emptyList()
    return entries.asSequence()
        .filter { it.matches(text, chapterIndex) }
        .sortedWith(compareByDescending<VisionMemoryEntry> { it.locked }
            .thenBy { it.category.ordinal }
            .thenBy { it.name })
        .take(limit)
        .toList()
}

/**
 * Converts a visual memory into an ephemeral lore entry so the existing director prompt builder,
 * lore matcher and prompt-source tracker pick it up without a parallel prompt pipeline.
 */
fun VisionMemoryEntry.toLoreEntry(): LoreEntry = LoreEntry(
    id = "vision-$id",
    title = "视觉记忆·$name",
    scope = LoreScope.BOOK,
    bookId = bookId,
    isConstant = false,
    enabled = enabled,
    keys = triggerKeys,
    order = 40,
    content = promptContent(),
    source = LoreSource.MANUAL,
    sourceMetadata = mapOf(
        "visionMemoryId" to JsonPrimitive(id),
        "visionCategory" to JsonPrimitive(category.name),
        "visionSource" to JsonPrimitive(source.name)
    )
)

fun parseTraits(raw: String): List<String> = raw.split('，', ',', '、', '；', ';', '\n')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()

fun parseAliases(raw: String): List<String> = raw.split('，', ',', '、', '；', ';', '\n')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()

fun visionMemoryJsonEntries(entries: List<VisionMemoryEntry>): String =
    VisionMemoryStoreJson.encodeToString(ListSerializer(VisionMemoryEntry.serializer()), entries)

private val VisionMemoryStoreJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }