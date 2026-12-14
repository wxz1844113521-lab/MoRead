package com.mozhi.reader.feature.illustration

import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.IllustrationQueueEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.ai.media.ImageRecipeCodec
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class WorkbenchTab { WORKS, PROMPTS, MATERIALS, STYLES, PEOPLE, LEXICON, QUEUE, PRESETS, INSIGHTS, STORAGE }
enum class WorkbenchFilter { ALL, FAVORITE, UNFAVORITE }
enum class WorkbenchSort { NEWEST, OLDEST, CHAPTER }

/** 某一天新增的作品数；趋势图按本地时区切日。 */
data class InsightDay(val date: LocalDate, val works: Int)

/**
 * 工作台「统计」页的数据快照。
 *
 * 全部从现有的作品和队列记录实时计算，不新增表：这样清理作品后数字会立刻同步，
 * 也不会出现「统计说 40 张、图库只剩 12 张」的对不上。
 */
data class GenerationInsights(
    val totalWorks: Int,
    val favoriteWorks: Int,
    val todayWorks: Int,
    val weekWorks: Int,
    val queueTotal: Int,
    val queueDone: Int,
    val queueFailed: Int,
    val queuePending: Int,
    /** 已完成 / (已完成 + 失败)；没有结束过的任务时为 null。 */
    val successRate: Float?,
    val days: List<InsightDay>,
    val recent: List<IllustrationQueueEntity>
)

/**
 * 生图工作台的纯逻辑：搜索、筛选、排序和批量导出都不依赖 Compose。
 * 这样筛选规则可以在单元测试里固定下来，界面只负责展示结果。
 */
object StudioWorkbench {
    private val referenceJson = Json { ignoreUnknownKeys = true }
    private val idSerializer = ListSerializer(String.serializer())

    /** 插图生成时使用的服务标签；旧数据没有配方时返回空串。 */
    fun backendOf(item: IllustrationEntity): String =
        ImageRecipeCodec.decode(item.recipeJson)?.backend.orEmpty()

    /** 当前书里出现过的生成服务，按名称排序，供筛选菜单使用。 */
    fun backends(items: List<IllustrationEntity>): List<String> =
        items.map(::backendOf).filter(String::isNotBlank).distinct().sorted()

    fun filterAndSort(
        items: List<IllustrationEntity>,
        query: String,
        filter: WorkbenchFilter,
        sort: WorkbenchSort,
        chapter: Int?,
        backend: String? = null
    ): List<IllustrationEntity> {
        val needle = query.trim()
        return items.asSequence()
            .filter { item -> chapter == null || item.chapterIndex == chapter }
            .filter { item -> backend == null || backendOf(item) == backend }
            .filter { item ->
                when (filter) {
                    WorkbenchFilter.ALL -> true
                    WorkbenchFilter.FAVORITE -> item.favorite
                    WorkbenchFilter.UNFAVORITE -> !item.favorite
                }
            }
            .filter { item ->
                needle.isBlank() ||
                    item.prompt.contains(needle, ignoreCase = true) ||
                    item.sourceText.contains(needle, ignoreCase = true) ||
                    item.castKeys.contains(needle, ignoreCase = true) ||
                    backendOf(item).contains(needle, ignoreCase = true)
            }
            .sortedWith(
                when (sort) {
                    WorkbenchSort.NEWEST -> compareByDescending<IllustrationEntity> { it.createdAt }
                        .thenByDescending { it.id }
                    WorkbenchSort.OLDEST -> compareBy<IllustrationEntity> { it.createdAt }
                        .thenBy { it.id }
                    WorkbenchSort.CHAPTER -> compareBy<IllustrationEntity> { it.chapterIndex ?: Int.MAX_VALUE }
                        .thenBy { it.charOffset ?: 0 }
                        .thenByDescending { it.createdAt }
                }
            )
            .toList()
    }

    fun counts(items: List<IllustrationEntity>): Map<WorkbenchFilter, Int> = mapOf(
        WorkbenchFilter.ALL to items.size,
        WorkbenchFilter.FAVORITE to items.count { it.favorite },
        WorkbenchFilter.UNFAVORITE to items.count { !it.favorite }
    )

    fun selectAllVisible(items: List<IllustrationEntity>): Set<Long> =
        items.mapNotNullTo(hashSetOf()) { it.id.takeIf { id -> id != 0L } }

    /**
     * 灯箱里的「同位置历史」：同一章、同一字符锚点的多次重绘。
     *
     * 老数据可能没有章节或字符位置，这类记录只代表自己，不能因为都是 null 就被聚成一组，
     * 否则不同场景的作品会互相串台。返回列表按时间从旧到新，方便左右切换时「越往后越新」。
     */
    fun historyAt(gallery: List<IllustrationEntity>, item: IllustrationEntity): List<IllustrationEntity> {
        val chapter = item.chapterIndex
        val offset = item.charOffset
        val group = if (chapter == null || offset == null) {
            gallery.filter { other -> other.id == item.id }.ifEmpty { listOf(item) }
        } else {
            gallery.filter { other -> other.chapterIndex == chapter && other.charOffset == offset }
                .ifEmpty { listOf(item) }
        }
        return group.sortedWith(
            compareBy<IllustrationEntity> { it.createdAt }.thenBy { it.id }
        )
    }

    /** 当前作品在同位置历史中的序号；找不到时回落到 0，界面据此显示「第 n / m 张」。 */
    fun historyIndex(history: List<IllustrationEntity>, item: IllustrationEntity): Int =
        history.indexOfFirst { it.id == item.id }.takeIf { it >= 0 } ?: 0

    /** 同位置历史的左右切换；到头后回到另一端，避免用户点空。 */
    fun historyStep(history: List<IllustrationEntity>, item: IllustrationEntity, step: Int): IllustrationEntity? {
        if (history.size < 2) return null
        val current = historyIndex(history, item)
        return history[Math.floorMod(current + step, history.size)]
    }

    /**
     * 清理候选必须同时满足两个条件：不清理收藏作品，也不清理仍被正文/CG/历史引用的图片。
     * 引用保护先于收藏判断，避免「清理全部」把正在正文里展示的插图一起带走；
     * 真正的删除仍交给 IllustrationRepository，确保文件清理规则只有一处。
     */
    fun cleanupTargets(
        items: List<IllustrationEntity>,
        unfavoritedOnly: Boolean,
        referencedIds: Set<Long> = emptySet()
    ): List<IllustrationEntity> = items
        .filterNot { it.id in referencedIds }
        .let { safe -> if (unfavoritedOnly) safe.filterNot { it.favorite } else safe }

    /** 作品页只显示人类可读的占用，不把字节数直接丢给用户。 */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0)
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        return when {
            safe < 1024 -> "$safe B"
            safe < mb -> String.format(Locale.US, "%.1f KB", safe / kb)
            safe < gb -> String.format(Locale.US, "%.1f MB", safe / mb)
            else -> String.format(Locale.US, "%.2f GB", safe / gb)
        }
    }

    /**
     * 批量导出只包含元数据，不复制图片本体，避免一次导出把几十张原图重复写盘。
     * 路径、提示词、原文定位和配方都保留，方便用户自行归档或迁移。
     */
    fun metadataJson(items: List<IllustrationEntity>): String = buildJsonArray {
        items.forEach { item ->
            add(buildJsonObject {
                put("id", item.id)
                put("bookId", item.bookId)
                if (item.chapterIndex == null) put("chapterIndex", JsonNull) else put("chapterIndex", item.chapterIndex)
                if (item.charOffset == null) put("charOffset", JsonNull) else put("charOffset", item.charOffset)
                put("sourceText", item.sourceText)
                put("prompt", item.prompt)
                put("imagePath", item.imagePath)
                if (item.mediaType == null) put("mediaType", JsonNull) else put("mediaType", item.mediaType)
                put("castKeys", item.castKeys)
                put("textAnchorJson", item.textAnchorJson)
                put("recipeJson", item.recipeJson)
                put("favorite", item.favorite)
                put("createdAt", item.createdAt)
            })
        }
    }.toString()

    fun materials(
        items: List<StudioMaterialEntity>,
        query: String,
        category: String
    ): List<StudioMaterialEntity> {
        val needle = query.trim()
        return items.asSequence()
            .filter { category == "ALL" || it.category == category }
            .filter { material ->
                needle.isBlank() ||
                    material.name.contains(needle, ignoreCase = true) ||
                    material.positive.contains(needle, ignoreCase = true) ||
                    material.negative.contains(needle, ignoreCase = true) ||
                    material.tags.contains(needle, ignoreCase = true) ||
                    material.notes.contains(needle, ignoreCase = true)
            }
            .sortedWith(compareByDescending<StudioMaterialEntity> { it.favorite }
                .thenByDescending { it.updatedAt })
            .toList()
    }

    fun materialReferenceIds(raw: String): List<String> = runCatching {
        referenceJson.decodeFromString(idSerializer, raw)
    }.getOrDefault(emptyList()).filter(String::isNotBlank).distinct()

    /** 图库存储按真实媒体类型分组，避免把 WebP 显示成 PNG。 */
    fun storageByFormat(items: List<IllustrationEntity>): List<Pair<String, Int>> =
        items.groupingBy { item ->
            when (item.mediaType?.lowercase(Locale.ROOT)) {
                "image/png" -> "PNG"
                "image/jpeg", "image/jpg" -> "JPG"
                "image/webp" -> "WebP"
                else -> item.imagePath.substringAfterLast('.', "").uppercase(Locale.ROOT)
                    .ifBlank { "OTHER" }
            }
        }.eachCount().toList().sortedByDescending { it.second }

    /**
     * 统计只读现有数据，因此「今日」「近 7 日」都以作品保存时间为准。
     * 队列记录的 createdAt 是规划时间，不能当完成时间，这里只用于「最近任务」排序。
     */
    fun insights(
        gallery: List<IllustrationEntity>,
        queue: List<IllustrationQueueEntity>,
        now: Long,
        spanDays: Int = 7
    ): GenerationInsights {
        val zone = ZoneId.systemDefault()
        val span = spanDays.coerceIn(1, 31)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = today.minusDays((span - 1).toLong())

        val worksByDay = HashMap<LocalDate, Int>()
        gallery.forEach { item ->
            if (item.createdAt <= 0) return@forEach
            val date = Instant.ofEpochMilli(item.createdAt).atZone(zone).toLocalDate()
            worksByDay[date] = (worksByDay[date] ?: 0) + 1
        }
        val days = (0 until span).map { offset ->
            val date = start.plusDays(offset.toLong())
            InsightDay(date, worksByDay[date] ?: 0)
        }

        val done = queue.count { it.status == "done" }
        val failed = queue.count { it.status == "failed" }
        val finished = done + failed
        return GenerationInsights(
            totalWorks = gallery.size,
            favoriteWorks = gallery.count { it.favorite },
            todayWorks = worksByDay[today] ?: 0,
            weekWorks = days.sumOf { it.works },
            queueTotal = queue.size,
            queueDone = done,
            queueFailed = failed,
            // 未结束的任务（等待中、生成中）都算待处理，避免三项加起来对不上总数。
            queuePending = queue.size - done - failed,
            successRate = if (finished == 0) null else done.toFloat() / finished,
            days = days,
            recent = queue.sortedWith(
                compareByDescending<IllustrationQueueEntity> { it.createdAt }.thenByDescending { it.id }
            ).take(12)
        )
    }
}
