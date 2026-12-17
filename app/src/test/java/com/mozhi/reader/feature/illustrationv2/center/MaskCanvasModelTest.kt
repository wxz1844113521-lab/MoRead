package com.mozhi.reader.feature.illustrationv2.center

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MaskCanvasModelTest {
    @Test
    fun presetSizesAre64AlignedAndKeepCommonAspectRatios() {
        val square = resolveMaskDimensions(MaskAspectPreset.SQUARE)
        val portrait = resolveMaskDimensions(MaskAspectPreset.PORTRAIT_2_3)
        val landscape = resolveMaskDimensions(MaskAspectPreset.LANDSCAPE_3_2)
        assertEquals(MaskSize(1024, 1024), square)
        assertEquals(MaskSize(832, 1216), portrait)
        assertEquals(MaskSize(1216, 832), landscape)
        listOf(square, portrait, landscape).forEach { size ->
            assertTrue(size.isValid)
            assertEquals(0, size.width % MASK_ALIGNMENT)
            assertEquals(0, size.height % MASK_ALIGNMENT)
        }
    }

    @Test
    fun adaptivePresetFollowsTargetAspectAndStaysAligned() {
        val adaptive = resolveMaskDimensions(MaskAspectPreset.ADAPTIVE, 1000, 1500)
        assertTrue(adaptive.isValid)
        assertEquals(0, adaptive.width % MASK_ALIGNMENT)
        assertEquals(0, adaptive.height % MASK_ALIGNMENT)
        val expectedRatio = 1000f / 1500f
        val actualRatio = adaptive.width.toFloat() / adaptive.height
        assertTrue(abs(actualRatio - expectedRatio) / expectedRatio < 0.05f)
        assertEquals(MaskSize(832, 1216), resolveMaskDimensions(MaskAspectPreset.ADAPTIVE, 0, 0))
    }

    @Test
    fun oversizedTargetIsScaledDownIntoAreaLimit() {
        val size = normalizeMaskSize(4000, 6000)
        assertTrue(size.isValid)
        assertTrue(size.width <= MASK_MAX_SIDE && size.height <= MASK_MAX_SIDE)
        assertTrue(size.width.toLong() * size.height <= MASK_MAX_PIXEL_AREA)
        val freeTier = normalizeMaskSize(1024, 1536, 1024L * 1024L)
        assertTrue(freeTier.isValid)
        assertTrue(freeTier.width.toLong() * freeTier.height <= 1024L * 1024L)
    }

    @Test
    fun gridDimensionsFollowCanvasAspect() {
        assertEquals(16 to 23, gridDimensionsFor(MaskSize(832, 1216)))
        assertEquals(23 to 16, gridDimensionsFor(MaskSize(1216, 832)))
        assertEquals(16 to 16, gridDimensionsFor(MaskSize(1024, 1024)))
    }

    @Test
    fun brushStampPaintsCellsAndEraserRemovesThem() {
        val grid = MaskGrid.blank(16, 16)
        val painted = paintStroke(grid, null, MaskPoint(0.5f, 0.5f), MaskBrushSize.MEDIUM)
        assertEquals(4, painted.paintedCount)
        assertTrue(painted.isPainted(8, 8))
        assertTrue(painted.isPainted(9, 8))
        assertTrue(painted.isPainted(8, 9))
        assertTrue(painted.isPainted(9, 9))
        val erased = paintStroke(painted, null, MaskPoint(0.5f, 0.5f), MaskBrushSize.MEDIUM, erase = true)
        assertTrue(erased.isEmpty)
    }

    @Test
    fun strokeInterpolatesBetweenDraggedPoints() {
        val grid = MaskGrid.blank(16, 16)
        val stroke = paintStroke(grid, MaskPoint(0.05f, 0.5f), MaskPoint(0.95f, 0.5f), MaskBrushSize.THIN)
        assertEquals(16, stroke.paintedCount)
        for (column in 0 until 16) assertTrue(stroke.isPainted(column, 8))
    }

    @Test
    fun thickBrushCoversMoreCellsThanThinBrush() {
        val grid = MaskGrid.blank(16, 16)
        val thin = paintStroke(grid, null, MaskPoint(0.5f, 0.5f), MaskBrushSize.THIN)
        val thick = paintStroke(grid, null, MaskPoint(0.5f, 0.5f), MaskBrushSize.THICK)
        assertTrue(thin.paintedCount > 0)
        assertTrue(thick.paintedCount > thin.paintedCount)
    }

    @Test
    fun historySupportsUndoClearAllAndSelectAll() {
        val blank = MaskGrid.blank(8, 8)
        var history = MaskEditHistory.start(blank)
        val painted = paintStroke(blank, null, MaskPoint(0.5f, 0.5f), MaskBrushSize.THIN)
        history = history.record(painted)
        assertTrue(history.canUndo)
        assertEquals(painted, history.current)
        history = history.record(history.current.cleared())
        assertTrue(history.current.isEmpty)
        history = history.undo()
        assertEquals(painted, history.current)
        val full = history.current.filled()
        assertTrue(full.isFull)
        assertEquals(64, full.paintedCount)
        val fullHistory = history.record(full)
        assertFalse(fullHistory.current.isEmpty)
        assertEquals(painted, fullHistory.undo().current)
    }

    @Test
    fun historyCapsUndoDepth() {
        val grid = MaskGrid.blank(4, 4)
        var history = MaskEditHistory(grid, maxUndo = 2)
        var current = grid
        repeat(5) { index ->
            current = current.copy(paintedCells = current.paintedCells + index)
            history = history.record(current)
        }
        var undos = 0
        while (history.canUndo) {
            history = history.undo()
            undos++
        }
        assertEquals(2, undos)
    }

    @Test
    fun resampleGridKeepsPaintWhenAspectChanges() {
        val grid = MaskGrid.blank(16, 16)
        val painted = paintStroke(grid, null, MaskPoint(0.5f, 0.5f), MaskBrushSize.MEDIUM)
        val resampled = resampleGrid(painted, 16, 23)
        assertFalse(resampled.isEmpty)
        assertEquals(16, resampled.columns)
        assertEquals(23, resampled.rows)
        assertTrue(resampled.isPainted(8, 11))
        assertEquals(painted, resampleGrid(painted, 16, 16))
    }

    @Test
    fun renderMaskPixelsMapsGridCellsToWhiteOnBlack() {
        val grid = MaskGrid(2, 2, setOf(0))
        val pixels = renderMaskPixels(grid, 4, 4)
        assertEquals(16, pixels.size)
        assertEquals(0xFFFFFFFF.toInt(), pixels[0])
        assertEquals(0xFFFFFFFF.toInt(), pixels[1])
        assertEquals(0xFF000000.toInt(), pixels[2])
        assertEquals(0xFF000000.toInt(), pixels[15])
        val portrait = MaskGrid.blank(16, 23)
        assertEquals(832 * 1216, renderMaskPixels(portrait, 832, 1216).size)
    }
}