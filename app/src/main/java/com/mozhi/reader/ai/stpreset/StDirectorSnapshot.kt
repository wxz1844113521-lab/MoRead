package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import kotlinx.serialization.Serializable

/**
 * Frozen, serializable form of one `<image>` block returned by an ST multi-image director reply.
 * Stored inside [com.mozhi.reader.ai.illustrationv2.GenerationSessionInput.stDirector] so a later
 * per-shot freeze never calls the text model again.
 */
@Serializable
data class StDirectorCharacter(
    val index: Int,
    val prompt: String,
    val centers: String = "",
    val uc: String = ""
)

@Serializable
data class StDirectorImage(
    val order: Int,
    val regex: String,
    val titleStyled: String = "",
    val size: String = "",
    val sceneComposition: String = "",
    val characters: List<StDirectorCharacter> = emptyList(),
    /** Resolved character keys appearing in this specific shot (empty on scenery shots). */
    val characterKeys: List<String> = emptyList(),
    /** True when per-shot character identification ran (distinguishes intentional scenery from unannotated presets). */
    val characterKeysResolved: Boolean = false
)

@Serializable
data class StDirectorSnapshot(
    val presetId: String = "",
    val presetName: String = "",
    val images: List<StDirectorImage> = emptyList(),
    val warnings: List<String> = emptyList(),
    /** 本次 ST 导演请求命中的蓝灯/绿灯视觉设定，用于冻结提示词与镜头详情审计。 */
    val loreHits: List<FrozenLoreHit> = emptyList()
)

fun StImageReplyParser.StParsedImage.toDirectorImage(): StDirectorImage = StDirectorImage(
    order = order,
    regex = regex,
    titleStyled = titleStyled,
    size = size,
    sceneComposition = sceneComposition,
    characters = characters.sortedBy { it.index }.map {
        StDirectorCharacter(it.index, it.prompt, it.centers, it.uc)
    }
)

/** Finds the frozen ST image belonging to a planned shot (passage ids are `st-img-<order>`). */
fun stImageForShot(input: com.mozhi.reader.ai.illustrationv2.GenerationSessionInput, shot: PlannedShot): StDirectorImage {
    val snapshot = input.stDirector ?: error("这不是 ST 多图导演会话。")
    val passageId = shot.passageIds.singleOrNull() ?: error("ST 多图导演的每个镜头必须绑定单个锚点选段。")
    val order = stImageOrder(passageId) ?: error("镜头选段不是 ST 锚点选段：$passageId")
    return snapshot.images.firstOrNull { it.order == order }
        ?: error("会话缺少第 ${order + 1} 张图的冻结提示词，请重新规划。")
}

fun stImageOrder(passageId: String): Int? {
    val match = ST_IMAGE_ID.matchEntire(passageId) ?: return null
    return match.groupValues[1].toIntOrNull()
}

private val ST_IMAGE_ID = Regex("^st-img-(\\d+)$")