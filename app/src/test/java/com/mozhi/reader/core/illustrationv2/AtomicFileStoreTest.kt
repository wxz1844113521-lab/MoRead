package com.mozhi.reader.core.illustrationv2

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicFileStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun writeTextCreatesFileWithoutTempAndCreatesBackupOnOverwrite() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json")
        val backup = AtomicFileStore.defaultBackupFile(target)
        assertFalse(backup.exists())

        AtomicFileStore.writeText(target, "first", backup)
        assertEquals("first", target.readText())
        assertFalse(File(dir, "state.json.tmp").exists())
        assertFalse(backup.exists())

        AtomicFileStore.writeText(target, "second", backup)
        assertEquals("second", target.readText())
        assertEquals("first", backup.readText())
        assertFalse(File(dir, "state.json.tmp").exists())
        assertFalse(File(dir, "state.json.bak.tmp").exists())
    }

    @Test fun failedWriteKeepsOriginalFileIntactAndCleansTemp() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json").apply { writeText("original") }
        // A non-empty directory at the temp path forces FileOutputStream to fail before touching the target or backup.
        val blocker = File(dir, "state.json.tmp").apply { assertTrue(mkdirs()) }
        File(blocker, "keep").writeText("x")
        val backup = File(dir, "state.json.bak")

        val result = runCatching { AtomicFileStore.writeText(target, "updated", backup) }

        assertTrue(result.isFailure)
        assertEquals("original", target.readText())
        assertFalse(backup.exists())
        assertTrue(File(blocker, "keep").exists())
    }

    @Test fun readWithRecoveryFallsBackToBackupWhenPrimaryIsCorrupt() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json")
        val backup = File(dir, "state.json.bak")
        backup.writeText("good-backup")
        target.writeText("corrupt")

        val result = AtomicFileStore.readWithRecovery(target, backup) { source ->
            val text = source.readText()
            require(text != "corrupt") { "corrupt-primary" }
            text
        }

        assertNotNull(result)
        assertEquals("good-backup", result!!.value)
        assertTrue(result.fromBackup)
        assertTrue(!result.warning.isNullOrBlank())
        assertEquals("corrupt", target.readText())
    }

    @Test fun readWithRecoveryUsesBackupWhenPrimaryIsMissing() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json")
        val backup = File(dir, "state.json.bak").apply { writeText("backup-only") }

        val result = AtomicFileStore.readWithRecovery(target, backup) { it.readText() }

        assertNotNull(result)
        assertEquals("backup-only", result!!.value)
        assertTrue(result.fromBackup)
        assertTrue(!result.warning.isNullOrBlank())
    }

    @Test fun readWithRecoveryReturnsNullWhenNothingExists() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json")
        assertNull(AtomicFileStore.readWithRecovery(target, File(dir, "state.json.bak")) { it.readText() })
    }

    @Test fun readWithRecoveryRethrowsPrimaryErrorWhenBackupIsAlsoUnusable() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json").apply { writeText("primary-error") }
        val backup = File(dir, "state.json.bak").apply { writeText("backup-error") }

        val result = runCatching {
            AtomicFileStore.readWithRecovery(target, backup) { source ->
                if (source == target) error("primary-damaged") else error("backup-damaged")
            }
        }

        assertTrue(result.isFailure)
        assertEquals("primary-damaged", result.exceptionOrNull()?.message)
    }

    @Test fun shouldBackupGuardPreservesGoodBackupWhenPrimaryIsDamaged() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json")
        val backup = File(dir, "state.json.bak")
        val valid: (File) -> Boolean = { it.readText() == "valid" }

        AtomicFileStore.writeText(target, "valid", backup, valid)
        AtomicFileStore.writeText(target, "valid-2", backup, valid)
        assertEquals("valid", backup.readText())

        target.writeText("broken")
        AtomicFileStore.writeText(target, "valid-3", backup, valid)

        assertEquals("valid-3", target.readText())
        assertEquals("valid", backup.readText())
    }

    @Test fun concurrentWritesRemainAtomicAndLeaveNoTempFiles() {
        val dir = temporary.newFolder()
        val target = File(dir, "state.json")
        val backup = File(dir, "state.json.bak")
        val payloads = (0 until 8).map { index -> "payload-$index-" + "x".repeat(512 + index * 17) }
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val errors = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val seenInvalid = AtomicReference(false)
        try {
            val futures = (0 until 48).map { index ->
                pool.submit {
                    try {
                        start.await()
                        val payload = payloads[index % payloads.size]
                        if (index % 3 == 2) {
                            val read = runCatching {
                                AtomicFileStore.readWithRecovery(target, backup) { it.readText() }
                            }.getOrNull()
                            if (read != null && read.value !in payloads) seenInvalid.set(true)
                        } else {
                            AtomicFileStore.writeText(target, payload, backup)
                        }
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
        assertFalse(seenInvalid.get())
        assertTrue(target.readText() in payloads)
        assertFalse(File(dir, "state.json.tmp").exists())
        assertFalse(File(dir, "state.json.bak.tmp").exists())
    }
}