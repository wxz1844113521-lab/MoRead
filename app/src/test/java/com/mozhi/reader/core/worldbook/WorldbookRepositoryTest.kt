package com.mozhi.reader.core.worldbook

import com.mozhi.reader.ai.worldbook.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorldbookRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()
    private val source = """{"entries":{"7":{"constant":true,"disable":false,"content":"{{character}}","unknown":[1,2]}}}"""

    @Test fun isolatedStoreReopensWithBindingsStageAndOneMountPerBook() {
        val directory = temporary.newFolder()
        val repository = WorldbookRepository(directory)
        val first = repository.import(source, "safe.json")
        val second = repository.import(source.replace("character", "outfit"), "other.json")
        assertTrue(repository.list().mountedByBook.isEmpty())
        repository.setMounted("book", first.id)
        repository.setMounted("book", second.id)
        repository.setEntryStage(second.id, "7", WorldbookStage.CHARACTER)
        repository.bindVariable(second.id, "7", "outfit", "blue coat")
        val reopened = WorldbookRepository(directory)
        assertEquals(mapOf("book" to second.id), reopened.list().mountedByBook)
        assertTrue(reopened.preview("book", second.id).canGenerate)
        assertEquals("blue coat", reopened.preview("book", second.id).rules.single().renderedText)
        assertFalse(reopened.preview("book", first.id).canGenerate)
        assertEquals(first.sourceRoot, reopened.list().documents.first().sourceRoot)
    }

    @Test fun twoRepositoryInstancesSerializeConcurrentImportsWithoutLosingUpdates() {
        val directory = temporary.newFolder()
        val first = WorldbookRepository(directory)
        val second = WorldbookRepository(directory)
        val workers = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..16).map { index -> workers.submit {
                (if (index % 2 == 0) first else second).import(source.replace("character", "character$index"), "safe$index.json")
            } }
            tasks.forEach { it.get(20, TimeUnit.SECONDS) }
        } finally { workers.shutdownNow() }
        assertEquals(16, first.list().documents.size)
        assertEquals(16L, first.list().version)
        assertTrue(directory.listFiles().orEmpty().none { it.extension == "tmp" })
    }

    @Test fun damagedFileIsPreservedAndMutationsBlockUntilExplicitRecovery() {
        val directory = temporary.newFolder()
        val repository = WorldbookRepository(directory)
        val document = repository.import(source, "safe.json")
        repository.setMounted("book", document.id)
        val file = File(directory, "worldbooks.json")
        file.writeText("broken")
        assertNotNull(repository.list().warning)
        assertThrows(IllegalStateException::class.java) { repository.setMounted("book", null) }
        assertEquals("broken", file.readText())
        val restored = repository.recoverFromBackup()
        assertNotNull(restored.warning)
        assertEquals(document.id, repository.list().documents.single().id)
        assertTrue(directory.listFiles().orEmpty().any { it.name.startsWith("worldbooks.damaged.") && it.readText() == "broken" })
    }

    @Test fun interruptedTemporaryWriteAndFailedImportDoNotReplaceGoodState() {
        val directory = temporary.newFolder()
        val repository = WorldbookRepository(directory)
        repository.import(source, "safe.json")
        val before = File(directory, "worldbooks.json").readText()
        File(directory, "worldbooks.abandoned.tmp").writeText("partial write")
        assertThrows(WorldbookImportException::class.java) { repository.import("broken", "invalid.json") }
        assertEquals(1, WorldbookRepository(directory).list().documents.size)
        assertEquals(before, File(directory, "worldbooks.json").readText())
    }

    @Test fun disabledSourceStateSurvivesExplicitToggleAndReopen() {
        val directory = temporary.newFolder()
        val repository = WorldbookRepository(directory)
        val document = repository.import(source.replace("false", "true"), "safe.json")
        repository.setEntryEnabled(document.id, "7", true)
        val entry = WorldbookRepository(directory).list().documents.single().entries.single()
        assertFalse(entry.sourceEnabled)
        assertTrue(entry.enabled)
        assertEquals(document.sourceRoot, repository.list().documents.single().sourceRoot)
    }

    @Test fun failedAtomicPublicationKeepsPreviousStateAndCleansTemporaryFile() {
        val directory = temporary.newFolder()
        val repository = WorldbookRepository(directory)
        val document = repository.import(source, "safe.json")
        val before = File(directory, "worldbooks.json").readText()
        val failing = WorldbookRepository(directory) { temporary, target ->
            if (target.name == "worldbooks.json") throw IOException("simulated publication failure")
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        assertThrows(IOException::class.java) { failing.setMounted("book", document.id) }
        assertEquals(before, File(directory, "worldbooks.json").readText())
        assertTrue(repository.list().mountedByBook.isEmpty())
        assertTrue(directory.listFiles().orEmpty().none { it.extension == "tmp" })
    }
}
