package com.mozhi.reader.core.update

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.mozhi.reader.BuildConfig
import com.mozhi.reader.R
import com.mozhi.reader.feature.settings.AppUpdateViewModel
import io.mockk.mockk
import io.mockk.confirmVerified
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
class NaiUpdateIsolationTest {
    @Test fun checksAndDownloadNeverTouchPreferencesNetworkOrCache() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val dataStore = mockk<DataStore<Preferences>>()
        val preferences = UpdatePreferencesStore(dataStore)
        val http = mockk<OkHttpClient>()
        val repository = AppUpdateRepository(context, http, preferences)
        val cache = File(context.cacheDir, UPDATE_DOWNLOAD_DIRECTORY)
        val before = cache.walkTopDown().map { it.path }.toList()
        assertTrue(BuildConfig.APPLICATION_ID.startsWith("com.mozhi.reader.novelai"))
        assertEquals("墨知·智绘实验版", context.getString(R.string.app_name))
        repository.check()
        repository.check(force = true)
        assertFalse(repository.state.value.upToDate)
        assertNull(repository.state.value.available)
        val release = UpdateRelease("v999", "blocked", "", "https://example.invalid/test.apk", "test.apk", 0, "")
        val failure = runCatching { repository.download(release) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(context.getString(R.string.nai_update_manual), failure?.message)
        assertNull(repository.state.value.downloadedApk)
        assertEquals(before, cache.walkTopDown().map { it.path }.toList())
        assertFalse(preferences.autoCheck.first())
        assertFalse(preferences.shouldCheck())
        preferences.setAutoCheck(true)
        preferences.markChecked()
        confirmVerified(dataStore, http)
    }

    @Test fun automaticViewModelCheckAndExplicitActionsCannotInstall() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val dataStore = mockk<DataStore<Preferences>>()
            val http = mockk<OkHttpClient>()
            val preferences = UpdatePreferencesStore(dataStore)
            val repository = AppUpdateRepository(RuntimeEnvironment.getApplication(), http, preferences)
            val viewModel = AppUpdateViewModel(repository, preferences)
            advanceUntilIdle()
            viewModel.checkNow()
            viewModel.downloadOrInstall()
            advanceUntilIdle()
            assertNull(repository.state.value.available)
            assertFalse(repository.state.value.upToDate)
            val context = mockk<Context>()
            assertFalse(AppUpdateInstaller.launch(context, File("untrusted.apk")))
            confirmVerified(context, dataStore, http)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
