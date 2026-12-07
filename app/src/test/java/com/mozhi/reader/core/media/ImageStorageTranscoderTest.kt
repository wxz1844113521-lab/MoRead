package com.mozhi.reader.core.media

import android.app.Application
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageStorageTranscoderTest {
    private fun sample(format: String, type: Int = BufferedImage.TYPE_INT_ARGB): ByteArray {
        val image = BufferedImage(8, 6, type)
        val output = ByteArrayOutputStream()
        ImageIO.write(image, format, output)
        return output.toByteArray()
    }

    @Test fun detectsMagicNumbers() {
        assertEquals("image/png", ImageStorageTranscoder.detectMime(sample("png")))
        assertEquals("image/jpeg", ImageStorageTranscoder.detectMime(sample("jpg", BufferedImage.TYPE_INT_RGB)))
        assertEquals(null, ImageStorageTranscoder.detectMime(byteArrayOf(1, 2, 3)))
    }

    @Test fun originalPassesBytesThrough() {
        val bytes = sample("png")
        val stored = ImageStorageTranscoder.transcode(bytes, ImageStorageQuality.ORIGINAL)
        assertSame(bytes, stored.bytes)
        assertEquals("image/png", stored.mimeType)
        assertEquals("png", stored.extension)
    }

    @Test fun pngTargetKeepsPngBytesUntouched() {
        val bytes = sample("png")
        val stored = ImageStorageTranscoder.transcode(bytes, ImageStorageQuality.PNG)
        assertSame(bytes, stored.bytes)
        assertEquals("png", stored.extension)
    }

    @Test fun jpegTargetProducesJpeg() {
        val stored = ImageStorageTranscoder.transcode(sample("png"), ImageStorageQuality.JPEG_HIGH)
        assertEquals("image/jpeg", stored.mimeType)
        assertEquals("jpg", stored.extension)
        assertEquals("image/jpeg", ImageStorageTranscoder.detectMime(stored.bytes))
    }

    @Test fun webpTargetProducesWebp() {
        val stored = ImageStorageTranscoder.transcode(sample("png"), ImageStorageQuality.WEBP_MEDIUM)
        assertEquals("image/webp", stored.mimeType)
        assertEquals("webp", stored.extension)
        assertEquals("image/webp", ImageStorageTranscoder.detectMime(stored.bytes))
    }

    @Test fun corruptBytesFallBackToSource() {
        val junk = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4, 5)
        val stored = ImageStorageTranscoder.transcode(junk, ImageStorageQuality.WEBP_HIGH)
        assertSame(junk, stored.bytes)
        assertEquals("image/png", stored.mimeType)
        assertTrue(stored.extension.isNotBlank())
    }
}
