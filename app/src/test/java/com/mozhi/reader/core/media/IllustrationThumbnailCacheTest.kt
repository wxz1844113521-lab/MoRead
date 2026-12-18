package com.mozhi.reader.core.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationThumbnailCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun createPng(width: Int, height: Int, name: String = "original.png"): File {
        val directory = File(temporary.root, "illustrations/7").apply { mkdirs() }
        val file = File(directory, name)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(80, 120, 200))
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmap.recycle()
        return file
    }

    @Test fun generatesJpegThumbnailScaledToLongEdgeAtMost320Px() {
        val original = createPng(1000, 600)

        assertNull(IllustrationThumbnailCache.ensureThumbnail(File(temporary.root, "missing.png").absolutePath))
        assertEquals(original.absolutePath, IllustrationThumbnailCache.resolveDisplayPath(original.absolutePath))

        val thumb = IllustrationThumbnailCache.ensureThumbnail(original.absolutePath)
        assertNotNull(thumb)
        assertTrue(thumb!!.isFile)
        assertTrue(thumb.length() > 0L)
        assertEquals("thumbs", thumb.parentFile?.name)
        assertTrue(thumb.name.endsWith(".jpg"))
        assertTrue(thumb.absolutePath.replace('\\', '/').contains("/illustrations/thumbs/"))

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(thumb.absolutePath, bounds)
        assertEquals(320, maxOf(bounds.outWidth, bounds.outHeight))
        assertEquals(320, bounds.outWidth)
        assertEquals(192, bounds.outHeight)

        assertEquals(thumb.absolutePath, IllustrationThumbnailCache.resolveDisplayPath(original.absolutePath))
    }

    @Test fun keepsSmallImageDimensionsAndToleratesMissingFiles() {
        val original = createPng(200, 120)
        val thumb = IllustrationThumbnailCache.ensureThumbnail(original.absolutePath)
        assertNotNull(thumb)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(thumb!!.absolutePath, bounds)
        assertEquals(200, bounds.outWidth)
        assertEquals(120, bounds.outHeight)

        val missing = File(temporary.root, "no-such-file.png").absolutePath
        assertNull(IllustrationThumbnailCache.ensureThumbnail(missing))
        assertEquals(missing, IllustrationThumbnailCache.resolveDisplayPath(missing))
        IllustrationThumbnailCache.deleteThumbnail(missing)
    }

    @Test fun deleteThumbnailCleansCacheAndFallsBackToOriginal() {
        val original = createPng(640, 480)
        val thumb = IllustrationThumbnailCache.ensureThumbnail(original.absolutePath)
        assertNotNull(thumb)
        assertEquals(thumb!!.absolutePath, IllustrationThumbnailCache.resolveDisplayPath(original.absolutePath))

        IllustrationThumbnailCache.deleteThumbnail(original.absolutePath)
        assertFalse(thumb.exists())
        assertEquals(original.absolutePath, IllustrationThumbnailCache.resolveDisplayPath(original.absolutePath))
        assertTrue(original.isFile)
    }
}