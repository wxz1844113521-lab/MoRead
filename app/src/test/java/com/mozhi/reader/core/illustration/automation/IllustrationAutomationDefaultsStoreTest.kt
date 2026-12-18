package com.mozhi.reader.core.illustration.automation

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.database.entity.IllustrationAutomationPolicyEntity
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IllustrationAutomationDefaultsStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun createStore(file: File, scope: CoroutineScope) = PreferenceDataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer, producePath = { file.absolutePath.toPath() }),
        scope = scope
    )

    @Test
    fun unsetDefaultFallsBackToConservativePolicy() = runBlocking {
        val file = File(temporary.root, "automation-defaults.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = IllustrationAutomationDefaultsStore(createStore(file, scope))
            assertEquals(IllustrationAutomationPolicy(), store.defaultPolicy())
            assertNull(store.configuredDefaultPolicy())
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun savedDefaultIsPersistedAndUsedByBooksWithoutPolicyRow() = runBlocking {
        val file = File(temporary.root, "automation-defaults-saved.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = IllustrationAutomationDefaultsStore(createStore(file, scope))
            val custom = IllustrationAutomationPolicy(
                mode = IllustrationAutomationMode.IMMERSIVE,
                density = IllustrationDensity.CUSTOM,
                customImageCount = 7,
                preGenerateChapters = 3,
                immersiveAuthorized = true
            )
            store.saveDefaultPolicy(custom)
            assertEquals(custom, store.defaultPolicy())
            assertEquals(custom, store.configuredDefaultPolicy())

            val dao = mockk<IllustrationAutomationDao>(relaxed = true)
            coEvery { dao.policy(99L) } returns null
            val repository = IllustrationAutomationRepository(dao, store)
            assertEquals(custom, repository.policy(99L))

            coEvery { dao.policy(100L) } returns IllustrationAutomationPolicyEntity(
                bookId = 100L,
                mode = IllustrationAutomationMode.SMART_ASSISTED.name,
                density = IllustrationDensity.RICH.name,
                preGenerateChapters = 2,
                updatedAt = 1L
            )
            val perBook = repository.policy(100L)
            assertEquals(IllustrationAutomationMode.SMART_ASSISTED, perBook.mode)
            assertEquals(IllustrationDensity.RICH, perBook.density)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }
}