package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.media.ImageGenerationEvidence
import com.mozhi.reader.ai.media.ImageEvidenceKind
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.library.ReaderTextAnchorCodec
import com.mozhi.reader.core.library.ReaderTextAnchors
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

internal const val HOST_SELECTION_SOURCE = "nai-host-selection-v1"
internal val hostJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

internal fun hostHash(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

@Serializable
data class HostCharacterSelection(val characterKey: String, val appearanceId: String, val outfitId: String? = null)

data class HostCharacter(
    val key: String,
    val name: String,
    val appearances: List<LookSpec>,
    val appearanceLocked: Boolean,
    val aliases: List<String> = emptyList()
)

data class HostOutfit(
    val id: String,
    val name: String,
    val detail: String,
    val positive: String = "",
    val description: String = ""
)

data class HostScheme(val id: String, val name: String, val model: String, val dimensions: String,
    val steps: Int, val sampler: String, val scale: Float)

data class HostChapterContext(
    val chapterTitle: String,
    val body: String,
    val readableEnd: Int,
    val characters: List<HostCharacter>,
    val outfits: List<HostOutfit>,
    val schemes: List<HostScheme>,
    val lore: List<LoreEntry> = emptyList(),
    val loreWarnings: List<String> = emptyList(),
    val directorName: String = "",
    val notices: List<String>
)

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

internal fun characterNotes(snapshots: List<CharacterSnapshot>): List<Pair<String, String>> =
    snapshots.map { it.name.ifBlank { it.key } to listOf(it.appearance, it.wardrobe).filter(String::isNotBlank).joinToString(", ") }
