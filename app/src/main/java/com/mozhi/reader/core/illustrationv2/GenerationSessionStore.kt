package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
data class GenerationSessionDocument(val schemaVersion: Int = 1, val sessions: List<GenerationSession>,
    val warnings: List<String> = emptyList())

data class SessionStoreLoad(val sessions: List<GenerationSession>, val warnings: List<String> = emptyList())

class GenerationSessionStore(private val file: File) {
    suspend fun load(): SessionStoreLoad = withContext(Dispatchers.IO) { processMutex.withLock { read() } }

    suspend fun update(transform: (List<GenerationSession>) -> List<GenerationSession>): SessionStoreLoad =
        withContext(Dispatchers.IO) {
            processMutex.withLock {
                val loaded = read()
                val sessions = transform(loaded.sessions)
                write(sessions, loaded.warnings)
                loaded.copy(sessions = sessions)
            }
        }

    private fun decode(source: File): GenerationSessionDocument {
        require(source.length() <= 32L * 1024 * 1024) { "会话文件超过上限" }
        val document = codec.decodeFromString<GenerationSessionDocument>(source.readText())
        check(document.schemaVersion == 1) { "不支持会话 schemaVersion=${document.schemaVersion}，请使用匹配版本" }
        require(document.sessions.map { it.id }.distinct().size == document.sessions.size)
        return document
    }

    private fun read(): SessionStoreLoad {
        if (!file.exists()) return SessionStoreLoad(emptyList())
        try {
            val document = decode(file)
            return SessionStoreLoad(document.sessions, document.warnings)
        } catch (unsupported: IllegalStateException) {
            throw unsupported
        } catch (damaged: Exception) {
            val backup = File(file.parentFile, "${file.name}.bak")
            val recovered = if (backup.exists()) runCatching { decode(backup) }.getOrNull() else null
            val quarantine = File(file.parentFile, "${file.name}.corrupt-${System.nanoTime()}")
            Files.copy(file.toPath(), quarantine.toPath())
            val sessions = recovered?.sessions.orEmpty().map { session -> session.copy(status = SessionStatus.INTERRUPTED,
                currentShotId = null, shots = session.shots.map { shot ->
                    val versions = shot.versions.map { version ->
                        if (version.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED)) version
                        else version.copy(status = ShotStatus.UNKNOWN, error = "损坏快照恢复，必须人工核对是否已发送。")
                    }
                    shot.copy(versions = versions, status = versions.firstOrNull { it.id == shot.activeVersionId }?.status ?: shot.status)
                }) }
            val warnings = listOf(
                "会话文件损坏，已保留 ${quarantine.name}；" +
                    if (recovered != null) "已恢复上次快照，所有未完成版本须人工核对，不会自动续画。" else "未找到可恢复快照，请保留损坏文件。")
            write(sessions, warnings)
            return SessionStoreLoad(sessions, warnings)
        }
    }

    private fun write(sessions: List<GenerationSession>, warnings: List<String>) {
        check(file.parentFile?.let { it.isDirectory || it.mkdirs() } != false)
        val temporary = File(file.parentFile, "${file.name}.tmp")
        val bytes = codec.encodeToString(GenerationSessionDocument(sessions = sessions, warnings = warnings)).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 32 * 1024 * 1024) { "会话文件超过上限" }
        FileOutputStream(temporary).use { output -> output.write(bytes); output.fd.sync() }
        if (file.isFile && runCatching { decode(file) }.isSuccess) {
            Files.copy(file.toPath(), File(file.parentFile, "${file.name}.bak").toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private companion object {
        val processMutex = Mutex()
        val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
