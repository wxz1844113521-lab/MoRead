package com.mozhi.reader.core.director

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.director.DirectorPresets
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class DirectorPresetFile(
    val schemaVersion: Int = 1,
    val presets: List<DirectorPreset> = emptyList(),
    val activePresetId: String? = null,
    val followModelType: Boolean = true,
    val hiddenBuiltInIds: Set<String> = emptySet()
)

/** Persistent store for director presets. Built-in presets are always ensured on load. */
class DirectorPresetStore(private val directory: File) {
    private val stateFile = File(directory, "director-presets-v1.json")
    private val backupFile = File(directory, "director-presets-v1.backup.json")
    private val lock = locks.computeIfAbsent(stateFile.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    fun load(): DirectorPresetFile = lock.withLock { read() }

    fun savePreset(preset: DirectorPreset): DirectorPresetFile = lock.withLock {
        val current = read()
        val exists = current.presets.any { it.id == preset.id }
        val presets = if (exists) current.presets.map { if (it.id == preset.id) preset else it }
            else current.presets + preset
        val updated = current.copy(presets = presets)
        write(updated)
        updated
    }

    fun deletePreset(id: String): DirectorPresetFile = lock.withLock {
        val current = read()
        val target = current.presets.firstOrNull { it.id == id } ?: return@withLock current
        require(!target.builtIn) { "内置导演预设不可删除" }
        val remaining = current.presets.filterNot { it.id == id }
        val nextActive = if (current.activePresetId == id) remaining.firstOrNull()?.id else current.activePresetId
        val updated = current.copy(presets = remaining, activePresetId = nextActive)
        write(updated)
        updated
    }

    /** Hides a built-in preset from the list; always keeps at least 1 usable preset visible. */
    fun hideBuiltInPreset(id: String): DirectorPresetFile = lock.withLock {
        val current = read()
        val target = current.presets.firstOrNull { it.id == id } ?: return@withLock current
        require(target.builtIn) { "仅内置预设支持隐藏，自定义预设请直接删除" }
        require(current.presets.size > 1) { "至少需要保留 1 个可用导演预设" }
        val remaining = current.presets.filterNot { it.id == id }
        val nextActive = if (current.activePresetId == id) remaining.firstOrNull()?.id else current.activePresetId
        val updated = current.copy(
            presets = remaining,
            activePresetId = nextActive,
            hiddenBuiltInIds = current.hiddenBuiltInIds + id
        )
        write(updated)
        updated
    }

    /** Clears [DirectorPresetFile.hiddenBuiltInIds] and restores all built-in presets. */
    fun restoreBuiltInPresets(): DirectorPresetFile = lock.withLock {
        val current = read()
        if (current.hiddenBuiltInIds.isEmpty()) return@withLock current
        val restored = mergeBuiltIns(current.copy(hiddenBuiltInIds = emptySet()))
        write(restored)
        restored
    }

    fun setActivePreset(id: String?): DirectorPresetFile = lock.withLock {
        val current = read()
        require(id == null || current.presets.any { it.id == id }) { "导演预设不存在" }
        val updated = current.copy(activePresetId = id, followModelType = if (id == null) current.followModelType else false)
        write(updated)
        updated
    }

    fun setFollowModelType(follow: Boolean): DirectorPresetFile = lock.withLock {
        val current = read()
        val updated = current.copy(followModelType = follow)
        write(updated)
        updated
    }

    /** Resolved preset for the current generation setup: follows the image model type when enabled, otherwise manual. */
    fun resolve(file: DirectorPresetFile, imageModelSupportsTags: Boolean = true): DirectorPreset {
        if (file.followModelType) {
            val wanted = if (imageModelSupportsTags) DirectorModelType.TAG else DirectorModelType.NATURAL_LANGUAGE
            return file.presets.firstOrNull { it.builtIn && it.targetModelType == wanted }
                ?: file.presets.firstOrNull()
                ?: DirectorPresets.defaultPreset()
        }
        return file.presets.firstOrNull { it.id == file.activePresetId }
            ?: file.presets.firstOrNull { it.id == DirectorPresets.TAG_ID }
            ?: file.presets.firstOrNull()
            ?: DirectorPresets.defaultPreset()
    }

    fun resolveCurrent(imageModelSupportsTags: Boolean = true): DirectorPreset = resolve(load(), imageModelSupportsTags)

    private fun read(): DirectorPresetFile {
        val stored = if (stateFile.exists()) {
            runCatching { decode(stateFile) }.getOrNull()
        } else null
        val base = stored ?: DirectorPresetFile()
        val merged = mergeBuiltIns(base)
        if (stored == null || merged != base) runCatching { write(merged) }
        return merged
    }

    private fun mergeBuiltIns(file: DirectorPresetFile): DirectorPresetFile {
        val builtIns = DirectorPresets.builtIn()
        val missing = builtIns.filter { builtIn ->
            builtIn.id !in file.hiddenBuiltInIds && file.presets.none { it.id == builtIn.id }
        }
        if (missing.isEmpty()) return file
        return file.copy(presets = missing + file.presets)
    }

    private fun decode(source: File): DirectorPresetFile {
        require(source.length() <= 4L * 1024 * 1024) { "导演预设文件超过上限" }
        val parsed = json.decodeFromString(DirectorPresetFile.serializer(), source.readText(Charsets.UTF_8))
        require(parsed.schemaVersion == 1) { "不支持导演预设 schemaVersion=${parsed.schemaVersion}" }
        require(parsed.presets.map { it.id }.distinct().size == parsed.presets.size) { "导演预设 ID 重复" }
        return parsed
    }

    private fun write(file: DirectorPresetFile) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建导演预设目录" }
        if (stateFile.exists()) runCatching { stateFile.copyTo(backupFile, overwrite = true) }
        val temporary = File(directory, "director-presets-v1.json.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(json.encodeToString(DirectorPresetFile.serializer(), file).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        Files.move(temporary.toPath(), stateFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
        fun privateStorage(directory: File): DirectorPresetStore = DirectorPresetStore(directory)
    }
}
