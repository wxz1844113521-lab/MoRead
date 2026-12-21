package com.mozhi.reader.ui.components

import com.mozhi.reader.core.datastore.SelectionToolbarItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriorityBWheelAndDefaultsTest {
    @Test fun formatDecimalFactorDropsTrailingZeroForTenths() {
        assertEquals("1.0", formatDecimalFactor(100))
        assertEquals("1.5", formatDecimalFactor(150))
        assertEquals("0.75", formatDecimalFactor(75))
        assertEquals("1.25", formatDecimalFactor(125))
    }

    @Test fun nearestWheelValuePicksClosestSteppedOption() {
        val options = steppedIntWheelOptions(5, 60, 5, label = { "$it" })
        assertEquals(15, nearestWheelValue(options, 17))
        assertEquals(20, nearestWheelValue(options, 18))
        assertEquals(5, nearestWheelValue(options, 1))
        assertEquals(60, nearestWheelValue(options, 120))
    }

    @Test fun factorWheelOptionsEncodesHundredthsLabels() {
        val opts = factorWheelOptions(listOf(75, 100, 150), formatLabel = { "${it}×" })
        assertEquals(listOf(75, 100, 150), opts.map { it.value })
        assertEquals(listOf("0.75×", "1.0×", "1.5×"), opts.map { it.label })
    }

    @Test fun selectionToolbarPrioritizesIllustrationAndSpeechOverChatAndAnnotation() {
        assertTrue(SelectionToolbarItems.IMAGE in SelectionToolbarItems.PRIMARY)
        assertTrue(SelectionToolbarItems.SPEAK in SelectionToolbarItems.PRIMARY)
        assertFalse(SelectionToolbarItems.ASK in SelectionToolbarItems.PRIMARY)
        assertFalse(SelectionToolbarItems.ANNOTATE in SelectionToolbarItems.PRIMARY)
        assertTrue(SelectionToolbarItems.ASK in SelectionToolbarItems.OPTIONAL)
        assertTrue(SelectionToolbarItems.ANNOTATE in SelectionToolbarItems.OPTIONAL)
    }
}
