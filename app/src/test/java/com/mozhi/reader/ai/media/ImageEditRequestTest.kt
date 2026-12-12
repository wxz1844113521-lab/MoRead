package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ImageRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageEditRequestTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun editingUsesATemporarySourceWithoutChangingTheOriginalRequest() = runBlocking {
        val source = temporaryFolder.newFile("source.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0))
        }
        var receivedPrompt = ""
        val original = ImageRequest(prompt = "quiet garden")

        val edited = original.withEditImage(source.path, "more warm light", tags = true) { prompt, advice ->
            receivedPrompt = prompt
            "$prompt, $advice"
        }

        assertEquals("quiet garden", receivedPrompt)
        assertEquals("quiet garden, more warm light", edited.prompt)
        assertTrue(edited.imageToImage)
        assertEquals(1, edited.references.size)
        assertFalse(edited.references.single().encodedVibe)
        assertTrue(original.references.isEmpty())
    }

    @Test
    fun frozenInputChecksTheBytesToBeSentEvenIfThePathStillExists() = runBlocking {
        val file = temporaryFolder.newFile("edit.png")
        val original = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0)
        file.writeBytes(original)
        val version = editSourceVersion(file.path)
        file.writeBytes(original + 1.toByte())
        val result = runCatching { ImageRequest("scene").withEditImage(file.path, "", false, version) { p, _ -> p } }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        file.writeBytes(original)
        assertTrue(ImageRequest("scene").withEditImage(file.path, "", false, version) { p, _ -> p }.imageToImage)
    }

    @Test
    fun oversizedAndUnrecognizedSourceImagesAreRejected() = runBlocking {
        val oversized = temporaryFolder.newFile("large.png")
        java.io.RandomAccessFile(oversized, "rw").use { it.setLength(30L * 1024 * 1024 + 1) }
        val invalid = temporaryFolder.newFile("invalid.png").apply { writeText("not an image") }

        val oversizeError = runCatching {
            ImageRequest("test").withEditImage(oversized.path, "", tags = false) { prompt, _ -> prompt }
        }.exceptionOrNull()
        val invalidError = runCatching {
            ImageRequest("test").withEditImage(invalid.path, "", tags = false) { prompt, _ -> prompt }
        }.exceptionOrNull()

        assertTrue(oversizeError is IllegalArgumentException)
        assertTrue(invalidError is IllegalArgumentException)
    }
}
