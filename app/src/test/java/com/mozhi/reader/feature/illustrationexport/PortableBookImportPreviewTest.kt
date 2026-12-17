package com.mozhi.reader.feature.illustrationexport

import com.mozhi.reader.core.backup.PortableBookArchive
import com.mozhi.reader.core.backup.PortableBookArchiveInput
import com.mozhi.reader.core.backup.PortableBookArchiveInputResource
import com.mozhi.reader.core.backup.PortableBookIllustration
import com.mozhi.reader.core.backup.PortableBookMetadata
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableBookImportPreviewTest {
    @Test
    fun `preview displays validated contents without importing them`() {
        val input = PortableBookArchiveInput(
            metadata = PortableBookMetadata("stable-id", "source-fingerprint", "Letters by the Sea", "Author"),
            illustrations = listOf(PortableBookIllustration("art-1", 0, 14, "Seaside", "Waves")),
            resources = listOf(PortableBookArchiveInputResource(
                "art-1", "illustrations/01.png", "image/png", "adopted-illustration", byteArrayOf(1, 2, 3)
            ))
        )
        val bytes = ByteArrayOutputStream().also { PortableBookArchive.write(input, it) }.toByteArray()
        val preview = PortableBookImportPreview.from(PortableBookArchive.read(bytes.inputStream()))

        assertEquals("Letters by the Sea", preview.title)
        assertEquals("Author", preview.author)
        assertEquals(1, preview.illustrationCount)
        assertEquals(1, preview.resourceCount)
        assertFalse(preview.configurationIncluded)
    }

    @Test
    fun `preview reports portable visual configuration when present`() {
        val input = PortableBookArchiveInput(
            metadata = PortableBookMetadata("stable-id", "source-fingerprint", "Night Voyage", "Author",
                configurationJson = "{\"style\":\"ink\"}"),
            resources = emptyList()
        )
        val bytes = ByteArrayOutputStream().also { PortableBookArchive.write(input, it) }.toByteArray()

        assertTrue(PortableBookImportPreview.from(PortableBookArchive.read(bytes.inputStream())).configurationIncluded)
    }
}
