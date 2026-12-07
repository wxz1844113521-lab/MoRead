package com.mozhi.reader.core.datastore

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionToolbarItemsTest {
    @Test fun `common actions stay first and the rest go under more`() {
        val (primary, overflow) = SelectionToolbarItems.split(SelectionToolbarItems.PRIMARY.toSet(), editable = true)
        assertEquals(listOf("annotate", "copy", "dictionary", "translate", "ask"), primary)
        assertEquals(listOf("analyze", "paragraph", "speak", "image", "edit"), overflow)
    }

    @Test fun `chosen actions join the first row in a stable order`() {
        val (primary, overflow) = SelectionToolbarItems.split(
            SelectionToolbarItems.PRIMARY.toSet() + setOf("image", "speak"), editable = true)
        assertEquals(listOf("annotate", "copy", "dictionary", "translate", "ask", "speak", "image"), primary)
        assertEquals(listOf("analyze", "paragraph", "edit"), overflow)
    }

    @Test fun `default actions can be moved under more`() {
        val (primary, overflow) = SelectionToolbarItems.split(setOf("copy", "image"), editable = true)
        assertEquals(listOf("copy", "image"), primary)
        assertEquals(listOf("annotate", "dictionary", "translate", "ask", "analyze", "paragraph", "speak", "edit"), overflow)
    }

    @Test fun `edit disappears when the text cannot be edited`() {
        val (primary, overflow) = SelectionToolbarItems.split(SelectionToolbarItems.PRIMARY.toSet() + "edit", editable = false)
        assertEquals(SelectionToolbarItems.PRIMARY, primary)
        assertEquals(listOf("analyze", "paragraph", "speak", "image"), overflow)
    }
}
