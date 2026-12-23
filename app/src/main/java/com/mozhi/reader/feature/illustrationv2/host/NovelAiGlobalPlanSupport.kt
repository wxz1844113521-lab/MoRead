package com.mozhi.reader.feature.illustrationv2.host

import androidx.lifecycle.viewModelScope
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.resolveChapterShotLimit
import kotlinx.coroutines.launch

/** Resolves the global per-chapter shot cap from settings and starts planning immediately. */
fun NovelAiIllustrationViewModel.pickChapterWithGlobalLimit() {
    if (mutable.value.busy) return
    val bodyLen = mutable.value.chapter?.body?.length ?: 0
    viewModelScope.launch {
        val configured = runCatching { runtime.executionSettings.current().maxShotsPerChapter }.getOrDefault(0)
        val resolved = resolveChapterShotLimit(
            maxShotsPerChapter = configured,
            chapterLength = bodyLen,
            fallbackPolicy = IllustrationAutomationPolicy()
        ) ?: (bodyLen / 1200).coerceIn(2, 10)
        pickChapter(resolved, prepare = true)
    }
}
