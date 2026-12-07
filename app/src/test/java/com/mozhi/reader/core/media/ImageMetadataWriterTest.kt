package com.mozhi.reader.core.media

import android.app.Application
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageMetadataWriterTest {
    private fun png(): ByteArray {
        val output = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", output)
        return output.toByteArray()
    }

    private fun jpeg(): ByteArray {
        val output = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "jpg", output)
        return output.toByteArray()
    }

    @Test fun asciiParametersUseTextChunkAndRoundTrip() {
        val source = png()
        val params = "a cat, 1girl\n\nSteps: 28, Sampler: Euler, CFG scale: 5.5"
        val written = ImageMetadataWriter.write(source, params)
        assertEquals(params, ImageMetadataWriter.readPngParameters(written))
        assertTrue(written.size > source.size)
    }

    @Test fun chineseParametersUseItxtAndRoundTrip() {
        val params = "古风少女，水墨背景\n\nSteps: 30, Model: nai-diffusion-4-5-full"
        val written = ImageMetadataWriter.write(png(), params)
        assertEquals(params, ImageMetadataWriter.readPngParameters(written))
    }

    @Test fun pngWithExistingParametersIsNotRewritten() {
        val first = ImageMetadataWriter.write(png(), "first")
        val second = ImageMetadataWriter.write(first, "second")
        assertEquals("first", ImageMetadataWriter.readPngParameters(second))
        assertEquals(first.size, second.size)
    }

    @Test fun jpegGetsApp1ExifMarker() {
        val written = ImageMetadataWriter.write(jpeg(), "a dog\n\nSteps: 20")
        assertEquals("image/jpeg", ImageStorageTranscoder.detectMime(written))
        assertTrue(written.size > 0)
        val hasExif = (2 until written.size - 3).any { index ->
            written[index] == 0xFF.toByte() && written[index + 1] == 0xE1.toByte() &&
                written[index + 4] == 0x45.toByte() && written[index + 5] == 0x78.toByte() &&
                written[index + 6] == 0x69.toByte() && written[index + 7] == 0x66.toByte()
        }
        assertTrue(hasExif)
    }

    @Test fun blankParametersLeaveBytesAlone() {
        val source = png()
        assertEquals(source.size, ImageMetadataWriter.write(source, "  ").size)
        assertNull(ImageMetadataWriter.readPngParameters(source))
        assertFalse(ImageMetadataWriter.readPngParameters(jpeg())?.isNotEmpty() == true)
    }
}
