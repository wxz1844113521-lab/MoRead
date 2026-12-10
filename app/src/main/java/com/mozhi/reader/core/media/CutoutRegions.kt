package com.mozhi.reader.core.media

import kotlin.math.abs

/** Pixel-region rules adapted from CicaTavern's shared/cutout.js (AGPL-3.0). No Bitmap or IO. */
internal object CutoutRegions {
    fun distance(a: Int, b: Int): Int = maxOf(abs((a ushr 16 and 255) - (b ushr 16 and 255)),
        abs((a ushr 8 and 255) - (b ushr 8 and 255)), abs((a and 255) - (b and 255)))

    /** Only paired, full-width/height dark bands are padding; a flat robe at one edge is retained. */
    fun blackBars(pixels: IntArray, width: Int, height: Int): BooleanArray {
        val mask = BooleanArray(pixels.size)
        fun dark(p: Int) = pixels[p] ushr 24 > 250 && maxOf(pixels[p] ushr 16 and 255,
            pixels[p] ushr 8 and 255, pixels[p] and 255) <= 6
        fun rows(reverse: Boolean): Int {
            var n = 0
            while (n < height && (0 until width).all { dark((if (reverse) height - 1 - n else n) * width + it) }) n++
            return n
        }
        fun columns(reverse: Boolean): Int {
            var n = 0
            while (n < width && (0 until height).all { dark(it * width + if (reverse) width - 1 - n else n) }) n++
            return n
        }
        fun paired(a: Int, b: Int, whole: Int) = minOf(a, b) >= 3 && abs(a - b) <= 1 && a + b < whole
        val top = rows(false)
        val bottom = rows(true)
        if (paired(top, bottom, height)) for (y in 0 until height) {
            if (y < top || y >= height - bottom) for (x in 0 until width) mask[y * width + x] = true
        }
        val left = columns(false)
        val right = columns(true)
        if (paired(left, right, width)) for (x in 0 until width) {
            if (x < left || x >= width - right) for (y in 0 until height) mask[y * width + x] = true
        }
        return mask
    }

    /** Sample the top and upper sides just inside padding; lower edges can belong to a wide outfit. */
    fun edgeColour(pixels: IntArray, width: Int, height: Int, bars: BooleanArray): Int? {
        data class Bucket(var count: Int = 0, var r: Int = 0, var g: Int = 0, var b: Int = 0)
        val buckets = mutableMapOf<Int, Bucket>()
        var total = 0
        fun sample(p: Int) {
            val c = pixels[p]
            if (bars[p] || c ushr 24 < 16) return
            val r = c ushr 16 and 255
            val g = c ushr 8 and 255
            val b = c and 255
            val entry = buckets.getOrPut((r / 16 shl 8) or (g / 16 shl 4) or (b / 16)) { Bucket() }
            entry.count++; entry.r += r; entry.g += g; entry.b += b; total++
        }
        for (x in 0 until width) {
            var y = 0
            while (y < height - 1 && bars[y * width + x]) y++
            sample(y * width + x)
        }
        for (y in 0 until (height * .55f).toInt()) {
            var left = 0
            var right = width - 1
            while (left < width - 1 && bars[y * width + left]) left++
            while (right > 0 && bars[y * width + right]) right--
            if (left <= right) { sample(y * width + left); sample(y * width + right) }
        }
        val dominant = buckets.values.maxByOrNull { it.count } ?: return null
        val white = buckets.values.filter { minOf(it.r, it.g, it.b) / it.count >= 224 }.maxByOrNull { it.count }
        val best = if (white != null && white.count.toFloat() / total >= .3f) white else dominant
        if (best.count.toFloat() / total < .4f) return null
        return (255 shl 24) or (best.r / best.count shl 16) or (best.g / best.count shl 8) or (best.b / best.count)
    }

    fun backgroundMask(pixels: IntArray, width: Int, height: Int, bars: BooleanArray, bg: Int, tolerance: Int): BooleanArray {
        data class Region(val from: Int, var to: Int = from, var upper: Int = 0, var rim: Int = 0, var hard: Int = 0)
        val labels = IntArray(pixels.size) { -1 }
        val order = IntArray(pixels.size)
        val regions = mutableListOf<Region>()
        val directions = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        var tail = 0
        var left = width
        var right = -1
        var top = height
        var bottom = -1
        for (p in pixels.indices) if (!bars[p]) {
            left = minOf(left, p % width); right = maxOf(right, p % width)
            top = minOf(top, p / width); bottom = maxOf(bottom, p / width)
        }
        if (right < left) return bars.copyOf()
        fun passes(p: Int) = !bars[p] && (pixels[p] ushr 24 < 16 || distance(pixels[p], bg) <= tolerance)
        fun hardAt(x: Int, y: Int): Boolean {
            if (x !in 0 until width || y !in 0 until height) return false
            val c = pixels[y * width + x]
            if (bars[y * width + x] || c ushr 24 < 16) return false
            val d = distance(c, bg)
            val r = c ushr 16 and 255
            val g = c ushr 8 and 255
            val b = c and 255
            return d > 90 || d > 45 && r - b > 20 && r >= g && g > b + 8
        }
        fun grow(seed: Int) {
            val region = Region(tail)
            val id = regions.size
            if (labels[seed] < 0 && passes(seed)) { labels[seed] = id; order[tail++] = seed }
            if (tail == region.from) return
            regions += region
            var head = region.from
            while (head < tail) {
                val p = order[head++]
                val x = p % width
                val y = p / width
                if (y == top || (x == left || x == right) && y < top + (bottom - top + 1) * .55f) region.upper++
                for ((dx, dy) in directions) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val q = ny * width + nx
                    if (labels[q] >= 0 || bars[q]) continue
                    if (passes(q)) { labels[q] = id; order[tail++] = q }
                    else {
                        region.rim++
                        if ((0 until 8).any { hardAt(nx + dx * it, ny + dy * it) }) region.hard++
                    }
                }
            }
            region.to = tail
        }
        // Padding clears separately. It must never connect otherwise separate white clothing regions.
        for (x in left..right) grow(top * width + x)
        for (y in top..bottom) { grow(y * width + left); grow(y * width + right) }
        for (x in left..right) grow(bottom * width + x)
        val main = regions.maxByOrNull { it.upper }
        val upperLimit = maxOf(1f, (main?.upper ?: 0) * .1f)
        val clear = bars.copyOf()
        for (r in regions) if (r === main || r.upper >= upperLimit || r.rim == 0 || r.hard.toFloat() / r.rim >= .6f) {
            for (i in r.from until r.to) clear[order[i]] = true
        }
        return clear
    }
}
