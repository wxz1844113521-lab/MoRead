package com.mozhi.reader.feature.illustrationv2.host

import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.core.illustrationv2.SessionStoreLoad
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Ensures full session recovery (`runtime.service.recover()`) executes at most once per process
 * lifetime for each session store file, preventing repeated disk rewrites on every tab entry.
 */
internal object SessionRecoveryOnceGuard {
    private val recoveredStores = ConcurrentHashMap.newKeySet<String>()

    fun storeKeyFor(runtime: NovelAiIllustrationRuntime): String? = runCatching {
        val file = runtime.sessions.store.storageFile
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    }.getOrNull()

    fun claim(storeKey: String?): Boolean = if (storeKey == null) true else recoveredStores.add(storeKey)

    fun unclaim(storeKey: String?) {
        if (storeKey != null) recoveredStores.remove(storeKey)
    }

    internal fun resetForTests() {
        recoveredStores.clear()
    }
}

internal data class PrimaryChapterRefresh(
    val chapter: HostChapterContext,
    val load: SessionStoreLoad
)

internal suspend fun loadPrimaryChapterAndSessions(
    runtime: NovelAiIllustrationRuntime,
    bookId: Long,
    chapterIndex: Int
): PrimaryChapterRefresh = coroutineScope {
    val chapterTask = async { runtime.context(bookId, chapterIndex) }
    val sessionsTask = async { runtime.sessions.store.load() }
    PrimaryChapterRefresh(chapterTask.await(), sessionsTask.await())
}

/**
 * Populates non-first-frame fields (`liveInput` snapshot drift check and lore/preset metadata)
 * asynchronously after the studio header, chapter, and active session have already been emitted.
 */
internal fun NovelAiIllustrationViewModel.scheduleSecondaryRefresh(
    expectedBookId: Long,
    expectedChapterIndex: Int,
    session: GenerationSession?
) {
    secondaryRefreshJob?.cancel()
    secondaryRefreshJob = viewModelScope.launch {
        if (session != null) {
            val live = runCatching { runtime.currentInput(session) }.onFailure { error ->
                if (bookId == expectedBookId && chapterIndex == expectedChapterIndex &&
                    mutable.value.session?.id == session.id
                ) {
                    mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
                }
            }.getOrNull()
            if (bookId == expectedBookId && chapterIndex == expectedChapterIndex &&
                mutable.value.session?.id == session.id
            ) {
                mutable.value = mutable.value.copy(liveInput = live)
            }
        }
        if (bookId == expectedBookId && chapterIndex == expectedChapterIndex) {
            runCatching { refreshLore() }
        }
    }
}

/**
 * Runs one-time process-lifetime session recovery without blocking the first frame of the Create tab.
 */
internal fun NovelAiIllustrationViewModel.scheduleRecoveryIfNeeded() {
    val key = SessionRecoveryOnceGuard.storeKeyFor(runtime)
    if (!SessionRecoveryOnceGuard.claim(key)) return
    val expectedBook = bookId
    val expectedChapter = chapterIndex
    val preSessionId = mutable.value.session?.id
    val preSessionUpdatedAt = mutable.value.session?.updatedAt
    viewModelScope.launch {
        val result = runCatching { runtime.service.recover() }
        result.onSuccess { warnings ->
            val loaded = runCatching { runtime.sessions.store.load() }.getOrNull()
            if (bookId == expectedBook && chapterIndex == expectedChapter) {
                val current = mutable.value
                val stateEvolved = current.session?.id != preSessionId ||
                    current.session?.updatedAt != preSessionUpdatedAt
                val filtered = loaded?.sessions
                    ?.filter { it.input.bookId == expectedBook && it.input.chapterIndex == expectedChapter }
                    ?.sortedByDescending { it.updatedAt }
                val mergedWarnings = (current.warnings + warnings + loaded?.warnings.orEmpty()).distinct()
                if (filtered != null && !stateEvolved) {
                    val activeId = current.session?.id ?: saved.get<String>("nai-session")
                    val active = filtered.firstOrNull { it.id == activeId } ?: filtered.firstOrNull()
                    if (active?.id != current.session?.id ||
                        filtered != current.sessions ||
                        mergedWarnings != current.warnings
                    ) {
                        mutable.value = current.copy(
                            sessions = filtered,
                            session = active,
                            warnings = mergedWarnings
                        )
                    }
                } else if (mergedWarnings != current.warnings) {
                    mutable.value = current.copy(warnings = mergedWarnings)
                }
            }
        }.onFailure {
            SessionRecoveryOnceGuard.unclaim(key)
        }
    }
}
