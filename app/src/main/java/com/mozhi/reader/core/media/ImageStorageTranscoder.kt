package com.mozhi.reader.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import java.io.ByteArrayOutputStream

data class StoredImage(val bytes: ByteArray, val mimeType: String, val extension: String)

/**
 * 按存储档位把服务端返回的图片字节转成最终落盘格式。
 *
 * 与上游 `applyImageStorageQuality` 一致：原图直通、PNG 已满足则不重编码、
 * JPEG 先铺纯白底；任何解码或编码失败都回退原始字节，绝不阻断出图主流程。
 */
object ImageStorageTranscoder {
    fun detectMime(bytes: ByteArray): String? = when {
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte() -> "image/webp"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() -> "image/jpeg"
        bytes.size >= 6 && bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() -> "image/gif"
        else -> null
    }

    fun transcode(bytes: ByteArray, quality: ImageStorageQuality): StoredImage {
        val sourceMime = detectMime(bytes)
        if (quality == ImageStorageQuality.ORIGINAL) {
            val mime = sourceMime ?: "image/png"
            return StoredImage(bytes, mime, extensionOf(mime))
        }
        if (quality == ImageStorageQuality.PNG && sourceMime == "image/png") {
            return StoredImage(bytes, "image/png", "png")
        }
        val encoded = runCatching { encode(bytes, quality) }.getOrNull()
        return if (encoded != null && encoded.isNotEmpty()) {
            StoredImage(encoded, quality.mimeType, quality.extension)
        } else {
            val mime = sourceMime ?: "image/png"
            StoredImage(bytes, mime, extensionOf(mime))
        }
    }

    internal const val MAX_TRANSCODE_EDGE_PX = 4096

    internal fun sampleSizeForMaxEdge(width: Int, height: Int, maxEdge: Int = MAX_TRANSCODE_EDGE_PX): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / sample > maxEdge) sample *= 2
        return sample
    }

    private fun encode(bytes: ByteArray, quality: ImageStorageQuality): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ByteArray(0)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeForMaxEdge(bounds.outWidth, bounds.outHeight)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return ByteArray(0)
        val bitmap = if (quality == ImageStorageQuality.JPEG_HIGH ||
            quality == ImageStorageQuality.JPEG_MEDIUM) decoded.flattenOnWhite() else decoded
        val format = when (quality) {
            ImageStorageQuality.PNG -> Bitmap.CompressFormat.PNG
            ImageStorageQuality.WEBP_HIGH, ImageStorageQuality.WEBP_MEDIUM ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            else -> Bitmap.CompressFormat.JPEG
        }
        val output = ByteArrayOutputStream(bytes.size / 2 + 1024)
        val ok = bitmap.compress(format, quality.compressQuality, output)
        if (bitmap !== decoded) bitmap.recycle()
        decoded.recycle()
        return if (ok) output.toByteArray() else ByteArray(0)
    }

    private fun Bitmap.flattenOnWhite(): Bitmap {
        val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(target).apply {
            drawColor(Color.WHITE)
            drawBitmap(this@flattenOnWhite, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        }
        return target
    }

    private fun extensionOf(mime: String): String = when (mime) {
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "png"
    }
}
