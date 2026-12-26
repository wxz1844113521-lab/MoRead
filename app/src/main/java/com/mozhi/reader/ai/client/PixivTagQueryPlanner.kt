package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivRatingMode
import com.mozhi.reader.core.media.PixivShotKind

/** 规划后的 Pixiv 查询结果：核心日文 Tag、镜头类型与实际生效分级。 */
internal data class PixivPlannedQuery(
    val coreTags: List<String>,
    val searchWord: String,
    val shotKind: PixivShotKind,
    val effectiveMode: PixivRatingMode
)

/**
 * 移植自 `SillyTavern-Pixiv-Companion`（`src/state.js` 与 `src/api.js`）的三类镜头提纯、
 * 以及从 MoRead 分镜提示词/英文 Danbooru Tag/中文场景描述提取 1~3 个精准 Pixiv 日文核心 Tag。
 */
internal object PixivTagQueryPlanner {

    /** 空镜/纯背景排除词（移植自 `SCENE_EXCLUDE_TAGS`）。 */
    val SCENE_EXCLUDE_TAGS: Set<String> = setOf(
        "1girl", "1boy", "2girls", "2boys", "multiple girls", "multiple boys",
        "girl", "boy", "女の子", "男の子", "オリジナルキャラクター", "立ち絵", "ちびキャラ"
    )

    /** 空镜/纯背景加权词（移植自 `SCENE_BOOST_TAGS`）。 */
    val SCENE_BOOST_TAGS: List<String> = listOf(
        "風景", "背景", "背景のみ", "誰もいない", "夜景", "自然", "街並み", "空"
    )

    /** 亲密/CG 排除词（移植自 `CG_EXCLUDE_TAGS`）。 */
    val CG_EXCLUDE_TAGS: Set<String> = setOf(
        "立ち絵", "落書き", "練習", "アイコン", "ちびキャラ", "4コマ", "漫画", "設定画", "三面図"
    )

    /** 亲密/CG 加权词（移植自 `CG_BOOST_TAGS`）。 */
    val CG_BOOST_TAGS: List<String> = listOf(
        "一枚絵", "背景", "光", "逆光", "陰影", "極上の構図", "構図", "雰囲気", "綺麗", "夕暮れ", "夜景"
    )

    private val SCENE_HINTS = Regex(
        """\b(?:no humans|scenery|landscape|empty room|architecture|street view|cityscape|background only)\b|空镜|无人|纯风景|純風景|背景のみ|誰もいない|風景のみ""",
        RegexOption.IGNORE_CASE
    )
    private val CG_HINTS = Regex(
        """\b(?:nsfw|r-?18|explicit|nude|naked|nipples?|intercourse|sex|missionary|doggy\s*style|cowgirl|fellatio|blowjob|paizuri|orgasm|after\s*sex|lingerie|erotic|lewd|intimate|passionate kiss)\b|赤身裸体|一丝不挂|衣衫尽褪|衣衫半解|半裸|赤裸|交合|欢爱|云雨|春宵|高潮|泄身|娇喘|呻吟|乳首|乳头|正常位|後背位|騎乗位|パイズリ|フェラ|絶頂|事後|親密|亲密特写""",
        RegexOption.IGNORE_CASE
    )
    private val HUMAN_TAGS = setOf(
        "1girl", "1boy", "2girls", "2boys", "multiple girls", "multiple boys",
        "girl", "boy", "woman", "man", "solo", "女の子", "男の子", "男性", "女性", "少女", "少年"
    )
    private val NOISE_TOKENS = setOf(
        "masterpiece", "best quality", "high quality", "very aesthetic", "absurdres", "highres",
        "detailed background", "amazing quality", "ultra detailed", "highly detailed", "no text",
        "watermark", "signature", "official art", "illustration", "novel illustration",
        "readable composition", "one clear story moment", "soft watercolor illustration",
        "muted palette", "paper texture", "gentle light", "painterly", "cel shading",
        "anime illustration", "clean linework", "flat colors", "chinese ink wash painting",
        "sketch", "monochrome", "looking at viewer", "simple background", "depth of field",
        "chromatic aberration", "blurry", "artist", "by", "style"
    )
    private val SCENE_TOKEN_REGEX = Regex("(風景|背景|誰もいない|夜景|自然)")
    private val SCENE_EXCLUDE_REGEX = Regex("-1girl|-1boy|-女の子")
    private val CG_EXCLUDE_REGEX = Regex("-立ち絵|-落書き|-漫画|-4コマ")
    private val WEIGHT_STRIP_REGEX = Regex("""-?\d+(?:\.\d+)?::|::""")
    private val BRACKET_STRIP_REGEX = Regex("""[()\[\]{}]""")

    fun classifyShotKind(
        purpose: ImagePurpose,
        nsfw: Boolean,
        prompt: String,
        sourceText: String = ""
    ): PixivShotKind {
        val combined = "$prompt\n$sourceText"
        if (nsfw || purpose == ImagePurpose.CG || CG_HINTS.containsMatchIn(combined)) {
            return PixivShotKind.CG
        }
        if (purpose == ImagePurpose.BACKGROUND || SCENE_HINTS.containsMatchIn(combined)) {
            return PixivShotKind.SCENE
        }
        return PixivShotKind.NORMAL
    }

    /** 完整规划查询：分流镜头、强制 R-18 规则、提炼 1~3 个日文核心 Tag 与构造提纯搜索词。 */
    fun plan(
        prompt: String,
        settings: PixivCompanionSettings,
        purpose: ImagePurpose = ImagePurpose.GENERAL,
        nsfw: Boolean = false,
        sourceText: String = ""
    ): PixivPlannedQuery {
        val shotKind = classifyShotKind(purpose, nsfw, prompt, sourceText)
        val effectiveMode = if (shotKind == PixivShotKind.CG && settings.cgForceR18) {
            PixivRatingMode.R18
        } else {
            settings.mode
        }
        val coreTags = extractCoreJapaneseTags(
            prompt = prompt,
            sourceText = sourceText,
            shotKind = shotKind,
            includeR18Tag = effectiveMode == PixivRatingMode.R18
        )
        val searchWord = buildSearchWord(
            coreTags = coreTags,
            shotKind = shotKind,
            scenePurify = settings.scenePurify,
            searchMode = settings.searchMode
        )
        return PixivPlannedQuery(
            coreTags = coreTags,
            searchWord = searchWord,
            shotKind = shotKind,
            effectiveMode = effectiveMode
        )
    }

    /** 从任意中英日混排提示词/选段提取 1~3 个高命中日文核心 Tag。 */
    fun extractCoreJapaneseTags(
        prompt: String,
        sourceText: String = "",
        shotKind: PixivShotKind = PixivShotKind.NORMAL,
        includeR18Tag: Boolean = false,
        maxTags: Int = 3
    ): List<String> {
        val targetMax = maxTags.coerceIn(1, 3)
        val cleaned = normalizeInput(prompt)
        val combined = listOf(cleaned, normalizeInput(sourceText))
            .filter(String::isNotBlank)
            .joinToString(", ")

        val picked = LinkedHashSet<String>()
        if (includeR18Tag) {
            picked += "R-18"
        }

        // 1) 直接保留原本已是日文（含平假名/片假名）且非噪点的 Tag。
        cleaned.split(',', '，', '、', '|', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() && containsKana(it) && it.length <= 16 }
            .forEach { tag ->
                if (shotKind == PixivShotKind.SCENE && tag.lowercase() in SCENE_EXCLUDE_TAGS) return@forEach
                if (shotKind == PixivShotKind.CG && tag.lowercase() in CG_EXCLUDE_TAGS) return@forEach
                if (picked.size < targetMax) picked += tag
            }

        // 2) 通过词表匹配（优先更长关键词与更高权重，避免泛词淹没具体场景/动作）。
        if (picked.size < targetMax) {
            val lower = combined.lowercase()
            val matches = PixivTagDictionary.ENTRIES
                .filter { entry ->
                    if (entry.key == "r-18" || entry.key == "r18" || entry.key == "nsfw") {
                        return@filter includeR18Tag
                    }
                    if (shotKind == PixivShotKind.SCENE &&
                        (entry.key in HUMAN_TAGS || entry.jpTag in SCENE_EXCLUDE_TAGS)
                    ) {
                        return@filter false
                    }
                    matchesEntry(lower, entry.key)
                }
                .sortedWith(compareBy<PixivTagDictionary.Entry> { it.priority }.thenByDescending { it.key.length })

            for (entry in matches) {
                if (picked.size >= targetMax) break
                picked += entry.jpTag
            }
        }

        // 3) 兜底确保始终返回 1~3 个高命中词，绝不发送长英文串。
        if (picked.isEmpty() || (picked.size == 1 && picked.first() == "R-18")) {
            when (shotKind) {
                PixivShotKind.SCENE -> picked += "風景"
                PixivShotKind.CG -> {
                    if (picked.isEmpty() && includeR18Tag) picked += "R-18"
                    if (picked.size < targetMax) picked += "女の子"
                }
                PixivShotKind.NORMAL -> picked += "女の子"
            }
        }

        return picked.take(targetMax)
    }

    /**
     * Tag 检索 0 命中时的第 2 步放宽：
     * 精简为最核心的 1 个 Tag；若处于 R-18 模式则保留 `R-18` + 1 个核心 Tag，
     * 严禁降级 `effectiveMode`。若已无法进一步精简则返回 `null`。
     */
    fun relaxToPrimaryTag(
        planned: PixivPlannedQuery,
        settings: PixivCompanionSettings
    ): PixivPlannedQuery? {
        if (planned.coreTags.size <= 1) return null
        val relaxedTags = if (planned.effectiveMode == PixivRatingMode.R18) {
            val primary = planned.coreTags.firstOrNull { !it.equals("R-18", ignoreCase = true) }
                ?: return null
            listOf("R-18", primary)
        } else {
            listOf(planned.coreTags.first())
        }
        if (relaxedTags.size >= planned.coreTags.size) return null
        val relaxedWord = buildSearchWord(
            coreTags = relaxedTags,
            shotKind = planned.shotKind,
            scenePurify = settings.scenePurify,
            searchMode = settings.searchMode
        )
        return planned.copy(coreTags = relaxedTags, searchWord = relaxedWord)
    }

    /** 构造 Pixiv 搜索词，并按镜头类型附加空镜/CG 提纯排除词。 */
    fun buildSearchWord(
        coreTags: List<String>,
        shotKind: PixivShotKind,
        scenePurify: Boolean,
        searchMode: String = PixivCompanionSettings.DEFAULT_SEARCH_MODE
    ): String {
        var query = coreTags.map(String::trim).filter(String::isNotEmpty).distinct().take(3).joinToString(" ")
        if (query.isBlank()) {
            query = if (shotKind == PixivShotKind.SCENE) "風景" else "女の子"
        }
        if (searchMode == "s_tag_full") return query
        if (shotKind == PixivShotKind.SCENE && scenePurify) {
            if (!SCENE_TOKEN_REGEX.containsMatchIn(query)) {
                query = "$query 風景"
            }
            if (!SCENE_EXCLUDE_REGEX.containsMatchIn(query)) {
                query = "$query -1girl -1boy -女の子 -男の子"
            }
        } else if (shotKind == PixivShotKind.CG) {
            if (!CG_EXCLUDE_REGEX.containsMatchIn(query)) {
                query = "$query -立ち絵 -落書き -漫画 -4コマ"
            }
        }
        return query.trim()
    }

    private fun normalizeInput(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(WEIGHT_STRIP_REGEX, " ")
            .replace(BRACKET_STRIP_REGEX, " ")
            .replace('_', ' ')
            .split(',', '，', ';', '；', '\n')
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { token ->
                token.isNotEmpty() && token.lowercase() !in NOISE_TOKENS &&
                    !token.startsWith("artist:", ignoreCase = true)
            }
            .joinToString(", ")
    }

    private fun matchesEntry(lowerHaystack: String, key: String): Boolean {
        val isAscii = key.all { it.code < 128 }
        if (!isAscii) return lowerHaystack.contains(key)
        val escaped = Regex.escape(key)
        return Regex("""(?<![a-z0-9])$escaped(?![a-z0-9])""").containsMatchIn(lowerHaystack)
    }

    private fun containsKana(text: String): Boolean = text.any { ch ->
        ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF'
    }
}
