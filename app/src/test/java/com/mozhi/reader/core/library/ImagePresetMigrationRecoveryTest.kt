package com.mozhi.reader.core.library

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class ImagePresetMigrationRecoveryTest {
    @Test fun interruptedImportCanBeReplayedWithoutRestoringRemovedWords() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val firstId = "legacy-original-active"
            val secondId = "legacy-original-preset-test"
            val settings = mockk<ImageApiSettingsStore>()
            coEvery { settings.legacyCreativeConfigurations() } returns listOf(
                Triple(firstId, "Active", ImageApiSettings(positivePrompt = "watercolor, photo (medium)")),
                Triple(secondId, "Named", ImageApiSettings(negativePrompt = "blur")))
            val presets = ImageCreativePresets(database, settings)
            val sql = database.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER interrupt_import BEFORE INSERT ON image_style_templates WHEN NEW.id = '$secondId' BEGIN SELECT RAISE(ABORT, 'interrupted'); END")
            assertTrue(runCatching { presets.migrateLegacy() }.isFailure)
            val dao = database.imageConsistencyDao()
            assertNull(dao.template(firstId))
            sql.execSQL("DROP TRIGGER interrupt_import")
            presets.migrateLegacy()
            val migrated = requireNotNull(dao.template(firstId))
            assertTrue(migrated.specJson.contains("watercolor, photo (medium)"))
            assertTrue(requireNotNull(dao.template(secondId)).specJson.contains("blur"))
            val edited = migrated.copy(specJson = migrated.specJson.replace("watercolor, photo (medium)", "watercolor"))
            dao.saveTemplate(edited)
            presets.migrateLegacy()
            assertEquals(edited, dao.template(firstId))
        } finally {
            database.close()
        }
    }
}
