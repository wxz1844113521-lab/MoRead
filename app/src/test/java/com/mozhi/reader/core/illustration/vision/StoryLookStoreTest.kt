package com.mozhi.reader.core.illustration.vision

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoryLookStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun storeFile() = File(temporary.root, "nai-vision/story-look-v1.json")

    @Test fun persistsPatchPerBookAndCharacterThroughAtomicFile() {
        val file = storeFile()
        val store = StoryLookStore(file)
        val patch = StoryLookPatch(
            characterKey = "lin",
            add = listOf(StoryLookTag(en = "silver_hair", zh = "银发", kind = StoryLookKind.LOOK)),
            drop = listOf("black hair"),
            note = "第三章节受伤后换装",
            updatedChapter = 3
        )

        val saved = store.savePatch(7L, patch)
        assertTrue(saved.updatedAt > 0L)
        assertEquals("lin", saved.characterKey)
        assertEquals(3, saved.updatedChapter)
        assertTrue(file.isFile)
        assertEquals("story-look-v1.json", file.name)
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())

        val reopened = StoryLookStore(file)
        val loaded = reopened.patch(7L, "lin")
        assertNotNull(loaded)
        assertEquals(listOf("silver_hair"), loaded!!.add.map { it.en })
        assertEquals(listOf("black hair"), loaded.drop)
        assertEquals("第三章节受伤后换装", loaded.note)
        assertEquals(3, loaded.updatedChapter)
        assertNull(reopened.patch(8L, "lin"))
        assertTrue(reopened.patchesForBook(7L).containsKey("lin"))
    }

    @Test fun applyPatchDropsThenAddsIgnoringCaseAndUnderscore() {
        val patch = StoryLookPatch(
            characterKey = "lin",
            add = listOf(
                StoryLookTag(en = "Red_Eyes"),
                StoryLookTag(en = "silver_hair"),
                StoryLookTag(en = "silver hair")
            ),
            drop = listOf("Black_Hair", "smile")
        )
        val result = applyStoryLookPatch(
            baseAppearance = "black hair, red eyes, smile",
            patch = patch,
            fixedOutfit = false,
            isNsfw = false
        )
        assertEquals("red eyes, silver_hair", result)

        assertEquals(
            "smile",
            applyStoryLookPatch("Long_Hair, smile", StoryLookPatch("lin", drop = listOf("long hair")), false, false)
        )
        assertEquals("base", applyStoryLookPatch("base", null, false, false))
    }

    @Test fun outfitTagsAreSkippedForFixedOutfitOrNsfwScenes() {
        val patch = StoryLookPatch(
            characterKey = "lin",
            add = listOf(
                StoryLookTag(en = "silver_hair", kind = StoryLookKind.LOOK),
                StoryLookTag(en = "red_dress", kind = StoryLookKind.OUTFIT)
            )
        )
        assertEquals(
            "black hair, silver_hair, red_dress",
            applyStoryLookPatch("black hair", patch, fixedOutfit = false, isNsfw = false)
        )
        assertEquals(
            "black hair, silver_hair",
            applyStoryLookPatch("black hair", patch, fixedOutfit = true, isNsfw = false)
        )
        assertEquals(
            "black hair, silver_hair",
            applyStoryLookPatch("black hair", patch, fixedOutfit = false, isNsfw = true)
        )
        assertEquals(
            "black hair, silver_hair",
            applyStoryLookPatch("black hair", patch, fixedOutfit = true, isNsfw = true)
        )
    }

    @Test fun clearForCharacterAndClearForBookRestoreBaseAppearance() {
        val store = StoryLookStore(storeFile())
        store.savePatch(7L, StoryLookPatch("lin", add = listOf(StoryLookTag("silver_hair"))))
        store.savePatch(7L, StoryLookPatch("su", add = listOf(StoryLookTag("short_hair"))))
        store.savePatch(8L, StoryLookPatch("lin", add = listOf(StoryLookTag("blue_eyes"))))

        assertTrue(store.clearForCharacter(7L, "lin"))
        assertNull(store.patch(7L, "lin"))
        assertNotNull(store.patch(7L, "su"))
        assertFalse(store.clearForCharacter(7L, "lin"))

        assertTrue(store.clearForBook(7L))
        assertTrue(store.patchesForBook(7L).isEmpty())
        assertNotNull(store.patch(8L, "lin"))
        assertFalse(store.clearForBook(7L))
    }

    @Test fun corruptFileFallsBackToEmptyStore() {
        val file = storeFile()
        file.parentFile?.mkdirs()
        file.writeText("{broken", Charsets.UTF_8)
        val store = StoryLookStore(file)
        assertNull(store.patch(7L, "lin"))
        assertTrue(store.patchesForBook(7L).isEmpty())
    }
}