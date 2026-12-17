package com.mozhi.reader.core.director

import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import com.mozhi.reader.core.illustrationv2.IllustrationAuditLog
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Persisted state for ST multi-image director presets. */
@Serializable
data class StDirectorPresetFile(
    val schemaVersion: Int = 1,
    val presets: List<StPresetDocument> = emptyList(),
    val activePresetId: String? = null
)

/**
 * Persistent store for ST multi-image director presets, kept as an atomic-write JSON file under [directory].
 * Thread-safe: every public method takes a per-file lock keyed by the state file's canonical path.
 */
class StDirectorPresetStore(private val directory: File) {
    private val stateFile = File(directory, "st-director-presets-v1.json")
    private val backupFile = File(directory, "st-director-presets-v1.backup.json")
    private val lock = locks.computeIfAbsent(stateFile.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    /** Local ring audit log recording destructive operations on this store. */
    val auditLog: IllustrationAuditLog = IllustrationAuditLog(File(directory, "st-director-audit.jsonl"))

    /** Warning recorded from the most recent parse or backup-recovery event; null when the last load was clean. */
    var lastLoadWarning: String? = null
        private set

    fun load(): StDirectorPresetFile = lock.withLock { read() }

    fun savePreset(doc: StPresetDocument): StDirectorPresetFile = lock.withLock {
        validate(doc)
        val current = read()
        val presets = if (current.presets.any { it.id == doc.id }) {
            current.presets.map { if (it.id == doc.id) doc else it }
        } else {
            current.presets + doc
        }
        val updated = current.copy(
            presets = presets,
            activePresetId = current.activePresetId ?: doc.id
        )
        write(updated, doc.id, "StDirectorPresetStore.savePreset")
        updated
    }

    fun deletePreset(id: String): StDirectorPresetFile = lock.withLock {
        val current = read()
        if (current.presets.none { it.id == id }) return@withLock current
        val updated = current.copy(
            presets = current.presets.filterNot { it.id == id },
            activePresetId = current.activePresetId.takeUnless { it == id }
        )
        write(updated, id, "StDirectorPresetStore.deletePreset")
        auditLog.record(
            action = IllustrationAuditLog.ACTION_DELETE_PRESET,
            targetId = id,
            sourceTag = "StDirectorPresetStore.deletePreset",
            remainingCount = updated.presets.size
        )
        updated
    }

    fun setActivePreset(id: String?): StDirectorPresetFile = lock.withLock {
        val current = read()
        require(id == null || current.presets.any { it.id == id }) { "ST 导演预设不存在" }
        val updated = current.copy(activePresetId = id)
        write(updated, id ?: "none", "StDirectorPresetStore.setActivePreset")
        updated
    }

    /** Alias for [setActivePreset]. */
    fun setActive(id: String?): StDirectorPresetFile = setActivePreset(id)

    fun activePreset(): StPresetDocument? = lock.withLock {
        val current = read()
        current.activePresetId?.let { activeId -> current.presets.firstOrNull { it.id == activeId } }
    }

    fun activePresetId(): String? = lock.withLock { read().activePresetId }

    fun getPreset(id: String): StPresetDocument? = lock.withLock {
        read().presets.firstOrNull { it.id == id }
    }

    fun renamePreset(id: String, newName: String): StPresetDocument = lock.withLock {
        val trimmed = newName.trim()
        require(trimmed.isNotBlank()) { "ST 导演预设名称不能为空" }
        require(trimmed.length <= MAX_NAME_LENGTH) { "ST 导演预设名称不能超过 80 字符" }
        val current = read()
        val target = current.presets.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("ST 导演预设不存在")
        val renamed = target.copy(name = trimmed)
        val presets = current.presets.map { if (it.id == id) renamed else it }
        write(current.copy(presets = presets), id, "StDirectorPresetStore.renamePreset")
        renamed
    }

    private fun validate(doc: StPresetDocument) {
        require(doc.id.isNotBlank()) { "ST 导演预设 id 不能为空" }
        require(doc.name.isNotBlank()) { "ST 导演预设名称不能为空" }
        require(doc.entries.isNotEmpty()) { "ST 导演预设至少需要一条条目" }
        val identifiers = doc.entries.map { it.identifier }
        require(identifiers.all { it.isNotBlank() }) { "ST 导演预设条目标识符不能为空" }
        require(identifiers.distinct().size == identifiers.size) { "ST 导演预设条目标识符重复" }
    }

    private fun read(): StDirectorPresetFile {
        val result = try {
            AtomicFileStore.readWithRecovery(stateFile, backupFile) { source -> decode(source) }
        } catch (error: Exception) {
            lastLoadWarning = error.message ?: "ST 导演预设文件解析失败"
            return StDirectorPresetFile()
        }
        if (result == null) return StDirectorPresetFile()
        if (result.fromBackup) {
            lastLoadWarning = result.warning ?: "ST 导演预设文件已从备份恢复"
            auditLog.record(
                action = IllustrationAuditLog.ACTION_RECOVER_BACKUP,
                targetId = stateFile.name,
                sourceTag = "StDirectorPresetStore.read",
                remainingCount = result.value.presets.size
            )
        } else {
            lastLoadWarning = null
        }
        return result.value
    }

    private fun decode(source: File): StDirectorPresetFile {
        require(source.length() <= MAX_FILE_BYTES) { "ST 导演预设文件超过 8MB 上限" }
        val parsed = json.decodeFromString(StDirectorPresetFile.serializer(), source.readText(Charsets.UTF_8))
        require(parsed.schemaVersion == 1) { "不支持 ST 导演预设 schemaVersion=${parsed.schemaVersion}" }
        return parsed
    }

    private fun write(file: StDirectorPresetFile, targetId: String, sourceTag: String) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建 ST 导演预设目录" }
        val text = json.encodeToString(StDirectorPresetFile.serializer(), file)
        AtomicFileStore.writeText(
            target = stateFile,
            text = text,
            backupFile = backupFile,
            shouldBackup = { existing -> runCatching { decode(existing) }.isSuccess }
        )
        auditLog.record(
            action = IllustrationAuditLog.ACTION_OVERWRITE_STORE,
            targetId = targetId,
            sourceTag = sourceTag,
            remainingCount = file.presets.size
        )
    }

    companion object {
        private const val MAX_FILE_BYTES = 8L * 1024 * 1024
        private const val MAX_NAME_LENGTH = 80
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}