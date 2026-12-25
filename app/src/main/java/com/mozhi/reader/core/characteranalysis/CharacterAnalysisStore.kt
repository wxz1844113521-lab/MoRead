package com.mozhi.reader.core.characteranalysis

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object SuggestionFields {
    const val APPEARANCE = "appearance"
    const val DESCRIPTION = "description"
    val all = setOf(APPEARANCE, DESCRIPTION)
}

@Serializable
enum class SuggestionStatus { PENDING, ACCEPTED, REJECTED }

/** One field-level change proposed by automatic chapter analysis; nothing applies until accepted. */
@Serializable
data class CharacterSuggestion(
    val id: String,
    val bookId: Long,
    val characterKey: String?,
    val name: String,
    val field: String,
    val oldValue: String,
    val newValue: String,
    val sourceChapterStart: Int,
    val sourceChapterEnd: Int,
    val status: SuggestionStatus = SuggestionStatus.PENDING,
    val createdAt: Long = 0,
    val newAppearanceTags: String = ""
)

@Serializable
data class AutoAnalysisSettings(
    val enabled: Boolean = true,
    val allowMobileNetwork: Boolean = true
)

/** Per-book override; null fields inherit the global default. */
@Serializable
data class BookAutoAnalysisOverride(
    val enabled: Boolean? = null,
    val allowMobileNetwork: Boolean? = null
) {
    fun resolve(global: AutoAnalysisSettings) = AutoAnalysisSettings(
        enabled = enabled ?: global.enabled,
        allowMobileNetwork = allowMobileNetwork ?: global.allowMobileNetwork
    )
}

@Serializable
data class BookAnalysisState(
    /** Highest chapter index already included in a completed analysis; -1 means none. */
    val analyzedThroughChapter: Int = -1,
    /** Completed chapters waiting to be analyzed, sorted ascending. */
    val backlogChapters: List<Int> = emptyList(),
    val paused: Boolean = false,
    val lastRunAt: Long = 0
)

@Serializable
data class CharacterAnalysisDocument(
    val schemaVersion: Int = 1,
    val settings: AutoAnalysisSettings = AutoAnalysisSettings(),
    val bookOverrides: Map<Long, BookAutoAnalysisOverride> = emptyMap(),
    val books: Map<Long, BookAnalysisState> = emptyMap(),
    val suggestions: List<CharacterSuggestion> = emptyList(),
    /** bookId -> normalized character name -> [CharacterRole.wire], filled automatically by the analyzer. */
    val characterRoles: Map<Long, Map<String, String>> = emptyMap(),
    /** bookId -> characterKey/name -> English Danbooru appearance tags preserved alongside Chinese UI appearance. */
    val characterAppearanceTags: Map<Long, Map<String, String>> = emptyMap()
) {
    fun settingsFor(bookId: Long): AutoAnalysisSettings = bookOverrides[bookId]?.resolve(settings) ?: settings
    fun pendingFor(bookId: Long): List<CharacterSuggestion> =
        suggestions.filter { it.bookId == bookId && it.status == SuggestionStatus.PENDING }
    fun stateFor(bookId: Long): BookAnalysisState = books[bookId] ?: BookAnalysisState()
    fun rolesFor(bookId: Long): Map<String, CharacterRole> = characterRoles[bookId].orEmpty()
        .mapNotNull { (name, raw) -> CharacterRole.fromWire(raw)?.let { name.trim() to it } }
        .toMap()
    fun appearanceTagsFor(bookId: Long): Map<String, String> = characterAppearanceTags[bookId].orEmpty()
}

/** Durable JSON store for analysis cursor, backlog, settings and pending suggestions. */
class CharacterAnalysisStore(private val file: File) {
    suspend fun load(): CharacterAnalysisDocument = withContext(Dispatchers.IO) { mutex.withLock { read() } }

    suspend fun update(transform: (CharacterAnalysisDocument) -> CharacterAnalysisDocument): CharacterAnalysisDocument =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = transform(read())
                write(updated)
                updated
            }
        }

    private fun read(): CharacterAnalysisDocument {
        if (!file.exists()) return CharacterAnalysisDocument()
        val document = runCatching { codec.decodeFromString<CharacterAnalysisDocument>(file.readText()) }.getOrElse {
            val quarantine = File(file.parentFile, "${file.name}.corrupt-${System.nanoTime()}")
            runCatching { Files.copy(file.toPath(), quarantine.toPath()) }
            val backup = File(file.parentFile, "${file.name}.bak")
            val restored = if (backup.isFile) {
                runCatching { codec.decodeFromString<CharacterAnalysisDocument>(backup.readText()) }
                    .getOrNull()
                    ?.takeIf { it.schemaVersion == 1 }
            } else null
            return restored ?: CharacterAnalysisDocument()
        }
        check(document.schemaVersion == 1) { "不支持角色分析 schemaVersion=${document.schemaVersion}" }
        return document
    }

    private fun write(document: CharacterAnalysisDocument) {
        check(file.parentFile?.let { it.isDirectory || it.mkdirs() } != false)
        val temporary = File(file.parentFile, "${file.name}.tmp")
        val bytes = codec.encodeToString(document).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16 * 1024 * 1024) { "角色分析记录超过上限" }
        FileOutputStream(temporary).use { output -> output.write(bytes); output.fd.sync() }
        if (file.isFile) {
            runCatching { Files.copy(file.toPath(), File(file.parentFile, "${file.name}.bak").toPath(),
                StandardCopyOption.REPLACE_EXISTING) }
        }
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        val mutex = Mutex()
        val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
