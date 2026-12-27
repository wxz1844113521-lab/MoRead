package com.mozhi.reader.ai.stpreset

/**
 * 通用 ST 预设互斥组标题与选项名清洗器：
 * - 正确解析 `[#02·互斥4选1｜电影二次元] 画面基调：剧场版动漫电影质感` 这类前缀括号命名；
 * - 彻底清除 `【勿动】`、半截括号、`## 条目七`、尾部括号长备注；
 * - 防止同组滚轮选项退化成相同长描述或纯编号。
 */
internal object StPresetMutexLabelCleaner {

    internal val explicitMutexRegex = Regex(
        """互斥\s*(?:\d+\s*选\s*1)?|\d+\s*选\s*1|单选|二选一|三选一|四选一|mutex|exclusive""",
        RegexOption.IGNORE_CASE
    )
    internal val slotTokenRegex = Regex(
        """(?:^|[\[\]【】\s·・\-|/])(?:#\d+|槽位\s*\d+|slot\s*\d+|S\d{1,3})(?=$|[\[\]【】\s·・\-|/:：])""",
        RegexOption.IGNORE_CASE
    )
    private val doNotTouchTagRegex = Regex("""[\[\]【】()（）]\s*勿动\s*[\[\]【】()（）]|勿动""")
    private val markdownEntryHeadingRegex = Regex("""^#{1,6}\s*(?:条目[一二三四五六七八九十百千万\d]+[\s·・:：\-—]*)?""")
    private val leadingBracketHeaderRegex = Regex("""^(?:\[([^\]]+)]|【([^】]+)】)\s*(.*)$""")
    private val trailingParenNoteRegex = Regex("""(?:\s*(?:（[^（）]*）|\([^()]*\)))+$""")
    private val inlineParenNoteRegex = Regex("""（[^（）]{6,}）|\([^()]{6,}\)""")
    private val pureSlotRegex = Regex("""^#?\d+$""")
    private val edgePunctRegex = Regex("""^[\s\[\]【】()（）·・|｜:：\-_/—–、,，.。]+|[\s\[\]【】()（）·・|｜:：\-_/—–、,，.。]+$""")

    private val tokenReadableNames = mapOf(
        "engine" to "引擎",
        "single" to "单格",
        "s" to "单格",
        "multi" to "多格",
        "m" to "多格",
        "mode" to "创作模式",
        "smode" to "单格模式",
        "mmode" to "多格模式",
        "carrier" to "画面载体",
        "carrier_single" to "单格载体",
        "carrier_multi" to "多格载体",
        "bubble" to "气泡开关",
        "bub" to "气泡开关",
        "egg" to "彩蛋开关",
        "easter" to "彩蛋开关",
        "rot" to "轮换",
        "rotate" to "轮换",
        "rotation" to "轮换",
        "carousel" to "轮换",
        "auto" to "轮换",
        "cg" to "纯插图",
        "pure" to "纯插图",
        "purecg" to "纯插图",
        "illus" to "插画",
        "illustration" to "插画",
        "comic" to "漫画",
        "manga" to "漫画",
        "strip" to "条漫",
        "poster" to "海报",
        "on" to "开启",
        "off" to "关闭",
        "yes" to "开启",
        "no" to "关闭",
        "true" to "开启",
        "false" to "关闭"
    )

    internal data class ParsedEntryTitle(
        val groupLabel: String,
        val optionLabel: String,
        val slotToken: String,
        val hasExplicitMutex: Boolean,
        val bracketOptionHint: String? = null
    )

    /** 清理条目原始标题中的杂噪（`【勿动】`、`## 条目七` 等），保留结构符号供后续拆分。 */
    fun stripNoisePrefix(raw: String): String {
        var text = raw.trim()
        var prev: String
        do {
            prev = text
            text = text
                .replace(doNotTouchTagRegex, " ")
                .replace(markdownEntryHeadingRegex, "")
                .trim()
        } while (text != prev)
        return text
    }

    /** 解析带 `[...]` / `【...】` 或 `｜`/`：` 分隔的条目名，区分组名与选项短名。 */
    fun parseEntryTitle(rawName: String): ParsedEntryTitle? {
        val raw = rawName.trim()
        if (raw.isEmpty()) return null
        val hasMutex = explicitMutexRegex.containsMatchIn(raw)
        val slotMatch = slotTokenRegex.find(raw)?.value
            ?.trim(' ', '[', ']', '【', '】', '·', '・', '-', '|', '/')
            .orEmpty()
        val stripped = stripNoisePrefix(raw)
        if (stripped.isEmpty()) return null

        // 形态 1：开头是 `[header] rest` 或 `【header】 rest`
        val headerMatch = leadingBracketHeaderRegex.matchEntire(stripped)
        if (headerMatch != null) {
            val header = (headerMatch.groupValues[1].ifBlank { headerMatch.groupValues[2] }).trim()
            val rest = headerMatch.groupValues[3].trim()
            if (header.isNotEmpty() && rest.isNotEmpty()) {
                parseBracketHeaderWithRest(header, rest, slotMatch, hasMutex)?.let { return it }
            }
            if (header.isNotEmpty() && rest.isEmpty()) {
                splitPlainTitle(header, slotMatch, hasMutex)?.let { return it }
            }
        }

        // 形态 2：整串无尾部文本，或无开头括号
        val unwrapped = unwrapOuterBrackets(stripped)
        return splitPlainTitle(unwrapped, slotMatch, hasMutex)
    }

    private fun parseBracketHeaderWithRest(
        header: String,
        rest: String,
        slotMatch: String,
        hasMutex: Boolean
    ): ParsedEntryTitle? {
        val barIdx = maxOf(header.lastIndexOf('｜'), header.lastIndexOf('|'))
        val restColonIdx = findFirstColon(rest)
        val restLeft = if (restColonIdx in 1 until rest.lastIndex) rest.substring(0, restColonIdx).trim() else ""
        val restRight = if (restColonIdx in 1 until rest.lastIndex) rest.substring(restColonIdx + 1).trim() else rest

        if (barIdx in 1 until header.lastIndex) {
            val hLeft = header.substring(0, barIdx).trim()
            val hRight = header.substring(barIdx + 1).trim()
            val hColon = findFirstColon(hRight)
            if (hColon in 1 until hRight.lastIndex) {
                val g = cleanGroupLabel(hRight.substring(0, hColon))
                val o = cleanOptionLabel(hRight.substring(hColon + 1))
                if (o.isNotBlank()) {
                    val group = g.ifBlank { cleanGroupLabel(restLeft) }.ifBlank { cleanGroupLabel(hLeft) }
                    return ParsedEntryTitle(group, o, slotMatch, hasMutex, bracketOptionHint = o)
                }
            }
            val optFromHeader = cleanOptionLabel(hRight)
            val groupFromRest = cleanGroupLabel(restLeft)
            val groupFromHeader = cleanGroupLabel(hLeft)
            val groupLabel = when {
                groupFromRest.isNotBlank() -> groupFromRest
                groupFromHeader.isNotBlank() -> groupFromHeader
                else -> ""
            }
            if (optFromHeader.isNotBlank()) {
                return ParsedEntryTitle(groupLabel, optFromHeader, slotMatch, hasMutex, bracketOptionHint = optFromHeader)
            }
        }

        // 括号内无 `｜`：例如 `[#12·单格载体] 插画：说明` 或 `[#05] 引擎：单格`
        val headerGroup = cleanGroupLabel(header)
        if (restColonIdx in 1 until rest.lastIndex) {
            val rGroup = cleanGroupLabel(restLeft)
            val rOpt = cleanOptionLabel(restRight)
            if (rOpt.isNotBlank()) {
                val group = headerGroup.ifBlank { rGroup }
                return ParsedEntryTitle(group, rOpt, slotMatch, hasMutex)
            }
        }
        val optFromRest = cleanOptionLabel(rest)
        if (headerGroup.isNotBlank() && optFromRest.isNotBlank()) {
            return ParsedEntryTitle(headerGroup, optFromRest, slotMatch, hasMutex)
        }
        return null
    }

    private fun splitPlainTitle(
        text: String,
        slotMatch: String,
        hasMutex: Boolean
    ): ParsedEntryTitle? {
        val barIdx = maxOf(text.lastIndexOf('｜'), text.lastIndexOf('|'))
        if (barIdx in 1 until text.lastIndex) {
            val left = text.substring(0, barIdx).trim()
            val right = text.substring(barIdx + 1).trim()
            val colonInRight = findFirstColon(right)
            if (colonInRight in 1 until right.lastIndex) {
                val subGroup = cleanGroupLabel(right.substring(0, colonInRight))
                val subOpt = cleanOptionLabel(right.substring(colonInRight + 1))
                if (subOpt.isNotBlank()) {
                    val leftClean = cleanGroupLabel(left)
                    val group = when {
                        subGroup.isNotBlank() && leftClean.isBlank() -> subGroup
                        subGroup.isNotBlank() && leftClean.equals(subGroup, ignoreCase = true) -> subGroup
                        subGroup.isNotBlank() -> subGroup
                        else -> leftClean
                    }
                    return ParsedEntryTitle(group, subOpt, slotMatch, hasMutex, bracketOptionHint = subOpt)
                }
            }
            val opt = cleanOptionLabel(right)
            if (opt.isNotBlank()) {
                return ParsedEntryTitle(cleanGroupLabel(left), opt, slotMatch, hasMutex, bracketOptionHint = opt)
            }
        }

        val colonIdx = findFirstColon(text)
        if (colonIdx in 1 until text.lastIndex) {
            val g = cleanGroupLabel(text.substring(0, colonIdx))
            val o = cleanOptionLabel(text.substring(colonIdx + 1))
            if (o.isNotBlank()) return ParsedEntryTitle(g, o, slotMatch, hasMutex)
        }

        val dashIdx = text.lastIndexOf(" - ")
        if (dashIdx in 1 until text.length - 3) {
            val g = cleanGroupLabel(text.substring(0, dashIdx))
            val o = cleanOptionLabel(text.substring(dashIdx + 3))
            if (o.isNotBlank()) return ParsedEntryTitle(g, o, slotMatch, hasMutex)
        }
        return null
    }

    fun cleanGroupLabel(raw: String): String {
        val cleaned = stripNoisePrefix(raw)
            .replace(trailingParenNoteRegex, "")
            .replace(inlineParenNoteRegex, " ")
            .replace(slotTokenRegex, " ")
            .replace(explicitMutexRegex, " ")
            .replace(Regex("""[\[\]【】()（）·・|｜:：\-_/]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (pureSlotRegex.matches(cleaned)) "" else cleaned
    }

    fun cleanOptionLabel(raw: String): String {
        var text = stripNoisePrefix(raw)
            .replace(trailingParenNoteRegex, "")
            .replace(inlineParenNoteRegex, " ")
            .replace(explicitMutexRegex, " ")
            .replace(Regex("""[\[\]【】]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        text = text.replace(edgePunctRegex, "").trim()
        return text
    }

    /** 将 gate token（如 `single_rot`、`smode_cg`、`engine`）格式化为干净中文短名。 */
    fun readableGateToken(raw: String): String {
        val normalized = raw.trim().lowercase()
        tokenReadableNames[normalized]?.let { return it }
        val parts = normalized.split('_').filter(String::isNotBlank)
        if (parts.isEmpty()) return raw.trim()
        val mapped = parts.mapNotNull { part ->
            when (part) {
                "smode" -> "单格"
                "mmode" -> "多格"
                else -> tokenReadableNames[part] ?: part
            }
        }
        return mapped.distinct().joinToString("·").ifBlank { raw.replace('_', ' ').trim() }
    }

    /** 判断某标签是否退化成了无意义的纯编号（如 `#06`、`42`、`#42`）。 */
    fun isPureSlotLabel(label: String): Boolean = pureSlotRegex.matches(label.trim())

    /** 去重同一互斥组内的重名选项：优先改用 gate token 可读名，避免多个选项显示同一句长说明。 */
    fun deduplicateOptionLabels(
        rawLabels: Map<String, String>,
        keyFormatter: (String) -> String = ::readableGateToken
    ): Map<String, String> {
        if (rawLabels.size < 2) return rawLabels
        val counts = rawLabels.values.groupingBy { it.lowercase() }.eachCount()
        val hasCollision = counts.values.any { it > 1 }
        if (!hasCollision) return rawLabels

        val out = LinkedHashMap<String, String>(rawLabels.size)
        val used = mutableSetOf<String>()
        rawLabels.forEach { (key, label) ->
            val collided = (counts[label.lowercase()] ?: 0) > 1
            var candidate = if (collided) keyFormatter(key).ifBlank { label } else label
            if (candidate.lowercase() in used) {
                val suffix = keyFormatter(key)
                candidate = if (suffix.isNotBlank() && !candidate.contains(suffix)) "$candidate·$suffix" else "$candidate ($key)"
            }
            used += candidate.lowercase()
            out[key] = candidate
        }
        return out
    }

    private fun unwrapOuterBrackets(text: String): String {
        val trimmed = text.trim()
        return when {
            trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.indexOf(']') == trimmed.lastIndex ->
                trimmed.substring(1, trimmed.length - 1).trim()
            trimmed.startsWith("【") && trimmed.endsWith("】") && trimmed.indexOf('】') == trimmed.lastIndex ->
                trimmed.substring(1, trimmed.length - 1).trim()
            else -> trimmed
        }
    }

    private fun findFirstColon(text: String): Int {
        val zh = text.indexOf('：')
        val en = text.indexOf(':')
        return when {
            zh < 0 -> en
            en < 0 -> zh
            else -> minOf(zh, en)
        }
    }
}
