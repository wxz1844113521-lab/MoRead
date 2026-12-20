package com.mozhi.reader.feature.reader

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

/**
 * 正文空白区单击/双击解耦器（修 E6-8）：
 * 第一次点击先进入短窗等待而不立即触发工具栏显隐；若窗口内收到第二次点击，
 * 取消待定单击并直接触发双击（如唤起配图面板），彻底消除双击前工具栏闪烁。
 * 无双击回调时立即触发单击，零额外延迟。
 */
internal class ReaderBlankTapHandler(
    private val windowMs: Long = DOUBLE_TAP_WINDOW_MS,
    private val postDelayed: (delayMs: Long, action: () -> Unit) -> Any,
    private val cancelPending: (token: Any) -> Unit
) {
    private var pendingToken: Any? = null

    fun onTap(doubleTap: (() -> Unit)?, onSingleTap: () -> Unit) {
        if (doubleTap == null) {
            cancel()
            onSingleTap()
            return
        }
        val existing = pendingToken
        if (existing != null) {
            pendingToken = null
            cancelPending(existing)
            doubleTap()
            return
        }
        var token: Any? = null
        token = postDelayed(windowMs) {
            if (pendingToken === token) {
                pendingToken = null
                onSingleTap()
            }
        }
        pendingToken = token
    }

    fun cancel() {
        val existing = pendingToken ?: return
        pendingToken = null
        cancelPending(existing)
    }

    companion object {
        const val DOUBLE_TAP_WINDOW_MS = 300L
    }
}

@Composable
internal fun rememberReaderBlankTapHandler(): ReaderBlankTapHandler {
    val handler = remember {
        val main = Handler(Looper.getMainLooper())
        ReaderBlankTapHandler(
            postDelayed = { delayMs, action ->
                val runnable = Runnable(action)
                main.postDelayed(runnable, delayMs)
                runnable
            },
            cancelPending = { token -> main.removeCallbacks(token as Runnable) }
        )
    }
    DisposableEffect(handler) {
        onDispose { handler.cancel() }
    }
    return handler
}
