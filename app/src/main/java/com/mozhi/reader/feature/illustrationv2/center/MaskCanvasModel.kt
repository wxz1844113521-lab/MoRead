package com.mozhi.reader.feature.illustrationv2.center

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

const val MASK_ALIGNMENT = 64
const val MASK_MIN_SIDE = 64
const val MASK_MAX_SIDE = 2048
const val MASK_MAX_PIXEL_AREA = 1536L * 2048L
const val MASK_DEFAULT_STRENGTH = 0.55f
const val MASK_GRID_BASE_CELLS = 16
const val MASK_GRID_MAX_AXIS = 48

enum class MaskAspectPreset { ADAPTIVE, SQUARE, PORTRAIT_2_3, LANDSCAPE_3_2 }

data class MaskSize(val width: Int, val height: Int) {
    val isValid: Boolean get() = isValidMaskSize(width, height)
    val aspectRatio: Float get() = if (height > 0) width.toFloat() / height else 0f
}

data class MaskPoint(val x: Float, val y: Float) {
    fun clamped(): MaskPoint = MaskPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

data class MaskReferenceTarget(
    val id: Long,
    val label: String,
    val width: Int = 0,
    val height: Int = 0
) {
    val hasSize: Boolean get() = width > 0 && height > 0
}

enum class MaskBrushSize(val diameterCells: Int) {
    THIN(1), MEDIUM(2), THICK(3)
}

data class MaskGrid(
    val columns: Int,
    val rows: Int,
    val paintedCells: Set<Int> = emptySet()
) {
    init {
        require(columns > 0 && rows > 0) { "grid dimensions must be positive" }
        require(paintedCells.all { it in 0 until columns * rows }) { "painted cell index out of bounds" }
    }

    val totalCells: Int get() = columns * rows
    val paintedCount: Int get() = paintedCells.size
    val isEmpty: Boolean get() = paintedCells.isEmpty()
    val isFull: Boolean get() = paintedCells.size == totalCells

    fun isPainted(column: Int, row: Int): Boolean =
        column in 0 until columns && row in 0 until rows && (row * columns + column) in paintedCells

    fun cleared(): MaskGrid = blank(columns, rows)

    fun filled(): MaskGrid = MaskGrid(columns, rows, (0 until totalCells).toSet())

    companion object {
        fun blank(columns: Int = 16, rows: Int = 16): MaskGrid = MaskGrid(columns, rows)

        fun filled(columns: Int = 16, rows: Int = 16): MaskGrid =
            MaskGrid(columns, rows, (0 until columns * rows).toSet())
    }
}

data class MaskSavePayload(
    val grid: MaskGrid,
    val width: Int,
    val height: Int,
    val strength: Float
)

fun isValidMaskSize(width: Int, height: Int, maxPixelArea: Long = MASK_MAX_PIXEL_AREA): Boolean =
    width in MASK_MIN_SIDE..MASK_MAX_SIDE && height in MASK_MIN_SIDE..MASK_MAX_SIDE &&
        width % MASK_ALIGNMENT == 0 && height % MASK_ALIGNMENT == 0 &&
        width.toLong() * height <= maxPixelArea.coerceAtMost(MASK_MAX_PIXEL_AREA)

/**
 * Scales arbitrary dimensions into NovelAI's limits while preserving aspect ratio,
 * then snaps both sides to multiples of 64.
 */
fun normalizeMaskSize(width: Int, height: Int, maxPixelArea: Long = MASK_MAX_PIXEL_AREA): MaskSize {
    val areaLimit = maxPixelArea.coerceIn(1L * MASK_MIN_SIDE * MASK_MIN_SIDE, MASK_MAX_PIXEL_AREA)
    if (width <= 0 || height <= 0) return normalizeMaskSize(832, 1216, areaLimit)
    var w = width.toDouble()
    var h = height.toDouble()
    val largest = max(w, h)
    if (largest > MASK_MAX_SIDE) {
        val scale = MASK_MAX_SIDE / largest
        w *= scale
        h *= scale
    }
    if (w * h > areaLimit) {
        val scale = sqrt(areaLimit.toDouble() / (w * h)) * 0.995
        w *= scale
        h *= scale
    }
    fun snap(value: Double): Int =
        ((value / MASK_ALIGNMENT).roundToInt() * MASK_ALIGNMENT).coerceIn(MASK_MIN_SIDE, MASK_MAX_SIDE)
    var alignedWidth = snap(w)
    var alignedHeight = snap(h)
    while (alignedWidth.toLong() * alignedHeight > areaLimit &&
        (alignedWidth > MASK_MIN_SIDE || alignedHeight > MASK_MIN_SIDE)) {
        if (alignedWidth >= alignedHeight && alignedWidth > MASK_MIN_SIDE) {
            alignedWidth -= MASK_ALIGNMENT
        } else if (alignedHeight > MASK_MIN_SIDE) {
            alignedHeight -= MASK_ALIGNMENT
        } else {
            alignedWidth -= MASK_ALIGNMENT
        }
    }
    return MaskSize(alignedWidth, alignedHeight)
}

fun resolveMaskDimensions(
    preset: MaskAspectPreset,
    targetWidth: Int = 0,
    targetHeight: Int = 0,
    maxPixelArea: Long = MASK_MAX_PIXEL_AREA
): MaskSize {
    val base = when (preset) {
        MaskAspectPreset.SQUARE -> 1024 to 1024
        MaskAspectPreset.PORTRAIT_2_3 -> 832 to 1216
        MaskAspectPreset.LANDSCAPE_3_2 -> 1216 to 832
        MaskAspectPreset.ADAPTIVE ->
            if (targetWidth > 0 && targetHeight > 0) targetWidth to targetHeight else 832 to 1216
    }
    return normalizeMaskSize(base.first, base.second, maxPixelArea)
}

fun gridDimensionsFor(size: MaskSize, baseCells: Int = MASK_GRID_BASE_CELLS): Pair<Int, Int> {
    val base = baseCells.coerceIn(4, MASK_GRID_MAX_AXIS)
    val width = size.width.coerceAtLeast(1)
    val height = size.height.coerceAtLeast(1)
    return if (width <= height) {
        val rows = (base.toDouble() * height / width).roundToInt().coerceIn(base, MASK_GRID_MAX_AXIS)
        base to rows
    } else {
        val columns = (base.toDouble() * width / height).roundToInt().coerceIn(base, MASK_GRID_MAX_AXIS)
        columns to base
    }
}

fun paintStroke(
    grid: MaskGrid,
    from: MaskPoint?,
    to: MaskPoint,
    brush: MaskBrushSize,
    erase: Boolean = false
): MaskGrid {
    val end = to.clamped()
    val endColumn = (end.x * grid.columns).toInt().coerceIn(0, grid.columns - 1)
    val endRow = (end.y * grid.rows).toInt().coerceIn(0, grid.rows - 1)
    if (from == null) return stampBrush(grid, endColumn, endRow, brush, erase)
    val start = from.clamped()
    var x0 = (start.x * grid.columns).toInt().coerceIn(0, grid.columns - 1)
    var y0 = (start.y * grid.rows).toInt().coerceIn(0, grid.rows - 1)
    val x1 = endColumn
    val y1 = endRow
    val dx = abs(x1 - x0)
    val dy = abs(y1 - y0)
    val stepX = if (x0 < x1) 1 else -1
    val stepY = if (y0 < y1) 1 else -1
    var error = dx - dy
    var current = grid
    while (true) {
        current = stampBrush(current, x0, y0, brush, erase)
        if (x0 == x1 && y0 == y1) break
        val doubled = 2 * error
        if (doubled > -dy) {
            error -= dy
            x0 += stepX
        }
        if (doubled < dx) {
            error += dx
            y0 += stepY
        }
    }
    return current
}

fun stampBrush(
    grid: MaskGrid,
    centerColumn: Int,
    centerRow: Int,
    brush: MaskBrushSize,
    erase: Boolean = false
): MaskGrid {
    val diameter = brush.diameterCells
    val startOffset = -(diameter - 1) / 2
    val endOffset = diameter / 2
    val next = grid.paintedCells.toMutableSet()
    var changed = false
    for (dy in startOffset..endOffset) {
        for (dx in startOffset..endOffset) {
            val column = centerColumn + dx
            val row = centerRow + dy
            if (column !in 0 until grid.columns || row !in 0 until grid.rows) continue
            val index = row * grid.columns + column
            val mutated = if (erase) next.remove(index) else next.add(index)
            if (mutated) changed = true
        }
    }
    return if (changed) MaskGrid(grid.columns, grid.rows, next) else grid
}

fun resampleGrid(grid: MaskGrid, columns: Int, rows: Int): MaskGrid {
    require(columns > 0 && rows > 0) { "grid dimensions must be positive" }
    if (columns == grid.columns && rows == grid.rows) return grid
    if (grid.isEmpty) return MaskGrid.blank(columns, rows)
    val painted = HashSet<Int>()
    for (row in 0 until rows) {
        val sourceRow = ((row.toDouble() + 0.5) * grid.rows / rows).toInt().coerceIn(0, grid.rows - 1)
        for (column in 0 until columns) {
            val sourceColumn = ((column.toDouble() + 0.5) * grid.columns / columns)
                .toInt().coerceIn(0, grid.columns - 1)
            if (grid.isPainted(sourceColumn, sourceRow)) painted.add(row * columns + column)
        }
    }
    return MaskGrid(columns, rows, painted)
}

data class MaskEditHistory(
    val current: MaskGrid,
    val undoStack: List<MaskGrid> = emptyList(),
    val maxUndo: Int = 32
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()

    fun record(next: MaskGrid): MaskEditHistory {
        if (next == current) return this
        val limit = maxUndo.coerceAtLeast(1)
        val merged = undoStack + current
        val stack = if (merged.size > limit) merged.takeLast(limit) else merged
        return MaskEditHistory(next, stack, maxUndo)
    }

    fun undo(): MaskEditHistory {
        if (undoStack.isEmpty()) return this
        return MaskEditHistory(undoStack.last(), undoStack.dropLast(1), maxUndo)
    }

    companion object {
        fun start(grid: MaskGrid): MaskEditHistory = MaskEditHistory(grid)
    }
}

/** Expands the logical mask grid into an ARGB pixel buffer (white = repaint, black = keep). */
fun renderMaskPixels(grid: MaskGrid, width: Int, height: Int): IntArray {
    require(width > 0 && height > 0) { "mask dimensions must be positive" }
    val lookup = BooleanArray(grid.totalCells)
    grid.paintedCells.forEach { lookup[it] = true }
    val columnMap = IntArray(width) { x ->
        ((x.toLong() * grid.columns) / width).toInt().coerceIn(0, grid.columns - 1)
    }
    val rowMap = IntArray(height) { y ->
        ((y.toLong() * grid.rows) / height).toInt().coerceIn(0, grid.rows - 1)
    }
    val pixels = IntArray(width * height)
    val white = 0xFFFFFFFF.toInt()
    val black = 0xFF000000.toInt()
    for (y in 0 until height) {
        val gridRowOffset = rowMap[y] * grid.columns
        val pixelRowOffset = y * width
        for (x in 0 until width) {
            pixels[pixelRowOffset + x] = if (lookup[gridRowOffset + columnMap[x]]) white else black
        }
    }
    return pixels
}