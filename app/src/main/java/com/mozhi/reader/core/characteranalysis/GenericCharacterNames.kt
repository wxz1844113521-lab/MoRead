package com.mozhi.reader.core.characteranalysis

private val GENERIC_PASSERBY_KEYWORDS = setOf(
    "胖子", "妇人", "路人", "侍卫", "掌柜", "伙计", "丫鬟", "少年", "女子",
    "老者", "男子", "女人", "大汉", "守卫", "弟子", "士兵", "婢女", "小厮", "老妪"
)

private val GENERIC_PASSERBY_REGEX = Regex(
    "^(?:某|一名|一个|那个|这位|那名|老|小|年轻|中年|壮汉)?(?:胖子|妇人|路人|侍卫|掌柜|伙计|丫鬟|少年|女子|老者|男子|女人|大汉|守卫|弟子|士兵|婢女|小厮|老妪)(?:[甲乙丙丁戊己庚辛壬癸0-9一二三四五六七八九十]+)?$"
)

/**
 * True when [name] is a generic passerby/role label rather than a proper character name.
 */
fun isGenericMinorCharacterName(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return false
    return trimmed in GENERIC_PASSERBY_KEYWORDS || GENERIC_PASSERBY_REGEX.matches(trimmed)
}
