package com.mozhi.reader.feature.reader.novelvn

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.mozhi.reader.core.media.SpriteCutoutCache
import com.mozhi.reader.core.media.SpriteFraming
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reuses the expensive framed sprite bitmap across beats and repeated visits. Evicted bitmaps are
 * never recycled: Compose may still be drawing one when the cache drops the entry.
 */
internal object VnSpriteBitmapCache {
    private const val MAX_EDGE = 1600
    private const val MAX_BYTES = 48 * 1024 * 1024
    private val bitmaps = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceIn(1, Int.MAX_VALUE)
    }
    private val decodeLock = Mutex()

    suspend fun load(context: Context, spritePath: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val path = SpriteCutoutCache.resolvePath(context, spritePath)
        val file = File(path)
        if (!file.isFile) return@withContext null
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}:$MAX_EDGE"
        bitmaps.get(key)?.let { return@withContext it.asImageBitmap() }
        decodeLock.withLock {
            (bitmaps.get(key) ?: decode(file)?.also { bitmaps.put(key, it) })?.asImageBitmap()
        }
    }

    private fun decode(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > MAX_EDGE) inSampleSize *= 2
        }
        val source = BitmapFactory.decodeFile(file.absolutePath, options) ?: return@runCatching null
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        val frame = SpriteFraming.stageFrame(pixels, source.width, source.height)
        val framed = Bitmap.createBitmap(source, frame.x, frame.y, frame.width, frame.height)
        if (framed !== source) source.recycle()
        framed
    }.getOrNull()
}
