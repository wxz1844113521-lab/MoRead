package com.mozhi.reader.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.PersonaEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.EmbeddedArt
import com.mozhi.reader.feature.reader.engine.ReaderIllustrationMark
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.engine.buildChapterArtPlaceholders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 组装正文嵌入插图（含未完成镜头占位卡），供翻页与滚动共用。 */
internal fun buildMergedEmbeddedArt(
    chapterIndex: Int,
    displayMode: IllustrationDisplayMode,
    illustrationMarks: List<ReaderIllustrationMark>,
    embeddedArtIds: Set<Long>,
    visibleIllustrations: List<IllustrationEntity>,
    personas: List<PersonaEntity>,
    artCaption: String,
    artCaptionBy: String,
    placeholders: List<EmbeddedArt>,
    resolveStart: (IllustrationEntity) -> Int?
): Map<Int, List<EmbeddedArt>> {
    if (displayMode == IllustrationDisplayMode.TEXT_ONLY) return emptyMap()
    val realArt = illustrationMarks.filter { it.id in embeddedArtIds }.mapNotNull { mark ->
        val image = visibleIllustrations.firstOrNull {
            it.id == mark.id && it.chapterIndex == mark.chapterIndex && resolveStart(it) == mark.startCharOffset
        } ?: return@mapNotNull null
        val by = image.createdByPersonaId?.let { id -> personas.firstOrNull { it.id == id }?.name }
        val caption = image.displayName.trim().takeIf { it.isNotEmpty() }
            ?: image.sourceText.trim().take(18).takeIf { it.isNotEmpty() }?.let { if (it.length >= 18) "$it…" else it }
            ?: by?.let { String.format(artCaptionBy, it) } ?: artCaption
        val panelCount = com.mozhi.reader.ai.media.ImageRecipeCodec.decode(image.recipeJson)?.comicPanelCount ?: 1
        mark.chapterIndex to EmbeddedArt(
            anchor = mark.startCharOffset, imagePath = image.imagePath, illustrationId = image.id,
            sourceOffset = image.charOffset, pixelWidth = image.pixelWidth, pixelHeight = image.pixelHeight,
            caption = caption, widthFraction = displayMode.widthFraction, heightFraction = displayMode.heightFraction,
            displayModeKey = displayMode.key, allowShrinkToFit = displayMode.allowShrinkToFit,
            forcePageBreak = displayMode.forcePageBreak, collapsedStrip = displayMode.collapsedStrip,
            comicPanelCount = panelCount
        )
    }.groupBy({ it.first }, { it.second })
    return if (placeholders.isEmpty()) realArt
    else realArt + (chapterIndex to (realArt[chapterIndex].orEmpty() + placeholders))
}

/**
 * 轻量订阅当前阅读章节的未完成配图镜头并映射为正文段落级占位块。
 * 仅在切章、任务状态变化或可见插图列表变化时异步读盘一次，不做后台空转轮询。
 */
@Composable
internal fun rememberChapterArtPlaceholders(
    store: GenerationSessionStore,
    bookId: Long,
    chapterIndex: Int,
    tasks: List<IllustrationAutomationTask>,
    adoptedOffsets: Set<Int>,
    enabled: Boolean,
    resolveOffset: (Int) -> Int? = { it }
): List<EmbeddedArt> {
    val context = LocalContext.current
    val sessionRevision by store.revisions.collectAsStateWithLifecycle()
    val liveProgressMap by IllustrationLiveProgressStore.state.collectAsStateWithLifecycle()
    val chapterLive = liveProgressMap[bookId to chapterIndex]
    var placeholders by remember(bookId, chapterIndex) { mutableStateOf<List<EmbeddedArt>>(emptyList()) }
    val chapterTasks = remember(tasks, chapterIndex) {
        tasks.filter { it.chapterIndex == chapterIndex }
    }
    val hasActiveTask = remember(chapterTasks, chapterLive) {
        chapterLive != null || chapterTasks.any {
            it.status in setOf(
                IllustrationAutomationTask.Status.QUEUED,
                IllustrationAutomationTask.Status.ANALYZING,
                IllustrationAutomationTask.Status.PLANNED,
                IllustrationAutomationTask.Status.GENERATING
            )
        }
    }
    val taskSignature = remember(chapterTasks) {
        chapterTasks.joinToString("|") { "${it.id}:${it.status}:${it.adoptedImages}:${it.generatedImages}:${it.updatedAt}" }
    }
    val labelForState: (ArtPlaceholderState) -> String = remember(context) {
        { state ->
            when (state) {
                ArtPlaceholderState.PLANNING -> context.getString(R.string.v138_art_placeholder_planning)
                ArtPlaceholderState.GENERATING -> context.getString(R.string.v138_art_placeholder_generating)
                ArtPlaceholderState.FAILED -> context.getString(R.string.v138_art_placeholder_failed)
                ArtPlaceholderState.UNKNOWN -> context.getString(R.string.v138_art_placeholder_unknown)
            }
        }
    }
    LaunchedEffect(enabled, bookId, chapterIndex, taskSignature, hasActiveTask, sessionRevision, adoptedOffsets, chapterLive?.stage, chapterLive?.inFlightImages) {
        if (!enabled || bookId <= 0L || chapterIndex < 0) {
            placeholders = emptyList()
            return@LaunchedEffect
        }
        placeholders = runCatching {
            withContext(Dispatchers.IO) {
                store.load().sessions.buildChapterArtPlaceholders(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    adoptedOffsets = adoptedOffsets,
                    labelForState = labelForState,
                    resolveOffset = resolveOffset,
                    hasActiveTask = hasActiveTask
                )
            }
        }.getOrDefault(emptyList())
    }
    return placeholders
}

/** 处理正文内联占位卡点击：失败直接触发该章重试，进行中/待核对原地打开本章配图抽屉。 */
internal fun handleArtPlaceholderTap(
    image: ReaderPageImage,
    bookId: Long,
    onRetryChapter: (Int) -> Unit,
    onOpenQueue: (bookId: Long, chapterIndex: Int) -> Unit
): Boolean {
    val state = ArtPlaceholderState.fromWireKey(image.placeholderKind) ?: return false
    if (state == ArtPlaceholderState.FAILED) {
        onRetryChapter(image.chapterIndex)
    } else {
        onOpenQueue(bookId, image.chapterIndex)
    }
    return true
}
