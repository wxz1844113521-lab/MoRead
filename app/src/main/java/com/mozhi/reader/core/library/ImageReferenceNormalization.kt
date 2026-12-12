package com.mozhi.reader.core.library

import android.graphics.*
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

    /** Hashes and encodings only; never caches API keys or authentication headers. */
internal fun normalizedReference(file: File, precise: Boolean): ByteArray {
        require(file.isFile && file.length() in 1..40L * 1024 * 1024) { "参考图不存在或过大" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        var source = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("无法读取参考图")
        val orientation = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply { when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        } }
        if (!matrix.isIdentity) {
            val oriented = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (oriented !== source) source.recycle()
            source = oriented
        }
        val ratio = source.width.toFloat() / source.height
        val (w, h) = if (precise) {
            if (ratio < .85f) 1024 to 1536 else if (ratio > 1.18f) 1536 to 1024 else 1472 to 1472
        } else {
            val scale = minOf(1f, 1536f / maxOf(source.width, source.height))
            (source.width * scale).toInt().coerceAtLeast(1) to (source.height * scale).toInt().coerceAtLeast(1)
        }
        val target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.drawColor(if (precise) Color.BLACK else Color.WHITE)
        val fit = minOf(w.toFloat() / source.width, h.toFloat() / source.height)
        val left = (w - source.width * fit) / 2
        val top = (h - source.height * fit) / 2
        canvas.drawBitmap(source, null, RectF(left, top, w - left, h - top), Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return try { ByteArrayOutputStream().use { target.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() } }
        finally { target.recycle() }
    }
