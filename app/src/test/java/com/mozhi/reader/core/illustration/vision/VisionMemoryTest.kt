package com.mozhi.reader.core.illustration.vision

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionMemoryTest {
    private fun entry(
        name: String = "咖啡厅",
        aliases: List<String> = listOf("咖啡馆"),
        traits: List<String> = listOf("暖黄色灯光", "深色木桌", "落地玻璃窗"),
        category: VisionMemoryCategory = VisionMemoryCategory.SCENE,
        from: Int? = null,
        to: Int? = null,
        locked: Boolean = false,
        enabled: Boolean = true,
        bookId: Long = 7L
    ) = VisionMemoryEntry(bookId = bookId, category = category, name = name, aliases = aliases,
        traits = traits, fromChapter = from, toChapter = to, locked = locked, enabled = enabled)

    @Test
    fun matchesByAliasAndRespectsChapterRange() {
        val memory = entry(from = 5, to = 20)
        assertTrue(memory.matches("他们走进那家咖啡馆，坐在窗边。", 5))
        assertTrue(memory.matches("咖啡厅的灯光很暖。", 20))
        assertFalse(memory.matches("咖啡厅的灯光很暖。", 4))
        assertFalse(memory.matches("咖啡厅的灯光很暖。", 21))
        assertFalse(memory.matches("完全无关的一段正文。", 10))
    }

    @Test
    fun disabledMemoryNeverMatches() {
        val memory = entry(enabled = false)
        assertFalse(memory.matches("咖啡厅", 1))
    }

    @Test
    fun matchPrefersLockedEntriesAndCapsResults() {
        val locked = entry(name = "咖啡厅", locked = true)
        val normal = entry(name = "黑色木桌")
        val other = entry(name = "雪夜街道", category = VisionMemoryCategory.WORLD)
        val text = "咖啡厅里放着黑色木桌，外面是雪夜街道。"
        val hits = matchVisionMemories(listOf(other, normal, locked), text, 1, limit = 2)
        assertEquals(listOf("咖啡厅", "黑色木桌"), hits.map { it.name })
        assertTrue(matchVisionMemories(listOf(locked), text, 1, limit = 0).isEmpty())
    }

    @Test
    fun convertsMemoryToTriggeredLoreEntry() {
        val memory = entry(locked = true)
        val lore = memory.toLoreEntry()
        assertEquals("vision-${memory.id}", lore.id)
        assertEquals(listOf("咖啡厅", "咖啡馆"), lore.keys)
        assertFalse(lore.isConstant)
        assertTrue(lore.enabled)
        assertEquals(7L, lore.bookId)
        assertTrue(lore.content.contains("暖黄色灯光"))
        assertTrue(lore.content.contains("已锁定特征"))
        assertEquals("SCENE", lore.sourceMetadata["visionCategory"].toString().trim('"'))
        assertEquals("USER", lore.sourceMetadata["visionSource"].toString().trim('"'))
    }

    @Test
    fun storeRoundTripUpsertAndDelete() {
        val dir = Files.createTempDirectory("vision-memory-test").toFile()
        try {
            val store = VisionMemoryStore(File(dir, "vision-memory-v1.json"))
            val first = entry(name = "咖啡厅")
            store.upsert(first)
            store.upsert(entry(name = "旧城墙", category = VisionMemoryCategory.WORLD))
            store.upsert(entry(name = "别的书", bookId = 99L))
            assertEquals(2, store.entries(7L).size)
            assertEquals(1, store.entries(99L).size)

            store.upsert(first.copy(traits = listOf("暖黄色灯光", "靠窗的固定座位")))
            assertEquals(listOf("暖黄色灯光", "靠窗的固定座位"),
                store.entries(7L).first { it.id == first.id }.traits)

            store.delete(7L, first.id)
            assertEquals(listOf("旧城墙"), store.entries(7L).map { it.name })
            // Re-reading from disk keeps the same view (atomic file write produced valid JSON).
            assertEquals(listOf("旧城墙"), VisionMemoryStore(File(dir, "vision-memory-v1.json")).entries(7L).map { it.name })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun setupStoreTracksInitializedBooks() {
        val dir = Files.createTempDirectory("vision-setup-test").toFile()
        try {
            val store = VisionSetupStore(File(dir, "setup-v1.json"))
            assertFalse(store.isInitialized(7L))
            store.markInitialized(7L)
            store.markInitialized(7L)
            assertTrue(store.isInitialized(7L))
            assertFalse(store.isInitialized(8L))
            assertTrue(VisionSetupStore(File(dir, "setup-v1.json")).isInitialized(7L))
            store.reset(7L)
            assertFalse(store.isInitialized(7L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun parsesTraitsAndAliases() {
        assertEquals(listOf("暖黄色灯光", "深色木桌", "固定座位"), parseTraits("暖黄色灯光，深色木桌\n固定座位、暖黄色灯光"))
        assertEquals(listOf("晚晚", "林小姐"), parseAliases("晚晚, 林小姐；"))
    }
}