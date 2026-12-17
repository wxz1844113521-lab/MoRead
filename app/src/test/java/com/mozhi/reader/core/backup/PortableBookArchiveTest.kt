package com.mozhi.reader.core.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableBookArchiveTest {
    @Test fun `archive roundtrip keeps manifest configuration references and resource bytes`() {
        val input = sample()
        val archive = ByteArrayOutputStream().also { PortableBookArchive.write(input, it) }.toByteArray()

        val parsed = PortableBookArchive.read(archive.inputStream())

        assertEquals(input.metadata.stableBookId, parsed.manifest.stableBookId)
        assertEquals(input.metadata.configurationJson, parsed.manifest.configurationJson)
        assertEquals("cover-id", parsed.manifest.coverResourceId)
        assertEquals(input.illustrations, parsed.manifest.illustrations)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), parsed.resourceBytes.getValue("cover-id"))
        assertArrayEquals(byteArrayOf(9, 8, 7), parsed.resourceBytes.getValue("image-id"))
    }

    @Test fun `rejects zip slip and unrelated archive entries`() {
        val input = sample()
        val manifest = input.toManifest()
        val archive = zipOf(
            PortableBookArchive.MANIFEST_PATH to Json.encodeToString(manifest).toByteArray(),
            "resources/../../evil.png" to byteArrayOf(1)
        )

        assertTrue(runCatching { PortableBookArchive.read(archive.inputStream()) }.isFailure)
        val unrelated = zipOf(PortableBookArchive.MANIFEST_PATH to Json.encodeToString(manifest).toByteArray(),
            "unlisted.bin" to byteArrayOf(1))
        assertTrue(runCatching { PortableBookArchive.read(unrelated.inputStream()) }.isFailure)
    }

    @Test fun `rejects missing resources and digest mismatch`() {
        val input = sample()
        val manifest = input.toManifest()
        val manifestBytes = Json.encodeToString(manifest).toByteArray()
        val missing = zipOf(PortableBookArchive.MANIFEST_PATH to manifestBytes,
            "resources/images/scene.png" to byteArrayOf(9, 8, 7))
        assertTrue(runCatching { PortableBookArchive.read(missing.inputStream()) }.isFailure)

        val altered = zipOf(PortableBookArchive.MANIFEST_PATH to manifestBytes,
            "resources/images/cover.png" to byteArrayOf(4, 3, 2, 1),
            "resources/images/scene.png" to byteArrayOf(9, 8, 7))
        assertTrue(runCatching { PortableBookArchive.read(altered.inputStream()) }.isFailure)
    }

    @Test fun `rejects unsafe resource paths before writing`() {
        val unsafe = sample().copy(resources = listOf(
            PortableBookArchiveInputResource("x", "../escape.png", "image/png", "illustration", byteArrayOf(1))
        ), coverResourceId = null, illustrations = emptyList())
        val failure = runCatching { PortableBookArchive.write(unsafe, ByteArrayOutputStream()) }.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(failure?.message.orEmpty().contains("resource path is unsafe"))
    }

    @Test fun `rejects credentials embedded in portable configuration`() {
        val sample = sample()
        val unsafe = sample.copy(metadata = sample.metadata.copy(
            configurationJson = "{\"provider\":{\"api_key\":\"private\"}}"))
        val failure = runCatching { PortableBookArchive.write(unsafe, ByteArrayOutputStream()) }.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(failure?.message.orEmpty().contains("must not include credentials"))
    }

    @Test fun `file backed resources are streamed and inspect verifies without retaining bytes`() {
        val directory = Files.createTempDirectory("portable-file-stream").toFile()
        val image = directory.resolve("scene.png").apply { writeBytes(byteArrayOf(2, 4, 6, 8)) }
        val input = PortableBookArchiveInput(
            metadata = PortableBookMetadata("id", "fingerprint", "标题"),
            resources = listOf(PortableBookArchiveInputResource(
                "image", "images/scene.png", "image/png", "illustration", file = image
            )),
            illustrations = listOf(PortableBookIllustration("image", 0, 2))
        )
        val archive = ByteArrayOutputStream().also { PortableBookArchive.write(input, it) }.toByteArray()

        val manifest = PortableBookArchive.inspect(archive.inputStream())
        assertEquals("标题", manifest.title)
        assertEquals(4L, manifest.resources.single().byteLength)
        assertArrayEquals(byteArrayOf(2, 4, 6, 8), PortableBookArchive.read(archive.inputStream())
            .resourceBytes.getValue("image"))
    }

    @Test fun `rejects a single file resource above the mobile size cap before writing`() {
        val file = Files.createTempFile("portable-too-large", ".png").toFile().apply {
            java.io.RandomAccessFile(this, "rw").use { it.setLength(PortableBookArchive.MAX_RESOURCE_BYTES + 1) }
        }
        val input = PortableBookArchiveInput(
            metadata = PortableBookMetadata("id", "fingerprint", "标题"),
            resources = listOf(PortableBookArchiveInputResource(
                "large", "images/large.png", "image/png", "illustration", file = file
            ))
        )
        val output = ByteArrayOutputStream()

        val failure = runCatching { PortableBookArchive.write(input, output) }.exceptionOrNull()

        assertTrue(failure?.message.orEmpty().contains("resource is too large"))
        assertEquals(0, output.size())
    }

    @Test fun `rejects resources whose aggregate exceeds the expanded archive cap`() {
        val directory = Files.createTempDirectory("portable-total-too-large").toFile()
        val resources = (0 until 5).map { index ->
            val file = directory.resolve("$index.png").apply {
                java.io.RandomAccessFile(this, "rw").use { it.setLength(13L * 1024 * 1024) }
            }
            PortableBookArchiveInputResource("image-$index", "images/$index.png", "image/png", "illustration", file = file)
        }
        val input = PortableBookArchiveInput(
            metadata = PortableBookMetadata("id", "fingerprint", "标题"),
            resources = resources
        )

        val failure = runCatching { PortableBookArchive.write(input, ByteArrayOutputStream()) }.exceptionOrNull()

        assertTrue(failure?.message.orEmpty().contains("expanded size limit"))
    }

    @Test fun `inspect rejects oversized compressed resource without buffering its contents`() {
        val archive = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("resources/large.png"))
                val chunk = ByteArray(64 * 1024)
                var remaining = PortableBookArchive.MAX_RESOURCE_BYTES + 1
                while (remaining > 0) {
                    val count = minOf(chunk.size.toLong(), remaining).toInt()
                    zip.write(chunk, 0, count)
                    remaining -= count
                }
                zip.closeEntry()
            }
        }

        assertTrue(runCatching { PortableBookArchive.inspect(archive.toByteArray().inputStream()) }.isFailure)
    }

    private fun sample() = PortableBookArchiveInput(
        metadata = PortableBookMetadata("book-stable-id", "source-sha256", "标题", "作者",
            configurationJson = "{\"worldbook\":\"wb-1\",\"style\":\"ink\"}"),
        coverResourceId = "cover-id",
        illustrations = listOf(PortableBookIllustration("image-id", 2, 51, "雨夜", "她望向窗外")),
        resources = listOf(
            PortableBookArchiveInputResource("cover-id", "images/cover.png", "image/png", "cover", byteArrayOf(1, 2, 3, 4)),
            PortableBookArchiveInputResource("image-id", "images/scene.png", "image/png", "illustration", byteArrayOf(9, 8, 7))
        )
    )

    private fun PortableBookArchiveInput.toManifest(): PortableBookManifest {
        val roundtrip = PortableBookArchive.read(ByteArrayOutputStream().also { PortableBookArchive.write(this, it) }
            .toByteArray().inputStream())
        return roundtrip.manifest
    }

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray = zipOf(entries.toList())
}
