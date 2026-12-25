package com.mozhi.reader.ai.stpreset

import kotlin.text.MatchResult

/**
 * Parses an ST director model reply carrying an `<images>` XML payload into structured shot candidates.
 *
 * The parser tolerates tag casing, attributes and whitespace, but never guesses: a missing or
 * unclosed `<images>` / `<image>` / required field aborts with [IllegalArgumentException] instead
 * of scraping text out of the surrounding prose.
 */
object StImageReplyParser {

    const val MAX_IMAGES = 32

    private const val MAX_FIELD_LENGTH = 20_000
    private const val MAX_IMAGE_BODY_LENGTH = 60_000

    private val OPTIONS = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    private val COMPLETE_IMAGES_BLOCK = Regex("""<images\b[^>]*>([\s\S]*?)</images\s*>""", RegexOption.IGNORE_CASE)
    private val TAG_THINK_BLOCK = Regex("""<Tag_think\b[^>]*>[\s\S]*?</Tag_think\s*>""", RegexOption.IGNORE_CASE)

    /** True when the reply contains a closed `<images>...</images>` block (used to detect truncated streams). */
    fun isCompleteImagesReply(raw: String): Boolean =
        COMPLETE_IMAGES_BLOCK.containsMatchIn(com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(raw))

    data class StParsedCharacter(
        val index: Int,
        val prompt: String,
        val centers: String = "",
        val uc: String = ""
    )

    data class StParsedImage(
        val order: Int,
        val regex: String,
        val titleStyled: String,
        val tagThink: String,
        val size: String,
        val sceneComposition: String,
        val characters: List<StParsedCharacter>,
        val rawPrompt: String = ""
    )

    data class StReplyParseResult(
        val images: List<StParsedImage>,
        val warnings: List<String> = emptyList(),
        /** 可选的跨章状态账本 `<ledger>...</ledger>` 内容；没有时为空串。 */
        val ledger: String = ""
    )

    fun parse(raw: String, maxImages: Int = MAX_IMAGES): StReplyParseResult {
        val cleaned = com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(raw)
        val warnings = mutableListOf<String>()
        val complete = COMPLETE_IMAGES_BLOCK.findAll(cleaned).lastOrNull()
        val imagesInner = if (complete != null) {
            complete.groupValues[1]
        } else {
            val imagesOpen = Regex("<images\\b[^>]*>", OPTIONS).find(cleaned)
                ?: throw IllegalArgumentException("未在模型回复中找到 <images> 标签")
            val imagesClose = Regex("</images\\s*>", OPTIONS).find(cleaned, imagesOpen.range.last + 1)
            if (imagesClose != null) {
                cleaned.substring(imagesOpen.range.last + 1, imagesClose.range.first)
            } else {
                val tail = cleaned.substring(imagesOpen.range.last + 1)
                val salvagedCount = Regex("<image\\b[^>]*>(.*?)</image\\s*>", OPTIONS).findAll(tail).count()
                if (salvagedCount == 0) {
                    throw IllegalArgumentException("<images> 标签未闭合")
                }
                warnings.add("回复在 </images> 前被截断，已挽救前 $salvagedCount 个完整镜头")
                tail
            }
        }

        val imageBlocks = Regex("<image\\b[^>]*>(.*?)</image\\s*>", OPTIONS).findAll(imagesInner).toList()
        if (imageBlocks.isEmpty()) {
            throw IllegalArgumentException("<images> 内未找到 <image> 标签")
        }
        val effectiveLimit = maxImages.coerceIn(1, MAX_IMAGES)
        if (imageBlocks.size > effectiveLimit) {
            warnings.add("图片数量 ${imageBlocks.size} 超过上限 $effectiveLimit，已保留前 $effectiveLimit 个镜头")
        }

        val images = imageBlocks.take(effectiveLimit).mapIndexed { index, match ->
            parseImage(index, match.groupValues[1], warnings)
        }
        return StReplyParseResult(images, warnings, extractLedger(cleaned))
    }

    /** Parses one standalone `<image>...</image>` block during streaming without waiting for `</images>`. */
    fun parseSingleImageBlock(order: Int, block: String): Pair<StParsedImage, List<String>> {
        val cleaned = com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(block)
        val match = Regex("<image\\b[^>]*>(.*?)</image\\s*>", OPTIONS).find(cleaned)
        val body = match?.groupValues?.get(1) ?: cleaned
        val warnings = mutableListOf<String>()
        return parseImage(order, body, warnings) to warnings
    }

    /** 提取回复中可选的 `<ledger>...</ledger>`；未闭合或缺失时返回空串，不影响 `<images>` 解析。 */
    fun extractLedger(raw: String): String {
        val cleaned = com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(raw)
        val open = Regex("<ledger\\b[^>]*>", OPTIONS).find(cleaned) ?: return ""
        val close = Regex("</ledger\\s*>", OPTIONS).find(cleaned, open.range.last + 1) ?: return ""
        return cleaned.substring(open.range.last + 1, close.range.first).trim()
    }

    private fun parseImage(order: Int, body: String, warnings: MutableList<String>): StParsedImage {
        val n = order + 1
        if (body.length > MAX_IMAGE_BODY_LENGTH) {
            throw IllegalArgumentException("第 $n 张图字段超长，请精简预设或降低单次图数")
        }

        val tagThink = extractOptional(body, "Tag_think", n, warnings)
        // 先提取 <Tag_think>，再剥离其块体，防止思考文本里提及的 <regex>/<prompts>/<size> 劫持真实字段。
        val effectiveBody = TAG_THINK_BLOCK.replace(body, "")

        val regexMatches = Regex("<regex\\b[^>]*>(.*?)</regex\\s*>", OPTIONS).findAll(effectiveBody).toList()
        if (regexMatches.isEmpty()) {
            throw IllegalArgumentException("第 $n 张图缺少必填的 <regex> 标签")
        }
        if (regexMatches.size > 1) {
            warnings.add("第 $n 张图出现多个 <regex>，已取第一个")
        }
        val regexRaw = regexMatches.first().groupValues[1].trim()
        if (regexRaw.isEmpty()) {
            throw IllegalArgumentException("第 $n 张图的 <regex> 不能为空")
        }
        val regexLines = regexRaw.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val regex = if (regexLines.size > 1) {
            warnings.add("第 $n 张图的 <regex> 含多行文本，已取首个非空行")
            regexLines.first()
        } else {
            regexLines.firstOrNull().orEmpty()
        }
        checkFieldLength(n, "<regex>", regex)

        val titleStyled = extractOptional(effectiveBody, "title_styled", n, warnings)
        val size = extractOptional(effectiveBody, "size", n, warnings)

        val promptsInner = extractTag(effectiveBody, "prompts")
        val promptsScope = promptsInner ?: effectiveBody
        var barePromptsScene = ""
        if (promptsInner != null) {
            val hasScene = extractTag(promptsInner, "scene_composition") != null
            val hasCharacter = characterBlockMatches(promptsInner).isNotEmpty()
            if (!hasScene && !hasCharacter) {
                val bare = promptsInner.trim()
                if (bare.isEmpty()) {
                    throw IllegalArgumentException("第 $n 张图的 <prompts> 内既无 <scene_composition> 也无 <character_*> 块")
                }
                checkFieldLength(n, "<prompts>", bare)
                warnings.add("第 $n 张图的 <prompts> 未使用 <scene_composition> 包裹，已按场景提示词读取")
                barePromptsScene = bare
            }
        }
        val sceneComposition = barePromptsScene.ifBlank {
            extractOptional(promptsScope, "scene_composition", n, warnings, warn = false)
        }
        val characters = parseCharacterBlocks(promptsScope, n, warnings)

        return StParsedImage(
            order = order,
            regex = regex,
            titleStyled = titleStyled,
            tagThink = tagThink,
            size = size,
            sceneComposition = sceneComposition,
            characters = characters,
            rawPrompt = promptsInner ?: ""
        )
    }

    private fun parseCharacterBlocks(scope: String, n: Int, warnings: MutableList<String>): List<StParsedCharacter> {
        val blocks = characterBlockMatches(scope).map { match ->
            val number = match.groupValues[1]
            val close = Regex("</character_" + Regex.escape(number) + "\\s*>", OPTIONS)
                .find(scope, match.range.last + 1)
            val inner = if (close != null) scope.substring(match.range.last + 1, close.range.first) else ""
            (number.toIntOrNull() ?: 0) to inner
        }
        return blocks.sortedBy { it.first }.map { (index, inner) ->
            val promptRaw = extractTag(inner, "prompt")
                ?: throw IllegalArgumentException("第 $n 张图的 <character_$index> 缺少必填的 <prompt>")
            val prompt = promptRaw.trim()
            if (prompt.isEmpty()) {
                throw IllegalArgumentException("第 $n 张图的 <character_$index> 的 <prompt> 不能为空")
            }
            checkFieldLength(n, "<prompt>", prompt)

            val centersRaw = extractTag(inner, "centers")
            val centers = centersRaw?.trim() ?: ""
            if (centersRaw == null) warnings.add("第 $n 张图缺少 <centers>")
            checkFieldLength(n, "<centers>", centers)

            val ucRaw = extractTag(inner, "uc")
            val uc = ucRaw?.trim() ?: ""
            if (ucRaw == null) warnings.add("第 $n 张图缺少 <uc>")
            checkFieldLength(n, "<uc>", uc)

            StParsedCharacter(index, prompt, centers, uc)
        }
    }

    private fun characterBlockMatches(scope: String): List<MatchResult> =
        Regex("<character_(\\d+)\\b[^>]*>", OPTIONS).findAll(scope).toList()

    private fun extractOptional(
        body: String,
        tag: String,
        n: Int,
        warnings: MutableList<String>,
        warn: Boolean = true
    ): String {
        val raw = extractTag(body, tag)
        if (raw == null) {
            if (warn) warnings.add("第 $n 张图缺少 <$tag>")
            return ""
        }
        val value = raw.trim()
        checkFieldLength(n, "<$tag>", value)
        return value
    }

    /** Extracts inner text between the first opening and matching closing tag; null if either side is missing. */
    private fun extractTag(body: String, tag: String): String? {
        val open = Regex("<" + Regex.escape(tag) + "\\b[^>]*>", OPTIONS).find(body) ?: return null
        val close = Regex("</" + Regex.escape(tag) + "\\s*>", OPTIONS)
            .find(body, open.range.last + 1) ?: return null
        return body.substring(open.range.last + 1, close.range.first)
    }

    private fun checkFieldLength(n: Int, field: String, value: String) {
        if (value.length > MAX_FIELD_LENGTH) {
            throw IllegalArgumentException("第 $n 张图字段超长，请精简预设或降低单次图数")
        }
    }
}
