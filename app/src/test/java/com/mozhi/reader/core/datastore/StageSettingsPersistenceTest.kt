package com.mozhi.reader.core.datastore

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StageSettingsPersistenceTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun repository(scope: CoroutineScope) = ReaderSettingsRepository(
        PreferenceDataStoreFactory.create(
            storage = OkioStorage(
                FileSystem.SYSTEM,
                PreferencesSerializer,
                producePath = { File(temporary.root, "stage.preferences_pb").absolutePath.toPath() }
            ),
            scope = scope
        )
    )

    @Test fun concurrentPlaybackEditsMergeAndTheSwitchSurvivesRestartInBothPositions() = runTest {
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = repository(firstScope)
            repo.setStageSettings(StageSettings(textReveal = StageTextReveal.TYPE, novelCg = false))
            listOf(
                launch { repo.updateStageSettings { it.copy(novelTypewriter = true) } },
                launch { repo.updateStageSettings { it.copy(typingSpeed = 1.6f) } },
                launch { repo.updateStageSettings { it.copy(autoSpeed = 1.5f) } }
            ).joinAll()
        } finally {
            firstScope.coroutineContext.job.cancelAndJoin()
        }

        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = repository(secondScope)
            val saved = repo.stageSettings.first()
            assertTrue(saved.novelTypewriter)
            assertEquals(1.6f, saved.typingSpeed)
            assertEquals(1.5f, saved.autoSpeed)
            assertEquals(StageTextReveal.TYPE, saved.textReveal)
            assertFalse(saved.novelCg)
            repo.updateStageSettings { it.copy(novelTypewriter = false) }
        } finally {
            secondScope.coroutineContext.job.cancelAndJoin()
        }

        val thirdScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val saved = repository(thirdScope).stageSettings.first()
            assertFalse(saved.novelTypewriter)
            assertEquals(StageTextReveal.TYPE, saved.textReveal)
            assertEquals(1.6f, saved.typingSpeed)
            assertEquals(1.5f, saved.autoSpeed)
        } finally {
            thirdScope.coroutineContext.job.cancelAndJoin()
        }
    }
}
