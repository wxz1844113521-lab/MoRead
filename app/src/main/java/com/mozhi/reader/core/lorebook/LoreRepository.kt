package com.mozhi.reader.core.lorebook

import android.content.Context
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreLibrary
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Durable store for the Visual Lorebook (global + per-book entries). Replaces the deleted worldbook repository. */
class LoreRepository(private val directory: File) {
    private val stateFile = File(directory, "lore-v1.json")
    private val backupFile = File(directory, "lore-v1.backup.json")
    private val lock = locks.computeIfAbsent(stateFile.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    fun list(): LoreLibrary = lock.withLock { readState() }

    fun upsert(entry: LoreEntry): LoreLibrary = lock.withLock {
        require(entry.title.isNotBlank() || entry.content.isNotBlank()) { "标题和正文不能同时为空" }
        require(entry.scope == LoreScope.GLOBAL || entry.bookId != null) { "书籍设定必须指定 bookId" }
        val state = readState()
        require(state.warning == null) { state.warning.orEmpty() }
        val now = System.currentTimeMillis()
        val normalized = entry.copy(
            title = entry.title.trim(),
            content = entry.content.trim(),
            keys = entry.keys.map(String::trim).filter(String::isNotBlank).distinct(),
            secondaryKeys = entry.secondaryKeys.map(String::trim).filter(String::isNotBlank).distinct(),
            createdAt = if (entry.createdAt > 0) entry.createdAt else now,
            updatedAt = now
        )
        val exists = state.entries.any { it.id == normalized.id }
        val entries = if (exists) state.entries.map { if (it.id == normalized.id) normalized else it }
            else state.entries + normalized
        val updated = state.copy(entries = entries, version = state.version + 1)
        writeState(updated)
        updated
    }

    fun importEntries(entries: List<LoreEntry>): LoreLibrary = lock.withLock {
        require(entries.isNotEmpty()) { "请选择至少一条设定" }
        require(entries.map { it.id }.distinct().size == entries.size) { "导入条目 ID 重复" }
        require(entries.all { it.title.isNotBlank() || it.content.isNotBlank() }) { "导入条目标题和正文不能同时为空" }
        require(entries.all { it.scope == LoreScope.GLOBAL || it.bookId != null }) { "书籍设定必须指定 bookId" }
        val state = readState()
        require(state.warning == null) { state.warning.orEmpty() }
        val now = System.currentTimeMillis()
        val existingIds = state.entries.mapTo(mutableSetOf()) { it.id }
        require(entries.none { it.id in existingIds }) { "部分导入条目已存在，请重新导入预览" }
        val normalized = entries.map { entry ->
            entry.copy(
                title = entry.title.trim(),
                content = entry.content.trim(),
                keys = entry.keys.map(String::trim).filter(String::isNotBlank).distinct(),
                secondaryKeys = entry.secondaryKeys.map(String::trim).filter(String::isNotBlank).distinct(),
                createdAt = now,
                updatedAt = now
            )
        }
        val updated = state.copy(entries = state.entries + normalized, version = state.version + 1)
        writeState(updated)
        updated
    }

    fun delete(id: String): LoreLibrary = lock.withLock {
        val state = readState()
        require(state.warning == null) { state.warning.orEmpty() }
        val updated = state.copy(entries = state.entries.filterNot { it.id == id }, version = state.version + 1)
        writeState(updated)
        updated
    }

    fun setEnabled(id: String, enabled: Boolean): LoreLibrary = lock.withLock {
        val state = readState()
        require(state.warning == null) { state.warning.orEmpty() }
        require(state.entries.any { it.id == id }) { "设定条目不存在" }
        val updated = state.copy(entries = state.entries.map { if (it.id == id) it.copy(enabled = enabled, updatedAt = System.currentTimeMillis()) else it },
            version = state.version + 1)
        writeState(updated)
        updated
    }

    /** Enables global + this book's entries, ordered by (order, id), frozen for one session. */
    fun snapshot(bookId: Long): LoreSnapshot = lock.withLock {
        val state = readState()
        val entries = state.entries.filter { entry ->
            entry.enabled && when (entry.scope) {
                LoreScope.GLOBAL -> true
                LoreScope.BOOK -> entry.bookId == bookId
            }
        }.sortedWith(compareBy({ it.order }, { it.id }))
        val warnings = LoreMatcher.validate(entries) + state.warning?.let(::listOf).orEmpty()
        val payload = json.encodeToString(ListSerializer(LoreEntry.serializer()), entries) + "|$bookId|${state.version}"
        LoreSnapshot(bookId = bookId, libraryVersion = state.version,
            fingerprint = sha256(payload), entries = entries, warnings = warnings)
    }

    private fun readState(): LoreLibrary {
        if (!stateFile.exists()) return LoreLibrary()
        return runCatching { decode(stateFile) }.getOrElse {
            LoreLibrary(warning = "设定集文件损坏或版本不兼容；原文件已保留，请从备份恢复")
        }
    }

    private fun decode(source: File): LoreLibrary {
        require(source.length() <= 8L * 1024 * 1024) { "设定集文件超过上限" }
        val parsed = json.decodeFromString(LoreLibrary.serializer(), source.readText(Charsets.UTF_8))
        require(parsed.schemaVersion == 1) { "不支持设定集 schemaVersion=${parsed.schemaVersion}" }
        require(parsed.entries.map { it.id }.distinct().size == parsed.entries.size) { "设定条目 ID 重复" }
        return parsed
    }

    private fun writeState(state: LoreLibrary) {
        check(state.warning == null) { state.warning.orEmpty() }
        check(directory.isDirectory || directory.mkdirs()) { "无法创建设定集目录" }
        if (stateFile.exists()) runCatching { stateFile.copyTo(backupFile, overwrite = true) }
        val temporary = File(directory, "lore-v1.json.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(json.encodeToString(LoreLibrary.serializer(), state).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        Files.move(temporary.toPath(), stateFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
        fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        fun privateStorage(context: Context): LoreRepository =
            LoreRepository(File(context.applicationContext.filesDir, "nai-lorebook"))
    }
}
