package com.mozhi.reader.core.illustrationv2

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IllustrationAuditLogTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun recordPersistsMetadataFieldsAndEntriesRoundTrip() {
        val file = File(temporary.newFolder(), "audit.jsonl")
        var now = 1_700_000_000_000L
        val log = IllustrationAuditLog(file, clock = { now++ })

        assertTrue(log.record("deleteSession", "session-1", "IllustrationSessionRepository.delete", 3))
        assertTrue(log.record("deletePreset", "preset-1", "StDirectorPresetStore.deletePreset", 0))

        val entries = log.entries()
        assertEquals(2, entries.size)
        assertEquals(1_700_000_000_000L, entries[0].timestamp)
        assertEquals("deleteSession", entries[0].action)
        assertEquals("session-1", entries[0].targetId)
        assertEquals("IllustrationSessionRepository.delete", entries[0].sourceTag)
        assertEquals(3, entries[0].remainingCount)
        assertEquals("deletePreset", entries[1].action)
        assertEquals(0, entries[1].remainingCount)
        assertFalse(File(file.parentFile, "audit.jsonl.bak").exists())
        assertFalse(File(file.parentFile, "audit.jsonl.tmp").exists())
    }

    @Test fun ringTruncatesOldestEntriesWhenFileExceedsLimit() {
        val file = File(temporary.newFolder(), "audit.jsonl")
        val log = IllustrationAuditLog(file, maxBytes = 512, clock = { 1000L })
        for (index in 0 until 40) {
            assertTrue(log.record("overwriteStore", "target-$index", "IllustrationAuditLogTest", index))
        }
        assertTrue(file.length() <= 512)
        val entries = log.entries()
        assertTrue(entries.isNotEmpty())
        assertEquals("target-39", entries.last().targetId)
        assertFalse(entries.any { it.targetId == "target-0" })
        assertEquals(entries.size, file.readLines().count { it.isNotBlank() })
    }

    @Test fun sanitizesControlCharactersAndTruncatesOversizedFields() {
        val file = File(temporary.newFolder(), "audit.jsonl")
        val log = IllustrationAuditLog(file)
        val longTarget = "id-" + "a".repeat(300) + "\nINJECTED"
        val source = "source\r\n\twith\tcontrols"

        assertTrue(log.record("delete\nSession", longTarget, source, -5))

        val entry = log.entries().single()
        assertFalse(entry.action.contains('\n'))
        assertFalse(entry.targetId.contains('\n'))
        assertFalse(entry.sourceTag.contains('\n'))
        assertFalse(entry.sourceTag.contains('\r'))
        assertTrue(entry.targetId.length <= 128)
        assertTrue(entry.sourceTag.length <= 96)
        assertEquals(0, entry.remainingCount)
        assertEquals(1, file.readLines().count { it.isNotBlank() })
    }

    @Test fun oversizedFileFromEarlierRunIsTrimmedOnNextRecord() {
        val file = File(temporary.newFolder(), "audit.jsonl")
        val seed = IllustrationAuditLog(file, maxBytes = 64 * 1024, clock = { 1L })
        repeat(20) { index -> assertTrue(seed.record("deleteSession", "old-$index", "seed", index)) }
        val bounded = IllustrationAuditLog(file, maxBytes = 400, clock = { 2L })

        assertTrue(bounded.record("deleteSession", "newest", "test", 9))
        assertTrue(file.length() <= 400)
        assertEquals("newest", bounded.entries().last().targetId)
    }

    @Test fun concurrentRecordsStayBoundedAndParsable() {
        val file = File(temporary.newFolder(), "audit.jsonl")
        val log = IllustrationAuditLog(file, maxBytes = 2048, clock = { 5L })
        val pool = Executors.newFixedThreadPool(6)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until 6).map { worker ->
                pool.submit {
                    start.await()
                    repeat(25) { index -> log.record("overwriteStore", "w$worker-$index", "concurrency", index) }
                }
            }
            start.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        assertTrue(file.length() <= 2048)
        val entries = log.entries()
        assertTrue(entries.isNotEmpty())
        assertTrue(entries.all { it.action == "overwriteStore" && it.sourceTag == "concurrency" })
        assertFalse(File(file.parentFile, "audit.jsonl.tmp").exists())
    }

    @Test fun recordNeverThrowsWhenAuditPathIsBlocked() {
        val dir = temporary.newFolder()
        val blocked = File(dir, "audit.jsonl").apply { assertTrue(mkdirs()) }
        File(blocked, "occupant").writeText("x")
        val log = IllustrationAuditLog(blocked)
        assertFalse(log.record("deleteSession", "id", "test", 0))
        assertTrue(log.entries().isEmpty())
    }

    @Test fun malformedLinesAreSkippedWhenReadingEntries() {
        val file = File(temporary.newFolder(), "audit.jsonl")
        val log = IllustrationAuditLog(file)
        assertTrue(log.record("deleteSession", "good", "test", 1))
        file.appendText("not-json\n")
        assertTrue(log.record("deletePreset", "good-2", "test", 0))
        val entries = log.entries()
        assertEquals(listOf("good", "good-2"), entries.map { it.targetId })
    }
}