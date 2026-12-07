package com.mozhi.reader.core.novel

/**
 * 小说章节的段落切分与引号识别，移植自 CicaTavern 的读小说模式（server/novel-vn.mjs 的
 * paragraphsOf / quoteStarts / piecesOf，AGPL-3.0）。段号从 1 开始，与整理模型回答里的
 * 段号同轨；坐标都是章内原文的 UTF-16 下标。
 */
data class NovelChapterParagraph(
    val paragraphNo: Int,
    val start: Int,
    val end: Int,
    val text: String
)

object NovelChapterText {
    /** 单次整理请求读多少字：更长的章按段落边界切片，逐片整理。 */
    const val PIECE_CHARS = 12_000

    private val EDGE_WHITESPACE = Regex("^[ \t\u3000\r]+|[ \t\u3000\r]+$")
    private val TITLE_PART_SUFFIX = Regex("（\\d+）$")

    /**
     * 一章的段落：非空行去掉首尾空白（半角空格、Tab、全角空格），标题行不参与整理
     * （与 Cica 一致：章名由目录/页眉呈现，不送进模型）。[title] 末尾的「（N）」先去掉再比较。
     * 段号 1 起，[NovelChapterParagraph.start]/[NovelChapterParagraph.end] 是裁剪后正文在
     * 原始 [body] 里的 UTF-16 区间。
     */
    fun paragraphs(body: String, title: String = ""): List<NovelChapterParagraph> {
        val result = mutableListOf<NovelChapterParagraph>()
        var lineStart = 0
        for (rawLine in body.split('\n')) {
            val lineEnd = lineStart + rawLine.length
            val trimmed = rawLine.replace(EDGE_WHITESPACE, "")
            if (trimmed.isNotEmpty()) {
                val leading = leadingEdgeWhitespace(rawLine)
                result += NovelChapterParagraph(
                    paragraphNo = result.size + 1,
                    start = lineStart + leading,
                    end = lineEnd - trailingEdgeWhitespace(rawLine),
                    text = trimmed
                )
            }
            lineStart = lineEnd + 1
        }
        if (result.isNotEmpty() && title.isNotBlank()) {
            val bareTitle = title.replace(TITLE_PART_SUFFIX, "")
            if (bareTitle.isNotEmpty() && result.first().text == bareTitle) {
                return result.drop(1).mapIndexed { index, paragraph ->
                    paragraph.copy(paragraphNo = index + 1)
                }
            }
        }
        return result
    }

    private fun leadingEdgeWhitespace(line: String): Int {
        var count = 0
        while (count < line.length && line[count].isEdgeWhitespace()) count++
        return count
    }

    private fun trailingEdgeWhitespace(line: String): Int {
        var count = 0
        while (count < line.length && line[line.length - 1 - count].isEdgeWhitespace()) count++
        return count
    }

    private fun Char.isEdgeWhitespace(): Boolean =
        this == ' ' || this == '\t' || this == '\u3000' || this == '\r'

    private val OPENERS = mapOf('“' to '”', '「' to '」', '『' to '』')

    /**
     * 一段里引号对白的位置（只认最外层：『』嵌在「」里算同一句）。返回每个引号对的
     * 段内闭区间 start..endInclusive；ASCII 直引号成对处理，未闭合的引号延伸到行尾。
     * 一段有几个外层引号，整理模型就按顺序回答几个说话人。
     */
    fun quoteRanges(line: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        val open = ArrayDeque<Char>()
        var ascii = false
        var asciiStart = -1
        var outerStart = -1
        for (index in line.indices) {
            val char = line[index]
            if (char == '"') {
                if (ascii) {
                    ascii = false
                    ranges += asciiStart..index
                } else if (open.isEmpty()) {
                    ascii = true
                    asciiStart = index
                }
            } else if (ascii) {
                continue
            } else {
                val closer = OPENERS[char]
                if (closer != null) {
                    if (open.isEmpty()) outerStart = index
                    open.addLast(closer)
                } else if (open.isNotEmpty() && char == open.last()) {
                    open.removeLast()
                    if (open.isEmpty()) ranges += outerStart..index
                }
            }
        }
        if (ascii) ranges += asciiStart until line.length
        else if (open.isNotEmpty()) ranges += outerStart until line.length
        return ranges
    }

    /** 每个引号对的起点；与整理模型「按先后写几个说话人」的顺序一致。 */
    fun quoteStarts(line: String): List<Int> = quoteRanges(line).map { it.first }

    /**
     * 一章的段落按约 [PIECE_CHARS] 字切成若干整理请求：每片是段落序号的 [from, to)
     * （0 起，相对段落列表），片边界落在段落之间。
     */
    fun piecesOf(paragraphs: List<NovelChapterParagraph>): List<IntRange> {
        val pieces = mutableListOf<IntRange>()
        var start = 0
        var size = 0
        paragraphs.forEachIndexed { index, paragraph ->
            if (size > 0 && size + paragraph.text.length > PIECE_CHARS) {
                pieces += start until index
                start = index
                size = 0
            }
            size += paragraph.text.length + 1
        }
        if (start < paragraphs.size) pieces += start until paragraphs.size
        return pieces
    }

    /** CG 段附近的正文（前 4 段、后 2 段）：给模型画这一幕时的上下文。 */
    fun momentOf(paragraphs: List<NovelChapterParagraph>, paragraphNo: Int, before: Int = 4, after: Int = 2): String {
        val from = (paragraphNo - 1 - before).coerceAtLeast(0)
        val to = (paragraphNo + after).coerceAtMost(paragraphs.size)
        return paragraphs.subList(from, to).joinToString("\n") { it.text }
    }
}
