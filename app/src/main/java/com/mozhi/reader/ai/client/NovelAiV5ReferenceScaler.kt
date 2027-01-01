package com.mozhi.reader.ai.client

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * NovelAI V5 precise-reference helpers. The bucket table, white-border crop, strength mapping and
 * caption mapping are pure Kotlin (no `java.awt.image`) so JVM unit tests can exercise them directly;
 * [scaleForV5] safely falls back to the original bytes when Android graphics cannot decode an image.
 */
object NovelAiV5ReferenceScaler {
    const val TARGET_PIXEL_AREA = 1_048_576
    internal const val MAX_REFERENCE_DECODE_EDGE_PX = 2048
    private const val MIN_BUCKET_SIDE = 1024

    internal fun sampleSizeForReference(width: Int, height: Int, maxEdge: Int = MAX_REFERENCE_DECODE_EDGE_PX): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / sample > maxEdge) sample *= 2
        return sample
    }
    private const val MAX_BUCKET_SIDE = 4096
    private const val BUCKET_STEP = 64
    private const val WHITE_CHANNEL_MIN = 244

    data class CropRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /** 49 portrait ~1MP buckets: h in 1024..4096 step 64, w = floor(1048576 / h / 64) * 64. */
    val PORTRAIT_BUCKETS: List<Pair<Int, Int>> by lazy {
        (MIN_BUCKET_SIDE..MAX_BUCKET_SIDE step BUCKET_STEP).map { height ->
            val width = ((TARGET_PIXEL_AREA / height) / BUCKET_STEP) * BUCKET_STEP
            width to height
        }
    }

    /** Both [w, h] and [h, w] orientations of the 49 portrait buckets, deduplicated. */
    val V5_BUCKETS: List<Pair<Int, Int>> by lazy {
        val buckets = LinkedHashSet<Pair<Int, Int>>()
        PORTRAIT_BUCKETS.forEach { (width, height) ->
            buckets += width to height
            buckets += height to width
        }
        buckets.toList()
    }

    /** Picks the bucket whose log aspect ratio is closest to `width / height`. */
    fun pickV5Bucket(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1024 to 1024
        val targetLogAspect = ln(width.toDouble() / height.toDouble())
        return V5_BUCKETS.minByOrNull { (bucketW, bucketH) ->
            abs(ln(bucketW.toDouble() / bucketH.toDouble()) - targetLogAspect)
        } ?: (1024 to 1024)
    }

    /**
     * Finds the tight box left after stripping uniform white (or fully transparent) border rows/columns.
     * Right/bottom are exclusive; an all-white or empty image returns the full rectangle.
     */
    fun detectWhiteBorderCrop(argbPixels: IntArray, width: Int, height: Int): CropRect {
        val full = CropRect(0, 0, width, height)
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) return full
        var left = 0
        var top = 0
        var right = width
        var bottom = height
        while (top < bottom && rowIsBorder(argbPixels, width, top, left, right)) top++
        while (bottom > top && rowIsBorder(argbPixels, width, bottom - 1, left, right)) bottom--
        while (left < right && columnIsBorder(argbPixels, width, left, top, bottom)) left++
        while (right > left && columnIsBorder(argbPixels, width, right - 1, top, bottom)) right--
        if (left >= right || top >= bottom) return full
        return CropRect(left, top, right, bottom)
    }

    /** Maps a legacy V4.5 strength (0..1) to V5 range (1..5), rounded to two decimals. */
    fun mapV5Strength(v45Strength: Float): Float {
        if (!v45Strength.isFinite()) return 1f
        val mapped = 1f + 4f * v45Strength.coerceIn(0f, 1f)
        return (mapped * 100f).roundToInt() / 100f
    }

    /** Maps a reference caption type to the V5 caption variant. */
    fun v5ReferenceCaption(type: String): String = when (val normalized = type.trim().lowercase()) {
        "character&style", "character_style", "character+style" -> "character&style_anyoutfit"
        "" -> "character"
        else -> normalized
    }

    /**
     * Android-side precise-reference preparation: crops white borders and fits the image into the nearest
     * V5 ~1MP bucket. Any decode/encode failure (including JVM unit-test stubs) returns [bytes] untouched.
     */
    fun scaleForV5(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) return bytes
        var decoded: Bitmap? = null
        var argb: Bitmap? = null
        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        var result: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return bytes
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeForReference(bounds.outWidth, bounds.outHeight)
            }
            decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return bytes
            val source = if (decoded.config == Bitmap.Config.ARGB_8888) decoded else
                decoded.copy(Bitmap.Config.ARGB_8888, false) ?: return bytes
            argb = source
            val width = source.width
            val height = source.height
            if (width <= 0 || height <= 0) return bytes
            val pixels = IntArray(width * height)
            source.getPixels(pixels, 0, width, 0, 0, width, height)
            val crop = detectWhiteBorderCrop(pixels, width, height)
            val (targetWidth, targetHeight) = pickV5Bucket(crop.width, crop.height)
            val croppedBitmap = if (crop.width == width && crop.height == height) source else
                Bitmap.createBitmap(source, crop.left, crop.top, crop.width, crop.height)
            cropped = croppedBitmap
            val scale = max(targetWidth.toFloat() / crop.width, targetHeight.toFloat() / crop.height)
            val scaledWidth = max(targetWidth, (crop.width * scale).roundToInt())
            val scaledHeight = max(targetHeight, (crop.height * scale).roundToInt())
            val scaledBitmap = if (scaledWidth == crop.width && scaledHeight == crop.height) croppedBitmap else
                Bitmap.createScaledBitmap(croppedBitmap, scaledWidth, scaledHeight, true)
            scaled = scaledBitmap
            val offsetX = ((scaledWidth - targetWidth) / 2).coerceAtLeast(0)
            val offsetY = ((scaledHeight - targetHeight) / 2).coerceAtLeast(0)
            val finalBitmap = if (scaledWidth == targetWidth && scaledHeight == targetHeight) scaledBitmap else
                Bitmap.createBitmap(scaledBitmap, offsetX, offsetY, targetWidth, targetHeight)
            result = finalBitmap
            val output = ByteArrayOutputStream()
            if (!finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) return bytes
            output.toByteArray().takeIf { it.isNotEmpty() } ?: bytes
        } catch (_: Throwable) {
            bytes
        } finally {
            listOfNotNull(result, scaled, cropped, argb, decoded).distinct().forEach { bitmap ->
                runCatching { bitmap.recycle() }
            }
        }
    }

    private fun isBorderLike(pixel: Int): Boolean {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha <= 8) return true
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        return red >= WHITE_CHANNEL_MIN && green >= WHITE_CHANNEL_MIN && blue >= WHITE_CHANNEL_MIN
    }

    private fun rowIsBorder(pixels: IntArray, width: Int, y: Int, left: Int, right: Int): Boolean {
        val offset = y * width
        for (x in left until right) {
            if (!isBorderLike(pixels[offset + x])) return false
        }
        return true
    }

    private fun columnIsBorder(pixels: IntArray, width: Int, x: Int, top: Int, bottom: Int): Boolean {
        for (y in top until bottom) {
            if (!isBorderLike(pixels[y * width + x])) return false
        }
        return true
    }
}