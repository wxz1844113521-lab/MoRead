package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.IllustrationSessionService
import com.mozhi.reader.ai.illustrationv2.SessionAsset
import com.mozhi.reader.ai.illustrationv2.shotAnchor
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.library.IllustrationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

class HostAdoptionRecovery(
    private val illustrations: IllustrationRepository,
    private val sessions: IllustrationSessionRepository,
    private val service: IllustrationSessionService
) {
    suspend fun options(sessionId: String, shotId: String): List<SessionAsset> = withContext(Dispatchers.IO) {
        val session = sessions.get(sessionId)
        val shot = session.shots.first { it.id == shotId }
        val pendingId = shot.adoptionPendingVersionId ?: error("没有待核对的采用操作。")
        val pending = shot.versions.first { it.id == pendingId }.asset ?: error("待核对版本没有图片记录。")
        require(pending.recipeJson.isNotBlank()) { "待核对版本缺少完整配方。" }
        val offset = session.input.passages.filter { it.id in shot.passageIds }.minOf { it.startOffset }
        val anchor = shotAnchor(session.input, shot)
        illustrations.observeForReader(session.input.bookId).first().filter { image ->
            image.bookId == session.input.bookId && image.chapterIndex == session.input.chapterIndex &&
                image.charOffset == offset && image.textAnchorJson == anchor && image.recipeJson == pending.recipeJson &&
                (pending.assetId == null || image.id == pending.assetId && image.imagePath == pending.path) &&
                File(image.imagePath).let { it.isFile && it.length() > 0 }
        }.distinctBy { it.id }.map { image ->
            SessionAsset(image.imagePath, image.id, image.mediaType, image.pixelWidth, image.pixelHeight,
                image.recipeJson, image.createdAt)
        }
    }

    suspend fun resolve(sessionId: String, shotId: String, assetId: Long) {
        val formal = options(sessionId, shotId).singleOrNull { it.assetId == assetId }
            ?: error("所选正式资产不再符合当前正文引用，请重新核对。")
        service.resolvePendingAdoption(sessionId, shotId, formal)
    }
}
