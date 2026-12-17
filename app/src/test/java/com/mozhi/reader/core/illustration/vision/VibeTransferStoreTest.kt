package com.mozhi.reader.core.illustration.vision

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VibeTransferStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun storeFile() = File(temporary.root, "nai-vision/vibe-transfer-v1.json")

    @Test fun savedItemsRoundTripWithDefaultsAndStayPerBook() {
        val file = storeFile()
        val store = VibeTransferStore(file)
        val saved = store.saveForBook(7L, listOf(
            VibeReferenceItem(assetId = " a1 ", imagePath = " /gallery/a.png "),
            VibeReferenceItem(assetId = "a2", imagePath = "/gallery/b.png",
                informationExtracted = 0.4f, referenceStrength = 0.25f, enabled = false)
        ))

        assertEquals(2, saved.size)
        assertEquals("a1", saved[0].assetId)
        assertEquals("/gallery/a.png", saved[0].imagePath)
        assertEquals(1f, saved[0].informationExtracted, 0.0001f)
        assertEquals(0.6f, saved[0].referenceStrength, 0.0001f)
        assertTrue(saved[0].enabled)
        assertFalse(saved[1].enabled)
        assertTrue(file.isFile)

        val reopened = VibeTransferStore(file)
        val loaded = reopened.forBook(7L)
        assertEquals(saved, loaded)
        assertEquals(0.4f, loaded[1].informationExtracted, 0.0001f)
        assertEquals(0.25f, loaded[1].referenceStrength, 0.0001f)
        assertTrue(reopened.forBook(8L).isEmpty())
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())
    }

    @Test fun weightsAreClampedAndNonFiniteValuesFallBackToDefaults() {
        val store = VibeTransferStore(storeFile())
        val saved = store.saveForBook(1L, listOf(
            VibeReferenceItem("low", "/a.png", informationExtracted = -2f, referenceStrength = -0.1f),
            VibeReferenceItem("high", "/b.png", informationExtracted = 4.5f, referenceStrength = 3f),
            VibeReferenceItem("nan", "/c.png", informationExtracted = Float.NaN,
                referenceStrength = Float.POSITIVE_INFINITY)
        ))

        assertEquals(0f, saved[0].informationExtracted, 0f)
        assertEquals(0f, saved[0].referenceStrength, 0f)
        assertEquals(1f, saved[1].informationExtracted, 0f)
        assertEquals(1f, saved[1].referenceStrength, 0f)
        assertEquals(1f, saved[2].informationExtracted, 0f)
        assertEquals(0.6f, saved[2].referenceStrength, 0f)
        assertEquals(0f, VibeTransferStore.clampInformationExtracted(-1f), 0f)
        assertEquals(1f, VibeTransferStore.clampReferenceStrength(9f), 0f)
        assertEquals(0.6f, VibeTransferStore.clampReferenceStrength(Float.NaN), 0f)
    }

    @Test fun normalizationDropsBlanksDuplicatesAndCapsAtFour() {
        val items = listOf(
            VibeReferenceItem("", "", informationExtracted = 0.5f),
            VibeReferenceItem("a", "/a.png"),
            VibeReferenceItem("a", "/other.png"),
            VibeReferenceItem("b", "/a.png"),
            VibeReferenceItem("c", "/c.png"),
            VibeReferenceItem("d", "/d.png"),
            VibeReferenceItem("e", "/e.png")
        )
        val normalized = VibeTransferStore.normalize(items)

        assertEquals(listOf("a", "c", "d", "e"), normalized.map { it.assetId })
        val saved = VibeTransferStore(storeFile()).saveForBook(2L, items)
        assertEquals(4, saved.size)
        assertEquals(4, VibeTransferStore(storeFile()).forBook(2L).size)
    }

    @Test fun corruptFileIsIgnoredAndEmptySaveRemovesOnlyThatBook() {
        val file = storeFile()
        file.parentFile?.mkdirs()
        file.writeText("{not json")
        val store = VibeTransferStore(file)
        assertTrue(store.forBook(1L).isEmpty())

        store.saveForBook(1L, listOf(VibeReferenceItem("a", "/a.png")))
        store.saveForBook(2L, listOf(VibeReferenceItem("b", "/b.png")))
        store.saveForBook(1L, emptyList())

        assertTrue(store.forBook(1L).isEmpty())
        assertEquals(listOf("b"), store.forBook(2L).map { it.assetId })
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())
    }

    @Test fun repeatedSavesReplaceFileAndInvalidBookIdIsIgnored() {
        val file = storeFile()
        val store = VibeTransferStore(file)
        store.saveForBook(3L, listOf(VibeReferenceItem("a", "/a.png", referenceStrength = 0.2f)))
        val updated = store.saveForBook(3L,
            listOf(VibeReferenceItem("a", "/a.png", referenceStrength = 0.9f, enabled = false)))

        assertEquals(0.9f, updated.single().referenceStrength, 0.0001f)
        assertFalse(updated.single().enabled)
        assertFalse(store.forBook(3L).single().enabled)
        assertTrue(store.saveForBook(0L, listOf(VibeReferenceItem("x", "/x.png"))).isEmpty())
        assertTrue(store.forBook(0L).isEmpty())
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())
    }
}