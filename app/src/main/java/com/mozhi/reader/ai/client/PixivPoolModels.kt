package com.mozhi.reader.ai.client

import com.mozhi.reader.core.media.PixivAiFilter
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivShotKind
import java.security.MessageDigest
import java.util.LinkedHashMap
import kotlin.random.Random

/** Pixiv 插画候选条目（兼容直连 Web Ajax API 与 `proxy-pixiv` 返回字段）。 */
data class PixivIllustItem(
    val id: String,
    val title: String = "",
    val userId: String = "",
    val userName: String = "",
    val illustType: Int = 0, // 0=插画 1=漫画 2=动图
    val aiType: Int = 0,     // 2=AI 生成
    val pageCount: Int = 1,
    val tags: List<String> = emptyList(),
    val regularUrl: String = "",
    val smallUrl: String = "",
    val thumbUrl: String = ""
) {
    fun bestImageUrl(): String =
        regularUrl.ifBlank { smallUrl.ifBlank { thumbUrl } }.trim()
}

/** 连通性/账号状态检测结果（绝不包含完整 `PHPSESSID`）。 */
data class PixivConnectionCheckResult(
    val ok: Boolean,
    val mode: String, // "direct" | "proxy"
    val loggedIn: Boolean = false,
    val userName: String = "",
    val userId: String = "",
    val detail: String = ""
)

/**
 * 候选池过滤、三类镜头提纯、加权洗牌与内存去重循环缓存（移植自 `SillyTavern-Pixiv-Companion`）。
 */
internal object PixivPoolProcessor {

    /**
     * 执行基础黑名单 / AI 过滤 / 隐藏漫画与动图，以及空镜与 CG 提纯。
     * 与参考源码一致：若提纯后为空，则回退至基础过滤结果以免直接无图。
     */
    fun filterItems(
        items: List<PixivIllustItem>,
        settings: PixivCompanionSettings,
        shotKind: PixivShotKind
    ): List<PixivIllustItem> {
        val blockedTags = settings.blockedTagSet()
        val baseFiltered = items.filter { item ->
            if (item.id.isBlank() || item.bestImageUrl().isBlank()) return@filter false
            if (settings.aiFilter == PixivAiFilter.HIDE_AI && item.aiType == 2) return@filter false
            if (settings.aiFilter == PixivAiFilter.ONLY_AI && item.aiType != 2) return@filter false
            if (settings.hideManga && item.illustType == 1) return@filter false
            if (settings.hideUgoira && item.illustType == 2) return@filter false
            if (blockedTags.isNotEmpty()) {
                for (tag in item.tags) {
                    if (tag.trim().lowercase() in blockedTags) return@filter false
                }
            }
            true
        }

        var result = baseFiltered
        if (shotKind == PixivShotKind.SCENE && settings.scenePurify && result.isNotEmpty()) {
            val purified = result.filter { item ->
                item.tags.none { it.trim().lowercase() in PixivTagQueryPlanner.SCENE_EXCLUDE_TAGS }
            }
            if (purified.isNotEmpty()) result = purified
        }
        if (shotKind == PixivShotKind.CG && result.isNotEmpty()) {
            val purified = result.filter { item ->
                item.tags.none { it.trim().lowercase() in PixivTagQueryPlanner.CG_EXCLUDE_TAGS }
            }
            if (purified.isNotEmpty()) result = purified
        }
        return result
    }

    /** 按镜头类型对命中 boost 标签的作品优先排前，并在各自层级内随机打乱。 */
    fun sortAndShufflePool(
        items: List<PixivIllustItem>,
        shotKind: PixivShotKind,
        random: Random = Random.Default
    ): List<PixivIllustItem> {
        val deduped = items.distinctBy { it.id }
        if (shotKind == PixivShotKind.NORMAL) {
            return deduped.shuffled(random)
        }
        val boostList = if (shotKind == PixivShotKind.SCENE) {
            PixivTagQueryPlanner.SCENE_BOOST_TAGS
        } else {
            PixivTagQueryPlanner.CG_BOOST_TAGS
        }
        val boosted = mutableListOf<PixivIllustItem>()
        val normal = mutableListOf<PixivIllustItem>()
        for (item in deduped) {
            val hit = item.tags.any { tag -> boostList.any { bt -> tag.contains(bt) } }
            if (hit) boosted += item else normal += item
        }
        return boosted.shuffled(random) + normal.shuffled(random)
    }
}

/**
 * 进程内候选池缓存（有界 LRU，避免内存无限增长）。
 * 同条件搜索结果打乱缓存；在 Pixiv 渠道下触发「重画」时直接切到下一张（去重循环，零等待换图）。
 */
internal class PixivPoolCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private data class PoolEntry(
        val items: List<PixivIllustItem>,
        var nextIndex: Int = 0,
        var lastServedId: String? = null
    )

    private val entries = object : LinkedHashMap<String, PoolEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PoolEntry>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun hasPool(key: String): Boolean = entries[key]?.items?.isNotEmpty() == true

    @Synchronized
    fun storeAndTakeFirst(key: String, items: List<PixivIllustItem>): PixivIllustItem? {
        if (items.isEmpty()) return null
        val entry = PoolEntry(items = items.distinctBy { it.id }, nextIndex = 0, lastServedId = null)
        entries[key] = entry
        return takeNextFromEntry(entry)
    }

    @Synchronized
    fun next(key: String, excludeIds: Set<String> = emptySet()): PixivIllustItem? {
        val entry = entries[key] ?: return null
        if (entry.items.isEmpty()) return null
        return takeNextFromEntry(entry, excludeIds)
    }

    @Synchronized
    fun sizeOf(key: String): Int = entries[key]?.items?.size ?: 0

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun takeNextFromEntry(entry: PoolEntry, excludeIds: Set<String> = emptySet()): PixivIllustItem {
        val list = entry.items
        if (list.size == 1) {
            entry.nextIndex = 0
            entry.lastServedId = list[0].id
            return list[0]
        }
        val avoid = if (excludeIds.isNotEmpty()) excludeIds else setOfNotNull(entry.lastServedId)
        for (offset in list.indices) {
            val idx = (entry.nextIndex + offset) % list.size
            val candidate = list[idx]
            if (candidate.id !in avoid) {
                entry.nextIndex = (idx + 1) % list.size
                entry.lastServedId = candidate.id
                return candidate
            }
        }
        val idx = entry.nextIndex % list.size
        val picked = list[idx]
        entry.nextIndex = (idx + 1) % list.size
        entry.lastServedId = picked.id
        return picked
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 64
        val shared = PixivPoolCache()
    }
}

/** 作品详情高清 URL 缓存（`illustId -> regularUrl`，有界 LRU）。 */
internal class PixivDetailUrlCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val entries = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(illustId: String): String? = entries[illustId.trim()]

    @Synchronized
    fun put(illustId: String, regularUrl: String) {
        val cleanId = illustId.trim()
        val cleanUrl = regularUrl.trim()
        if (cleanId.isNotEmpty() && cleanUrl.isNotEmpty()) {
            entries[cleanId] = cleanUrl
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun size(): Int = entries.size

    companion object {
        const val DEFAULT_MAX_ENTRIES = 256
        val shared = PixivDetailUrlCache()
    }
}

/** 代理模式 Cookie 同步记忆（仅保存 `(proxyBase, sha256)` 摘要，绝不留存 `PHPSESSID` 原值）。 */
internal class PixivProxyCookieSync(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val synced = object : LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun isSynced(proxyBase: String, phpSessId: String): Boolean =
        synced.containsKey(cacheKey(proxyBase, phpSessId))

    @Synchronized
    fun markSynced(proxyBase: String, phpSessId: String) {
        synced[cacheKey(proxyBase, phpSessId)] = true
    }

    @Synchronized
    fun clear() {
        synced.clear()
    }

    private fun cacheKey(proxyBase: String, phpSessId: String): String =
        "${proxyBase.trim().trimEnd('/')}|${sha256Hex(phpSessId.trim())}"

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            out.append(HEX_CHARS[v ushr 4]).append(HEX_CHARS[v and 0x0F])
        }
        return out.toString()
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 64
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
        val shared = PixivProxyCookieSync()
    }
}
