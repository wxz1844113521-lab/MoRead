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
