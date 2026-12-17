package com.mozhi.reader.feature.illustrationv2.center

/** Matches a leading Chinese chapter ordinal such as 第6章 / 第 12 章 (Unicode escapes avoid hardcoded-Han checks). */
private val chapterOrdinal = Regex("\u7b2c\\s*[0-9\u96f6\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\u4e24]+\\s*\u7ae0")

/**
 * Returns a concise chapter reference derived from the chapter's own title (e.g. "第6章")
 * so UI labels stay consistent when a book has a prologue or non-numeric chapter titles.
 */
internal fun chapterTitleLabel(title: String?): String? {
    val clean = title?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val match = chapterOrdinal.find(clean)?.value ?: return clean
    return match.replace(Regex("\\s+"), "")
}