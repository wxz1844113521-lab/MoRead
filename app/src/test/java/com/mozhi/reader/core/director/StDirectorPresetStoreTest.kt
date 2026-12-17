package com.mozhi.reader.core.director

import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.core.illustrationv2.IllustrationAuditLog
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StDirectorPresetStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun loadEmptyDirectoryReturnsEmptyState() {
        val store = StDirectorPresetStore(temporary.newFolder("st-presets"))

        val file = store.load()

        assertTrue(file.presets.isEmpty())
        assertNull(file.activePresetId)
        assertNull(store.activePreset())
        assertNull(store.activePresetId())
    }

    @Test fun savingTwoPresetsAndOverwritingByIdPreservesTheOther() {
        val store = StDirectorPresetStore(temporary.newFolder())
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))

        store.savePreset(doc("p1", "First edited", listOf(entry("scene"), entry("notes"))))

        val file = store.load()
        assertEquals(setOf("p1", "p2"), file.presets.map { it.id }.toSet())
        val p1 = file.presets.single { it.id == "p1" }
        assertEquals("First edited", p1.name)
        assertEquals(2, p1.entries.size)
        assertEquals("Second", file.presets.single { it.id == "p2" }.name)
    }

    @Test fun firstSavedPresetIsActivatedAutomatically() {
        val store = StDirectorPresetStore(temporary.newFolder())
        val first = doc("p1", "First", listOf(entry("scene")))

        val saved = store.savePreset(first)

        assertEquals("p1", saved.activePresetId)
        assertEquals("p1", store.activePresetId())
        assertEquals(first, store.activePreset())
    }

    @Test fun setActivePresetSwitchesToExistingAndRejectsMissing() {
        val store = StDirectorPresetStore(temporary.newFolder())
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))

        val switched = store.setActivePreset("p2")

        assertEquals("p2", switched.activePresetId)
        assertEquals("p2", store.activePreset()?.id)
        assertTrue(runCatching { store.setActivePreset("missing") }.isFailure)
        assertTrue(runCatching { store.setActive("missing") }.isFailure)
        val cleared = store.setActivePreset(null)
        assertNull(cleared.activePresetId)
        assertNull(store.activePreset())
    }

    @Test fun deletingActivePresetClearsActiveId() {
        val store = StDirectorPresetStore(temporary.newFolder())
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))
        store.setActivePreset("p1")

        store.deletePreset("p1")

        val file = store.load()
        assertFalse(file.presets.any { it.id == "p1" })
        assertNull(file.activePresetId)
        assertNull(store.activePreset())
        val unchanged = store.deletePreset("missing")
        assertEquals(1, unchanged.presets.size)
    }

    @Test fun atomicWriteRoundTripsThroughNewStoreInstance() {
        val directory = temporary.newFolder()
        val first = StDirectorPresetStore(directory)
        first.savePreset(doc("p1", "First", listOf(entry("scene"))))
        first.savePreset(doc("p2", "Second", listOf(entry("outline"), entry("notes"))))
        first.setActivePreset("p2")

        val reopened = StDirectorPresetStore(directory)
        val file = reopened.load()

        assertEquals(setOf("p1", "p2"), file.presets.map { it.id }.toSet())
        assertEquals("p2", file.activePresetId)
        assertEquals("p2", reopened.activePreset()?.id)
        assertEquals(2, file.presets.single { it.id == "p2" }.entries.size)
    }

    @Test fun allEntriesDisabledCanStillBeSavedAndStaysActive() {
        val store = StDirectorPresetStore(temporary.newFolder())
        val disabled = doc("p1", "Disabled preset", listOf(entry("scene", enabled = false)))

        val saved = store.savePreset(disabled)

        assertEquals("p1", saved.activePresetId)
        assertEquals(disabled, store.activePreset())
        assertTrue(store.activePreset()?.enabledEntries.isNullOrEmpty())
    }

    @Test fun getPresetReturnsHitOrNullWhenMissing() {
        val store = StDirectorPresetStore(temporary.newFolder())
        assertNull(store.getPreset("nope"))

        store.savePreset(doc("p1", "First", listOf(entry("scene"))))

        assertEquals("p1", store.getPreset("p1")?.id)
        assertNull(store.getPreset("missing"))
    }

    @Test fun renamePresetPersistsNameAndKeepsOtherFields() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        val original = doc(
            "p1", "Old name",
            listOf(entry("scene"), entry("notes")),
            overrides = mapOf("count" to "3")
        )
        store.savePreset(original)

        val renamed = store.renamePreset("p1", "  New name  ")

        assertEquals("New name", renamed.name)
        assertEquals("p1", renamed.id)
        assertEquals(original.entries, renamed.entries)
        assertEquals(original.sourceSha256, renamed.sourceSha256)
        assertEquals(original.createdAt, renamed.createdAt)
        assertEquals(original.variableOverrides, renamed.variableOverrides)

        val reloaded = StDirectorPresetStore(directory).getPreset("p1")
        assertEquals("New name", reloaded?.name)
        assertEquals("p1", reloaded?.id)
        assertEquals(original.entries, reloaded?.entries)
        assertEquals(original.sourceSha256, reloaded?.sourceSha256)
        assertEquals(original.createdAt, reloaded?.createdAt)
        assertEquals(original.variableOverrides, reloaded?.variableOverrides)
    }

    @Test fun renamePresetRejectsBlankTooLongAndUnknownId() {
        val store = StDirectorPresetStore(temporary.newFolder())
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))

        assertTrue(runCatching { store.renamePreset("p1", "   ") }.isFailure)
        assertTrue(runCatching { store.renamePreset("p1", "x".repeat(81)) }.isFailure)
        assertTrue(runCatching { store.renamePreset("missing", "Ghost") }.isFailure)

        assertEquals("First", store.getPreset("p1")?.name)
    }

    @Test fun variableOverridesSurviveRoundTripAndLegacyFileWithoutFieldLoads() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        store.savePreset(
            doc(
                "p1", "With overrides",
                listOf(entry("scene")),
                overrides = mapOf("count" to "4", "egg" to "on")
            )
        )

        val loaded = StDirectorPresetStore(directory).getPreset("p1")
        assertEquals(mapOf("count" to "4", "egg" to "on"), loaded?.variableOverrides)

        // 旧版文件无 variableOverrides 字段，缺失字段回落空 map，仍可正常加载
        val legacy = """{"schemaVersion":1,"presets":[{"id":"p2","name":"Legacy","entries":[{"identifier":"outline","name":"","role":"system","enabled":true,"content":"old note","order":0,"triggerMode":"always","triggerWords":[],"andTriggerWords":[]}],"sourceSha256":"abc","createdAt":1}],"activePresetId":null}"""
        File(directory, "st-director-presets-v1.json").writeText(legacy, Charsets.UTF_8)

        val legacyDoc = StDirectorPresetStore(directory).getPreset("p2")
        assertEquals("Legacy", legacyDoc?.name)
        assertTrue(legacyDoc?.variableOverrides.isNullOrEmpty())
    }

    @Test fun invalidPresetsAreRejected() {
        val store = StDirectorPresetStore(temporary.newFolder())

        val duplicateIdentifier = doc("p1", "Duplicate", listOf(entry("same"), entry("same")))
        assertTrue(runCatching { store.savePreset(duplicateIdentifier) }.isFailure)

        val blankName = doc("p2", " ", listOf(entry("scene")))
        assertTrue(runCatching { store.savePreset(blankName) }.isFailure)

        val zeroEntries = doc("p3", "No entries", emptyList())
        assertTrue(runCatching { store.savePreset(zeroEntries) }.isFailure)

        val blankIdentifier = doc("p4", "Blank id", listOf(entry("")))
        assertTrue(runCatching { store.savePreset(blankIdentifier) }.isFailure)

        assertTrue(store.load().presets.isEmpty())
    }

    @Test fun corruptJsonFallsBackToEmptyWithoutOverwritingTheOriginalFile() {
        val directory = temporary.newFolder()
        val corrupt = "{ this is not valid json !!!"
        File(directory, "st-director-presets-v1.json").writeText(corrupt, Charsets.UTF_8)
        val store = StDirectorPresetStore(directory)

        val file = store.load()

        assertTrue(file.presets.isEmpty())
        assertNull(file.activePresetId)
        assertTrue(!store.lastLoadWarning.isNullOrBlank())
        assertEquals(corrupt, File(directory, "st-director-presets-v1.json").readText(Charsets.UTF_8))
    }

    @Test fun atomicWriteKeepsBackupOfPreviousVersionAndNoTempFile() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))

        val primary = File(directory, "st-director-presets-v1.json")
        val backup = File(directory, "st-director-presets-v1.backup.json")
        assertTrue(primary.isFile)
        assertTrue(backup.isFile)
        assertTrue(primary.readText(Charsets.UTF_8).contains("\"p2\""))
        assertTrue(backup.readText(Charsets.UTF_8).contains("\"p1\""))
        assertFalse(backup.readText(Charsets.UTF_8).contains("\"p2\""))
        assertTrue(directory.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun corruptPrimaryRecoversFromBackupAndLogsAuditEntry() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))
        val primary = File(directory, "st-director-presets-v1.json")
        primary.writeText("{ broken after incident !!!", Charsets.UTF_8)

        val reopened = StDirectorPresetStore(directory)
        val recovered = reopened.load()

        assertEquals(listOf("p1"), recovered.presets.map { it.id })
        assertTrue(!reopened.lastLoadWarning.isNullOrBlank())
        assertEquals("{ broken after incident !!!", primary.readText(Charsets.UTF_8))
        val audit = reopened.auditLog.entries()
        val recovery = audit.last { it.action == IllustrationAuditLog.ACTION_RECOVER_BACKUP }
        assertEquals("st-director-presets-v1.json", recovery.targetId)
        assertEquals("StDirectorPresetStore.read", recovery.sourceTag)
        assertEquals(1, recovery.remainingCount)
    }

    @Test fun missingPrimaryRecoversFromBackupWithWarning() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))
        assertTrue(File(directory, "st-director-presets-v1.json").delete())

        val reopened = StDirectorPresetStore(directory)
        val recovered = reopened.load()

        assertEquals(listOf("p1"), recovered.presets.map { it.id })
        assertTrue(!reopened.lastLoadWarning.isNullOrBlank())
        assertTrue(reopened.auditLog.entries().any {
            it.action == IllustrationAuditLog.ACTION_RECOVER_BACKUP && it.remainingCount == 1
        })
    }

    @Test fun failedWriteKeepsExistingPresetsIntact() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        val blocker = File(directory, "st-director-presets-v1.json.tmp")
        assertTrue(blocker.mkdirs())
        File(blocker, "occupant").writeText("x")

        val result = runCatching { store.savePreset(doc("p2", "Second", listOf(entry("outline")))) }

        assertTrue(result.isFailure)
        assertEquals(listOf("p1"), StDirectorPresetStore(directory).load().presets.map { it.id })
        assertEquals("First", store.getPreset("p1")?.name)
    }

    @Test fun concurrentSavePresetKeepsAllPresetsAndValidJson() {
        val directory = temporary.newFolder()
        val store = StDirectorPresetStore(directory)
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val errors = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        try {
            val futures = (0 until 24).map { index ->
                pool.submit {
                    try {
                        start.await()
                        store.savePreset(doc("p$index", "Preset $index", listOf(entry("scene"))))
                    } catch (error: Throwable) {
                        errors += error
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }

        assertTrue("concurrent errors: $errors", errors.isEmpty())
        val loaded = StDirectorPresetStore(directory).load()
        assertEquals((0 until 24).map { "p$it" }.toSet(), loaded.presets.map { it.id }.toSet())
        assertEquals(24, loaded.presets.size)
        assertTrue(directory.listFiles()!!.none { it.name.endsWith(".tmp") })
        assertEquals(24, store.auditLog.entries().count { it.action == IllustrationAuditLog.ACTION_OVERWRITE_STORE })
    }

    @Test fun deletePresetRecordsAuditEntryWithSourceAndRemainingCount() {
        val store = StDirectorPresetStore(temporary.newFolder())
        store.savePreset(doc("p1", "First", listOf(entry("scene"))))
        store.savePreset(doc("p2", "Second", listOf(entry("outline"))))

        store.deletePreset("p1")

        val entries = store.auditLog.entries()
        val deleted = entries.last { it.action == IllustrationAuditLog.ACTION_DELETE_PRESET }
        assertEquals("p1", deleted.targetId)
        assertEquals("StDirectorPresetStore.deletePreset", deleted.sourceTag)
        assertEquals(1, deleted.remainingCount)
        assertTrue(deleted.timestamp > 0L)
        assertTrue(entries.any { it.action == IllustrationAuditLog.ACTION_OVERWRITE_STORE && it.targetId == "p1" })
        assertEquals(IllustrationAuditLog.ACTION_DELETE_PRESET, entries.last().action)

        val countBeforeMissingDelete = entries.size
        store.deletePreset("missing")
        assertEquals(countBeforeMissingDelete, store.auditLog.entries().size)
    }

    private fun doc(
        id: String,
        name: String,
        entries: List<StPresetEntry>,
        overrides: Map<String, String> = emptyMap()
    ) = StPresetDocument(
        id = id,
        name = name,
        entries = entries,
        sourceSha256 = "sha",
        createdAt = 1L,
        variableOverrides = overrides
    )

    private fun entry(identifier: String, enabled: Boolean = true, content: String = "synthetic note") =
        StPresetEntry(identifier = identifier, name = identifier, enabled = enabled, content = content)
}
