package com.mozhi.reader.core.media

import kotlin.math.ceil
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 素材部位定义：角色按身体部位分层，服装按穿戴部位分层。
 *
 * 每层的文本写法是 `通用tags|[状态]tags|[状态]tags`，解析逻辑与 ST-DrawAssistant
 * 的 `parseLayeredPartTags` 对齐，方便直接复用社区里的素材配置。
 */
data class MaterialPartDef(
    val key: String,
    val label: String,
    val hint: String,
    val placeholder: String,
    val aliases: List<String> = emptyList()
)

data class MaterialPartGroup(
    val id: String,
    val label: String,
    val keys: List<String>,
    val defaultExpanded: Boolean
)

data class LayeredPartTags(
    val common: List<String> = emptyList(),
    val states: Map<String, List<String>> = emptyMap()
) {
    val isEmpty: Boolean get() = common.isEmpty() && states.values.all { it.isEmpty() }
}

object MaterialParts {
    const val KIND_CHARACTER = "CHARACTER"
    const val KIND_OUTFIT = "OUTFIT"

    val CHARACTER_STATES = listOf("covered", "exposed", "nude")
    val OUTFIT_STATES = listOf("intact", "disheveled")

    val CHARACTER_STATE_LABELS = mapOf(
        "covered" to "遮蔽（不含服装，隐私部位不展开）",
        "exposed" to "局部露出（半裸或局部露肤）",
        "nude" to "无遮挡全裸"
    )
    val OUTFIT_STATE_LABELS = mapOf(
        "intact" to "穿戴完整规整",
        "disheveled" to "凌乱 / 敞开 / 半褪"
    )

    val CHARACTER_PARTS: List<MaterialPartDef> = listOf(
        MaterialPartDef(
            "appearance", "外貌与体型",
            "整体体型、身高比例、肤色与种族（如 fair_skin, slender, elf）",
            "例如: fair_skin, slender, petite",
            listOf("APPEARANCE", "PHYSIQUE", "GENERAL", "OVERALL", "外貌与身材", "外貌与体型", "外貌", "身材")
        ),
        MaterialPartDef(
            "hair", "发型与发色",
            "发色、发长、发型、刘海与呆毛（如 blonde_hair, long_hair, twintails）",
            "例如: blonde_hair, long_hair, twintails, bangs",
            listOf("HAIR", "HAIRSTYLE", "发型与发色", "发型", "发色")
        ),
        MaterialPartDef(
            "face", "面部五官",
            "瞳色、眼型、眉唇与泪痣、面部疤痕等固有特征（如 blue_eyes, tareme）",
            "例如: blue_eyes, tareme, long_eyelashes, mole_under_eye",
            listOf("FACE", "EYES", "HEAD", "面部五官", "面容", "五官", "瞳色", "眼睛", "眼眸")
        ),
        MaterialPartDef(
            "features", "特殊特征",
            "兽耳、尾巴、翅膀、角、光环或永久体表纹身（如 cat_ears, cat_tail）",
            "例如: cat_ears, cat_tail, wings|[exposed]body_tattoo",
            listOf("FEATURES", "APPENDAGES", "TRAITS", "特殊特征", "兽耳", "尾巴", "翅膀")
        ),
        MaterialPartDef(
            "accessories", "常驻配饰",
            "不随换装取下的随身物品（如 glasses, choker, earrings）",
            "例如: glasses, earrings, gold_pendant",
            listOf("ACCESSORIES", "ACC", "常驻配饰", "配饰", "常驻饰品")
        ),
        MaterialPartDef(
            "neck_shoulders", "颈肩与锁骨",
            "脖颈、锁骨与肩部线条特征（如 collarbone, bare_shoulders）",
            "例如: |[covered]collarbone|[nude]bare_shoulders, collarbone",
            listOf("NECK_SHOULDERS", "NECK", "SHOULDERS", "COLLARBONE", "颈肩与锁骨", "颈肩", "锁骨", "肩膀")
        ),
        MaterialPartDef(
            "breasts", "胸部 / 乳房",
            "胸围尺寸、胸型与胸部细节特征（如 medium_breasts, cleavage）",
            "例如: medium_breasts|[exposed]cleavage, nipples|[nude]nipples, areolae",
            listOf("BREASTS", "CHEST", "BUST", "NIPPLES", "胸部/乳房", "胸部", "乳房", "胸围", "胸型")
        ),
        MaterialPartDef(
            "upper_back", "背部",
            "肩胛、脊背线条、背部纹身或伤疤（如 bare_back, back_tattoo）",
            "例如: |[exposed]bare_back|[nude]bare_back, spine",
            listOf("UPPER_BACK", "BACK", "SPINE", "背部", "后背", "脊背")
        ),
        MaterialPartDef(
            "abdomen", "腰腹与肚脐",
            "腰线、小腹、马甲线与肚脐特征（如 narrow_waist, flat_stomach, navel）",
            "例如: |[exposed]midriff, navel|[nude]narrow_waist, navel",
            listOf("ABDOMEN", "WAIST", "STOMACH", "BELLY", "NAVEL", "MIDRIFF", "腰腹与肚脐", "腰腹", "腹部", "腰身", "肚脐")
        ),
        MaterialPartDef(
            "arms", "手臂",
            "大臂、小臂线条与上肢轮廓（如 slender_arms, bare_arms）",
            "例如: slender_arms|[nude]bare_arms",
            listOf("ARMS", "UPPER_ARMS", "FOREARMS", "手臂", "胳膊")
        ),
        MaterialPartDef(
            "hands", "手部",
            "手型比例、手指与固定美甲（如 slender_fingers, pink_nails）",
            "例如: slender_fingers, pink_nails",
            listOf("HANDS", "FINGERS", "NAILS", "手部", "手指")
        ),
        MaterialPartDef(
            "hips", "臀部",
            "臀胯比例与曲线特征（如 wide_hips, round_ass）",
            "例如: |[exposed]wide_hips|[nude]wide_hips, round_ass",
            listOf("HIPS", "BUTT", "ASS", "PELVIS", "臀部", "臀胯")
        ),
        MaterialPartDef(
            "genitals", "生殖器",
            "静态生殖构造与阴毛形态（通常写在 [exposed] 或 [nude] 状态层）",
            "例如: |[nude]pussy, trimmed_pubic_hair",
            listOf("GENITALS", "PUSSY", "PENIS", "REPRODUCTIVE", "生殖器", "阴部")
        ),
        MaterialPartDef(
            "anus", "肛门 / 后庭",
            "后庭与肛周静态特征（通常写在 [exposed] 或 [nude] 状态层）",
            "例如: |[nude]anus",
            listOf("ANUS", "ANAL", "肛门/后庭", "肛门", "后庭")
        ),
        MaterialPartDef(
            "legs", "腿部",
            "大腿、小腿线条与肌理（如 slender_legs, thick_thighs）",
            "例如: slender_legs|[nude]bare_legs, slender_thighs",
            listOf("LEGS", "THIGHS", "腿部", "大腿", "小腿")
        ),
        MaterialPartDef(
            "feet", "足部",
            "脚踝、足弓与脚趾形态（如 barefoot, slender_ankles, toes）",
            "例如: |[exposed]barefoot, toes|[nude]barefoot, toes",
            listOf("FEET", "FOOT", "BARE_FEET", "SOLES", "足部", "赤足", "脚掌")
        )
    )

    val OUTFIT_PARTS: List<MaterialPartDef> = listOf(
        MaterialPartDef(
            "style", "整体风格",
            "高权重套装主题标签与主配色（如 school_uniform, serafuku；无固定套装风格可留空）",
            "例如: school_uniform, serafuku",
            listOf("STYLE", "THEME", "OVERALL", "整体风格", "风格", "套装主题")
        ),
        MaterialPartDef(
            "headwear", "头饰",
            "帽子、发箍、发带、头纱与配套耳饰（如 white_headband, beret）",
            "例如: white_headband|[disheveled]askew_headwear",
            listOf("HEADWEAR", "HAT", "HEADDRESS", "头饰", "帽子", "发饰")
        ),
        MaterialPartDef(
            "outerwear", "外套",
            "大衣、夹克、开衫、披肩等外搭服饰（如 black_cardigan, blazer）",
            "例如: black_cardigan|[intact]buttoned|[disheveled]open_cardigan",
            listOf("OUTERWEAR", "JACKET", "COAT", "CARDIGAN", "外套", "外衣", "大衣")
        ),
        MaterialPartDef(
            "top", "上衣与连体衣",
            "衬衫、T恤或连衣裙 / 连体泳衣主件（穿连体服时下装留空）",
            "例如: white_shirt, sailor_collar|[disheveled]open_shirt, shirt_lift",
            listOf("TOP", "SHIRT", "DRESS", "UPPER", "UPPER_WEAR", "上衣与连体衣", "上装", "上衣", "连衣裙", "连体衣")
        ),
        MaterialPartDef(
            "bottom", "下装",
            "半身裙、短裙、长裤、热裤（连衣裙或连体服时留空）",
            "例如: blue_skirt, pleated_skirt|[disheveled]skirt_lift",
            listOf("BOTTOM", "LOWER", "SKIRT", "PANTS", "SHORTS", "下装", "裙子", "裤装")
        ),
        MaterialPartDef(
            "bra", "文胸 / 内衣上装",
            "文胸、抹胸、吊带内衬与乳贴（如 white_bra, lace_bra）",
            "例如: white_bra|[disheveled]bra_pulled_down",
            listOf("BRA", "BRASSIERE", "PASTIES", "文胸/内衣上装", "文胸", "胸罩", "抹胸")
        ),
        MaterialPartDef(
            "panties", "内裤 / 底裤",
            "内裤、丁字裤、安全裤与吊袜带（如 white_panties, striped_panties）",
            "例如: white_panties|[disheveled]panties_aside",
            listOf("PANTIES", "BRIEFS", "THONG", "UNDERPANTS", "内裤/底裤", "内裤", "底裤")
        ),
        MaterialPartDef(
            "legwear", "袜子",
            "短袜、过膝袜、连裤袜、丝袜与腿环（如 white_socks, black_thighhighs）",
            "例如: white_socks|[disheveled]socks_pulled_down",
            listOf("LEGWEAR", "STOCKINGS", "PANTYHOSE", "袜子", "袜类", "丝袜", "过膝袜")
        ),
        MaterialPartDef(
            "shoes", "鞋子",
            "皮鞋、运动鞋、高跟鞋、靴子与凉鞋（如 brown_loafers, high_heels）",
            "例如: brown_loafers|[disheveled]one_shoe_off",
            listOf("SHOES", "FOOTWEAR", "BOOTS", "鞋子", "鞋")
        ),
        MaterialPartDef(
            "accessories", "配饰",
            "手套、袖套、腕饰、领结、腰带、胸针与包袋（如 red_neckerchief, white_gloves）",
            "例如: red_neckerchief, wrist_cuffs|[disheveled]loose_necktie",
            listOf("ACCESSORIES", "GLOVES", "CUFFS", "ACC", "OUTFIT_ACC", "配饰", "手套", "腕饰", "配件")
        )
    )

    val CHARACTER_GROUPS = listOf(
        MaterialPartGroup("head_appearance", "头部与外貌",
            listOf("appearance", "hair", "face", "features", "accessories"), true),
        MaterialPartGroup("upper_body", "上身与躯干",
            listOf("neck_shoulders", "breasts", "upper_back", "abdomen", "arms", "hands"), false),
        MaterialPartGroup("lower_body", "下身与局部",
            listOf("hips", "genitals", "anus", "legs", "feet"), false)
    )

    val OUTFIT_GROUPS = listOf(
        MaterialPartGroup("main_clothing", "主要服装",
            listOf("style", "headwear", "outerwear", "top", "bottom"), true),
        MaterialPartGroup("inner_footwear_acc", "内衣、鞋袜与配饰",
            listOf("bra", "panties", "legwear", "shoes", "accessories"), false)
    )

    fun isLayeredKind(kind: String): Boolean = kind == KIND_CHARACTER || kind == KIND_OUTFIT

    fun partsFor(kind: String): List<MaterialPartDef> =
        if (kind == KIND_OUTFIT) OUTFIT_PARTS else CHARACTER_PARTS

    fun groupsFor(kind: String): List<MaterialPartGroup> =
        if (kind == KIND_OUTFIT) OUTFIT_GROUPS else CHARACTER_GROUPS

    fun statesFor(kind: String): List<String> =
        if (kind == KIND_OUTFIT) OUTFIT_STATES else CHARACTER_STATES

    fun stateLabelsFor(kind: String): Map<String, String> =
        if (kind == KIND_OUTFIT) OUTFIT_STATE_LABELS else CHARACTER_STATE_LABELS

    fun partLabel(kind: String, key: String): String =
        partsFor(kind).firstOrNull { it.key == key }?.label ?: key

    /** 把任意部位键（英文键、大写别名或中文名）归一成标准键。 */
    fun normalizePartKey(kind: String, raw: String): String? {
        val needle = raw.trim()
        if (needle.isEmpty()) return null
        val parts = partsFor(kind)
        parts.firstOrNull { it.key.equals(needle, ignoreCase = true) }?.let { return it.key }
        parts.firstOrNull { def -> def.aliases.any { it.equals(needle, ignoreCase = true) } }?.let { return it.key }
        return null
    }

    /**
     * 按顶层分隔符切分，保留括号内部与数字千分位里的逗号。
     * 支持 `\` 转义，成对 `<>` 也算一层，避免拆坏 `<lora:xxx>`。
     */
    fun splitTopLevelTags(line: String, normalizeChinesePunctuation: Boolean = true): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        var escaped = false
        var angleOpen = false
        var index = 0
        while (index < line.length) {
            val ch = line[index]
            if (escaped) {
                current.append(ch)
                escaped = false
                index += 1
                continue
            }
            when (ch) {
                '\\' -> {
                    escaped = true
                    index += 1
                    continue
                }
                '(', '[', '{' -> depth += 1
                ')', ']', '}' -> if (depth > 0) depth -= 1
                '<' -> if (!angleOpen && looksLikeAngleTag(line, index)) angleOpen = true
                '>' -> if (angleOpen) angleOpen = false
            }
            val separator = depth == 0 && !angleOpen &&
                (ch == ',' || (normalizeChinesePunctuation && (ch == '，' || ch == '、')))
            if (separator && !isThousandsSeparator(line, index)) {
                out += current.toString()
                current.setLength(0)
            } else {
                current.append(ch)
            }
            index += 1
        }
        out += current.toString()
        return out
    }

    private fun looksLikeAngleTag(line: String, index: Int): Boolean {
        val close = line.indexOf('>', index + 1)
        if (close < 0) return false
        val inner = line.substring(index + 1, close)
        return inner.isNotEmpty() && inner.none { it == '\n' } && (inner.contains(':') || inner.all { it.isLetterOrDigit() || it in "_-. " })
    }

    private fun isThousandsSeparator(line: String, index: Int): Boolean {
        if (index <= 0 || index + 3 >= line.length) return false
        if (!line[index - 1].isDigit()) return false
        if (!line.substring(index + 1, index + 4).all(Char::isDigit)) return false
        val after = index + 4
        return after >= line.length || !line[after].isDigit()
    }

    /**
     * 清洗标签片段：按行与顶层逗号切分，去空白、去重（LoRA 统一小写比较）。
     */
    fun cleanTagSegments(text: String, deduplicate: Boolean = true): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        text.lineSequence().forEach { line ->
            splitTopLevelTags(line).forEach { raw ->
                val tag = raw.trim()
                if (tag.isEmpty()) return@forEach
                val key = if (tag.startsWith("<lora:", ignoreCase = true)) {
                    tag.replace('\\', '/').lowercase()
                } else tag
                if (!deduplicate || seen.add(key)) out += tag
            }
        }
        return out
    }

    fun dedupeCommaTags(segments: List<String>): String =
        cleanTagSegments(segments.joinToString(","), deduplicate = true).joinToString(", ")

    fun splitTopLevelPipes(raw: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        var escaped = false
        var angleOpen = false
        var index = 0
        while (index < raw.length) {
            val ch = raw[index]
            if (escaped) {
                current.append(ch)
                escaped = false
                index += 1
                continue
            }
            when (ch) {
                '\\' -> {
                    escaped = true
                    index += 1
                    continue
                }
                '(', '[', '{' -> depth += 1
                ')', ']', '}' -> if (depth > 0) depth -= 1
                '<' -> if (!angleOpen && looksLikeAngleTag(raw, index)) angleOpen = true
                '>' -> if (angleOpen) angleOpen = false
            }
            if (ch == '|' && depth == 0 && !angleOpen) {
                out += current.toString()
                current.setLength(0)
            } else {
                current.append(ch)
            }
            index += 1
        }
        out += current.toString()
        return out
    }

    private val statePrefix = Regex("""^\s*\[([a-zA-Z0-9_-]+)\]\s*(?:[:：]\s*)?([\s\S]*)$""")

    /** 解析 `通用tags|[state]tags` 分层文本；未知状态并入通用层。 */
    fun parseLayeredPartTags(raw: String, kind: String = KIND_CHARACTER): LayeredPartTags {
        if (raw.isBlank()) return LayeredPartTags()
        val allowed = statesFor(kind).toSet()
        val common = ArrayList<String>()
        val states = LinkedHashMap<String, MutableList<String>>()
        splitTopLevelPipes(raw).forEach { segment ->
            val match = statePrefix.find(segment)
            val state = match?.groupValues?.get(1)?.lowercase()
            if (match != null && state != null && state in allowed) {
                val tags = cleanTagSegments(match.groupValues[2])
                if (tags.isNotEmpty()) states.getOrPut(state) { ArrayList() }.addAll(tags)
            } else {
                common.addAll(cleanTagSegments(segment))
            }
        }
        return LayeredPartTags(common, states.mapValues { (_, v) -> v.toList() })
    }

    /** 取指定状态下的标签；state 为空时只返回通用层。 */
    fun resolvePartTagsForState(raw: String, state: String?, kind: String = KIND_CHARACTER): List<String> {
        val layered = parseLayeredPartTags(raw, kind)
        if (state.isNullOrBlank()) return cleanTagSegments(layered.common.joinToString(","))
        val merged = ArrayList<String>(layered.common)
        layered.states[state.lowercase()]?.let(merged::addAll)
        return cleanTagSegments(merged.joinToString(","))
    }

    /** 合并两层文本，按固定状态顺序重新输出。 */
    fun mergeLayeredPartTags(existing: String, incoming: String, kind: String = KIND_CHARACTER): String {
        val first = parseLayeredPartTags(existing, kind)
        val second = parseLayeredPartTags(incoming, kind)
        val common = cleanTagSegments((first.common + second.common).joinToString(","))
        val states = LinkedHashMap<String, List<String>>()
        statesFor(kind).forEach { state ->
            val merged = cleanTagSegments(
                ((first.states[state].orEmpty()) + (second.states[state].orEmpty())).joinToString(",")
            )
            if (merged.isNotEmpty()) states[state] = merged
        }
        return buildString {
            append(common.joinToString(", "))
            states.forEach { (state, tags) ->
                if (isNotEmpty() && !endsWith("|")) append('|')
                append('[').append(state).append(']')
                append(tags.joinToString(", "))
            }
        }
    }

    /**
     * 估算标签 Token：中文按 1.2 计，英文按每 5 字符 1 计，标点按 0.5 计。
     * 只用于表单提示，不参与请求预算。
     */
    fun estimateTagTokens(text: String): Int {
        if (text.isBlank()) return 0
        var cjk = 0
        var other = 0
        var punctuation = 0
        text.forEach { ch ->
            when {
                ch.code in 0x3400..0x9FFF || ch.code in 0xF900..0xFAFF -> cjk += 1
                ch in ",():[]{}|" -> punctuation += 1
                ch.isWhitespace() -> Unit
                else -> other += 1
            }
        }
        return ceil(cjk * 1.2 + other / 5.0 + punctuation * 0.5).toInt()
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val partsSerializer = MapSerializer(String.serializer(), String.serializer())

    fun decodeParts(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return runCatching { json.decodeFromString(partsSerializer, raw) }
            .getOrDefault(emptyMap())
            .filterValues { it.isNotBlank() }
    }

    fun encodeParts(parts: Map<String, String>): String =
        json.encodeToString(partsSerializer, parts.filterValues { it.isNotBlank() })

    /** 按标准部位顺序拼接某状态下全部非空部位，供宏展开使用。 */
    fun joinPartsForState(
        kind: String,
        parts: Map<String, String>,
        state: String?,
        selected: Collection<String>? = null
    ): String {
        val segments = ArrayList<String>()
        partsFor(kind).forEach { def ->
            if (selected != null && def.key !in selected) return@forEach
            val raw = parts[def.key] ?: return@forEach
            val tags = resolvePartTagsForState(raw, state, kind)
            if (tags.isNotEmpty()) segments += tags.joinToString(", ")
        }
        return dedupeCommaTags(segments)
    }
}
