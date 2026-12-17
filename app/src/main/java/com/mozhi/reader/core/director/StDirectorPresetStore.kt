package com.mozhi.reader.core.director

import com.mozhi.reader.ai.stpreset.StPresetDocument
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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

    /** Warning recorded from the most recent parse failure; null when the last load succeeded. */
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
        write(updated)
        updated
    }

    fun deletePreset(id: String): StDirectorPresetFile = lock.withLock {
        val current = read()
        if (current.presets.none { it.id == id }) return@withLock current
        val updated = current.copy(
            presets = current.presets.filterNot { it.id == id },
            activePresetId = current.activePresetId.takeUnless { it == id }
        )
        write(updated)
        updated
    }

    fun setActivePreset(id: String?): StDirectorPresetFile = lock.withLock {
        val current = read()
        require(id == null || current.presets.any { it.id == id }) { "ST 导演预设不存在" }
        val updated = current.copy(activePresetId = id)
        write(updated)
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
        write(current.copy(presets = presets))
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
        if (!stateFile.exists()) return StDirectorPresetFile()
        val parsed = runCatching { decode(stateFile) }.getOrElse { error ->
            lastLoadWarning = error.message ?: "ST 导演预设文件解析失败"
            return StDirectorPresetFile()
        }
        lastLoadWarning = null
        return parsed
    }

    private fun decode(source: File): StDirectorPresetFile {
        require(source.length() <= MAX_FILE_BYTES) { "ST 导演预设文件超过 8MB 上限" }
        val parsed = json.decodeFromString(StDirectorPresetFile.serializer(), source.readText(Charsets.UTF_8))
        require(parsed.schemaVersion == 1) { "不支持 ST 导演预设 schemaVersion=${parsed.schemaVersion}" }
        return parsed
    }

    private fun write(file: StDirectorPresetFile) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建 ST 导演预设目录" }
        if (stateFile.exists()) runCatching { stateFile.copyTo(backupFile, overwrite = true) }
        val temporary = File(directory, "st-director-presets-v1.json.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(json.encodeToString(StDirectorPresetFile.serializer(), file).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        Files.move(
            temporary.toPath(),
            stateFile.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
    }

    companion object {
        private const val MAX_FILE_BYTES = 8L * 1024 * 1024
        private const val MAX_NAME_LENGTH = 80
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}
