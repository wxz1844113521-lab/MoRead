package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime

private val ACTIVE_SHOT_REQUEST_STATUSES = setOf(
    ShotStatus.REQUESTING,
    ShotStatus.QUEUED,
    ShotStatus.ADOPTING
)

/**
 * Deletes a single shot from a session and cleans up any adopted inline illustration records
 * belonging to that shot so the reader and studio stay consistent.
 *
 * Returns true if the session became empty and was removed, false otherwise.
 */
internal suspend fun deleteShotFromSession(
    runtime: NovelAiIllustrationRuntime,
    sessionId: String,
    shotId: String,
    activeErrorMessage: String = "Shot is still running"
): Boolean {
    val session = runtime.sessions.get(sessionId)
    val target = session.shots.firstOrNull { it.id == shotId } ?: return false
    require(target.status !in ACTIVE_SHOT_REQUEST_STATUSES) { activeErrorMessage }
    deleteAdoptedAssetsForShot(runtime, target)
    val remaining = session.shots
        .filterNot { it.id == shotId }
        .sortedBy { it.order }
        .mapIndexed { index, shot -> shot.copy(order = index) }
    if (remaining.isEmpty()) {
        runtime.sessions.delete(sessionId)
        return true
    }
    runtime.sessions.update(sessionId) { current ->
        current.copy(
            shots = remaining,
            currentShotId = current.currentShotId?.takeUnless { it == shotId }
        )
    }
    return false
}

/**
 * Removes all non-running sessions for a chapter and deletes their adopted inline illustrations.
 */
internal suspend fun clearChapterSessionsAndAdopted(
    runtime: NovelAiIllustrationRuntime,
    bookId: Long,
    chapterIndex: Int,
    runningErrorMessage: String = "Session is still running"
): Int {
    val sessions = runtime.sessions.store.load().sessions
        .filter { it.input.bookId == bookId && it.input.chapterIndex == chapterIndex }
    sessions.forEach { session ->
        require(session.status != SessionStatus.RUNNING) { runningErrorMessage }
        require(session.shots.none { it.status in ACTIVE_SHOT_REQUEST_STATUSES }) { runningErrorMessage }
    }
    sessions.forEach { session ->
        session.shots.forEach { shot -> deleteAdoptedAssetsForShot(runtime, shot) }
        runtime.sessions.delete(session.id)
    }
    runCatching {
        runtime.database.illustrationAutomationDao().clearChapterTaskSessions(
            bookId = bookId,
            chapterIndex = chapterIndex,
            reason = "Chapter session cleared",
            now = System.currentTimeMillis()
        )
    }
    return sessions.size
}

internal suspend fun deleteAdoptedAssetsForShot(
    runtime: NovelAiIllustrationRuntime,
    shot: PlannedShot
) {
    val assetIds = buildSet {
        shot.adoptedVersionId?.let { adoptedId ->
            val adoptedVersion = shot.versions.firstOrNull { it.id == adoptedId }
            adoptedVersion?.asset?.assetId?.let(this::add)
            adoptedVersion?.candidates?.mapNotNull { it.assetId }?.forEach(this::add)
        }
        if (shot.status == ShotStatus.ADOPTED) {
            shot.versions.forEach { version ->
                version.asset?.assetId?.let(this::add)
                version.candidates.mapNotNull { it.assetId }.forEach(this::add)
            }
        }
    }
    assetIds.forEach { assetId ->
        if (assetId > 0L) {
            runCatching {
                runtime.illustrations.get(assetId)?.let { entity ->
                    runtime.illustrations.delete(entity, confirmedUses = true)
                }
            }
        }
    }
}

/** Deletes one storyboard shot (and its adopted inline illustration if present) from the active session. */
fun NovelAiIllustrationViewModel.deleteShot(shotId: String) = execute {
    val session = mutable.value.session ?: return@execute
    val sessionRemoved = deleteShotFromSession(
        runtime = runtime,
        sessionId = session.id,
        shotId = shotId,
        activeErrorMessage = hostContext.getString(R.string.v139_studio_error_shot_active)
    )
    if (sessionRemoved && saved.get<String>("nai-session") == session.id) {
        saved.remove<String>("nai-session")
    }
    refresh()
}

/** Clears drafts and all sessions (including adopted inline records) for the current chapter. */
fun NovelAiIllustrationViewModel.clearChapterSession() = execute {
    if (bookId >= 0L && chapterIndex >= 0) {
        clearChapterSessionsAndAdopted(
            runtime = runtime,
            bookId = bookId,
            chapterIndex = chapterIndex,
            runningErrorMessage = hostContext.getString(R.string.v139_studio_error_session_running)
        )
    }
    saved.remove<String>("nai-session")
    clearDrafts()
    refresh()
}
