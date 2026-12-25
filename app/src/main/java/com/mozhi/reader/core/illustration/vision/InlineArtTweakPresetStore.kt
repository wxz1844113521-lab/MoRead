package com.mozhi.reader.core.illustration.vision

import android.content.Context
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Category for quick partial in-place illustration tweaks. */
@Serializable
enum class InlineArtTweakKind {
    COMPOSITION,
    EXPRESSION
}

/** One reusable quick-tweak preset (composition or expression) for reader inline illustrations. */
@Serializable
data class InlineArtTweakPreset(
    val id: String,
    val kind: InlineArtTweakKind,
    val name: String,
    val instruction: String,
    val builtIn: Boolean = false,
    val updatedAt: Long = 0L
)

/**
 * Crash-safe JSON store for user-defined quick composition/expression presets.
 * Persists to private app storage (`files/nai-vision/inline-art-tweak-presets-v1.json`)
 * via [AtomicFileStore] without modifying Room schemas.
 */
class InlineArtTweakPresetStore(private val file: File) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    private data class StoreFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val presets: List<InlineArtTweakPreset> = emptyList()
    )

    fun loadAll(): List<InlineArtTweakPreset> = AtomicFileStore.withFileLock(file) {
        read().presets
    }

    fun customPresets(kind: InlineArtTweakKind): List<InlineArtTweakPreset> =
        loadAll().filter { it.kind == kind && !it.builtIn }

    /**
     * Adds a user-defined preset for [kind]. Leading/trailing whitespace is trimmed; blank names
     * are rejected, and blank instructions fall back to the trimmed name.
     */
    fun addCustom(
        kind: InlineArtTweakKind,
        name: String,
        instruction: String
    ): InlineArtTweakPreset = AtomicFileStore.withFileLock(file) {
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "自定义预设名称不能为空" }
        val cleanInstruction = instruction.trim().ifBlank { cleanName }
        val current = read()
        val maxStamp = current.presets.maxOfOrNull { it.updatedAt } ?: 0L
        val stamp = maxOf(System.currentTimeMillis(), maxStamp + 1L)
        val created = InlineArtTweakPreset(
            id = "custom-${UUID.randomUUID()}",
            kind = kind,
            name = cleanName,
            instruction = cleanInstruction,
            builtIn = false,
            updatedAt = stamp
        )
        write(current.copy(presets = current.presets + created))
        created
    }

    /** Deletes a user-defined preset by [id]. Built-in entries cannot be deleted. */
    fun deleteCustom(id: String): Boolean = AtomicFileStore.withFileLock(file) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return@withFileLock false
        val current = read()
        val target = current.presets.firstOrNull { it.id == cleanId } ?: return@withFileLock false
        if (target.builtIn) return@withFileLock false
        write(current.copy(presets = current.presets.filterNot { it.id == cleanId }))
        true
    }

    private fun read(): StoreFile {
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(file) { target ->
                json.decodeFromString(StoreFile.serializer(), target.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: return StoreFile()
        val cleaned = loaded.presets
            .map(::sanitize)
            .filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
            .distinctBy { it.id }
        return StoreFile(schemaVersion = SCHEMA_VERSION, presets = cleaned)
    }

    private fun write(value: StoreFile) {
        val payload = json.encodeToString(
            StoreFile.serializer(),
            value.copy(schemaVersion = SCHEMA_VERSION)
        )
        AtomicFileStore.writeText(file, payload)
    }

    private fun sanitize(preset: InlineArtTweakPreset): InlineArtTweakPreset {
        val cleanName = preset.name.trim()
        val cleanInstruction = preset.instruction.trim().ifBlank { cleanName }
        return preset.copy(
            id = preset.id.trim(),
            name = cleanName,
            instruction = cleanInstruction
        )
    }

    companion object {
        const val SCHEMA_VERSION = 1
        private const val DEFAULT_RELATIVE_PATH = "nai-vision/inline-art-tweak-presets-v1.json"

        fun forContext(context: Context): InlineArtTweakPresetStore =
            InlineArtTweakPresetStore(File(context.filesDir, DEFAULT_RELATIVE_PATH))

        fun forFile(file: File): InlineArtTweakPresetStore =
            InlineArtTweakPresetStore(file)
    }
}
