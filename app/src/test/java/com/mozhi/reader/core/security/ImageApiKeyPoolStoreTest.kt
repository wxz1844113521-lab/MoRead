package com.mozhi.reader.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageApiKeyPoolStoreTest {
    private fun inMemoryStore(): Pair<MutableMap<String, String>, ImageApiKeyPoolStore> {
        val map = LinkedHashMap<String, String>()
        val store = ImageApiKeyPoolStore(
            getter = { map[it] },
            putter = { k, v -> map[k] = v },
            remover = { map.remove(it) }
        )
        return map to store
    }

    @Test
    fun parsesMultiLineCommaAndSemicolonKeysWithDeduplication() {
        val raw = """
            pst-key-alpha-1111, pst-key-beta-2222;
            pst-key-alpha-1111
              pst-key-gamma-3333  ； pst-key-delta-4444，
        """.trimIndent()
        assertEquals(
            listOf("pst-key-alpha-1111", "pst-key-beta-2222", "pst-key-gamma-3333", "pst-key-delta-4444"),
            ImageApiKeyPoolStore.parseRawApiKeys(raw)
        )
    }

    @Test
    fun legacySingleKeyLoadsSeamlesslyAndUpgradesOnAppend() {
        val (backing, pool) = inMemoryStore()
        val alias = "image-preset-key-legacy"
        backing[alias] = "pst-legacy-0001"

        assertEquals(listOf("pst-legacy-0001"), pool.loadKeys(alias))

        val (merged, added) = pool.appendRawKeys(alias, "pst-legacy-0001\npst-second-0002, pst-third-0003")
        assertEquals(2, added)
        assertEquals(listOf("pst-legacy-0001", "pst-second-0002", "pst-third-0003"), merged)
        assertEquals("pst-legacy-0001", backing[alias])
        assertTrue(backing.containsKey(ImageApiKeyPoolStore.poolAlias(alias)))
    }

    @Test
    fun removePrimaryPromotesNextKeyAndClearRemovesBothSlots() {
        val (backing, pool) = inMemoryStore()
        val alias = "image-preset-key-p1"
        pool.saveKeys(alias, listOf("pst-first-1111", "pst-second-2222"))

        val afterRemove = pool.removeKeyByHash(alias, ImageApiKeyPoolStore.keySlotHash("pst-first-1111"))
        assertEquals(listOf("pst-second-2222"), afterRemove)
        assertEquals("pst-second-2222", backing[alias])

        pool.clearPool(alias)
        assertTrue(pool.loadKeys(alias).isEmpty())
        assertNull(backing[alias])
        assertNull(backing[ImageApiKeyPoolStore.poolAlias(alias)])
    }

    @Test
    fun copyPoolCopiesAllKeysWithoutOverwritingExistingTarget() {
        val (_, pool) = inMemoryStore()
        pool.saveKeys("src", listOf("pst-aaa-1111", "pst-bbb-2222"))
        pool.copyPool("src", "dst")
        assertEquals(listOf("pst-aaa-1111", "pst-bbb-2222"), pool.loadKeys("dst"))

        pool.saveKeys("existing", listOf("pst-keep-9999"))
        pool.copyPool("src", "existing")
        assertEquals(listOf("pst-keep-9999"), pool.loadKeys("existing"))
    }

    @Test
    fun maskingAndHashingNeverExposePlaintext() {
        val longKey = "pst-supersecret-a1b2"
        assertEquals("pst-***a1b2", ImageApiKeyPoolStore.maskApiKey(longKey))
        assertEquals("****", ImageApiKeyPoolStore.maskApiKey("short"))
        val hash = ImageApiKeyPoolStore.keySlotHash(longKey)
        assertEquals(16, hash.length)
        assertFalse(hash.contains("supersecret"))
    }
}
