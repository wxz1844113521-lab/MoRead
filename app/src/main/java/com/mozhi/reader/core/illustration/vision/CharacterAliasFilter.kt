package com.mozhi.reader.core.illustration.vision

/**
 * 角色别名泛称过滤器：避免「少女」「老板」「医生」等泛称/称谓被当成角色本身，
 * 导致角色 DNA 冲突误报或自动合并误触发。
 */
object CharacterAliasFilter {
    /** 内置常见泛称、亲属称谓与职业称谓黑名单。 */
    val GENERIC_BLACKLIST: Set<String> = setOf(
        "爸爸", "父亲", "老爸", "妈妈", "母亲", "老妈", "父母", "双亲",
        "爷爷", "奶奶", "外公", "外婆", "祖父", "祖母", "外祖父", "外祖母",
        "儿子", "女儿", "哥哥", "姐姐", "弟弟", "妹妹", "丈夫", "妻子", "老公", "老婆",
        "师父", "师傅", "老师", "教授", "学生", "同学", "校长", "院长", "班长",
        "老板", "老板娘", "经理", "主管", "同事", "下属", "上司", "员工", "店员",
        "医生", "大夫", "护士", "护工", "病人", "患者",
        "少女", "少年", "男人", "女人", "男子", "女子", "男孩", "女孩", "男孩子", "女孩子",
        "孩子", "小孩", "老人", "老者", "青年", "中年人", "陌生人",
        "路人", "行人", "客人", "顾客", "来宾", "访客",
        "先生", "小姐", "女士", "太太", "夫人", "大人", "前辈", "晚辈", "后辈",
        "服务员", "侍者", "店员", "伙计", "掌柜", "小二",
        "警察", "警官", "警员", "士兵", "军官", "将军", "侍卫", "护卫",
        "皇帝", "皇后", "王子", "公主", "国王", "王后", "大臣", "官员",
        "男主", "女主", "主角", "配角", "旁白", "众人", "大家", "有人", "某人",
        "那人", "这人", "一个人", "黑衣人", "白衣人"
    )

    fun normalize(token: String): String = token.trim().lowercase()

    fun isGenericAlias(token: String, extraBan: Set<String> = emptySet()): Boolean {
        val normalized = normalize(token)
        if (normalized.isEmpty()) return false
        if (normalized in GENERIC_BLACKLIST) return true
        return extraBan.any { normalize(it) == normalized }
    }

    /** 过滤掉空白、泛称与本书自定义禁词，保留原始顺序并去重。 */
    fun filterSafeAliases(aliases: List<String>, extraBan: Set<String> = emptySet()): List<String> {
        val seen = mutableSetOf<String>()
        return aliases.map { it.trim() }
            .filter { token ->
                token.isNotEmpty() && !isGenericAlias(token, extraBan) && seen.add(normalize(token))
            }
    }

    /** 将一个已存在的泛称从候选别名中剔除，返回过滤后的别名列表。 */
    fun sanitizeAliasField(raw: String?, extraBan: Set<String> = emptySet()): List<String> =
        filterSafeAliases(splitAliasTokens(raw), extraBan)
}

fun isGenericAlias(token: String): Boolean = CharacterAliasFilter.isGenericAlias(token)

fun filterSafeAliases(aliases: List<String>, extraBan: Set<String> = emptySet()): List<String> =
    CharacterAliasFilter.filterSafeAliases(aliases, extraBan)