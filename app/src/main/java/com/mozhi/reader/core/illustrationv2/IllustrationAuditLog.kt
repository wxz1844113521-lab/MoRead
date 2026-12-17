package com.mozhi.reader.core.illustrationv2

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One audit trail record; carries only metadata so API keys and user content never enter the log. */
@Serializable
data class IllustrationAuditEntry(
    val timestamp: Long,
    val action: String,
    val targetId: String,
    val sourceTag: String,
    val remainingCount: Int
)

/**
 * Lightweight local ring audit log for destructive persistence operations.
 * Only metadata is persisted (timestamp, action, target id, source tag, remaining count);
 * callers must never pass API keys or user content. The file is atomically rewritten and
 * truncated to at most [maxBytes] (64 KB by default), dropping the oldest lines first.
 */
class IllustrationAuditLog(
    val file: File,
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    init {
        require(maxBytes > 0) { "审计日志上限必须大于 0" }
    }

    private val lock = locks.computeIfAbsent(file.absoluteFile.toPath().normalize().toString()) { ReentrantLock() }
    private val json = Json { encodeDefaults = true }

    /** Appends one entry; returns false when logging failed (never throws into the caller). */
    fun record(action: String, targetId: String, sourceTag: String, remainingCount: Int): Boolean = runCatching {
        lock.withLock {
            val entry = IllustrationAuditEntry(
                timestamp = clock(),
                action = sanitize(action, MAX_ACTION_LENGTH),
                targetId = sanitize(targetId, MAX_TARGET_LENGTH),
                sourceTag = sanitize(sourceTag, MAX_SOURCE_LENGTH),
                remainingCount = remainingCount.coerceAtLeast(0)
            )
            val lines = (readLinesLocked() + encodeWithinLimit(entry)).filter { it.isNotBlank() }
            val kept = trimToLimit(lines)
            val payload = if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n")
            val parent = file.absoluteFile.parentFile
            if (parent != null && !parent.isDirectory) {
                check(parent.mkdirs() || parent.isDirectory) { "无法创建审计日志目录" }
            }
            AtomicFileStore.writeText(file, payload, backupFile = null)
        }
        true
    }.getOrDefault(false)

    /** Parses all currently retained entries, skipping malformed lines. */
    fun entries(): List<IllustrationAuditEntry> = runCatching {
        lock.withLock {
            readLinesLocked().mapNotNull { line ->
                runCatching { json.decodeFromString(IllustrationAuditEntry.serializer(), line) }.getOrNull()
            }
        }
    }.getOrDefault(emptyList())

    /** Removes all retained entries (used by diagnostics/tests). */
    fun clear(): Boolean = runCatching {
        lock.withLock { AtomicFileStore.writeText(file, "", backupFile = null) }
        true
    }.getOrDefault(false)

    private fun readLinesLocked(): List<String> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readText(Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.toList()
        }.getOrDefault(emptyList())
    }

    private fun encodeWithinLimit(entry: IllustrationAuditEntry): String {
        var candidate = entry
        var encoded = json.encodeToString(IllustrationAuditEntry.serializer(), candidate)
        if (bytesOf(encoded) <= maxBytes) return encoded
        for ((targetLimit, sourceLimit) in listOf(64 to 32, 32 to 16, 16 to 8, 8 to 4, 0 to 0)) {
            candidate = entry.copy(
                targetId = entry.targetId.take(targetLimit),
                sourceTag = entry.sourceTag.take(sourceLimit)
            )
            encoded = json.encodeToString(IllustrationAuditEntry.serializer(), candidate)
            if (bytesOf(encoded) <= maxBytes) return encoded
        }
        return ""
    }

    private fun trimToLimit(lines: List<String>): List<String> {
        val kept = ArrayDeque<String>()
        var total = 0
        for (index in lines.indices.reversed()) {
            val line = lines[index]
            val size = bytesOf(line) + 1
            if (kept.isNotEmpty() && total + size > maxBytes) break
            if (kept.isEmpty() && size > maxBytes) break
            kept.addFirst(line)
            total += size
        }
        return kept.toList()
    }

    private fun bytesOf(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    private fun sanitize(value: String, maxLength: Int): String {
        val builder = StringBuilder(minOf(value.length, maxLength))
        for (char in value) {
            if (builder.length >= maxLength) break
            builder.append(if (char == '\n' || char == '\r' || char == '\t' || char.isISOControl()) ' ' else char)
        }
        return builder.toString().trim().take(maxLength)
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 64 * 1024
        const val ACTION_DELETE_SESSION = "deleteSession"
        const val ACTION_DELETE_PRESET = "deletePreset"
        const val ACTION_OVERWRITE_STORE = "overwriteStore"
        const val ACTION_RECOVER_BACKUP = "recoverBackup"
        private const val MAX_ACTION_LENGTH = 48
        private const val MAX_TARGET_LENGTH = 128
        private const val MAX_SOURCE_LENGTH = 96
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}