package com.mozhi.reader.core.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpriteCutoutCacheTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun repeatedResolutionHitsTheSameTransparentPngAndKeepsSourceUntouched() = runTest {
        val source = sourceSprite("stable")
        val before = sha256(source)

        val first = SpriteCutoutCache.resolvePath(context, source.absolutePath)
        val second = SpriteCutoutCache.resolvePath(context, source.absolutePath)

        assertEquals(first, second)
        assertNotEquals(source.absolutePath, first)
        assertEquals("png", File(first).extension)
        assertEquals(before, sha256(source))
        assertEquals(1, cachePngs(source).size)
        assertTrue(cacheTemporaryFiles(source).isEmpty())

        val cached = BitmapFactory.decodeFile(first)
        requireNotNull(cached)
        assertEquals(0, Color.alpha(cached.getPixel(0, 0)))
        assertEquals(255, Color.alpha(cached.getPixel(20, 30)))
        cached.recycle()
    }

    @Test
    fun sourceContentChangeInvalidatesTheCacheKey() = runTest {
        val source = sourceSprite("changed")
        val first = SpriteCutoutCache.resolvePath(context, source.absolutePath)
        val oldKey = SpriteCutoutCache.cacheKey(source)

        source.writeBytes(sourceBytes("changed-hit", width = 44, height = 64))
        source.setLastModified(source.lastModified() + 2_000L)
        val newKey = SpriteCutoutCache.cacheKey(source)
        val second = SpriteCutoutCache.resolvePath(context, source.absolutePath)

        assertNotEquals(oldKey, newKey)
        assertNotEquals(first, second)
        assertEquals(2, cachePngs(source).size)
    }

    @Test
    fun corruptCacheFallsBackToRegenerationInsteadOfReturningBrokenPng() = runTest {
        val source = sourceSprite("corrupt")
        val first = SpriteCutoutCache.resolvePath(context, source.absolutePath)
        File(first).writeBytes(byteArrayOf(1, 2, 3, 4))

        val recovered = SpriteCutoutCache.resolvePath(context, source.absolutePath)

        assertEquals(first, recovered)
        assertTrue(cacheTemporaryFiles(source).isEmpty())
        val bitmap = BitmapFactory.decodeFile(recovered)
        requireNotNull(bitmap)
        assertTrue(bitmap.width > 1 && bitmap.height > 1)
        assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
        bitmap.recycle()
    }

    @Test
    fun rejectionUsesSkipMarkerAndReturnsOriginal() = runTest {
        val directory = Files.createTempDirectory("moread-cutout-rejected").toFile()
        val source = File(directory, "complex.png")
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) for (x in 0 until 32) {
            bitmap.setPixel(x, y, Color.rgb((x * 7) and 0xFF, (y * 11) and 0xFF, (x * y) and 0xFF))
        }
        File(directory, "complex.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()

        val resolved = SpriteCutoutCache.resolvePath(context, source.absolutePath)

        assertEquals(source.absolutePath, resolved)
        assertTrue(cachePngs(source).isEmpty())
        assertEquals(1, File(source.parentFile, ".cutout").listFiles { file ->
            file.isFile && file.extension == "skip"
        }?.size ?: 0)
    }

    private fun sourceSprite(tag: String): File {
        val directory = Files.createTempDirectory("moread-cutout-$tag").toFile()
        return File(directory, "$tag.png").apply {
            writeBytes(sourceBytes(tag, width = 40, height = 60))
            setLastModified(1_700_000_000_000L)
        }
    }

    @Test fun oldAlgorithmPngAndSkipAreNeverReused() = runTest {
        val source = sourceSprite("v2")
        val oldValue = listOf("portrait-cutout-v1", source.absolutePath, source.length().toString(),
            source.lastModified().toString()).joinToString("\u0000")
        val oldKey = MessageDigest.getInstance("SHA-256").digest(oldValue.toByteArray()).take(16)
            .joinToString("") { "%02x".format(it) }
        val directory = File(source.parentFile, ".cutout").apply { mkdirs() }
        val stale = File(directory, "$oldKey.png").apply { writeBytes(source.readBytes()) }
        File(directory, "$oldKey.skip").writeText("EDGE_RESIDUE")
        val result = SpriteCutoutCache.resolvePath(context, source.absolutePath)
        assertNotEquals(source.absolutePath, result)
        assertNotEquals(stale.absolutePath, result)
        val bitmap = BitmapFactory.decodeFile(result)
        assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
        bitmap.recycle()
    }

    private fun sourceBytes(tag: String, width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            for (y in 8 until height - 8) for (x in 14 until width - 14) {
                setPixel(x, y, if (x in 18 until width - 18 && y in 20 until height - 20) {
                    Color.rgb(220, 40 + (tag.length % 20), 80)
                } else {
                    Color.BLACK
                })
            }
        }
        val output = java.io.ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        bitmap.recycle()
        return output.toByteArray()
    }

    private fun cachePngs(source: File): List<File> =
        File(source.parentFile, ".cutout").listFiles { file ->
            file.isFile && file.extension == "png"
        }?.toList().orEmpty()

    private fun cacheTemporaryFiles(source: File): List<File> =
        File(source.parentFile, ".cutout").listFiles { file ->
            file.isFile && file.extension == "tmp"
        }?.toList().orEmpty()

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256")
            .digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
}
