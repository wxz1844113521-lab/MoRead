package com.mozhi.reader.feature.illustrationexport.portable

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class PortableBookPackage(
    val manifest: PortableBookManifest,
    val book: PortableBookConfiguration,
    val characters: List<PortableCharacter> = emptyList(),
    val illustrations: List<PortableIllustration> = emptyList()
)

@Serializable
data class PortableBookManifest(
    val format: String = FORMAT,
    val formatVersion: Int = FORMAT_VERSION,
    val schemaVersion: Int = SCHEMA_VERSION,
    val exportedAtEpochMillis: Long,
    val sourceTitle: String,
    val files: List<PortableArchiveFile>
) {
    companion object {
        const val FORMAT = "moread-single-book"
        const val FORMAT_VERSION = 1
        const val SCHEMA_VERSION = 2
        const val MANIFEST_PATH = "manifest.json"
        const val CONFIGURATION_PATH = "book.json"
    }
}

@Serializable
data class PortableArchiveFile(
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
    val mediaType: String
)

@Serializable
data class PortableBookConfiguration(
    val title: String,
    val visualStyleTags: List<String> = emptyList(),
    val negativeStyleTags: List<String> = emptyList(),
    val palette: List<String> = emptyList(),
    val generationPreset: PortableGenerationPreset? = null
)

@Serializable
data class PortableGenerationPreset(
    val modelFamily: String,
    val width: Int,
    val height: Int,
    val steps: Int,
    val scale: Double,
    val sampler: String,
    val noiseSchedule: String,
    val qualityTags: List<String> = emptyList()
)

@Serializable
data class PortableCharacter(
    val portableKey: String,
    val displayName: String,
    val aliases: List<String> = emptyList(),
    val notes: String = "",
    val looks: List<PortableCharacterLook> = emptyList()
)

@Serializable
data class PortableCharacterLook(
    val portableId: String,
    val label: String,
    val sinceChapter: Int,
    val untilChapterExclusive: Int? = null,
    val features: Map<String, String>,
    val referenceAssetPaths: List<String> = emptyList()
)

@Serializable
data class PortableIllustration(
    val portableId: String,
    val chapterIndex: Int?,
    val displayName: String,
    val prompt: String,
    val assetPath: String,
    val mediaType: String
)

object PortableBookPackageCodec {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun encode(value: PortableBookPackage): String {
        validate(value)
        return json.encodeToString(PortableBookPackage.serializer(), value)
    }

    fun decode(source: String): PortableBookPackage {
        val value = try {
            json.decodeFromString(PortableBookPackage.serializer(), source)
        } catch (error: SerializationException) {
            throw IllegalArgumentException("Unsupported or malformed MoRead book package.", error)
        }
        validate(value)
        return value
    }

    fun validate(value: PortableBookPackage) {
        require(value.manifest.format == PortableBookManifest.FORMAT) { "Unsupported package format." }
        require(value.manifest.formatVersion == PortableBookManifest.FORMAT_VERSION) { "Unsupported package format version." }
        require(value.manifest.schemaVersion == PortableBookManifest.SCHEMA_VERSION) { "Unsupported package schema version." }
        require(value.book.title.isNotBlank()) { "Book title is required." }
        require(value.manifest.sourceTitle.isNotBlank()) { "Source title is required." }
        require(value.manifest.exportedAtEpochMillis >= 0)
        val declaredPaths = PortableArchivePaths.validate(value.manifest.files)
        require(PortableBookManifest.CONFIGURATION_PATH in declaredPaths) { "Package is missing book.json." }
        require(PortableBookManifest.MANIFEST_PATH !in declaredPaths) {
            "manifest.json is the archive index and cannot list itself."
        }
        val assets = buildList {
            value.characters.flatMap { it.looks }.forEach { addAll(it.referenceAssetPaths) }
            value.illustrations.forEach { add(it.assetPath) }
        }
        assets.forEach { path ->
            require(path in declaredPaths) { "Asset is not declared in the manifest: $path" }
            require(path.startsWith("assets/")) { "Assets must be stored below assets/." }
        }
        require(value.characters.map { it.portableKey }.distinct().size == value.characters.size) {
            "Character portable keys must be unique."
        }
    }
}
