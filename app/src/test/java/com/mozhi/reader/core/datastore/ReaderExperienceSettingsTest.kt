package com.mozhi.reader.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import okio.FileSystem
import okio.Path.Companion.toPath
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderExperienceSettingsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun normalizationKeepsOrderAndExplicitEmptyWhileRejectingUnknownAndDuplicates() {
        assertEquals(ReaderBottomBarItems.DEFAULT, ReaderBottomBarItems.decode(null))
        assertEquals(emptyList<String>(), ReaderBottomBarItems.decode(""))
        assertEquals(listOf("image", "tts", "search", "layout", "contents"),
            ReaderBottomBarItems.normalize(listOf("unknown", "image", "image", "tts", "search", "layout", "contents", "bookmarks")))
    }

    @Test fun savedBarModeAndHiddenPresetsSurviveReopeningAndRestoreIsExplicit() = runTest {
        val file = File(temporary.root, "experience.preferences_pb")
        suspend fun open(block: suspend (ReaderSettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try { block(ReaderSettingsRepository(PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer, producePath = { file.absolutePath.toPath() })))) }
            finally { scope.coroutineContext.job.cancelAndJoin() }
        }
        open { repo ->
            repo.setReaderBottomBar(listOf("image", "search", "image"))
            repo.setImagePickParagraph(true)
            repo.hideBuiltinStyle("watercolor", true)
        }
        open { repo ->
            val settings = repo.settings.first()
            assertEquals(listOf("image", "search"), settings.readerBottomBarIds)
            assertTrue(settings.imagePickParagraph)
            assertEquals(setOf("watercolor"), settings.hiddenBuiltinStyleIds)
            repo.hideBuiltinStyle("watercolor", false)
            repo.setReaderBottomBar(emptyList())
        }
        open { repo ->
            assertTrue(repo.settings.first().readerBottomBarIds.isEmpty())
            assertTrue(repo.settings.first().hiddenBuiltinStyleIds.isEmpty())
        }
    }
}
