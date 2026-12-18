package com.mozhi.reader.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Local thumbnail cache for gallery grids: scales originals down to a long edge <= 320px
 * (JPEG quality 82) under `files/illustrations/thumbs/<sha256(path|mtime)>.jpg`.
 * Every filesystem/bitmap failure is swallowed so drawing and storage flows never block.
 */
object IllustrationThumbnailCache {
    const val MAX_EDGE_PX = 320
    const val JPEG_QUALITY = 82
    private const val THUMB_DIR_NAME = "thumbs"

    /** Returns the cached thumbnail path when present, otherwise the original path unchanged. */
    fun resolveDisplayPath(originalPath: String): String {
        val thumb = runCatching { existingThumbnail(File(originalPath)) }.getOrNull() ?: return originalPath
        return thumb.absolutePath
    }

    /** Best-effort thumbnail generation; returns the cached file or null on any failure. */
    fun ensureThumbnail(originalPath: String): File? = runCatching {
        val original = File(originalPath)
        if (!original.isFile || original.length() <= 0L) return@runCatching null
        val target = thumbnailFile(original) ?: return@runCatching null
        if (target.isFile && target.length() > 0L && target.lastModified() >= original.lastModified()) {
            return@runCatching target
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(original.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return@runCatching null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(width, height, MAX_EDGE_PX)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(original.absolutePath, options) ?: return@runCatching null
        val scaled = scaleToFit(decoded)
        val output = ByteArrayOutputStream()
        val ok = try {
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
        if (!ok || output.size() == 0) return@runCatching null
        AtomicFileStore.writeBytes(target, output.toByteArray(), backupFile = null)
        target.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()

    /** Removes the cached thumbnail for an original path; safe to call when no thumbnail exists. */
    fun deleteThumbnail(originalPath: String) {
        runCatching {
            val original = File(originalPath)
            thumbnailFile(original)?.let { target ->
                if (target.isFile) target.delete()
            }
        }
    }

    private fun existingThumbnail(original: File): File? {
        val target = thumbnailFile(original) ?: return null
        return target.takeIf { it.isFile && it.length() > 0L }
    }

    private fun thumbnailFile(original: File): File? {
        val directory = thumbnailsDirectory(original) ?: return null
        val stamp = if (original.exists()) original.lastModified() else 0L
        return File(directory, "${sha256("${original.absolutePath}|$stamp")}.jpg")
    }

    private fun thumbnailsDirectory(original: File): File? {
        var cursor = original.absoluteFile.parentFile
        while (cursor != null) {
            if (cursor.name == "illustrations") return File(cursor, THUMB_DIR_NAME)
            cursor = cursor.parentFile
        }
        return null
    }

    private fun sampleSizeFor(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    private fun scaleToFit(source: Bitmap): Bitmap {
        val longEdge = maxOf(source.width, source.height)
        if (longEdge <= MAX_EDGE_PX) return source
        val ratio = MAX_EDGE_PX.toFloat() / longEdge
        val targetWidth = (source.width * ratio).roundToInt().coerceIn(1, MAX_EDGE_PX)
        val targetHeight = (source.height * ratio).roundToInt().coerceIn(1, MAX_EDGE_PX)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true) ?: source
    }

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}