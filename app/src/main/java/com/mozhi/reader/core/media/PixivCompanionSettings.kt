package com.mozhi.reader.core.media

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.Serializable

/** Pixiv 取图模式：Tag 智能检索、仅我的收藏、仅关注画师、仅发现页。 */
@Serializable
enum class PixivFetchMode {
    TAG_SEARCH,
    BOOKMARKS,
    FOLLOWED_ARTISTS,
    DISCOVERY
}

/** Pixiv 内容分级。 */
@Serializable
enum class PixivRatingMode(val wireValue: String) {
    SAFE("safe"),
    ALL("all"),
    R18("r18");

    companion object {
        fun fromWire(raw: String?): PixivRatingMode =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: SAFE
    }
}

/** Pixiv 搜索排序。 */
@Serializable
enum class PixivOrder(val wireValue: String) {
    DATE_D("date_d"),
    POPULAR_D("popular_d");

    companion object {
        fun fromWire(raw: String?): PixivOrder =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: DATE_D
    }
}

/** AI 生成作品过滤策略。 */
@Serializable
enum class PixivAiFilter(val wireValue: String) {
    ALL("all"),
    HIDE_AI("hide_ai"),
    ONLY_AI("only_ai");

    companion object {
        fun fromWire(raw: String?): PixivAiFilter =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: ALL
    }
}

/** 三类伴读配图镜头类型：常规图、纯空镜背景、亲密/NSFW CG。 */
@Serializable
enum class PixivShotKind {
    NORMAL,
    SCENE,
    CG
}

/**
 * Pixiv 伴读配图配置（零 Room 变更，持久化至 `DataStore<Preferences>`）。
 * `PHPSESSID` 不保存在此处，而由既有 `EncryptedSharedPreferences`（`ApiKeyStore`）托管并脱敏。
 */
@Serializable
data class PixivCompanionSettings(
    val fetchMode: PixivFetchMode = PixivFetchMode.TAG_SEARCH,
    val mode: PixivRatingMode = PixivRatingMode.SAFE,
    val order: PixivOrder = PixivOrder.DATE_D,
    val qualityBoost: Boolean = true,
    val qualityThreshold: String = DEFAULT_QUALITY_THRESHOLD,
    val aiFilter: PixivAiFilter = PixivAiFilter.ALL,
    val hideManga: Boolean = false,
    val hideUgoira: Boolean = false,
    val scenePurify: Boolean = true,
    val cgForceR18: Boolean = false,
    val blockedTags: String = DEFAULT_BLOCKED_TAGS,
    val searchMode: String = DEFAULT_SEARCH_MODE
) {
    fun normalized(): PixivCompanionSettings = copy(
        qualityThreshold = qualityThreshold.trim().takeIf { it in QUALITY_THRESHOLDS }
            ?: DEFAULT_QUALITY_THRESHOLD,
        searchMode = searchMode.trim().takeIf { it in SEARCH_MODES } ?: DEFAULT_SEARCH_MODE,
        blockedTags = blockedTags.trim()
    )

    fun blockedTagSet(): Set<String> = blockedTags
        .split(',', '，', ' ', '\n', '\t')
        .map { it.trim().lowercase() }
        .filter(String::isNotEmpty)
        .toSet()

    fun isQualityThresholdAboveMin(): Boolean {
        val idx = QUALITY_THRESHOLDS.indexOf(normalized().qualityThreshold)
        return idx > 0
    }

    companion object {
        const val MIN_QUALITY_THRESHOLD = "500users入り"
        const val DEFAULT_QUALITY_THRESHOLD = "1000users入り"
        const val DEFAULT_BLOCKED_TAGS = "漫画,4コマ,講座,R-18G"
        const val DEFAULT_SEARCH_MODE = "s_tag"
        val QUALITY_THRESHOLDS = listOf(
            "500users入り",
            "1000users入り",
            "5000users入り",
            "10000users入り"
        )
        val SEARCH_MODES = listOf("s_tag", "s_tag_full")

        /**
         * 清洗用户粘贴的 `PHPSESSID`：自动剥离 `Cookie:`/`PHPSESSID=` 前缀、分号及后续属性、引号与首尾空白。
         */
        fun sanitizePhpSessId(raw: String?): String {
            var value = raw?.trim().orEmpty().trim('"', '\'')
            if (value.isEmpty()) return ""
            if (value.startsWith("cookie:", ignoreCase = true)) {
                value = value.substringAfter(':').trim()
            }
            val match = PHPSESSID_KV_REGEX.find(value)
            value = if (match != null) {
                match.groupValues[1]
            } else {
                value.substringBefore(';')
            }
            return value
                .trim('"', '\'')
                .filterNot { it.isWhitespace() || it.isISOControl() }
        }

        /** 对 PHPSESSID 做安全脱敏展示，绝不输出完整 Cookie。 */
        fun maskPhpSessId(raw: String?): String {
            val clean = sanitizePhpSessId(raw)
            if (clean.isEmpty()) return ""
            val uid = clean.substringBefore('_').takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            val prefix = uid?.let { "${it}_" } ?: clean.take(4)
            return if (clean.length <= prefix.length + 4) "$prefix••••" else "$prefix••••${clean.takeLast(4)}"
        }

        /** 从 PHPSESSID (`<uid>_<secret>`) 提取 Pixiv 数字 UID，无法提取则返回 null。 */
        fun extractUserId(raw: String?): String? {
            val clean = sanitizePhpSessId(raw)
            if ('_' !in clean) return null
            val candidate = clean.substringBefore('_').trim()
            return candidate.takeIf { it.length in 3..16 && it.all(Char::isDigit) }
        }

        /** 清洗错误文案或诊断文本，彻底剔除任何可能混入的 PHPSESSID 原值。 */
        fun scrubCookieSecret(text: String, phpSessId: String?): String {
            val secret = sanitizePhpSessId(phpSessId)
            if (secret.length < 6) return text
            var cleaned = text.replace(secret, maskPhpSessId(secret))
            val tokenPart = secret.substringAfter('_', "")
            if (tokenPart.length >= 6) {
                cleaned = cleaned.replace(tokenPart, "••••")
            }
            return cleaned
        }

        private val PHPSESSID_KV_REGEX = Regex("""(?i)\bPHPSESSID\s*=\s*([^;\s"']*)""")

        fun readFrom(prefs: Preferences): PixivCompanionSettings = PixivCompanionSettings(
            fetchMode = prefs[KEY_FETCH_MODE]
                ?.let { raw -> PixivFetchMode.entries.firstOrNull { it.name == raw } }
                ?: PixivFetchMode.TAG_SEARCH,
            mode = PixivRatingMode.fromWire(prefs[KEY_MODE]),
            order = PixivOrder.fromWire(prefs[KEY_ORDER]),
            qualityBoost = prefs[KEY_QUALITY_BOOST] ?: true,
            qualityThreshold = prefs[KEY_QUALITY_THRESHOLD] ?: DEFAULT_QUALITY_THRESHOLD,
            aiFilter = PixivAiFilter.fromWire(prefs[KEY_AI_FILTER]),
            hideManga = prefs[KEY_HIDE_MANGA] ?: false,
            hideUgoira = prefs[KEY_HIDE_UGOIRA] ?: false,
            scenePurify = prefs[KEY_SCENE_PURIFY] ?: true,
            cgForceR18 = prefs[KEY_CG_FORCE_R18] ?: false,
            blockedTags = prefs[KEY_BLOCKED_TAGS] ?: DEFAULT_BLOCKED_TAGS,
            searchMode = prefs[KEY_SEARCH_MODE] ?: DEFAULT_SEARCH_MODE
        ).normalized()

        fun writeTo(prefs: MutablePreferences, settings: PixivCompanionSettings) {
            val clean = settings.normalized()
            prefs[KEY_FETCH_MODE] = clean.fetchMode.name
            prefs[KEY_MODE] = clean.mode.wireValue
            prefs[KEY_ORDER] = clean.order.wireValue
            prefs[KEY_QUALITY_BOOST] = clean.qualityBoost
            prefs[KEY_QUALITY_THRESHOLD] = clean.qualityThreshold
            prefs[KEY_AI_FILTER] = clean.aiFilter.wireValue
            prefs[KEY_HIDE_MANGA] = clean.hideManga
            prefs[KEY_HIDE_UGOIRA] = clean.hideUgoira
            prefs[KEY_SCENE_PURIFY] = clean.scenePurify
            prefs[KEY_CG_FORCE_R18] = clean.cgForceR18
            prefs[KEY_BLOCKED_TAGS] = clean.blockedTags
            prefs[KEY_SEARCH_MODE] = clean.searchMode
        }

        private val KEY_FETCH_MODE = stringPreferencesKey("pixiv_companion_fetch_mode")
        private val KEY_MODE = stringPreferencesKey("pixiv_companion_mode")
        private val KEY_ORDER = stringPreferencesKey("pixiv_companion_order")
        private val KEY_QUALITY_BOOST = booleanPreferencesKey("pixiv_companion_quality_boost")
        private val KEY_QUALITY_THRESHOLD = stringPreferencesKey("pixiv_companion_quality_threshold")
        private val KEY_AI_FILTER = stringPreferencesKey("pixiv_companion_ai_filter")
        private val KEY_HIDE_MANGA = booleanPreferencesKey("pixiv_companion_hide_manga")
        private val KEY_HIDE_UGOIRA = booleanPreferencesKey("pixiv_companion_hide_ugoira")
        private val KEY_SCENE_PURIFY = booleanPreferencesKey("pixiv_companion_scene_purify")
        private val KEY_CG_FORCE_R18 = booleanPreferencesKey("pixiv_companion_cg_force_r18")
        private val KEY_BLOCKED_TAGS = stringPreferencesKey("pixiv_companion_blocked_tags")
        private val KEY_SEARCH_MODE = stringPreferencesKey("pixiv_companion_search_mode")
    }
}
