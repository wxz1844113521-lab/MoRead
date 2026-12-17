package com.mozhi.reader.feature.illustrationexport.portable

import java.util.Locale

object PortableArchivePaths {
    private val sha256Pattern = Regex("[0-9a-f]{64}")

    fun validate(files: List<PortableArchiveFile>): Set<String> {
        val canonical = HashSet<String>()
        val paths = LinkedHashSet<String>()
        val pathSet = HashSet<String>()
        files.forEach { file ->
            val path = file.path
            require(path.isNotBlank()) { "Archive path cannot be blank." }
            require(path.length <= MAX_PATH_LENGTH) { "Archive path is too long." }
            require('\u0000' !in path) { "Archive path contains a NUL character." }
            require('\\' !in path) { "Archive paths must use forward slashes." }
            require(!path.startsWith('/')) { "Absolute archive paths are forbidden." }
            require(!Regex("^[A-Za-z]:").containsMatchIn(path)) { "Drive-qualified archive paths are forbidden." }
            val segments = path.split('/')
            require(segments.all { it.isNotBlank() && it != "." && it != ".." }) {
                "Archive path contains an unsafe segment: $path"
            }
            require(file.sizeBytes >= 0) { "Archive file size cannot be negative." }
            require(sha256Pattern.matches(file.sha256)) { "Archive entry must have a lowercase SHA-256 digest." }
            require(file.mediaType.isNotBlank()) { "Archive entry media type is required." }
            val folded = path.lowercase(Locale.ROOT)
            require(canonical.add(folded)) { "Archive paths must be unique ignoring case: $path" }
            val parents = (0 until segments.lastIndex).map { index ->
                segments.take(index + 1).joinToString("/").lowercase(Locale.ROOT)
            }
            require(parents.none(pathSet::contains)) { "Archive file cannot also be a directory: $path" }
            require(canonical.none { existing -> existing.startsWith("$folded/") }) {
                "Archive file cannot replace a directory containing other entries: $path"
            }
            paths.add(path)
            pathSet.add(folded)
        }
        return paths
    }

    private const val MAX_PATH_LENGTH = 512
}
