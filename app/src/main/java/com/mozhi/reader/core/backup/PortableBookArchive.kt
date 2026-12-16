package com.mozhi.reader.core.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class PortableBookMetadata(
    val stableBookId: String,
    val sourceFingerprint: String,
    val title: String,
    val author: String = "",
    val schemaVersion: Int = PortableBookArchive.CURRENT_SCHEMA_VERSION,
    val configurationJson: String = "{}"
)

@Serializable
data class PortableBookResource(
    val id: String,
    val path: String,
    val mediaType: String,
    val byteLength: Long,
    val sha256: String,
    val role: String
)

@Serializable
data class PortableBookIllustration(
    val resourceId: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val displayName: String = "",
    val altText: String = ""
)

@Serializable
data class PortableBookManifest(
    val format: String = PortableBookArchive.FORMAT,
    val schemaVersion: Int,
    val stableBookId: String,
    val sourceFingerprint: String,
    val title: String,
    val author: String,
    val configurationJson: String,
    val coverResourceId: String? = null,
    val illustrations: List<PortableBookIllustration> = emptyList(),
    val resources: List<PortableBookResource>
)

data class PortableBookArchiveInput(
    val metadata: PortableBookMetadata,
    val coverResourceId: String? = null,
    val illustrations: List<PortableBookIllustration> = emptyList(),
    val resources: List<PortableBookArchiveInputResource>
)

data class PortableBookArchiveInputResource(
    val id: String,
    val path: String,
    val mediaType: String,
    val role: String,
    val bytes: ByteArray = byteArrayOf(),
    val file: File? = null
)

data class ParsedPortableBookArchive(
    val manifest: PortableBookManifest,
    val resourceBytes: Map<String, ByteArray>
)

object PortableBookArchive {
    const val FORMAT = "com.mozhi.reader.portable-book"
    const val CURRENT_SCHEMA_VERSION = 1
    const val MANIFEST_PATH = "manifest.json"
    private const val MAX_ENTRIES = 2_000
    internal const val MAX_RESOURCE_BYTES = 16L * 1024 * 1024
    internal const val MAX_ARCHIVE_EXPANDED_BYTES = 64L * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 2L * 1024 * 1024
    private val JSON = Json { ignoreUnknownKeys = false; encodeDefaults = true }

    fun write(input: PortableBookArchiveInput, output: OutputStream) {
        val resources = describeInput(input)
        val manifest = input.metadata.let { metadata ->
            PortableBookManifest(schemaVersion = metadata.schemaVersion, stableBookId = metadata.stableBookId,
                sourceFingerprint = metadata.sourceFingerprint, title = metadata.title, author = metadata.author,
                configurationJson = metadata.configurationJson, coverResourceId = input.coverResourceId,
                illustrations = input.illustrations, resources = resources.map(ResourceDescriptor::resource))
        }
        val manifestBytes = JSON.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        require(resources.sumOf { it.resource.byteLength } + manifestBytes.size <= MAX_ARCHIVE_EXPANDED_BYTES) {
            "portable archive exceeds expanded size limit"
        }
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_PATH))
            zip.write(manifestBytes)
            zip.closeEntry()
            resources.forEach { descriptor ->
                zip.putNextEntry(ZipEntry("resources/${descriptor.resource.path}"))
                descriptor.writeVerifiedTo(zip)
                zip.closeEntry()
            }
        }
    }

    fun write(input: PortableBookArchiveInput, outputFile: File): File {
        outputFile.parentFile?.mkdirs()
        try {
            outputFile.outputStream().buffered().use { write(input, it) }
        } catch (error: Throwable) {
            outputFile.delete()
            throw error
        }
        return outputFile
    }

    fun read(input: InputStream): ParsedPortableBookArchive {
        val archive = readArchive(input, retainResourceBytes = true)
        return ParsedPortableBookArchive(archive.manifest, archive.resourceBytes)
    }

    fun inspect(input: InputStream): PortableBookManifest = readArchive(input, retainResourceBytes = false).manifest

    private fun readArchive(input: InputStream, retainResourceBytes: Boolean): ArchiveReadResult {
        val entries = linkedMapOf<String, ByteArray>()
        val observed = linkedMapOf<String, ObservedResource>()
        var expanded = 0L
        ZipInputStream(input).use { zip ->
            var entryCount = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ENTRIES) { "portable archive contains too many entries" }
                require(!entry.isDirectory && isSafeZipEntry(entry.name)) { "portable archive contains an unsafe path" }
                require(entry.name != MANIFEST_PATH || MANIFEST_PATH !in entries) { "portable archive contains duplicate entries" }
                require(entry.name == MANIFEST_PATH || entry.name.removePrefix("resources/") !in observed) {
                    "portable archive contains duplicate entries"
                }
                val remaining = (MAX_ARCHIVE_EXPANDED_BYTES - expanded).coerceAtLeast(0)
                val perEntryLimit = if (entry.name == MANIFEST_PATH) MAX_MANIFEST_BYTES else MAX_RESOURCE_BYTES
                val result = readEntry(zip, minOf(perEntryLimit, remaining), retainResourceBytes || entry.name == MANIFEST_PATH)
                expanded += result.size
                require(expanded <= MAX_ARCHIVE_EXPANDED_BYTES) { "portable archive exceeds expanded size limit" }
                if (entry.name == MANIFEST_PATH) {
                    entries[entry.name] = requireNotNull(result.bytes)
                } else {
                    observed[entry.name.removePrefix("resources/")] = ObservedResource(result.size, result.sha256, result.bytes)
                }
                zip.closeEntry()
            }
        }
        val manifestBytes = entries.remove(MANIFEST_PATH) ?: error("portable archive is missing manifest")
        val manifest = try {
            JSON.decodeFromString<PortableBookManifest>(manifestBytes.toString(Charsets.UTF_8))
        } catch (error: SerializationException) {
            throw IllegalArgumentException("portable archive manifest is invalid", error)
        }
        validateManifest(manifest)
        val expectedPaths = manifest.resources.map { "resources/${it.path}" }.toSet()
        require(observed.keys.map { "resources/$it" }.toSet() == expectedPaths) {
            "portable archive resources do not match manifest"
        }
        val resourceBytes = manifest.resources.mapNotNull { resource ->
            val resourceEntry = requireNotNull(observed[resource.path])
            require(resourceEntry.size == resource.byteLength) { "resource length mismatch: ${resource.id}" }
            require(resourceEntry.sha256 == resource.sha256) { "resource digest mismatch: ${resource.id}" }
            resourceEntry.bytes?.let { resource.id to it }
        }.toMap()
        return ArchiveReadResult(manifest, resourceBytes)
    }

    private fun describeInput(input: PortableBookArchiveInput): List<ResourceDescriptor> {
        val metadata = input.metadata
        require(metadata.schemaVersion == CURRENT_SCHEMA_VERSION) { "unsupported portable book schema version" }
        require(metadata.stableBookId.isNotBlank() && metadata.sourceFingerprint.isNotBlank() && metadata.title.isNotBlank()) {
            "portable book identity and title are required"
        }
        validateConfiguration(metadata.configurationJson)
        require(input.resources.size <= MAX_ENTRIES - 1) { "portable archive contains too many resources" }
        require(input.resources.map { it.id }.all(String::isNotBlank) &&
            input.resources.map { it.id }.distinct().size == input.resources.size) { "resource IDs must be unique" }
        require(input.resources.map { it.path }.distinct().size == input.resources.size) { "resource paths must be unique" }
        require(noPathPrefixCollisions(input.resources.map { it.path })) { "resource paths conflict" }
        var totalBytes = 0L
        val described = input.resources.map { resource ->
            require(isSafeResourcePath(resource.path)) { "resource path is unsafe" }
            require(resource.mediaType.isNotBlank() && resource.role.isNotBlank()) { "resource media type and role are required" }
            require(resource.file == null || resource.bytes.isEmpty()) { "provide resource bytes or a file, not both" }
            val size = resource.file?.let { file ->
                require(file.isFile) { "resource file does not exist" }
                file.length()
            } ?: resource.bytes.size.toLong()
            require(size <= MAX_RESOURCE_BYTES) { "resource is too large" }
            totalBytes += size
            require(totalBytes <= MAX_ARCHIVE_EXPANDED_BYTES) { "portable archive exceeds expanded size limit" }
            val digest = resource.file?.let { sha256(it, MAX_RESOURCE_BYTES) } ?: sha256(resource.bytes)
            ResourceDescriptor(
                resource = PortableBookResource(resource.id, resource.path, resource.mediaType, size, digest, resource.role),
                source = resource
            )
        }
        val ids = input.resources.map { it.id }.toSet()
        require(input.coverResourceId == null || input.coverResourceId in ids) { "cover references an unknown resource" }
        require(input.illustrations.all { it.resourceId in ids && it.chapterIndex >= 0 && it.charOffset >= 0 }) {
            "illustration references an invalid resource or position"
        }
        return described
    }

    private fun validateManifest(manifest: PortableBookManifest) {
        require(manifest.format == FORMAT) { "not a MoRead portable book archive" }
        require(manifest.schemaVersion == CURRENT_SCHEMA_VERSION) { "unsupported portable book schema version" }
        require(manifest.stableBookId.isNotBlank() && manifest.sourceFingerprint.isNotBlank() && manifest.title.isNotBlank()) {
            "portable book identity and title are required"
        }
        validateConfiguration(manifest.configurationJson)
        require(manifest.resources.size <= MAX_ENTRIES - 1) { "portable archive contains too many resources" }
        require(manifest.resources.map { it.id }.all(String::isNotBlank) &&
            manifest.resources.map { it.id }.distinct().size == manifest.resources.size) { "resource IDs must be unique" }
        require(manifest.resources.map { it.path }.distinct().size == manifest.resources.size) { "resource paths must be unique" }
        require(noPathPrefixCollisions(manifest.resources.map { it.path })) { "resource paths conflict" }
        manifest.resources.forEach { resource ->
            require(isSafeResourcePath(resource.path)) { "resource path is unsafe" }
            require(resource.byteLength in 0..MAX_RESOURCE_BYTES) { "resource length is invalid" }
            require(resource.sha256.matches(Regex("[0-9a-f]{64}"))) { "resource digest is invalid" }
            require(resource.mediaType.isNotBlank() && resource.role.isNotBlank()) { "resource media type and role are required" }
        }
        val ids = manifest.resources.map { it.id }.toSet()
        require(manifest.coverResourceId == null || manifest.coverResourceId in ids) { "cover references an unknown resource" }
        require(manifest.illustrations.all { it.resourceId in ids && it.chapterIndex >= 0 && it.charOffset >= 0 }) {
            "illustration references an invalid resource or position"
        }
    }

    private fun isSafeZipEntry(name: String): Boolean =
        name == MANIFEST_PATH || (name.startsWith("resources/") && isSafeResourcePath(name.removePrefix("resources/")))

    private fun isSafeResourcePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.startsWith('\\') || '\\' in path || ':' in path) return false
        val segments = path.split('/')
        return segments.all { it.isNotBlank() && it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9._-]+")) }
    }

    private fun noPathPrefixCollisions(paths: List<String>): Boolean {
        val pathSet = paths.toSet()
        return paths.none { path ->
            val segments = path.split('/')
            (1 until segments.size).any { count -> segments.take(count).joinToString("/") in pathSet }
        }
    }

    private fun validateConfiguration(value: String) {
        val root = try {
            Json.parseToJsonElement(value)
        } catch (error: SerializationException) {
            throw IllegalArgumentException("portable book configuration is invalid JSON", error)
        }
        require(root is JsonObject) { "portable book configuration must be a JSON object" }
        require(!containsCredentialField(root)) { "portable book configuration must not include credentials" }
    }

    private fun containsCredentialField(value: JsonElement): Boolean = when (value) {
        is JsonObject -> value.any { (key, child) ->
            key.lowercase().replace(Regex("[^a-z0-9]"), "").let {
                it.contains("apikey") || it.contains("token") ||
                    it.contains("password") || it.contains("secret") || it.contains("authorization") ||
                    it.contains("credential")
            } || containsCredentialField(child)
        }
        is JsonArray -> value.any(::containsCredentialField)
        else -> false
    }

    private fun readEntry(input: InputStream, limit: Long, retainBytes: Boolean): EntryReadResult {
        val output = ByteArrayOutputStream()
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "portable archive resource exceeds size limit" }
            digest.update(buffer, 0, count)
            if (retainBytes) output.write(buffer, 0, count)
        }
        return EntryReadResult(total, digest.digest().toHex(), output.toByteArray().takeIf { retainBytes })
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).toHex()

    private fun sha256(file: File, limit: Long): String = file.inputStream().buffered().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "resource is too large" }
            digest.update(buffer, 0, count)
        }
        digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun MessageDigest.toHex(): String = digest().toHex()

    private data class ResourceDescriptor(val resource: PortableBookResource, val source: PortableBookArchiveInputResource) {
        fun writeVerifiedTo(output: OutputStream) {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            val input = source.file?.inputStream()?.buffered()
            if (input == null) {
                output.write(source.bytes)
                digest.update(source.bytes)
                size = source.bytes.size.toLong()
            } else {
                input.use { stream ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= MAX_RESOURCE_BYTES) { "resource is too large" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(size == resource.byteLength && digest.toHex() == resource.sha256) {
                "resource changed while writing: ${resource.id}"
            }
        }
    }

    private data class EntryReadResult(val size: Long, val sha256: String, val bytes: ByteArray?)
    private data class ObservedResource(val size: Long, val sha256: String, val bytes: ByteArray?)
    private data class ArchiveReadResult(val manifest: PortableBookManifest, val resourceBytes: Map<String, ByteArray>)
}
