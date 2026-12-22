package com.mozhi.reader.ai.media

import com.mozhi.reader.core.media.ChapterNsfwMode

/**
 * Lightweight, zero-LLM detector for adult/intimate chapter content so whole-chapter automatic
 * illustration can seamlessly switch to uncensored prompt routing, strip everyday outfits, and
 * avoid silent fallback to censored models.
 */
object ChapterNsfwDetector {
    const val DEFAULT_THRESHOLD = 3

    data class DetectionResult(
        val isNsfw: Boolean,
        val score: Int,
        val matchedSignals: List<String>
    )

    private data class SignalRule(val label: String, val weight: Int, val pattern: Regex)

    private val RULES = listOf(
        // Strong explicit signals (single hit >= threshold)
        SignalRule(
            "zh_explicit_act",
            3,
            Regex("(?:做爱|性爱|交合|欢爱|云雨|鱼水之欢|春宵|高潮|泄身|潮吹|抽插|律动|顶弄|肉棒|花穴|嫩穴|蜜穴|私处|乳尖|乳头|阴唇|呻吟着|赤身裸体|一丝不挂)")
        ),
        SignalRule(
            "en_explicit_act",
            3,
            Regex("""\b(?:nsfw|r-?18|explicit|naked|nude|nudity|topless|bottomless|nipples?|breasts?\s+exposed|intercourse|orgasm|moaning\s+in\s+pleasure|undress(?:ed|ing)\s+completely|making\s+love)\b""", RegexOption.IGNORE_CASE)
        ),
        // Moderate intimate / sensual signals (need multiple distinct signals to cross threshold)
        SignalRule(
            "zh_undress",
            2,
            Regex("(?:褪去衣衫|解开衣扣|脱下衣物|衣衫半解|衣衫尽褪|香肩半露|滑落肩头|酥胸半露|褪下长裙|褪下睡衣|半裸|赤裸)")
        ),
        SignalRule(
            "zh_intimate_touch",
            1,
            Regex("(?:娇喘|喘息|滚烫的唇|深吻|舌吻|吮吸|啃咬|锁骨|雪白肌肤|细腻肌肤|纤腰|紧贴着|抵在床榻|压在身下|床帷|红烛摇曳)")
        ),
        SignalRule(
            "zh_lingerie_bed",
            1,
            Regex("(?:薄纱睡衣|真丝睡裙|蕾丝内衣|肚兜|中衣|贴身衣物|锦被|被褥间|温存|缠绵|暧昧气息|情动|春潮)")
        ),
        SignalRule(
            "en_undress_intimate",
            1,
            Regex("""\b(?:lingerie|undressing|unbuttoned|bare\s+shoulder|bare\s+skin|breathless\s+moan|straddling|sheets\s+tangled|intimate\s+embrace|passionate\s+kiss|flushed\s+cheeks)\b""", RegexOption.IGNORE_CASE)
        )
    )

    fun detect(body: String, chapterTitle: String = "", threshold: Int = DEFAULT_THRESHOLD): DetectionResult {
        val combined = buildString {
            if (chapterTitle.isNotBlank()) {
                append(chapterTitle.trim())
                append('\n')
            }
            append(body)
        }
        if (combined.isBlank()) return DetectionResult(isNsfw = false, score = 0, matchedSignals = emptyList())
        var score = 0
        val matched = ArrayList<String>()
        for (rule in RULES) {
            val hits = rule.pattern.findAll(combined).take(3).count()
            if (hits > 0) {
                // Strong rules score immediately; moderate rules scale mildly with repeated mentions.
                val contribution = if (rule.weight >= threshold) rule.weight else rule.weight + (hits - 1).coerceAtMost(1)
                score += contribution
                matched += rule.label
            }
        }
        return DetectionResult(
            isNsfw = score >= threshold,
            score = score,
            matchedSignals = matched
        )
    }

    fun resolveChapterNsfw(
        mode: ChapterNsfwMode,
        body: String,
        chapterTitle: String = ""
    ): Boolean = when (mode) {
        ChapterNsfwMode.OFF -> false
        ChapterNsfwMode.ALWAYS_ON -> true
        ChapterNsfwMode.AUTO_DETECT -> detect(body, chapterTitle).isNsfw
    }
}
