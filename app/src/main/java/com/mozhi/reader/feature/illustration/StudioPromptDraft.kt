package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.core.speech.SentenceSpan
import com.mozhi.reader.core.speech.SentenceSegmenter

/**
 * 生图选文的两种入口。字符模式沿用阅读页长按拖动得到的选区；
 * 段落模式在生成面板内按自然段点选，两者最终都落到同一份 source + 锚点。
 */
enum class StudioSelectMode { CHARACTER, SEGMENT }

/** 选段展开后超过场景整理上限；长度与上限由调用层映射成本地化提示，避免在纯逻辑层硬编码界面文案。 */
internal class SourceBudgetExceededException(val length: Int, val limit: Int) :
    IllegalArgumentException("source budget exceeded: $length/$limit")

/**
 * 段落选择的纯逻辑：不改原文、不依赖分页与字号，只按章节正文的 UTF-16 区间取文本。
 * 选中集合使用段落序号，拼接时按原文顺序排序，因此连续/非连续多选都得到同样的结果。
 */
object StudioSegmentSelection {
    const val DEFAULT_MAX_CHARS = 400
    const val SOURCE_LIMIT = 16_000

    fun paragraphs(body: String, maxChars: Int = DEFAULT_MAX_CHARS): List<SentenceSpan> =
        SentenceSegmenter.segmentParagraphs(body, maxChars)

    /** 按原文顺序拼接选中段落；空段落与重复段落不会产生空行或重复文本。 */
    fun assemble(body: String, spans: List<SentenceSpan>, selected: Set<Int>,
        limit: Int = SOURCE_LIMIT): String {
        if (body.isEmpty() || selected.isEmpty()) return ""
        val parts = selected.filter { it in spans.indices }.sorted().mapNotNull { index ->
            val span = spans[index]
            val from = span.start.coerceIn(0, body.length)
            val to = span.end.coerceIn(from, body.length)
            body.substring(from, to).trim().takeIf(String::isNotEmpty)
        }.distinct()
        val assembled = parts.joinToString("\n")
        if (assembled.length > limit) throw SourceBudgetExceededException(assembled.length, limit)
        return assembled
    }

    /** 选中段落覆盖的原文区间；未选中时返回 null。 */
    fun range(spans: List<SentenceSpan>, selected: Set<Int>): IntRange? {
        val picked = selected.filter { it in spans.indices }.sorted()
        if (picked.isEmpty()) return null
        return spans[picked.first()].start until spans[picked.last()].end
    }
}

/**
 * 提示词草稿的脏标记。AI 重新生成前必须先问用户，避免静默覆盖手改内容。
 * 只有用户主动「采用新内容」时才清空标记。
 */
data class StudioPromptDraft(
    val prompt: String = "",
    val negative: String = "",
    val promptDirty: Boolean = false,
    val negativeDirty: Boolean = false
) {
    val dirty: Boolean get() = promptDirty || negativeDirty
    val isEmpty: Boolean get() = prompt.isBlank() && negative.isBlank()

    fun promptEdited(value: String): StudioPromptDraft =
        copy(prompt = value, promptDirty = true)

    fun negativeEdited(value: String): StudioPromptDraft =
        copy(negative = value, negativeDirty = true)

    fun withGenerated(prompt: String, negative: String): StudioPromptDraft =
        copy(prompt = prompt, negative = negative, promptDirty = false, negativeDirty = false)

    fun cleared(): StudioPromptDraft = StudioPromptDraft()
}

/**
 * 原文变了，旧提示词就是针对另一段文字的，继续沿用会画出错误画面。
 * 因此连同配方一起作废；重新生成时再按新原文编排。
 */
fun StudioState.invalidatePrompt(): StudioState = copy(recipe = null, promptOverride = "", negativeOverride = "",
    promptEditMode = PromptEditMode.SCENE, sceneDirection = "", promptDirty = false, negativeDirty = false,
    sceneDirty = false, regenerateConfirm = false)

/**
 * 把编辑后的正向/负向提示词落到配方上。负向词写回 style.negative，
 * 因为 ImageConsistencyRepository.request() 只从 RecipeAssembler.assembled.negative 取值。
 */
fun ImageRecipe.withPromptOverrides(prompt: String, negative: String): ImageRecipe {
    val cleanNegative = negative.trim()
    return copy(
        promptOverride = prompt.trim(),
        exactRequest = true,
        style = if (cleanNegative.isBlank()) style else style.copy(negative = cleanNegative)
    )
}
