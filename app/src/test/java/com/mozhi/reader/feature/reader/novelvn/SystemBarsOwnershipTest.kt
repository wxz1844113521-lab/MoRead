package com.mozhi.reader.feature.reader.novelvn

import android.app.Activity
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mozhi.reader.feature.workbench.WorkbenchVisualApplication
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = WorkbenchVisualApplication::class)
class SystemBarsOwnershipTest {
    @get:Rule val compose = createComposeRule()
    private val hideStatus = "hide:${WindowInsetsCompat.Type.statusBars()}"
    private val showStatus = "show:${WindowInsetsCompat.Type.statusBars()}"
    private val showNavigation = "show:${WindowInsetsCompat.Type.navigationBars()}"
    private val hideSystem = "hide:${WindowInsetsCompat.Type.systemBars()}"
    private val showSystem = "show:${WindowInsetsCompat.Type.systemBars()}"

    private class Host : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test fun policyUpdatesWaitForResumeAndDoNotRestoreBetweenValues() {
        val host = Host()
        val hidden = mutableStateOf(false)
        val events = mutableListOf<String>()
        withController(events) { window ->
            compose.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides host) {
                    ResumedSystemBars(window, hidden.value, WindowInsetsCompat.Type.statusBars())
                }
            }
            compose.runOnIdle { host.registry.currentState = Lifecycle.State.STARTED }
            compose.runOnIdle { assertEquals(emptyList<String>(), events); hidden.value = true }
            compose.runOnIdle { assertEquals(emptyList<String>(), events); host.registry.currentState = Lifecycle.State.RESUMED }
            compose.runOnIdle { assertEquals(listOf(hideStatus), events); hidden.value = false }
            compose.runOnIdle { assertEquals(listOf(hideStatus, showStatus), events); hidden.value = true }
            compose.runOnIdle { assertEquals(listOf(hideStatus, showStatus, hideStatus), events) }
            compose.mainClock.advanceTimeBy(1_000)
            compose.runOnIdle { assertEquals(listOf(hideStatus, showStatus, hideStatus), events) }
        }
    }

    @Test fun pausedReaderCannotOverwriteResumedVnWhenItsCompositionIsDisposed() {
        val reader = Host()
        val vn = Host()
        val readerVisible = mutableStateOf(true)
        val vnVisible = mutableStateOf(false)
        val vnFullscreen = mutableStateOf(true)
        val events = mutableListOf<String>()
        withController(events) { window ->
            compose.setContent {
                if (readerVisible.value) CompositionLocalProvider(LocalLifecycleOwner provides reader) {
                    ResumedSystemBars(window, true, WindowInsetsCompat.Type.statusBars())
                }
                if (vnVisible.value) CompositionLocalProvider(LocalLifecycleOwner provides vn) {
                    ResumedSystemBars(window, vnFullscreen.value, WindowInsetsCompat.Type.systemBars())
                }
            }
            compose.runOnIdle { reader.registry.currentState = Lifecycle.State.RESUMED }
            compose.runOnIdle {
                reader.registry.currentState = Lifecycle.State.STARTED
                vn.registry.currentState = Lifecycle.State.STARTED
                vnVisible.value = true
            }
            compose.runOnIdle { assertEquals(listOf(hideStatus, showStatus), events); vn.registry.currentState = Lifecycle.State.RESUMED }
            compose.runOnIdle { readerVisible.value = false }
            compose.runOnIdle { assertEquals(listOf(hideStatus, showStatus, hideSystem), events); vn.registry.currentState = Lifecycle.State.STARTED }
            compose.runOnIdle { vnFullscreen.value = false }
            compose.runOnIdle {
                assertEquals(listOf(hideStatus, showStatus, hideSystem, showStatus, showNavigation), events)
                vn.registry.currentState = Lifecycle.State.RESUMED
            }
            compose.runOnIdle {
                assertEquals(listOf(hideStatus, showStatus, hideSystem, showStatus, showNavigation, showSystem), events)
                vn.registry.currentState = Lifecycle.State.STARTED
                readerVisible.value = true
            }
            compose.runOnIdle {
                assertEquals(listOf(hideStatus, showStatus, hideSystem, showStatus, showNavigation,
                    showSystem, showStatus, showNavigation), events)
                reader.registry.currentState = Lifecycle.State.RESUMED
                vnVisible.value = false
            }
            compose.runOnIdle {
                assertEquals(listOf(hideStatus, showStatus, hideSystem, showStatus, showNavigation,
                    showSystem, showStatus, showNavigation, hideStatus), events)
            }
        }
    }

    @Test fun disposedResumedPageReleasesBeforeNextPageTakesControl() {
        val previous = Host()
        val next = Host()
        val events = mutableListOf<String>()
        val previousControl = ResumedSystemBarControl(previous.lifecycle, true,
            captureRestore = { { events += "restore previous" } },
            applyHidden = { events += "apply previous" })
        val nextControl = ResumedSystemBarControl(next.lifecycle, false,
            captureRestore = { { events += "restore next" } },
            applyHidden = { events += "apply next" })
        previous.registry.addObserver(previousControl)
        next.registry.addObserver(nextControl)
        previous.registry.currentState = Lifecycle.State.RESUMED
        previous.registry.removeObserver(previousControl)
        previousControl.release()
        next.registry.currentState = Lifecycle.State.RESUMED
        previousControl.release()
        assertEquals(listOf("apply previous", "restore previous", "apply next"), events)
        next.registry.currentState = Lifecycle.State.STARTED
        nextControl.release()
        assertEquals(listOf("apply previous", "restore previous", "apply next", "restore next"), events)
    }

    @Test fun vnHasNoDelayedApplyAndRestoresKeepAwakeOnlyWhenDisposed() {
        val host = Host()
        val visible = mutableStateOf(true)
        val events = mutableListOf<String>()
        withController(events) { window ->
            val activity = mockk<Activity>()
            every { activity.window } returns window
            compose.setContent {
                if (visible.value) CompositionLocalProvider(
                    LocalContext provides activity, LocalLifecycleOwner provides host
                ) {
                    VnSystemBars(true)
                }
            }
            compose.runOnIdle {
                assertEquals(emptyList<String>(), events)
                assertEquals(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                host.registry.currentState = Lifecycle.State.RESUMED
            }
            compose.mainClock.advanceTimeBy(1_000)
            compose.runOnIdle {
                assertEquals(listOf(hideSystem), events)
                host.registry.currentState = Lifecycle.State.STARTED
                assertEquals(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                visible.value = false
            }
            compose.runOnIdle {
                assertEquals(listOf(hideSystem, showStatus, showNavigation), events)
                assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    private fun withController(events: MutableList<String>, block: (Window) -> Unit) {
        val window = mockk<Window>()
        val view = View(RuntimeEnvironment.getApplication())
        val attributes = WindowManager.LayoutParams()
        val controller = mockk<WindowInsetsControllerCompat>(relaxed = true)
        every { window.decorView } returns view
        every { window.attributes } returns attributes
        every { window.addFlags(any()) } answers { attributes.flags = attributes.flags or firstArg<Int>() }
        every { window.clearFlags(any()) } answers { attributes.flags = attributes.flags and firstArg<Int>().inv() }
        every { controller.systemBarsBehavior } returns WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        every { controller.hide(any()) } answers { events += "hide:${firstArg<Int>()}" }
        every { controller.show(any()) } answers { events += "show:${firstArg<Int>()}" }
        mockkStatic(WindowCompat::class)
        try {
            every { WindowCompat.getInsetsController(window, view) } returns controller
            block(window)
        } finally {
            unmockkStatic(WindowCompat::class)
        }
    }
}
