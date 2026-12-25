package com.mozhi.reader.core.illustrationv2

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class GenerationSessionDocument(val schemaVersion: Int = 1, val sessions: List<GenerationSession>,
    val warnings: List<String> = emptyList())

data class SessionStoreLoad(val sessions: List<GenerationSession>, val warnings: List<String> = emptyList())

class GenerationSessionStore(
    private val file: File,
    private val maxSessions: Int = GenerationSessionPruner.DEFAULT_MAX_SESSIONS,
    private val completedMaxAgeMs: Long = GenerationSessionPruner.DEFAULT_COMPLETED_MAX_AGE_MS
) {
    /** Exposed internally so repositories can co-locate their audit log beside the session file. */
    internal val storageFile: File get() = file
    private val fileKey: String = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    /** Shared in-process revision stream keyed by canonical file path; increments after every persisted write. */
    val revisions: StateFlow<Long> = revisionFlowFor(fileKey).asStateFlow()
    private var verifiedLength: Long = -1L
    private var verifiedModified: Long = -1L
    internal var backupDecodeCountForTest: Int = 0
        private set
    internal var decodeCountForTest: Int = 0
        private set

    suspend fun load(): SessionStoreLoad = withContext(Dispatchers.IO) { processMutex.withLock { read() } }

    suspend fun update(transform: (List<GenerationSession>) -> List<GenerationSession>): SessionStoreLoad =
        withContext(Dispatchers.IO) {
            processMutex.withLock {
                val loaded = read()
                val sessions = GenerationSessionPruner.prune(
                    sessions = transform(loaded.sessions),
                    maxSessions = maxSessions,
                    completedMaxAgeMs = completedMaxAgeMs
                )
                write(sessions, loaded.warnings)
                loaded.copy(sessions = sessions)
            }
        }

    private fun decode(source: File): GenerationSessionDocument {
        require(source.length() <= 32L * 1024 * 1024) { "会话文件超过上限" }
        decodeCountForTest++
        val document = codec.decodeFromString<GenerationSessionDocument>(source.readText())
        check(document.schemaVersion == 1) { "不支持会话 schemaVersion=${document.schemaVersion}，请使用匹配版本" }
        require(document.sessions.map { it.id }.distinct().size == document.sessions.size)
        return document
    }

    private fun read(): SessionStoreLoad {
        if (!file.exists()) {
            fileCaches.remove(fileKey)
            recordVerified(file)
            return SessionStoreLoad(emptyList())
        }
        val currentLength = file.length()
        val currentModified = file.lastModified()
        val cached = fileCaches[fileKey]
        if (cached != null && cached.length == currentLength && cached.lastModified == currentModified) {
            return cached.load
        }
        try {
            val document = decode(file)
            val loaded = SessionStoreLoad(document.sessions, document.warnings)
            recordVerified(file)
            fileCaches[fileKey] = CachedSnapshot(verifiedLength, verifiedModified, loaded)
            return loaded
        } catch (unsupported: IllegalStateException) {
            fileCaches.remove(fileKey)
            throw unsupported
        } catch (damaged: Exception) {
            fileCaches.remove(fileKey)
            verifiedLength = -1L
            verifiedModified = -1L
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
        val bytes = codec.encodeToString(GenerationSessionDocument(sessions = sessions, warnings = warnings)).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 32 * 1024 * 1024) { "会话文件超过上限" }
        AtomicFileStore.writeBytes(
            target = file,
            bytes = bytes,
            backupFile = File(file.parentFile, "${file.name}.bak"),
            shouldBackup = { existing ->
                if (existing.length() == verifiedLength && existing.lastModified() == verifiedModified && verifiedLength >= 0L) {
                    true
                } else {
                    backupDecodeCountForTest++
                    runCatching { decode(existing) }.isSuccess
                }
            }
        )
        recordVerified(file)
        fileCaches[fileKey] = CachedSnapshot(
            length = verifiedLength,
            lastModified = verifiedModified,
            load = SessionStoreLoad(sessions, warnings)
        )
        revisionFlowFor(fileKey).update { it + 1L }
    }

    private fun recordVerified(target: File) {
        if (target.exists()) {
            verifiedLength = target.length()
            verifiedModified = target.lastModified()
        } else {
            verifiedLength = -1L
            verifiedModified = -1L
        }
    }

    private data class CachedSnapshot(
        val length: Long,
        val lastModified: Long,
        val load: SessionStoreLoad
    )

    private companion object {
        val processMutex = Mutex()
        val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val fileRevisions = ConcurrentHashMap<String, MutableStateFlow<Long>>()
        val fileCaches = ConcurrentHashMap<String, CachedSnapshot>()

        fun revisionFlowFor(key: String): MutableStateFlow<Long> =
            fileRevisions.computeIfAbsent(key) { MutableStateFlow(0L) }
    }
}
