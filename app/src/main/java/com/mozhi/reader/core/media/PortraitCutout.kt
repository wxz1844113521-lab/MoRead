package com.mozhi.reader.core.media

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Non-destructive sprite cutout, adapted from CicaTavern (AGPL-3.0; THIRD_PARTY_NOTICES.md). */
object PortraitCutout {
    const val ALGORITHM_VERSION = 3
    const val DEFAULT_TOLERANCE = 28

    enum class Status { APPLIED, ALREADY_TRANSPARENT, REJECTED }
    enum class RejectReason { INVALID_IMAGE, COMPLEX_BACKGROUND, FILL, FAINT, EDGE_RESIDUE }

    /** Only APPLIED returns a new bitmap owned by the caller; other results retain the source. */
    data class CutoutResult(
        val bitmap: Bitmap,
        val status: Status,
        val removedFraction: Float = 0f,
        val rejectReason: RejectReason? = null
    ) {
        val applied: Boolean get() = status == Status.APPLIED
    }

    fun removePlainBackground(bitmap: Bitmap, tolerance: Int = DEFAULT_TOLERANCE): CutoutResult {
        require(tolerance >= 0) { "tolerance must not be negative" }
        val width = bitmap.width
        val height = bitmap.height
        if (width < 4 || height < 4) return CutoutResult(bitmap, Status.REJECTED, rejectReason = RejectReason.INVALID_IMAGE)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val opaque = pixels.count { it ushr 24 >= 16 }
        if (opaque == 0 || (0 until width).count { pixels[it] ushr 24 < 16 } * 2 >= width) {
            return CutoutResult(bitmap, Status.ALREADY_TRANSPARENT)
        }
        val bars = CutoutRegions.blackBars(pixels, width, height)
        val background = CutoutRegions.edgeColour(pixels, width, height, bars)
            ?: return CutoutResult(bitmap, Status.REJECTED, rejectReason = RejectReason.COMPLEX_BACKGROUND)
        val clear = CutoutRegions.backgroundMask(pixels, width, height, bars, background, tolerance)
        protectPaleFeatures(clear, pixels, width, height, background, tolerance)
        // Closed white patches are deliberately retained: they can be a collar, blouse or highlight.
        val output = pixels.copyOf()
        for (index in pixels.indices) {
            if (clear[index]) output[index] = 0
            else dematteEdge(index, pixels, output, width, height, clear, background, tolerance)
        }
        removeTinyStrays(output, width, height)
        val finalOpaque = output.count { it ushr 24 >= 16 }
        val removed = 1f - finalOpaque.toFloat() / opaque
        val upper = (height * .55f).toInt().coerceAtLeast(1)
        val sideKept = (0 until upper).sumOf { y ->
            (if (output[y * width] ushr 24 > 128) 1 else 0) +
                (if (output[y * width + width - 1] ushr 24 > 128) 1 else 0)
        }
        val reason = when {
            finalOpaque == 0 || removed >= .92f -> RejectReason.FAINT
            removed <= .08f -> RejectReason.FILL
            sideKept.toFloat() / (upper * 2) > .30f -> RejectReason.EDGE_RESIDUE
            else -> null
        }
        if (reason != null) return CutoutResult(bitmap, Status.REJECTED, removed, reason)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(output, 0, width, 0, 0, width, height)
        result.setHasAlpha(true)
        return CutoutResult(result, Status.APPLIED, removed)
    }

    // A small opening in a hairline can connect the whole face to a white backdrop.
    // Only restore runs bounded by foreground on both sides and under a visible contour.
    // A fixed opaque oval would leave white patches above a short or off-centre figure.
    private fun protectPaleFeatures(mask: BooleanArray, pixels: IntArray, w: Int, h: Int, bg: Int, tolerance: Int) {
        if (minOf(bg shr 16 and 255, bg shr 8 and 255, bg and 255) < 210) return
        // Pale skin can be within the background tolerance, so connectivity alone may erase
        // the whole face when hair has a small gap. Restore skin-coloured pixels in the head
        // region while leaving neutral white hair highlights/background untouched.
        val upper = (h * .55f).toInt().coerceAtLeast(1)
        for (y in 0 until upper) for (x in 0 until w) {
            val index = y * w + x
            val pixel = pixels[index]
            if (pixel ushr 24 < 128) continue
            val red = pixel shr 16 and 255
            val green = pixel shr 8 and 255
            val blue = pixel and 255
            val warmSkin = red >= 190 && green >= 125 && red >= green && green >= blue + 5 && red - blue in 12..110
            if (warmSkin) mask[index] = false
        }
    }

    /** Remove the sampled matte from antialias pixels, without imposing an opaque white alpha floor. */
    private fun dematteEdge(
        index: Int, pixels: IntArray, output: IntArray, width: Int, height: Int,
        clear: BooleanArray, background: Int, tolerance: Int
    ) {
        val pixel = pixels[index]
        val distance = CutoutRegions.distance(pixel, background)
        if (pixel ushr 24 < 16 || distance <= tolerance || distance >= tolerance * 3) return
        val x = index % width
        val y = index / width
        val neighbours = intArrayOf(if (x > 0) index - 1 else -1, if (x + 1 < width) index + 1 else -1,
            if (y > 0) index - width else -1, if (y + 1 < height) index + width else -1)
        if (neighbours.none { it >= 0 && clear[it] }) return
        var contrast = distance
        // Look into the figure for an opaque colour. Without one, leave pale foreground alone.
        for (dy in -2..2) for (dx in -2..2) {
            val nx = x + dx
            val ny = y + dy
            if (nx !in 0 until width || ny !in 0 until height) continue
            val next = ny * width + nx
            if (!clear[next] && pixels[next] ushr 24 >= 250) contrast = maxOf(contrast, CutoutRegions.distance(pixels[next], background))
        }
        if (contrast < tolerance * 3 || contrast == distance) return
        val coverage = distance.toFloat() / contrast
        fun channel(shift: Int): Int {
            val observed = pixel ushr shift and 255
            val matte = background ushr shift and 255
            return ((observed - matte * (1f - coverage)) / coverage).roundToInt().coerceIn(0, 255)
        }
        val alpha = ((pixel ushr 24) * coverage).roundToInt().coerceIn(0, 255)
        output[index] = (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Only tiny detached noise is discarded; long strands and detached accessories survive. */
    private fun removeTinyStrays(pixels: IntArray, width: Int, height: Int) {
        val labels = IntArray(pixels.size) { -1 }
        val queue = IntArray(pixels.size)
        data class Piece(val area: Int, val span: Int, val edge: Boolean)
        val pieces = mutableListOf<Piece>()
        for (start in pixels.indices) {
            if (pixels[start] ushr 24 < 16 || labels[start] >= 0) continue
            val label = pieces.size
            var head = 0
            var tail = 1
            var left = width
            var right = 0
            var top = height
            var bottom = 0
            labels[start] = label
            queue[0] = start
            while (head < tail) {
                val p = queue[head++]
                val x = p % width
                val y = p / width
                left = minOf(left, x); right = maxOf(right, x)
                top = minOf(top, y); bottom = maxOf(bottom, y)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val q = ny * width + nx
                    if (labels[q] < 0 && pixels[q] ushr 24 >= 16) { labels[q] = label; queue[tail++] = q }
                }
            }
            pieces += Piece(tail, maxOf(right - left + 1, bottom - top + 1), left == 0 || right == width - 1 || bottom == height - 1)
        }
        val main = pieces.maxByOrNull { it.area } ?: return
        val drop = pieces.map { it != main && (it.area <= 3 || it.area <= main.area * .01f && it.span < main.span * .08f ||
            it.edge && it.area <= main.area * .06f && it.span < main.span * .2f) }
        for (p in pixels.indices) if (labels[p] >= 0 && drop[labels[p]]) pixels[p] = 0
    }
}
