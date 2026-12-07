package com.mozhi.reader.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Idempotent transparent-PNG cache for plain-background character sprites.
 * The original source path is always returned whenever decoding, cutout or persistence fails.
 */
object SpriteCutoutCache {
    private const val CACHE_DIRECTORY = ".cutout"
    private const val ALGORITHM_TAG = "portrait-cutout-v${PortraitCutout.ALGORITHM_VERSION}"
    private val lock = Mutex()

    suspend fun resolvePath(context: Context, sourcePath: String): String {
        if (sourcePath.isBlank()) return sourcePath
        val source = File(sourcePath)
        if (!source.isFile) return sourcePath
        return withContext(Dispatchers.IO) {
            runCatching { resolveFile(source) }.getOrDefault(source)
        }.absolutePath
    }

    private suspend fun resolveFile(source: File): File = lock.withLock {
        if (!source.isFile) return source
        val directory = File(source.parentFile, CACHE_DIRECTORY).apply { mkdirs() }
        if (!directory.isDirectory) return source
        val key = cacheKey(source)
        val target = File(directory, "$key.png")
        if (isUsableCache(target)) return target
        if (target.exists()) target.delete()
        val skipMarker = File(directory, "$key.skip")
        if (skipMarker.isFile) return source

        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sourceBitmap = BitmapFactory.decodeFile(source.absolutePath, options) ?: return source
        val result = try {
            PortraitCutout.removePlainBackground(sourceBitmap)
        } catch (_: Throwable) {
            sourceBitmap.recycle()
            return source
        }
        if (!result.applied) {
            if (result.bitmap !== sourceBitmap) result.bitmap.recycle()
            sourceBitmap.recycle()
            runCatching {
                skipMarker.writeText(result.rejectReason?.name ?: result.status.name)
            }
            return source
        }

        val temporary = File(directory, ".$key-${System.nanoTime()}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                check(result.bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "PNG cache encoding failed"
                }
                output.fd.sync()
            }
            if (temporary.length() <= 0L) return source
            if (!temporary.renameTo(target)) {
                if (target.isFile) target.delete()
                check(temporary.renameTo(target)) { "PNG cache rename failed" }
            }
            target
        } catch (_: Throwable) {
            source
        } finally {
            runCatching { temporary.delete() }
            if (result.bitmap !== sourceBitmap) result.bitmap.recycle()
            sourceBitmap.recycle()
        }
    }

    fun clearForTests(directory: File) {
        directory.deleteRecursively()
    }

    /** A non-empty file can still be a truncated or otherwise undecodable PNG. */
    private fun isUsableCache(target: File): Boolean {
        if (!target.isFile || target.length() <= PNG_SIGNATURE_BYTES) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(target.absolutePath, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    @PublishedApi
    internal fun cacheKey(source: File): String {
        val value = listOf(
            ALGORITHM_TAG,
            source.absolutePath,
            source.length().toString(),
            source.lastModified().toString()
        ).joinToString("\u0000")
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .take(16)
            .joinToString("") { "%02x".format(it) }
    }

    private const val PNG_SIGNATURE_BYTES = 8L
}
