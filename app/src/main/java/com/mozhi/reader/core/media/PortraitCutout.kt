package com.mozhi.reader.core.media

import android.graphics.Bitmap
import kotlin.math.max

/**
 * Conservative, self-contained background removal for visual-novel character sprites.
 *
 * The routine never mutates or deletes the source image. It only returns a new bitmap when a
 * plain edge-connected background can be removed without failing the safety checks below.
 * Adapted from CicaTavern's cutout.js (AGPL-3.0); see THIRD_PARTY_NOTICES.md.
 */
object PortraitCutout {
    const val ALGORITHM_VERSION = 1
    const val DEFAULT_TOLERANCE = 28

    private const val OUTLINE_REACH = 8
    private const val MAX_ENCLOSED_BACKGROUND_FRACTION = 0.025f
    private const val MIN_REMOVED_FRACTION = 0.08f
    private const val MAX_REMOVED_FRACTION = 0.92f
    private const val MAX_EDGE_RESIDUE_FRACTION = 0.30f

    enum class Status {
        APPLIED,
        ALREADY_TRANSPARENT,
        REJECTED
    }

    enum class RejectReason {
        INVALID_IMAGE,
        COMPLEX_BACKGROUND,
        FILL,
        FAINT,
        EDGE_RESIDUE
    }

    /**
     * [bitmap] remains owned by the caller. On [Status.APPLIED], callers may recycle it after use;
     * on the other statuses the returned instance is the original bitmap and must remain valid.
     */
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
        val total = pixels.size

        var opaque = 0
        var transparentTop = 0
        for (x in 0 until width) {
            val pixel = pixels[x]
            if (alpha(pixel) < 16) transparentTop++ else opaque++
        }
        for (index in width until total) if (alpha(pixels[index]) >= 16) opaque++
        if (opaque == 0 || transparentTop * 2 >= width) {
            return CutoutResult(bitmap, Status.ALREADY_TRANSPARENT)
        }

        val background = sampleEdgeBackground(pixels, width, height) ?: return CutoutResult(
            bitmap,
            Status.REJECTED,
            rejectReason = RejectReason.COMPLEX_BACKGROUND
        )
        val clear = BooleanArray(total)
        val queued = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0

        fun enqueue(index: Int) {
            if (!clear[index] && !queued[index] && isNearBackground(pixels[index], background, tolerance)) {
                queued[index] = true
                queue[tail++] = index
            }
        }

        for (x in 0 until width) {
            enqueue(x)
            enqueue((height - 1) * width + x)
        }
        for (y in 0 until height) {
            enqueue(y * width)
            enqueue(y * width + width - 1)
        }

        while (head < tail) {
            val index = queue[head++]
            clear[index] = true
            val x = index % width
            val y = index / width
            if (x > 0) enqueue(index - 1)
            if (x + 1 < width) enqueue(index + 1)
            if (y > 0) enqueue(index - width)
            if (y + 1 < height) enqueue(index + width)
        }

        clearSmallEnclosedBackground(
            pixels = pixels,
            width = width,
            height = height,
            background = background,
            tolerance = tolerance,
            clear = clear
        )

        val softened = softenClearedEdges(pixels, width, height, background, tolerance, clear)
        val kept = removeStrayComponents(softened, width, height)

        var finalOpaque = 0
        var edgeResidue = 0
        var edgeSamples = 0
        val upperHalf = max(1, (height * 0.55f).toInt())
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (alpha(kept[index]) >= 16) {
                    finalOpaque++
                    if ((x < 2 || x + 2 >= width || y < 2 || y + 2 >= height) &&
                        isNearBackground(kept[index], background, tolerance)
                    ) edgeResidue++
                }
                if (y < upperHalf && (x < 2 || x + 2 >= width)) edgeSamples++
            }
        }

        if (opaque == 0 || finalOpaque == 0) {
            return CutoutResult(bitmap, Status.REJECTED, rejectReason = RejectReason.FAINT)
        }
        val removedFraction = 1f - finalOpaque.toFloat() / opaque.toFloat()
        if (removedFraction <= MIN_REMOVED_FRACTION) {
            return CutoutResult(bitmap, Status.REJECTED, removedFraction, RejectReason.FILL)
        }
        if (removedFraction >= MAX_REMOVED_FRACTION) {
            return CutoutResult(bitmap, Status.REJECTED, removedFraction, RejectReason.FAINT)
        }
        if (edgeSamples > 0 && edgeResidue.toFloat() / edgeSamples > MAX_EDGE_RESIDUE_FRACTION) {
            return CutoutResult(bitmap, Status.REJECTED, removedFraction, RejectReason.EDGE_RESIDUE)
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(kept, 0, width, 0, 0, width, height)
        output.setHasAlpha(true)
        return CutoutResult(output, Status.APPLIED, removedFraction)
    }

    private fun sampleEdgeBackground(pixels: IntArray, width: Int, height: Int): Int? {
        val buckets = HashMap<Int, Bucket>()
        var samples = 0
        fun sample(pixel: Int) {
            if (alpha(pixel) < 16) return
            val r = red(pixel)
            val g = green(pixel)
            val b = blue(pixel)
            val key = (r / 16 shl 8) or (g / 16 shl 4) or (b / 16)
            val bucket = buckets.getOrPut(key) { Bucket() }
            bucket.count++
            bucket.r += r
            bucket.g += g
            bucket.b += b
            samples++
        }
        for (x in 0 until width step 2) {
            sample(pixels[x])
            sample(pixels[(height - 1) * width + x])
        }
        val upper = max(1, (height * 0.55f).toInt())
        for (y in 0 until upper step 2) {
            sample(pixels[y * width])
            sample(pixels[y * width + width - 1])
        }
        if (samples == 0) return null

        val white = buckets.values.filter { bucket ->
            minOf(bucket.r / bucket.count, bucket.g / bucket.count, bucket.b / bucket.count) >= 224
        }
        val whiteCount = white.sumOf { it.count }
        if (whiteCount.toFloat() / samples >= 0.30f) return average(white)

        val dominant = buckets.values.maxByOrNull { it.count } ?: return null
        if (dominant.count.toFloat() / samples < 0.40f) return null
        return dominant.average()
    }

    private fun clearSmallEnclosedBackground(
        pixels: IntArray,
        width: Int,
        height: Int,
        background: Int,
        tolerance: Int,
        clear: BooleanArray
    ) {
        val visited = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        val component = IntArray(pixels.size)
        val maxArea = max(64, (pixels.size * MAX_ENCLOSED_BACKGROUND_FRACTION).toInt())

        for (start in pixels.indices) {
            if (clear[start] || visited[start] ||
                !isNearBackground(pixels[start], background, tolerance)
            ) continue
            var head = 0
            var tail = 0
            var outlineContacts = 0
            var skinContacts = 0
            var perimeter = 0
            visited[start] = true
            queue[tail++] = start
            while (head < tail) {
                val index = queue[head++]
                component[head - 1] = index
                val x = index % width
                val y = index / width
                fun visit(nx: Int, ny: Int) {
                    if (nx !in 0 until width || ny !in 0 until height) {
                        perimeter++
                        return
                    }
                    val next = ny * width + nx
                    perimeter++
                    val pixel = pixels[next]
                    if (isDark(pixel)) outlineContacts++
                    if (isWarmSkin(pixel)) skinContacts++
                    if (!visited[next] && !clear[next] &&
                        isNearBackground(pixel, background, tolerance)
                    ) {
                        visited[next] = true
                        queue[tail++] = next
                    }
                }
                visit(x - 1, y)
                visit(x + 1, y)
                visit(x, y - 1)
                visit(x, y + 1)
                if (tail > maxArea) break
            }
            if (tail == 0 || tail > maxArea || perimeter == 0) continue
            val outlineRatio = outlineContacts.toFloat() / perimeter
            val skinRatio = skinContacts.toFloat() / perimeter
            if ((outlineRatio < 0.35f && skinRatio < 0.50f) || !nearClearedRegion(component, tail, width, height, clear)) {
                continue
            }
            for (i in 0 until tail) clear[component[i]] = true
        }
    }

    private fun nearClearedRegion(component: IntArray, size: Int, width: Int, height: Int, clear: BooleanArray): Boolean {
        for (i in 0 until size) {
            val index = component[i]
            val x = index % width
            val y = index / width
            for (dy in -OUTLINE_REACH..OUTLINE_REACH) {
                val ny = y + dy
                if (ny !in 0 until height) continue
                val reach = OUTLINE_REACH - kotlin.math.abs(dy)
                for (dx in -reach..reach) {
                    val nx = x + dx
                    if (nx in 0 until width && clear[ny * width + nx]) return true
                }
            }
        }
        return false
    }

    private fun softenClearedEdges(
        pixels: IntArray,
        width: Int,
        height: Int,
        background: Int,
        tolerance: Int,
        clear: BooleanArray
    ): IntArray {
        val output = pixels.copyOf()
        for (index in pixels.indices) {
            if (clear[index]) {
                output[index] = 0
                continue
            }
            val alphaValue = alpha(pixels[index])
            if (alphaValue < 16) continue
            val x = index % width
            val y = index / width
            val nearClear = (x > 0 && clear[index - 1]) || (x + 1 < width && clear[index + 1]) ||
                (y > 0 && clear[index - width]) || (y + 1 < height && clear[index + width])
            if (!nearClear) continue
            val distance = colourDistance(pixels[index], background)
            if (distance > tolerance * 2) continue
            val factor = (distance.toFloat() / (tolerance * 2f)).coerceIn(0.25f, 1f)
            output[index] = withAlpha(pixels[index], (alphaValue * factor).toInt().coerceAtLeast(64))
        }
        return output
    }

    private fun removeStrayComponents(pixels: IntArray, width: Int, height: Int): IntArray {
        val labels = IntArray(pixels.size) { -1 }
        val queue = IntArray(pixels.size)
        val areas = mutableListOf<Int>()
        val touchesEdge = mutableListOf<Boolean>()

        for (start in pixels.indices) {
            if (alpha(pixels[start]) < 16 || labels[start] >= 0) continue
            val label = areas.size
            var head = 0
            var tail = 0
            var touches = false
            labels[start] = label
            queue[tail++] = start
            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                if (x == 0 || y == 0 || x + 1 == width || y + 1 == height) touches = true
                fun visit(next: Int) {
                    if (alpha(pixels[next]) >= 16 && labels[next] < 0) {
                        labels[next] = label
                        queue[tail++] = next
                    }
                }
                if (x > 0) visit(index - 1)
                if (x + 1 < width) visit(index + 1)
                if (y > 0) visit(index - width)
                if (y + 1 < height) visit(index + width)
                if (x > 0 && y > 0) visit(index - width - 1)
                if (x + 1 < width && y > 0) visit(index - width + 1)
                if (x > 0 && y + 1 < height) visit(index + width - 1)
                if (x + 1 < width && y + 1 < height) visit(index + width + 1)
            }
            areas += tail
            touchesEdge += touches
        }
        if (areas.isEmpty()) return pixels
        val mainArea = areas.maxOrNull() ?: return pixels
        val keepLabels = BooleanArray(areas.size)
        for (label in areas.indices) {
            val area = areas[label]
            keepLabels[label] = area == mainArea ||
                (!touchesEdge[label] && area >= mainArea * 0.06f) ||
                (touchesEdge[label] && area >= mainArea * 0.50f)
        }
        val output = pixels.copyOf()
        for (index in output.indices) {
            val label = labels[index]
            if (label >= 0 && !keepLabels[label]) output[index] = 0
        }
        return output
    }

    private fun isNearBackground(pixel: Int, background: Int, tolerance: Int): Boolean {
        if (alpha(pixel) < 16) return false
        return colourDistance(pixel, background) <= tolerance
    }

    private fun colourDistance(first: Int, second: Int): Int {
        val dr = red(first) - red(second)
        val dg = green(first) - green(second)
        val db = blue(first) - blue(second)
        return maxOf(kotlin.math.abs(dr), kotlin.math.abs(dg), kotlin.math.abs(db))
    }

    private fun isDark(pixel: Int): Boolean {
        val r = red(pixel)
        val g = green(pixel)
        val b = blue(pixel)
        return maxOf(r, g, b) < 82 || (r + g + b) / 3 < 64
    }

    private fun isWarmSkin(pixel: Int): Boolean {
        val r = red(pixel)
        val g = green(pixel)
        val b = blue(pixel)
        return r >= 72 && r > g && g >= b && r - b >= 18
    }

    private fun alpha(pixel: Int): Int = pixel ushr 24 and 0xFF
    private fun red(pixel: Int): Int = pixel ushr 16 and 0xFF
    private fun green(pixel: Int): Int = pixel ushr 8 and 0xFF
    private fun blue(pixel: Int): Int = pixel and 0xFF

    private fun withAlpha(pixel: Int, alpha: Int): Int =
        (pixel and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private class Bucket {
        var count: Int = 0
        var r: Int = 0
        var g: Int = 0
        var b: Int = 0

        fun average(): Int = (0xFF shl 24) or
            ((r / count) shl 16) or
            ((g / count) shl 8) or
            (b / count)
    }

    private fun average(buckets: List<Bucket>): Int {
        val count = buckets.sumOf { it.count }.coerceAtLeast(1)
        return (0xFF shl 24) or
            ((buckets.sumOf { it.r } / count) shl 16) or
            ((buckets.sumOf { it.g } / count) shl 8) or
            (buckets.sumOf { it.b } / count)
    }
}
