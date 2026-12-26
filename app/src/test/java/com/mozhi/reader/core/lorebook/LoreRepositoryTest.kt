package com.mozhi.reader.core.lorebook

import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LoreRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun normalizesUpsertsFiltersSnapshotsAndSurvivesReload() {
        val directory = temporary.newFolder("lore")
        val repository = LoreRepository(directory)
        repository.upsert(LoreEntry(
            id = "global", title = " 天空 ", scope = LoreScope.GLOBAL, isConstant = true,
            keys = listOf(" sky ", "sky", ""), secondaryKeys = listOf(" moon ", "moon", ""),
            order = 20, content = "  red sky  ", createdAt = 123
        ))
        repository.upsert(entry("book-7", LoreScope.BOOK, 7, order = 5, content = "blue coat"))
        repository.upsert(entry("disabled", LoreScope.BOOK, 7, order = 1, content = "off", enabled = false))
        repository.upsert(entry("book-8", LoreScope.BOOK, 8, order = 2, content = "green field"))

        val library = repository.list()
        assertEquals(4, library.version)
        val global = library.entries.single { it.id == "global" }
        assertEquals("天空", global.title)
        assertEquals("red sky", global.content)
        assertEquals(listOf("sky"), global.keys)
        assertEquals(listOf("moon"), global.secondaryKeys)
        assertEquals(123, global.createdAt)
        assertTrue(global.updatedAt > 0)

        val snapshot = repository.snapshot(7)
        assertEquals(listOf("book-7", "global"), snapshot.entries.map { it.id })
        assertEquals(4, snapshot.libraryVersion)
        assertFalse(snapshot.entries.any { it.id == "disabled" || it.id == "book-8" })
        assertEquals(snapshot.fingerprint, repository.snapshot(7).fingerprint)

        val reloaded = LoreRepository(directory).list()
        assertEquals(library, reloaded)
        assertTrue(File(directory, "lore-v1.backup.json").isFile)
    }

    @Test fun anyLibraryEditChangesTheSnapshotFingerprintButOtherBookEntriesStayOut() {
        val repository = LoreRepository(temporary.newFolder())
        repository.upsert(entry("book-7", LoreScope.BOOK, 7, content = "blue coat"))
        val before = repository.snapshot(7)

        repository.upsert(entry("book-8", LoreScope.BOOK, 8, content = "green field"))
        val after = repository.snapshot(7)

        assertNotEquals(before.fingerprint, after.fingerprint)
        assertEquals(before.entries, after.entries)
        assertEquals(listOf("book-7"), after.entries.map { it.id })
    }

    @Test fun warningsIncludeInvalidRegexAndEnableDeleteUpdateTheLibrary() {
        val repository = LoreRepository(temporary.newFolder())
        repository.upsert(LoreEntry(
            id = "bad-regex", title = "坏规则", scope = LoreScope.GLOBAL,
            keys = listOf("["), useRegex = true, content = "never", order = 1
        ))
        repository.upsert(entry("switch", LoreScope.BOOK, 7, content = "value"))

        val initial = repository.snapshot(7)
        assertTrue(initial.warnings.single().contains("坏规则"))
        assertTrue(initial.warnings.single().contains("正则无效"))

        repository.setEnabled("switch", false)
        assertTrue(repository.snapshot(7).entries.none { it.id == "switch" })
        repository.setEnabled("switch", true)
        assertTrue(repository.snapshot(7).entries.any { it.id == "switch" })
        repository.delete("switch")
        assertFalse(repository.snapshot(7).entries.any { it.id == "switch" })
    }

    @Test fun invalidEntriesAreRejectedWithoutChangingStoredState() {
        val repository = LoreRepository(temporary.newFolder())
        val before = repository.list()

        assertTrue(runCatching {
            repository.upsert(LoreEntry(id = "bad-scope", title = "missing book", scope = LoreScope.BOOK, content = "x"))
        }.isFailure)
        assertTrue(runCatching {
            repository.upsert(LoreEntry(id = "blank", scope = LoreScope.GLOBAL, content = " "))
        }.isFailure)
        assertTrue(runCatching { repository.setEnabled("missing", false) }.isFailure)
        assertEquals(before, repository.list())
    }

    @Test fun corruptFileIsPreservedAndReturnsARecoveryWarning() {
        val directory = temporary.newFolder()
        val repository = LoreRepository(directory)
        repository.upsert(entry("first", LoreScope.GLOBAL, null, content = "one"))
        repository.upsert(entry("second", LoreScope.GLOBAL, null, content = "two"))
        val stateFile = File(directory, "lore-v1.json")
        stateFile.writeText("{broken")

        val broken = LoreRepository(directory)
        val library = broken.list()
        assertNotNull(library.warning)
        assertTrue(library.warning!!.contains("损坏或版本不兼容"))
        assertEquals("{broken", stateFile.readText())
        val snapshot = broken.snapshot(7)
        assertTrue(snapshot.entries.isEmpty())
        assertTrue(snapshot.warnings.any { it.contains("损坏或版本不兼容") })
        assertTrue(File(directory, "lore-v1.backup.json").isFile)
        assertTrue(runCatching {
            broken.upsert(entry("third", LoreScope.GLOBAL, null, content = "three"))
        }.exceptionOrNull()?.message.orEmpty().contains("损坏或版本不兼容"))
    }

    @Test fun worldbookImportToggleRenameDeleteAndDeduplicationWorkCleanly() {
        val repository = LoreRepository(temporary.newFolder("wb"))
        repository.upsert(entry("standalone", LoreScope.GLOBAL, null, content = "散条常驻"))

        val firstImport = repository.importWorldbook(
            name = "古风服化道",
            scope = LoreScope.GLOBAL,
            entries = listOf(
                entry("st-1", LoreScope.GLOBAL, null, content = "广袖长衫", enabled = true),
                entry("st-2", LoreScope.GLOBAL, null, content = "原停用条目", enabled = false)
            )
        )
        val wb1 = firstImport.worldbooks.single()
        assertEquals("古风服化道", wb1.name)
        assertTrue(wb1.enabled)
        assertEquals(3, firstImport.entries.size)
        assertEquals(listOf("standalone", "st-1"), repository.snapshot(7).entries.map { it.id })

        // Re-importing with identical entry IDs creates a second group without ID collision.
        val secondImport = repository.importWorldbook(
            name = "古风服化道二",
            scope = LoreScope.GLOBAL,
            entries = listOf(entry("st-1", LoreScope.GLOBAL, null, content = "副本条目", enabled = true))
        )
        assertEquals(2, secondImport.worldbooks.size)
        assertEquals(4, secondImport.entries.size)
        assertEquals(4, secondImport.entries.map { it.id }.distinct().size)

        // Disabling a worldbook suppresses its entries in snapshot while keeping per-entry toggles intact.
        repository.setWorldbookEnabled(wb1.id, false)
        val pausedSnap = repository.snapshot(7)
        assertFalse(pausedSnap.entries.any { it.worldbookId == wb1.id })
        assertTrue(repository.list().entries.single { it.id == "st-1" }.enabled)
        assertFalse(repository.list().entries.single { it.id == "st-2" }.enabled)

        // Re-enabling restores st-1 while st-2 remains disabled.
        repository.setWorldbookEnabled(wb1.id, true)
        val resumedSnap = repository.snapshot(7)
        assertTrue(resumedSnap.entries.any { it.id == "st-1" })
        assertFalse(resumedSnap.entries.any { it.id == "st-2" })

        // Batch toggle all entries & quick constant toggle & rename & delete.
        repository.setWorldbookEntriesEnabled(wb1.id, true)
        assertTrue(repository.snapshot(7).entries.any { it.id == "st-2" })
        repository.setConstant("st-1", true)
        assertTrue(repository.list().entries.single { it.id == "st-1" }.isConstant)
        repository.renameWorldbook(wb1.id, "古风总集")
        assertEquals("古风总集", repository.list().worldbooks.single { it.id == wb1.id }.name)
        repository.deleteWorldbook(wb1.id)
        val afterDelete = repository.list()
        assertEquals(1, afterDelete.worldbooks.size)
        assertFalse(afterDelete.entries.any { it.worldbookId == wb1.id })
        assertTrue(afterDelete.entries.any { it.id == "standalone" })
    }

    @Test fun legacyLoreJsonWithoutWorldbooksLoadsCleanly() {
        val dir = temporary.newFolder("legacy")
        File(dir, "lore-v1.json").writeText(
            """{"schemaVersion":1,"entries":[{"id":"old-1","title":"旧条目","scope":"GLOBAL","bookId":null,"isConstant":true,"enabled":true,"keys":[],"secondaryKeys":[],"selectiveLogic":"AND_ANY","useRegex":false,"order":100,"content":"旧内容","source":"MANUAL","macroWarnings":[],"sourceMetadata":{},"createdAt":1,"updatedAt":1}],"version":2,"warning":null}"""
        )
        val repo = LoreRepository(dir)
        val lib = repo.list()
        assertTrue(lib.worldbooks.isEmpty())
        assertEquals(1, lib.entries.size)
        assertEquals("old-1", lib.entries.single().id)
        assertEquals(null, lib.entries.single().worldbookId)
    }

    private fun entry(
        id: String,
        scope: LoreScope,
        bookId: Long?,
        order: Int = 100,
        content: String,
        enabled: Boolean = true
    ) = LoreEntry(
        id = id,
        title = id,
        scope = scope,
        bookId = bookId,
        enabled = enabled,
        order = order,
        content = content
    )
}
