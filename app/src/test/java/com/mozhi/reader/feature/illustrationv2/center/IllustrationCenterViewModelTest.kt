package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationScheduler
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationCenterViewModelTest {
    private val library = mockk<LibraryRepository>(relaxed = true)
    private val illustrations = mockk<IllustrationRepository>(relaxed = true)
    private val automation = mockk<IllustrationAutomationRepository>(relaxed = true)
    private val scheduler = mockk<IllustrationAutomationScheduler>(relaxed = true)
    private val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
    private val media = mockk<AiMediaGenerationService>(relaxed = true)
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test fun sectionRouteRoundTripsAndDefaultsToCreate() {
        IllustrationCenterSection.entries.forEach { section ->
            assertEquals(section, IllustrationCenterSection.fromRoute(section.routeArg))
        }
        assertEquals(IllustrationCenterSection.CREATE, IllustrationCenterSection.fromRoute(null))
        assertEquals(IllustrationCenterSection.CREATE, IllustrationCenterSection.fromRoute("unknown"))
    }

    @Test fun openWithoutBookIsReadyAndHasNoBook() = runTest {
        val vm = IllustrationCenterViewModel(library, illustrations, automation, scheduler, runtime, media, context)
        vm.open(0L, -1)
        val state = vm.state.value
        assertTrue(state.ready)
        assertFalse(state.hasBook)
        assertNull(state.error)
    }

    @Test fun missingOrRemovedBookReportsError() = runTest {
        coEvery { library.getBook(42L) } returns null
        val vm = IllustrationCenterViewModel(library, illustrations, automation, scheduler, runtime, media, context)
        vm.open(42L, -1)
        val state = vm.state.value
        assertTrue(state.ready)
        assertFalse(state.hasBook)
        assertEquals(context.getString(com.mozhi.reader.R.string.iv2_center_book_missing), state.error)
    }

    @Test fun setupWizardStaysClosedUntilManuallyReopenedAndDismissRestoresDone() = runTest {
        val vm = IllustrationCenterViewModel(library, illustrations, automation, scheduler, runtime, media, context)
        assertTrue(vm.state.value.visionSetupDone)
        vm.reopenVisionSetup()
        assertFalse(vm.state.value.visionSetupDone)
        vm.dismissVisionSetup()
        assertTrue(vm.state.value.visionSetupDone)
    }
}
