package com.mozhi.reader.feature.illustrationexport.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PortableArchivePathsTest {
    @Test
    fun acceptsRelativeArchivePaths() {
        val valid = listOf(entry("book.json"), entry("assets/cover.png"))

        assertEquals(setOf("book.json", "assets/cover.png"), PortableArchivePaths.validate(valid))
    }

    @Test
    fun rejectsTraversalAbsoluteAndWindowsPaths() {
        listOf("../outside", "assets/../../outside", "/root/file", "C:/outside", "assets\\cover.png").forEach { path ->
            val entries = listOf(entry("book.json"), entry(path))
            assertThrows(IllegalArgumentException::class.java) { PortableArchivePaths.validate(entries) }
        }
    }

    @Test
    fun rejectsCaseInsensitiveDuplicatePathsAndInvalidDigests() {
        assertThrows(IllegalArgumentException::class.java) {
            PortableArchivePaths.validate(listOf(entry("book.json"), entry("Book.json")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableArchivePaths.validate(listOf(entry("book.json", hash = "not-a-digest")))
        }
    }

    @Test
    fun rejectsFileDirectoryCollisions() {
        assertThrows(IllegalArgumentException::class.java) {
            PortableArchivePaths.validate(listOf(entry("assets"), entry("assets/cover.png")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableArchivePaths.validate(listOf(entry("assets/cover.png"), entry("assets")))
        }
    }

    private fun entry(path: String, hash: String = HASH) =
        PortableArchiveFile(path = path, sizeBytes = 1, sha256 = hash, mediaType = "application/octet-stream")

    private companion object {
        const val HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    }
}
