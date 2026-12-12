package com.mozhi.reader.feature.reader.novelvn

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner

private tailrec fun Context.vnActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.vnActivity()
    else -> null
}

@Composable
internal fun VnSystemBars(fullscreen: Boolean) {
    val activity = LocalContext.current.vnActivity() ?: return
    val window = activity.window
    ResumedSystemBars(window, fullscreen, WindowInsetsCompat.Type.systemBars())
    DisposableEffect(window) {
        val keptAwake = window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (!keptAwake) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

@Composable
internal fun ResumedSystemBars(window: Window?, hidden: Boolean, bars: Int) {
    if (window == null) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val control = remember(window, lifecycle, bars) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        ResumedSystemBarControl(lifecycle, hidden, captureRestore = {
            val insets = ViewCompat.getRootWindowInsets(window.decorView)
            val statusVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
            val navigationVisible = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
            val behavior = controller.systemBarsBehavior
            val restore: () -> Unit = {
                controller.systemBarsBehavior = behavior
                if (bars and WindowInsetsCompat.Type.statusBars() != 0) {
                    if (statusVisible) controller.show(WindowInsetsCompat.Type.statusBars())
                    else controller.hide(WindowInsetsCompat.Type.statusBars())
                }
                if (bars and WindowInsetsCompat.Type.navigationBars() != 0) {
                    if (navigationVisible) controller.show(WindowInsetsCompat.Type.navigationBars())
                    else controller.hide(WindowInsetsCompat.Type.navigationBars())
                }
            }
            restore
        }, applyHidden = { hide ->
            if (hide) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(bars)
            } else controller.show(bars)
        })
    }
    SideEffect { control.update(hidden) }
    DisposableEffect(control) {
        lifecycle.addObserver(control)
        onDispose {
            lifecycle.removeObserver(control)
            control.release()
        }
    }
}

internal class ResumedSystemBarControl(
    private val lifecycle: Lifecycle,
    private var hidden: Boolean,
    private val captureRestore: () -> (() -> Unit),
    private val applyHidden: (Boolean) -> Unit
) : LifecycleEventObserver {
    private var restore: (() -> Unit)? = null
    private var appliedHidden: Boolean? = null

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> {
                if (restore == null) restore = captureRestore()
                update(hidden)
            }
            Lifecycle.Event.ON_PAUSE -> release()
            else -> Unit
        }
    }

    fun update(hidden: Boolean) {
        this.hidden = hidden
        if (restore != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && appliedHidden != hidden) {
            applyHidden(hidden)
            appliedHidden = hidden
        }
    }

    fun release() {
        val previous = restore ?: return
        restore = null
        appliedHidden = null
        previous()
    }
}

@Composable
internal fun systemAllowsVnMotion(): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun allowed() = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)
    var enabled by remember(context) { mutableStateOf(allowed()) }
    DisposableEffect(context, owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) enabled = allowed() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return enabled
}
