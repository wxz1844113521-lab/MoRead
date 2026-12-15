package com.mozhi.reader.core.worldbook

import android.content.Context
import com.mozhi.reader.ai.worldbook.*
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class WorldbookLibrary(
    val documents: List<WorldbookDocument> = emptyList(),
    val mountedByBook: Map<String, String> = emptyMap(),
    val version: Long = 0,
    val schemaVersion: Int = 1,
    val warning: String? = null
)

class WorldbookRepository(
    private val directory: File,
    private val publish: (File, File) -> Unit = { temporary, target ->
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
) {
    private val stateFile = File(directory, "worldbooks.json")
    private val backupFile = File(directory, "worldbooks.backup.json")
    private val lock = locks.computeIfAbsent(stateFile.canonicalPath) { ReentrantLock() }
    private val json = Json { encodeDefaults = true }

    fun list(): WorldbookLibrary = lock.withLock { readState() }

    fun import(text: String, sourceName: String): WorldbookDocument = lock.withLock {
        val document = WorldbookParser.parse(text, sourceName).document
        val state = readState()
        require(state.documents.none { it.id == document.id }) { "此规则集已导入，请直接选择已有规则集" }
        writeState(state.copy(documents = state.documents + document, version = state.version + 1))
        document
    }

    fun setEntryEnabled(documentId: String, entryId: String, enabled: Boolean) = editEntry(documentId, entryId) {
        it.copy(enabled = enabled)
    }

    fun setEntryStage(documentId: String, entryId: String, stage: WorldbookStage) = editEntry(documentId, entryId) {
        it.copy(stage = stage)
    }

    fun setUseAsConstant(documentId: String, entryId: String, accepted: Boolean) = editEntry(documentId, entryId) {
        it.copy(useAsConstant = accepted)
    }

    fun bindVariable(documentId: String, entryId: String, variable: String, value: String?) = editEntry(documentId, entryId) {
        val bindings = it.variableBindings.toMutableMap()
        if (value == null) bindings.remove(variable) else bindings[variable] = value
        it.copy(variableBindings = bindings)
    }

    fun setMounted(bookId: String, documentId: String?) = lock.withLock {
        val state = readState()
        require(documentId == null || state.documents.any { it.id == documentId }) { "规则集不存在" }
        val mounts = state.mountedByBook.toMutableMap()
        if (documentId == null) mounts.remove(bookId) else mounts[bookId] = documentId
        writeState(state.copy(mountedByBook = mounts, version = state.version + 1))
    }

    fun preview(bookId: String, documentId: String, bindings: Map<String, String> = emptyMap()): EffectiveWorldbookSnapshot = lock.withLock {
        val state = readState()
        val document = state.documents.firstOrNull { it.id == documentId }
            ?: throw IllegalArgumentException("规则集不存在")
        WorldbookEffectiveEngine.preview(document, state.version, state.mountedByBook[bookId] == documentId, bindings)
    }

    fun recoverFromBackup(): WorldbookLibrary = lock.withLock {
        val restored = decode(backupFile)
        preserveDamagedFile()
        atomicWrite(stateFile, json.encodeToString(WorldbookLibrary.serializer(), restored))
        restored.copy(warning = "已从上次成功保存的备份恢复；最后一次修改可能需要重新填写")
    }

    private fun editEntry(documentId: String, entryId: String, transform: (WorldbookEntry) -> WorldbookEntry) = lock.withLock {
        val state = readState()
        val document = state.documents.firstOrNull { it.id == documentId } ?: error("规则集不存在")
        require(document.entries.any { it.id == entryId }) { "规则不存在" }
        val updated = document.copy(entries = document.entries.map { if (it.id == entryId) transform(it) else it })
        writeState(state.copy(documents = state.documents.map { if (it.id == documentId) updated else it },
            version = state.version + 1))
    }

    private fun readState(): WorldbookLibrary {
        if (!stateFile.exists()) return if (backupFile.exists()) {
            WorldbookLibrary(warning = "主规则文件缺失；可显式从备份恢复")
        } else WorldbookLibrary()
        return runCatching { decode(stateFile) }.getOrElse {
            WorldbookLibrary(warning = "私有规则文件损坏或版本不兼容；原文件已保留，请显式从备份恢复或导出排查")
        }
    }

    private fun decode(file: File): WorldbookLibrary {
        val text = file.readText(Charsets.UTF_8)
        val root = json.parseToJsonElement(text).jsonObject
        require(root.keys.containsAll(setOf("schemaVersion", "documents", "mountedByBook", "version")))
        val state = json.decodeFromString(WorldbookLibrary.serializer(), text)
        require(state.schemaVersion == 1 && state.documents.all { it.schemaVersion == 1 }) { "存储版本不受支持" }
        require(state.documents.map { it.id }.distinct().size == state.documents.size)
        require(state.mountedByBook.values.all { mounted -> state.documents.any { it.id == mounted } })
        state.documents.forEach { document ->
            val original = WorldbookParser.parse(document.sourceRoot.toString(), document.sourceName).document
            require(document.entries.map { it.id } == original.entries.map { it.id })
            require(document.entries.zip(original.entries).all { (stored, parsed) ->
                stored.rawFields == parsed.rawFields && stored.content == parsed.content &&
                    stored.sourceEnabled == parsed.sourceEnabled
            })
        }
        return state
    }

    private fun writeState(state: WorldbookLibrary) {
        check(state.warning == null) { state.warning.orEmpty() }
        if (stateFile.exists()) {
            decode(stateFile)
            atomicWrite(backupFile, stateFile.readText(Charsets.UTF_8))
        }
        atomicWrite(stateFile, json.encodeToString(WorldbookLibrary.serializer(), state))
    }

    private fun preserveDamagedFile() {
        if (stateFile.exists()) {
            stateFile.copyTo(File(directory, "worldbooks.damaged.${System.nanoTime()}.json"))
        }
    }

    private fun atomicWrite(target: File, text: String) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建私有规则目录" }
        val temporary = File.createTempFile("worldbooks.", ".tmp", directory)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            publish(temporary, target)
        } finally {
            temporary.delete()
        }
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
        fun privateStorage(context: Context): WorldbookRepository =
            WorldbookRepository(File(context.applicationContext.filesDir, "nai-worldbooks"))
    }
}
