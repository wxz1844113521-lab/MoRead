package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.media.ImageGenerationEvidence
import com.mozhi.reader.ai.media.ImageEvidenceKind
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.worldbook.EffectiveWorldbookSnapshot
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.library.ReaderTextAnchorCodec
import com.mozhi.reader.core.library.ReaderTextAnchors
import kotlinx.serialization.json.Json
import java.security.MessageDigest

internal const val HOST_SELECTION_SOURCE = "nai-host-selection-v1"
internal val hostJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }
internal fun hostHash(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal fun mapHostRules(snapshot: EffectiveWorldbookSnapshot?, instruction: String): RuleSnapshot {
    require(snapshot == null || snapshot.canGenerate) { snapshot?.blockers?.joinToString("；").orEmpty() }
    val rules = snapshot?.rules.orEmpty().map { rule ->
        RuleEntry(rule.id, rule.title, rule.sourceEnabled, RuleStage.valueOf(rule.stage.name),
            rule.renderedText, rule.unresolvedVariables.toList(), unknownFields =
                rule.unknownFields.mapValues { it.value.toString() }, effectiveEnabled = true)
    } + if (instruction.isBlank()) emptyList() else listOf(
        RuleEntry("nai-host-instruction", "本次镜头要求", true, RuleStage.PLANNING, instruction))
    return RuleSnapshot(snapshot?.worldbookId ?: "no-worldbook", (snapshot?.version ?: 0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        hostHash((snapshot?.fingerprint ?: "no-worldbook") + hostJson.encodeToString(rules)), rules, snapshot?.warnings.orEmpty())
}

internal fun validateHostPassages(body: String, readableEnd: Int, chapterIndex: Int,
    passages: List<SelectedPassage>): List<SelectedPassage> {
    require(passages.isNotEmpty() && passages.map { it.id }.distinct().size == passages.size) { "请选择不重复的正文选段。" }
    return passages.map { passage ->
        require(passage.id.isNotBlank() && passage.chapterIndex == chapterIndex && passage.startOffset >= 0 &&
            passage.endOffset > passage.startOffset && passage.endOffset <= readableEnd &&
            body.substring(passage.startOffset, passage.endOffset) == passage.text && passage.text.isNotBlank()) {
            "选段已变化或超过已读范围，请从正文重新选择。"
        }
        require(!(passage.startOffset in 1 until body.length && body[passage.startOffset].isLowSurrogate() &&
            body[passage.startOffset - 1].isHighSurrogate()) &&
            !(passage.endOffset in 1 until body.length && body[passage.endOffset].isLowSurrogate() &&
                body[passage.endOffset - 1].isHighSurrogate())) { "选段不能截断一个完整字符。" }
        val anchor = ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(body, passage.startOffset,
            passage.endOffset, ChineseConversionMode.OFF))
        require(passage.stableAnchor.isBlank() || passage.stableAnchor == anchor) { "原文锚点已变化，请重新选段。" }
        passage.copy(stableAnchor = anchor)
    }
}

internal fun ImageRecipe.withHostSelections(selections: List<HostCharacterSelection>): ImageRecipe = copy(
    evidence = evidence.filterNot { it.source == HOST_SELECTION_SOURCE } + ImageGenerationEvidence(
        ImageEvidenceKind.Character, HOST_SELECTION_SOURCE, hostJson.encodeToString(selections)))

fun ImageRecipe.hostSelections(): List<HostCharacterSelection> {
    val entry = evidence.singleOrNull { it.source == HOST_SELECTION_SOURCE }
        ?: error("旧会话缺少明确的角色与服装选择，请重新绑定后审核。")
    return hostJson.decodeFromString(entry.value)
}
