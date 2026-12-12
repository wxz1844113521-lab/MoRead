package com.mozhi.reader.core.media

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import okio.FileSystem
import okio.Path.Companion.toPath

class ImageCategoryModelsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun categoryDefaultsPersistIndependentlyWithoutChangingApiOrDispatch() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val data = PreferenceDataStoreFactory.create(scope = scope, storage = OkioStorage(
                FileSystem.SYSTEM, PreferencesSerializer,
                producePath = { temp.root.resolve("category.preferences_pb").absolutePath.toPath() }))
            val store = ImageApiSettingsStore(data)
            val bg = store.saveNamedPreset("Background", settings = ImageApiSettings(model = "bg-model"))
            val cg = store.saveNamedPreset("CG", settings = ImageApiSettings(model = "cg-model"))
            val active = store.current()
            val dispatch = store.currentGenerationDispatchSettings()
            assertTrue(store.snapshot.first().categoryModels.presetIds.isEmpty())
            store.setCategoryModel(ImageModelCategory.BACKGROUND, bg.id)
            store.setCategoryModel(ImageModelCategory.CG, cg.id)
            val restored = ImageApiSettingsStore(data)
            assertEquals(bg.id, restored.categoryPresetId(ImagePurpose.BACKGROUND))
            assertEquals(cg.id, restored.categoryPresetId(ImagePurpose.INLINE))
            assertEquals(cg.id, restored.categoryPresetId(ImagePurpose.GENERAL))
            assertNull(restored.categoryPresetId(ImagePurpose.SPRITE))
            assertEquals(active, restored.current())
            assertEquals(dispatch, restored.currentGenerationDispatchSettings())
            restored.deletePreset(bg.id)
            assertNull(restored.categoryPresetId(ImagePurpose.BACKGROUND))
            assertEquals(cg.id, restored.categoryPresetId(ImagePurpose.CG))
            data.edit { it[ImageModelCategory.SPRITE.key] = "deleted-model" }
            assertNull(restored.categoryPresetId(ImagePurpose.SPRITE))
            restored.setCategoryModel(ImageModelCategory.CG, null)
            assertNull(restored.categoryPresetId(ImagePurpose.CG))
        } finally { scope.cancel() }
    }
}
