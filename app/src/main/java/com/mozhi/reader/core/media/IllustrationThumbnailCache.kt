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
    const val DEFAULT_MAX_CACHE_BYTES = 64L * 1024 * 1024
    private const val THUMB_DIR_NAME = "thumbs"
    private const val BOOK_PREFIX = "book-"

    /** Returns the cached thumbnail path when present (per-book or legacy flat), otherwise the original path. */
    fun resolveDisplayPath(originalPath: String): String {
        val original = File(originalPath)
        val thumb = runCatching {
            existingThumbnail(thumbnailFile(original)) ?: existingThumbnail(legacyThumbnailFile(original))
        }.getOrNull() ?: return originalPath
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
        thumbnailsDirectory(original)?.let { pruneCacheIfNeeded(it) }
        target.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()

    /** Removes the cached thumbnail (per-book and legacy flat) for an original path. */
    fun deleteThumbnail(originalPath: String) {
        runCatching {
            val original = File(originalPath)
            listOfNotNull(thumbnailFile(original), legacyThumbnailFile(original)).forEach { target ->
                if (target.isFile) target.delete()
            }
        }
    }

    /** Deletes all cached thumbnails belonging to [bookId] inside `filesDir/illustrations/thumbs/book-<id>/`. */
    fun clearBookThumbnails(filesDir: File, bookId: Long): Int {
        if (bookId <= 0L) return 0
        return runCatching {
            val thumbsRoot = File(filesDir, "illustrations/$THUMB_DIR_NAME")
            val bookDir = File(thumbsRoot, "$BOOK_PREFIX$bookId")
            val safe = bookDir.canonicalFile.parentFile == thumbsRoot.canonicalFile
            if (!safe || !bookDir.isDirectory) return@runCatching 0
            val count = bookDir.walkTopDown().count { it.isFile }
            if (bookDir.deleteRecursively()) count else 0
        }.getOrDefault(0)
    }

    /** Evicts oldest thumbnail `.jpg` files until total cache size is at or below [maxBytes]. */
    fun pruneCacheIfNeeded(thumbsRoot: File, maxBytes: Long = DEFAULT_MAX_CACHE_BYTES): Int = runCatching {
        if (!thumbsRoot.isDirectory || maxBytes < 0L) return@runCatching 0
        val files = thumbsRoot.walkTopDown()
            .filter { it.isFile && it.extension.equals("jpg", ignoreCase = true) }
            .sortedBy { it.lastModified() }
            .toMutableList()
        var totalBytes = files.sumOf(File::length)
        var evicted = 0
        for (file in files) {
            if (totalBytes <= maxBytes) break
            val size = file.length()
            if (file.delete()) {
                totalBytes -= size
                evicted++
            }
        }
        evicted
    }.getOrDefault(0)

    private fun existingThumbnail(target: File?): File? =
        target?.takeIf { it.isFile && it.length() > 0L }

    private fun legacyThumbnailFile(original: File): File? {
        val directory = thumbnailsDirectory(original) ?: return null
        val stamp = if (original.exists()) original.lastModified() else 0L
        return File(directory, "${sha256("${original.absolutePath}|$stamp")}.jpg")
    }

    private fun thumbnailFile(original: File): File? {
        val directory = thumbnailsDirectory(original) ?: return null
        val bookDirName = bookDirectoryName(original)
        val targetDir = if (bookDirName != null) File(directory, bookDirName) else directory
        val stamp = if (original.exists()) original.lastModified() else 0L
        return File(targetDir, "${sha256("${original.absolutePath}|$stamp")}.jpg")
    }

    private fun bookDirectoryName(original: File): String? {
        val parts = original.absoluteFile.path.replace('\\', '/').split('/')
        val idx = parts.lastIndexOf("illustrations")
        if (idx < 0 || idx + 1 >= parts.size - 1) return null
        val segment = parts[idx + 1]
        val bookId = segment.toLongOrNull()?.takeIf { it > 0L } ?: return null
        return "$BOOK_PREFIX$bookId"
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