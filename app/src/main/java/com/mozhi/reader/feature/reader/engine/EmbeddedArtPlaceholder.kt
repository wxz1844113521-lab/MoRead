package com.mozhi.reader.feature.reader.engine

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import kotlin.math.abs

internal const val DEFAULT_ADOPTED_NEAR_CHARS = 80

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
 * 将当前章节最新活跃/最近更新的单条 [GenerationSession] 中尚未正式采用落库的镜头映射为内联 [EmbeddedArt] 占位块。
 * - 只读取最新一条关联会话，避免历史陈旧会话残留幽灵虚线框；
 * - 当本章已无活跃任务且会话非 [SessionStatus.RUNNING] 时，不把陈旧 `UNANALYZED/REVIEW/APPROVED/QUEUED/REQUESTING` 渲染成进行中占位；
 * - 与已落库真实插图互斥：只要 [adoptedOffsets] 在 [nearOffsetTolerance] 字符范围内已有正式图，不再渲染占位。
 */
fun List<GenerationSession>.buildChapterArtPlaceholders(
    bookId: Long,
    chapterIndex: Int,
    adoptedOffsets: Set<Int>,
    labelForState: (ArtPlaceholderState) -> String = { it.defaultLabel() },
    resolveOffset: (Int) -> Int? = { it },
    hasActiveTask: Boolean = true,
    nearOffsetTolerance: Int = DEFAULT_ADOPTED_NEAR_CHARS
): List<EmbeddedArt> {
    if (isEmpty()) return emptyList()
    val matching = filter { it.input.bookId == bookId && it.input.chapterIndex == chapterIndex }
        .sortedByDescending { it.updatedAt }
    if (matching.isEmpty()) return emptyList()
    val targetSession = matching.firstOrNull { it.status == SessionStatus.RUNNING } ?: matching.first()
    val allowInProgress = hasActiveTask || targetSession.status == SessionStatus.RUNNING
    val seenAnchors = HashSet<Int>()
    val result = ArrayList<EmbeddedArt>()
    val passageMap = targetSession.input.passages.associateBy { it.id }
    for (shot in targetSession.shots.sortedBy { it.order }) {
        if (shot.adoptedVersionId != null) continue
        val state = shot.status.toArtPlaceholderState() ?: continue
        if (!allowInProgress && (state == ArtPlaceholderState.PLANNING || state == ArtPlaceholderState.GENERATING)) {
            continue
        }
        val firstPassage = shot.passageIds.firstNotNullOfOrNull { passageMap[it] } ?: continue
        val displayedOffset = resolveOffset(firstPassage.startOffset) ?: continue
        val hasNearbyAdopted = adoptedOffsets.any { abs(displayedOffset - it) <= nearOffsetTolerance }
        if (hasNearbyAdopted || !seenAnchors.add(displayedOffset)) continue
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
            placeholderSessionId = targetSession.id,
            placeholderShotId = shot.id
        )
    }
    return result.sortedBy { it.anchor }
}

/** 占位卡紧凑高度（像素）：约 56～72dp，避免过度撑大页面打断阅读节奏。 */
internal fun embeddedArtPlaceholderHeight(spec: TypesetSpec): Float =
    (spec.contentLineStep * 2.4f).coerceIn(112f, 180f)
