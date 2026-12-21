package com.mozhi.reader.core.datastore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionToolbarItemsTest {
    @Test fun `common actions stay first and the rest go under more`() {
        val (primary, overflow) = SelectionToolbarItems.split(SelectionToolbarItems.PRIMARY.toSet(), editable = true)
        assertEquals(listOf("image", "speak", "copy", "dictionary", "translate"), primary)
        assertEquals(listOf("annotate", "ask", "analyze", "paragraph", "edit", "lore_extract"), overflow)
    }

    @Test fun `chosen actions join the first row in a stable order`() {
        val (primary, overflow) = SelectionToolbarItems.split(
            SelectionToolbarItems.PRIMARY.toSet() + setOf("annotate", "ask", "lore_extract"), editable = true)
        assertEquals(listOf("image", "speak", "copy", "dictionary", "translate", "annotate", "ask", "lore_extract"), primary)
        assertEquals(listOf("analyze", "paragraph", "edit"), overflow)
    }

    @Test fun `default actions can be moved under more`() {
        val (primary, overflow) = SelectionToolbarItems.split(setOf("copy", "image"), editable = true)
        assertEquals(listOf("image", "copy"), primary)
        assertEquals(listOf("speak", "dictionary", "translate", "annotate", "ask", "analyze", "paragraph", "edit", "lore_extract"), overflow)
    }

    @Test fun `edit disappears when the text cannot be edited`() {
        val (primary, overflow) = SelectionToolbarItems.split(SelectionToolbarItems.PRIMARY.toSet() + "edit", editable = false)
        assertEquals(SelectionToolbarItems.PRIMARY, primary)
        assertEquals(listOf("annotate", "ask", "analyze", "paragraph", "lore_extract"), overflow)
    }

    @Test fun `lore extraction is an optional selectable action`() {
        assertTrue(SelectionToolbarItems.LORE_EXTRACT in SelectionToolbarItems.OPTIONAL)
        assertTrue(SelectionToolbarItems.LORE_EXTRACT in SelectionToolbarItems.ALL)
        assertEquals(
            listOf("lore_extract"),
            SelectionToolbarItems.split(setOf(SelectionToolbarItems.LORE_EXTRACT), editable = true).first
        )
    }
}
