package com.mozhi.reader.core.library

private val ZERO_WIDTH = Regex("[\\u200B-\\u200D\\uFEFF]")
private val WHITESPACE = Regex("\\s+")
private val EBOOK_EXTENSION = Regex("\\.(?:txt|epub|mobi|azw3|pdf)$", RegexOption.IGNORE_CASE)
private val LEADING_BRACKET_META = Regex(
    "^(?:[\\[【(（]\\s*(?:全本|完结|连载|精校|校对|校对版|精校版|完整版|无删减|官方版|txt|epub|小说)\\s*[\\]】)）]\\s*)+",
    RegexOption.IGNORE_CASE
)
private val LEADING_INDEX_META = Regex(
    "^(?:(?:\\d{1,4}[_\\-.\\s]+){1,3})(?=\\d*\\s*(?:排版|整理|校对|精校|连载)|(?:排版|整理|校对|精校|连载))",
    RegexOption.IGNORE_CASE
)
private val LEADING_META_WORD = Regex(
    "^(?:\\d{1,4}\\s*)?(?:排版|连载|精校|校对|整理|作品作者|原作者|作者)\\s*[：:_\\-.\\s]+",
    RegexOption.IGNORE_CASE
)
private val TRAILING_BRACKET_META = Regex(
    "(?:[（(【\\[]\\s*(?:全本|完结|连载|精校|校对版?|完整版?|无删减|官方版?|txt|epub)\\s*[)）】\\]])+\\s*$",
    RegexOption.IGNORE_CASE
)
private val TRAILING_COPY_SUFFIX = Regex("[_\\-]+\\d{1,3}\\s*$")
private val TRAILING_SEPARATORS = Regex("[\\s_\\-—·]+$")
private val AUTHOR_FIELD = Regex("(?:作品作者|原作者|著者|作者)\\s*[：:]\\s*(.+)$")
private val AUTHOR_META_PREFIX = Regex(
    "^(?:\\d{1,4}[_\\-.\\s]+){0,3}(?:\\d{1,4}\\s*)?(?:排版|整理|校对|精校|连载)[_\\-.\\s]*",
    RegexOption.IGNORE_CASE
)
private val FILENAME_LIKE = Regex(
    "(?:排版|连载|作品作者|未删减|精校|校对|全集|下载|目录|\\.(?:txt|epub|mobi|azw3|pdf|zip))",
    RegexOption.IGNORE_CASE
)
private val CHAPTER_MARKER = Regex(
    "第\\s*[0-9０-９零〇一二三四五六七八九十百千万两]+\\s*[章回节卷]"
)

/** 封面与书架展示用主标题：去掉文件名前缀元数据，优先取冒号前主标题，再去掉冗余尾注。 */
fun coverDisplayTitle(raw: String): String {
    val original = sanitizeBase(raw)
    if (original.isBlank()) return ""
    var value = original
    var previous: String
    do {
        previous = value
        value = value.replace(LEADING_BRACKET_META, "")
            .replace(LEADING_INDEX_META, "")
            .replace(LEADING_META_WORD, "")
            .trim()
    } while (value != previous && value.isNotBlank())

    val fullWidthColon = value.indexOf('：')
    val asciiColon = value.indexOf(':')
    val cut = when {
        fullWidthColon >= 2 -> fullWidthColon
        asciiColon >= 2 -> {
            val prefix = value.substring(0, asciiColon).trim()
            if (prefix.length >= 4 || prefix.any { it.code in 0x4E00..0x9FFF }) asciiColon else -1
        }
        else -> -1
    }
    if (cut > 0) value = value.substring(0, cut)

    value = value.replace(TRAILING_BRACKET_META, "")
        .replace(TRAILING_COPY_SUFFIX, "")
        .replace(TRAILING_SEPARATORS, "")
        .trim()
    return value.ifBlank { original }
}

/** 作者名清洗：清理「01_58排版_连载_作品作者：xxx_1」一类文件名元数据；无法清洗的伪作者返回 null。 */
fun cleanedAuthorName(raw: String): String? {
    var value = sanitizeBase(raw)
    if (value.isBlank()) return null
    AUTHOR_FIELD.find(value)?.let { value = it.groupValues[1] }
    var previous: String
    do {
        previous = value
        value = value.replace(LEADING_BRACKET_META, "")
            .replace(AUTHOR_META_PREFIX, "")
            .replace(LEADING_META_WORD, "")
            .trim()
    } while (value != previous && value.isNotBlank())
    value = value.replace(TRAILING_BRACKET_META, "")
        .replace(TRAILING_COPY_SUFFIX, "")
        .replace(Regex("^[\\s_\\-·]+|[\\s_\\-·]+$"), "")
        .trim()
    if (value.isBlank() || value.codePointCount(0, value.length) > 24) return null
    if (value.contains('/') || value.contains('\\') || value.contains('_')) return null
    if (FILENAME_LIKE.containsMatchIn(value)) return null
    if (value.all { it.isDigit() || it.isWhitespace() || it in "-_.·" }) return null
    return value
}

/** 「正在阅读」卡进度文案：章节标题自带章/回/节时，不再重复拼接「第 N 章」。 */
fun recentChapterLine(author: String, chapterIndex: Int, chapterTitle: String): String {
    val authorText = author.trim().ifBlank { "未知作者" }
    val title = chapterTitle.trim()
    return buildString {
        append(authorText)
        if (title.isNotEmpty() && CHAPTER_MARKER.containsMatchIn(title)) {
            append(" · ")
            append(title)
        } else {
            append(" · 第 ${chapterIndex + 1} 章")
            if (title.isNotEmpty()) {
                append(" ")
                append(title)
            }
        }
    }
}

private fun sanitizeBase(raw: String): String = raw.replace("\u3000", " ")
    .replace(ZERO_WIDTH, "")
    .trim()
    .replace(EBOOK_EXTENSION, "")
    .replace(WHITESPACE, " ")
    .trim()
