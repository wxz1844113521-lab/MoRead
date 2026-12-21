package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage

/** Host-side values collected before the ST multi-image director is called. */
data class StDirectorInput(
    val body: String,
    val readableEnd: Int,
    val context: String = "",
    val characters: List<String> = emptyList(),
    val genericCharacters: List<String> = emptyList(),
    val genericOutfits: List<String> = emptyList(),
    /** 合并后的视觉设定文本，向后兼容旧调用方与 `世界书触发` 占位符。 */
    val loreText: String = "",
    val userRequest: String = "",
    val constantLoreText: String = "",
    val triggeredLoreText: String = "",
    /** 上一章 / 上两章的 `<ledger>` 状态账本，默认空串保持旧调用兼容。 */
    val prevLedger: String = "",
    val prevPrevLedger: String = "",
    val userName: String = "读者"
)

data class StDirectorOutcome(
    val snapshot: StDirectorSnapshot,
    val passages: List<SelectedPassage>,
    val proposals: List<ProposedShot>,
    val warnings: List<String> = emptyList(),
    /** 导演回复中可选的 `<ledger>` 状态账本，供下一章续接。 */
    val ledger: String = ""
)

/**
 * Pure orchestration helpers for the ST multi-image director route:
 * host placeholders → template messages → `<images>` reply → chapter-anchored passages/shots.
 * The paid chat call itself stays in the host runtime so tests can inject a synthetic reply.
 */
object StPresetDirector {

    fun buildVariables(input: StDirectorInput): StDirectorVariables {
        val mergedLore = input.loreText.trim().ifBlank {
            listOf(input.constantLoreText.trim(), input.triggeredLoreText.trim())
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
        }
        return StDirectorVariables(
            context = input.context,
            body = input.body.substring(0, input.readableEnd.coerceIn(0, input.body.length)),
            userRequest = input.userRequest,
            worldbookTrigger = mergedLore,
            characters = input.characters.joinToString("\n"),
            genericCharacters = input.genericCharacters.joinToString("\n"),
            genericOutfits = input.genericOutfits.joinToString("\n"),
            constantLoreText = input.constantLoreText,
            triggeredLoreText = input.triggeredLoreText,
            prevLedger = input.prevLedger,
            prevPrevLedger = input.prevPrevLedger,
            userName = input.userName
        )
    }

    fun buildMessages(
        document: StPresetDocument,
        input: StDirectorInput,
        random: kotlin.random.Random = kotlin.random.Random(0),
        mergeAdjacent: Boolean = false,
        mergeSystemUser: Boolean = false
    ): StRenderResult {
        require(document.enabledEntries.isNotEmpty()) { "ST 多图导演预设没有启用的条目。" }
        return StPresetTemplateEngine.render(
            document, buildVariables(input), random, initialVariables = document.variableOverrides,
            mergeAdjacent = mergeAdjacent, mergeSystemUser = mergeSystemUser
        )
    }

    /**
     * Re-attaches the frozen ST images when the host rebuilds the live input for validation,
     * so an unchanged chapter/recipe produces the same session fingerprint as the stored session.
     */
    fun carryStSnapshot(original: GenerationSessionInput, fresh: GenerationSessionInput): GenerationSessionInput =
        if (original.stDirector != null) fresh.copy(stDirector = original.stDirector) else fresh

    fun parseOutcome(
        document: StPresetDocument,
        raw: String,
        body: String,
        chapterIndex: Int,
        readableEnd: Int,
        loreHits: List<com.mozhi.reader.ai.illustrationv2.FrozenLoreHit> = emptyList(),
        flexibleAnchors: Boolean = false,
        maxImages: Int = StImageReplyParser.MAX_IMAGES
    ): StDirectorOutcome {
        val parsed = StImageReplyParser.parse(raw, maxImages)
        val mapped = StShotAnchorMapper.mapWithCursor(
            body, chapterIndex, readableEnd, parsed.images,
            flexible = flexibleAnchors, streamingOrder = true
        ).shots
        val proposals = StShotAnchorMapper.proposedShots(mapped)
        val snapshot = StDirectorSnapshot(
            presetId = document.id,
            presetName = document.name,
            images = parsed.images.map { it.toDirectorImage() },
            warnings = parsed.warnings,
            loreHits = loreHits
        )
        return StDirectorOutcome(snapshot, mapped.map { it.passage }, proposals, parsed.warnings, parsed.ledger)
    }

    fun withShotLimit(instruction: String, limit: Int?): String {
        if (limit == null) return instruction
        val constraint = "【镜头数与顺序要求】本章最多生成 $limit 个 <image> 镜头，" +
            "严格按正文从前到后顺序挑选最具画面感的场景，不要超过 $limit 个。"
        return listOf(instruction.trim().takeIf(String::isNotBlank), constraint)
            .filterNotNull().joinToString("\n\n")
    }
}
