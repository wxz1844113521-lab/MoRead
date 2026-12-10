package com.mozhi.reader.feature.workbench

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class WorkbenchViewerBoundsTest {
    @Test fun portraitPanningStaysWithinFittedImageAndSmallAxisDoesNotDrift() {
        assertEquals(Offset(0f, 400f), clampViewerPan(Offset(999f, 999f), 400f, 800f, 200f, 800f, 2f))
        assertEquals(Offset(-100f, -800f), clampViewerPan(Offset(-999f, -999f), 400f, 800f, 200f, 800f, 3f))
    }
    @Test fun landscapeAndResetKeepWholeImageCentered() {
        assertEquals(Offset(200f, 0f), clampViewerPan(Offset(999f, 999f), 400f, 800f, 800f, 200f, 2f))
        assertEquals(Offset.Zero, clampViewerPan(Offset(30f, 40f), 400f, 800f, 200f, 800f, 1f))
        assertEquals(Offset.Zero, clampViewerPan(Offset(30f, 40f), 400f, 800f, 0f, 0f, 4f))
    }
}
