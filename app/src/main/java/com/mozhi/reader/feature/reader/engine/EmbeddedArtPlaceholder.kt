package com.mozhi.reader.feature.reader.engine

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.ShotStatus

/**
 * 正文段落级内联占位卡片状态：
 * - [PLANNING]: 已建分镜但尚未入生图队列（UNANALYZED / REVIEW / APPROVED）
 * - [GENERATING]: 已在队列或正在请求/采用（QUEUED / REQUESTING / ADOPTING）
 * - [FAILED]: 生图明确失败，点击可直接触发本章补画/重试
 * - [UNKNOWN]: 结果待核对，点击打开队列/进度核查
 */
enum class ArtPlaceholderState(val wireKey: String) {
    PLANNING("planning"),
    GENERATING("generating"),
    FAILED("failed"),
    UNKNOWN("unknown");

    companion object {
        fun fromWireKey(key: String?): ArtPlaceholderState? =
            entries.firstOrNull { it.wireKey == key }
    }
}

fun ShotStatus.toArtPlaceholderState(): ArtPlaceholderState? = when (this) {
    ShotStatus.UNANALYZED, ShotStatus.REVIEW, ShotStatus.APPROVED -> ArtPlaceholderState.PLANNING
    ShotStatus.QUEUED, ShotStatus.REQUESTING, ShotStatus.ADOPTING -> ArtPlaceholderState.GENERATING
    ShotStatus.FAILED -> ArtPlaceholderState.FAILED
    ShotStatus.UNKNOWN -> ArtPlaceholderState.UNKNOWN
    ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.PAUSED, ShotStatus.ANCHOR_EXPIRED -> null
}

fun ArtPlaceholderState.defaultLabel(): String = ""

/**
 * 将当前章节中尚未正式采用落库的活跃 [GenerationSession] 镜头映射为内联 [EmbeddedArt] 占位块。
 * 与已落库真实插图互斥：凡锚点已在 [adoptedOffsets]（或已有附近正式图）中的镜头不再显示占位。
 */
fun List<GenerationSession>.buildChapterArtPlaceholders(
    bookId: Long,
    chapterIndex: Int,
    adoptedOffsets: Set<Int>,
    labelForState: (ArtPlaceholderState) -> String = { it.defaultLabel() },
    resolveOffset: (Int) -> Int? = { it }
): List<EmbeddedArt> {
    if (isEmpty()) return emptyList()
    val matching = filter { it.input.bookId == bookId && it.input.chapterIndex == chapterIndex }
        .sortedByDescending { it.updatedAt }
    if (matching.isEmpty()) return emptyList()
    val seenAnchors = HashSet<Int>()
    val result = ArrayList<EmbeddedArt>()
    for (session in matching) {
        val passageMap = session.input.passages.associateBy { it.id }
        for (shot in session.shots.sortedBy { it.order }) {
            if (shot.adoptedVersionId != null) continue
            val state = shot.status.toArtPlaceholderState() ?: continue
            val firstPassage = shot.passageIds.firstNotNullOfOrNull { passageMap[it] } ?: continue
            val displayedOffset = resolveOffset(firstPassage.startOffset) ?: continue
            if (displayedOffset in adoptedOffsets || !seenAnchors.add(displayedOffset)) continue
            val baseLabel = labelForState(state)
            val summary = shot.summary.replace(Regex("\\s+"), " ").trim().take(18)
            val label = if (summary.isNotEmpty() && baseLabel.isNotEmpty() && state != ArtPlaceholderState.FAILED) {
                "$baseLabel · $summary"
            } else {
                baseLabel
            }
            result += EmbeddedArt(
                anchor = displayedOffset,
                imagePath = "",
                pixelWidth = 0,
                pixelHeight = 0,
                caption = label,
                sourceOffset = firstPassage.startOffset,
                placeholderKind = state.wireKey,
                placeholderSessionId = session.id,
                placeholderShotId = shot.id
            )
        }
    }
    return result.sortedBy { it.anchor }
}

/** 占位卡紧凑高度（像素）：约 56～72dp，避免过度撑大页面打断阅读节奏。 */
internal fun embeddedArtPlaceholderHeight(spec: TypesetSpec): Float =
    (spec.contentLineStep * 2.4f).coerceIn(112f, 180f)
