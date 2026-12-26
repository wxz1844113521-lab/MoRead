package com.mozhi.reader.feature.illustrationv2.host

import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.resolveChapterShotLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

/**
 * Runs a tracked reload without letting background sync calls permanently starve user actions.
 * While [isReloading] is true, [pickChapterWithGlobalLimit] can safely join or cancel this reload.
 */
internal fun NovelAiIllustrationViewModel.executeTrackedReload() {
    if (bookId < 0 || chapterIndex < 0) return
    if (mutable.value.busy && !isReloading) return
    refreshJob?.cancel()
    val token = Any()
    refreshToken = token
    isReloading = true
    mutable.value = mutable.value.copy(busy = true, error = null)
    refreshJob = viewModelScope.launch {
        try {
            refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
        } finally {
            if (refreshToken === token) {
                refreshToken = null
                refreshJob = null
                isReloading = false
                mutable.value = mutable.value.copy(busy = false)
            }
        }
    }
}

/**
 * Resolves the global per-chapter shot cap from settings and starts planning immediately.
 * Never silently swallows taps: cancels stale background reloads, waits if the chapter is still
 * loading, and reports clear errors when planning genuinely cannot proceed.
 */
fun NovelAiIllustrationViewModel.pickChapterWithGlobalLimit() {
    if (mutable.value.pickingChapter) return
    mutable.value = mutable.value.copy(pickingChapter = true, error = null)
    viewModelScope.launch {
        var handedOff = false
        try {
            if (isReloading) {
                val pending = refreshJob
                if (mutable.value.chapter == null && pending != null) {
                    pending.join()
                } else {
                    refreshToken = null
                    refreshJob = null
                    isReloading = false
                    pending?.cancelAndJoin()
                    mutable.value = mutable.value.copy(busy = false)
                }
            }
            if (bookId < 0 || chapterIndex < 0 || mutable.value.chapter == null) {
                mutable.value = mutable.value.copy(
                    error = hostContext.getString(R.string.v144_studio_plan_need_chapter)
                )
                return@launch
            }
            if (mutable.value.busy) {
                mutable.value = mutable.value.copy(
                    error = hostContext.getString(R.string.v144_studio_plan_busy_notice)
                )
                return@launch
            }
            val bodyLen = mutable.value.chapter?.body?.length ?: 0
            val configured = runCatching { runtime.executionSettings.current().maxShotsPerChapter }.getOrDefault(0)
            val resolved = resolveChapterShotLimit(
                maxShotsPerChapter = configured,
                chapterLength = bodyLen,
                fallbackPolicy = IllustrationAutomationPolicy()
            ) ?: (bodyLen / 1200).coerceIn(2, 10)
            handedOff = true
            pickChapter(resolved, prepare = true)
            if (!mutable.value.busy) handedOff = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
        } finally {
            if (!handedOff) {
                mutable.value = mutable.value.copy(pickingChapter = false)
            }
        }
    }
}
