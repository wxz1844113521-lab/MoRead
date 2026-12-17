package com.mozhi.reader.core.illustration.vision

/**
 * Lightweight, offline extraction of visual memory candidates from chapter prose.
 * Pure + deterministic so it can be unit tested and reused by any caller (VM / batch worker).
 * Every extracted entry is tagged [VisionMemorySource.NOVEL_TEXT] so the user can tell it apart from
 * manual entries and AI-inferred ones.
 */
data class ExtractedVisionMemory(
    val category: VisionMemoryCategory,
    val name: String,
    val traits: List<String>,
    val fromChapter: Int,
    val source: VisionMemorySource = VisionMemorySource.NOVEL_TEXT
)

private val SCENE_WORDS = listOf(
    "房间", "大厅", "书房", "卧室", "客厅", "咖啡馆", "咖啡厅", "酒馆", "客栈", "街道", "巷子",
    "庭院", "花园", "森林", "山顶", "悬崖", "宫殿", "城堡", "教室", "办公室", "码头", "车站",
    "教堂", "寺庙", "图书馆", "地下室", "走廊", "山谷", "河边", "海边", "集市", "广场", "酒楼",
    "茶馆", "药铺", "公寓", "阳台", "厨房", "便利店", "校园", "操场", "病房", "列车"
)
private val ITEM_WORDS = listOf(
    "宝剑", "长剑", "短刀", "匕首", "玉佩", "戒指", "项链", "耳坠", "手镯", "权杖", "法杖",
    "钥匙", "地图", "药瓶", "镜子", "灯笼", "马车", "怀表", "手机", "相机", "吉他", "钢琴",
    "面具", "徽章", "令牌", "卷轴", "日记", "信件"
)
private val WORLD_WORDS = listOf(
    "修仙", "灵气", "宗门", "魔法", "斗气", "星际", "飞船", "赛博", "蒸汽朋克", "灵气复苏",
    "末世", "僵尸", "妖怪", "神明", "科举", "江湖", "武林", "帮派", "魔法学院"
)
private val CHARACTER_PATTERN =
    Regex("^([\\u4e00-\\u9fa5]{2,4})(?:有着|长着|留着|身穿|穿着|披着|有一双|戴着一副|戴着一枚)")
private val SENTENCE_SPLIT = Regex("[。！？!?；;\\n]+")
private val CLAUSE_SPLIT = Regex("[，,、：:；;]+")
private val VISUAL_CUE = Regex("色|穿|戴|披|留|长发|短发|发型|身材|高挑|俊|漂亮|美丽|年轻|眼|眉|鼻|嘴|唇|脸|肤|痣|疤|耳|发|衣|裙|靴|外套|袍|衫|裤|帽|簪|坠|链|镯|戒|桌|椅|窗|门|墙|灯|木|石|花|树|路|街|建筑")
private val NON_NAME_WORDS = setOf(
    "少女", "少年", "男子", "女子", "老人", "老妇", "孩子", "小孩", "众人", "有人", "那人", "这人",
    "两人", "一人", "旁人", "自己", "他们", "她们", "我们", "你们", "大家", "对方", "女人", "男人",
    "姑娘", "汉子", "青年", "道士", "和尚", "尼姑", "侍女", "丫鬟", "掌柜", "小二", "老板",
    "声音", "目光", "阳光", "月光", "灯光", "空气", "房间", "大厅", "屋内", "四周", "远处", "近处",
    "身上", "脸上", "眼中", "心里", "头上", "手里", "脚下", "臀肉", "大腿", "小腿", "胸口", "腰肢",
    "后背", "肩膀", "手臂", "手掌", "手指", "额头", "鼻子", "嘴巴", "耳朵", "眼睛", "头发", "皮肤",
    "衣服", "裙子", "裤子", "袖子", "鞋子", "帽子", "身体"
)
private val NON_NAME_CHARS = setOf(
    '的', '了', '着', '过', '是', '在', '有', '和', '与', '又', '也', '还', '便', '就', '才',
    '把', '被', '将', '让', '给', '对', '向', '从', '到', '于', '而', '但', '却',
    '上', '里', '外', '中', '下', '旁', '前', '后', '内', '间', '边', '处',
    '肉', '胸', '腿', '腰', '腹', '肩', '脚', '脸', '眼', '嘴', '鼻', '耳', '颈', '背', '臂',
    '指', '掌', '腕', '膝', '皮', '骨', '衣', '裙', '袖', '裤', '鞋', '袜', '帽', '装', '服',
    '声', '光', '气', '味'
)
private val NON_NAME_PREFIX = setOf('那', '这', '他', '她', '它', '我', '你', '众', '两', '几', '一', '每', '各', '某', '其', '此', '该', '只', '便', '就', '又', '也', '还', '正')
private const val MAX_TRAITS_PER_NAME = 2
private const val MAX_TRAIT_CHARS = 42
private const val MAX_ITEMS = 24

private fun isLikelyCharacterName(name: String): Boolean =
    name.length in 2..4 && name !in NON_NAME_WORDS && name.none { it in NON_NAME_CHARS } &&
        name.first() !in NON_NAME_PREFIX

/** 从整句里裁出与该条目最相关的短视觉片段，避免把上百字的剧情原文当成外貌/场景设定。 */
private fun conciseTraits(sentence: String, name: String, category: VisionMemoryCategory): List<String> {
    val clauses = CLAUSE_SPLIT.split(sentence).map { it.trim() }.filter { it.isNotEmpty() }
    val picked = when (category) {
        VisionMemoryCategory.CHARACTER -> clauses.filter { it.contains(name) || VISUAL_CUE.containsMatchIn(it) }
        else -> clauses.filter { it.contains(name) || VISUAL_CUE.containsMatchIn(it) }
    }.ifEmpty { clauses }
    return picked.map { clause ->
        if (clause.length > MAX_TRAIT_CHARS) clause.take(MAX_TRAIT_CHARS) + "…" else clause
    }.distinct().take(MAX_TRAITS_PER_NAME)
}

fun extractVisionMemories(text: String, chapterIndex: Int): List<ExtractedVisionMemory> {
    if (text.isBlank()) return emptyList()
    val found = LinkedHashMap<Pair<VisionMemoryCategory, String>, MutableList<String>>()
    fun add(category: VisionMemoryCategory, name: String, sentence: String) {
        if (name.isBlank()) return
        if (category == VisionMemoryCategory.CHARACTER && !isLikelyCharacterName(name)) return
        val key = category to name
        val list = found.getOrPut(key) { mutableListOf() }
        conciseTraits(sentence, name, category).forEach { trait ->
            if (trait !in list && list.size < MAX_TRAITS_PER_NAME) list += trait
        }
    }
    SENTENCE_SPLIT.split(text).asSequence()
        .map { it.trim() }
        .filter { it.length in 6..160 }
        .take(400)
        .forEach { sentence ->
            CHARACTER_PATTERN.find(sentence)?.groupValues?.getOrNull(1)?.let { name ->
                add(VisionMemoryCategory.CHARACTER, name, sentence)
            }
            SCENE_WORDS.firstOrNull { sentence.contains(it) }?.let { word ->
                add(VisionMemoryCategory.SCENE, word, sentence)
            }
            ITEM_WORDS.firstOrNull { sentence.contains(it) }?.let { word ->
                add(VisionMemoryCategory.ITEM, word, sentence)
            }
            WORLD_WORDS.firstOrNull { sentence.contains(it) }?.let { word ->
                add(VisionMemoryCategory.WORLD, word, sentence)
            }
        }
    return found.entries.take(MAX_ITEMS).map { (key, sentences) ->
        ExtractedVisionMemory(key.first, key.second, sentences.toList(), chapterIndex)
    }
}

/** Atmosphere / lighting inferences marked [VisionMemorySource.AI_INFERRED] (not explicitly stated facts). */
fun extractInferredMemories(text: String, chapterIndex: Int): List<ExtractedVisionMemory> {
    if (text.isBlank()) return emptyList()
    val cues = listOf(
        "夜色氛围" to listOf("夜色", "月光", "深夜", "星空", "黑暗"),
        "黄昏光线" to listOf("黄昏", "夕阳", "晚霞", "暮色", "落日"),
        "雨天氛围" to listOf("下雨", "雨水", "细雨", "大雨", "雨幕"),
        "雪景氛围" to listOf("大雪", "雪花", "积雪", "风雪"),
        "暖光氛围" to listOf("暖黄", "烛光", "灯火", "暖光", "炉火")
    )
    return cues.mapNotNull { (name, words) ->
        val hit = words.firstOrNull { text.contains(it) } ?: return@mapNotNull null
        val sentence = CLAUSE_SPLIT.split(text).map { it.trim() }
            .firstOrNull { it.contains(hit) && it.length in 4..160 }?.let {
                if (it.length > MAX_TRAIT_CHARS) it.take(MAX_TRAIT_CHARS) + "…" else it
            } ?: hit
        ExtractedVisionMemory(VisionMemoryCategory.WORLD, name, listOf(sentence), chapterIndex,
            VisionMemorySource.AI_INFERRED)
    }
}

/** Converts extracted candidates into [VisionMemoryEntry] rows, skipping names that already exist. */
fun extractedToEntries(
    extracted: List<ExtractedVisionMemory>,
    bookId: Long,
    existing: List<VisionMemoryEntry>
): List<VisionMemoryEntry> {
    val taken = existing.map { it.category to it.name.trim() }.toSet()
    return extracted.filter { (it.category to it.name) !in taken }.map { item ->
        VisionMemoryEntry(
            bookId = bookId,
            category = item.category,
            name = item.name,
            traits = item.traits,
            source = item.source,
            fromChapter = item.fromChapter
        )
    }
}