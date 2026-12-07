package com.mozhi.reader.core.speech

import com.mozhi.reader.ai.audiobook.AudiobookSegmentKind
import com.mozhi.reader.ai.audiobook.DraftAudiobookSegment
import com.mozhi.reader.ai.audiobook.DialogueRuleSegmenter

/**
 * 阅读页「点句朗读」的定位结果：句子在章节正文中的 UTF-16 区间，以及规则能确定时的说话人。
 * [speaker] 为空表示旁白或无法可靠判断，调用方应回落到旁白音色。
 */
data class TapSentence(
    val span: SentenceSpan,
    val speaker: String? = null,
    val isDialogue: Boolean = false
)

/**
 * 一章的点击解析缓存：切句与对白规则只用算一次，之后每次点击按下标查。
 * 阅读页按「章 + 正文修订」持有它，避免每点一句都重新扫描整章。
 */
class TapSentenceSession internal constructor(
    private val body: String,
    private val spans: List<SentenceSpan>,
    private val dialogues: List<DraftAudiobookSegment>
) {
    fun resolve(offset: Int, dialogueOnly: Boolean = false): TapSentence? {
        if (body.isBlank()) return null
        val clamped = offset.coerceIn(0, body.length - 1)
        if (body[clamped].isWhitespace()) return null
        val span = spans.firstOrNull { clamped in it.start until it.end } ?: return null
        val dialogue = dialogues.firstOrNull {
            it.kind == AudiobookSegmentKind.DIALOGUE && clamped in it.startCharOffset until it.endCharOffset
        }
        if (dialogueOnly && dialogue == null) return null
        val speaker = dialogue?.roleName
            ?.takeIf { it.isNotBlank() && it != UNKNOWN_SPEAKER && dialogue.confidence >= MIN_SPEAKER_CONFIDENCE }
        return TapSentence(
            span = span,
            speaker = speaker,
            isDialogue = dialogue != null
        )
    }

    private companion object {
        const val UNKNOWN_SPEAKER = "对白"
        const val MIN_SPEAKER_CONFIDENCE = 0.9f
    }
}

/**
 * 把一次正文点击解析成「整句 + 说话人」。句界复用听书的 [SentenceSegmenter]，
 * 对白归属复用有声书的 [DialogueRuleSegmenter]，避免阅读与有声书出现两套切句规则。
 */
object TapSentenceResolver {

    fun session(body: String): TapSentenceSession = TapSentenceSession(
        body = body,
        spans = SentenceSegmenter.segment(body),
        dialogues = DialogueRuleSegmenter.segment(body)
    )

    fun resolve(body: String, offset: Int, dialogueOnly: Boolean = false): TapSentence? =
        session(body).resolve(offset, dialogueOnly)
}
