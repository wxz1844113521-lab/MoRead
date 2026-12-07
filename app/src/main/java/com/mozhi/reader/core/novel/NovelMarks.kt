package com.mozhi.reader.core.novel

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** 整理模型认得的八种表情；其它回答一律按空（平静）处理。与 Cica 的 FACES 一致。 */
val NOVEL_FACES = listOf("平静", "微笑", "开心", "害羞", "生气", "难过", "惊讶", "思考")

/** 一处引号对白的说话人与表情；引号里不是人说话（书名、引用、心声）时整条为 null。 */
data class NovelQuoteMark(val who: String, val face: String)

/** 一个有对白段的标记：段号（1 起）与按引号先后排列的说话人（可含 null）。 */
data class NovelLineMark(val paragraphNo: Int, val quotes: List<NovelQuoteMark?>)

/** 故事移动到的地点：段号、短名、时间（看不出为空串）。 */
data class NovelPlaceMark(val paragraphNo: Int, val place: String, val time: String)

/** 这一部分新出现的人物：长相与服装是英文 booru 标签，pick 是模型挑的音色 id。 */
data class NovelCastMark(
    val name: String,
    val aliases: String,
    val kind: String,
    val looks: String,
    val outfit: String,
    val about: String,
    val voice: String,
    val pick: String
)

/** 这一幕最值得画成一整张图：段号与一句画面。 */
data class NovelCgMark(val paragraphNo: Int, val description: String)

/** 已认识的角色换了一套明显不同的新服装时记录的候选变更；是否重画交由用户确认。 */
data class NovelOutfitChange(
    val name: String,
    val outfit: String,
    val summary: String = ""
)

/** 一章（或一片）的整理结果。 */
data class NovelMarkResult(
    val lines: Map<Int, List<NovelQuoteMark?>>,
    val places: List<NovelPlaceMark>,
    val cast: List<NovelCastMark>,
    val cg: NovelCgMark?,
    val outfits: List<NovelOutfitChange> = emptyList()
)

/**
 * 整理回答的解析与校验，移植自 CicaTavern server/novel-vn.mjs 的 readMarks / joinMarks /
 * placesBefore（AGPL-3.0）。段号越界丢弃；单条坏数据不连累其余。
 */
object NovelMarks {
    private val KINDS = setOf("girl", "boy", "other")
    private val UNSAFE = Regex("[【】|｜\n]")
    private val WHITESPACE = Regex("\\s+")

    /** 折叠空白并截断；与 Cica 的 clip 一致。 */
    fun clip(value: String?, max: Int): String =
        (value ?: "").replace(WHITESPACE, " ").trim().take(max)

    /** 名字与地点用的安全截断：再去掉会破坏叠加层标记的字符。 */
    private fun markSafe(value: String?, max: Int): String = clip(value, max).replace(UNSAFE, "")

    /**
     * 模型的回答解析成标记：形状不对返回 null。段号须在 (from, to] 内（片内段号 1 起，
     * from 是上一片的末段号，第一片 from=0）。[voiceRefs] 是 offered 音色的 id 集合，
     * 不在其中的 pick 置空。
     */
    fun read(text: String?, from: Int, to: Int, voiceRefs: Set<String> = emptySet()): NovelMarkResult? {
        val answer = NovelMarksJson.parse(text) as? JsonObject ?: return null

        val lines = linkedMapOf<Int, List<NovelQuoteMark?>>()
        for (row in (answer["lines"] as? JsonArray).orEmpty()) {
            val array = row as? JsonArray ?: continue
            val n = inside(array.firstOrNull(), from, to) ?: continue
            lines[n] = array.drop(1).take(12).map { said ->
                val parts = (said.textOrNull() ?: "").split('/', '／')
                val name = markSafe(parts.firstOrNull(), 24)
                if (name.isEmpty() || name == "-") {
                    null
                } else {
                    val face = clip(parts.getOrNull(1), 4)
                    NovelQuoteMark(name, NOVEL_FACES.firstOrNull { it == face } ?: "")
                }
            }
        }

        val places = mutableListOf<NovelPlaceMark>()
        for (row in (answer["places"] as? JsonArray).orEmpty()) {
            val array = row as? JsonArray ?: continue
            val n = inside(array.getOrNull(0), from, to) ?: continue
            val place = markSafe(array.getOrNull(1).textOrNull(), 30)
            if (place.isNotEmpty() && places.none { it.paragraphNo == n }) {
                places += NovelPlaceMark(n, place, markSafe(array.getOrNull(2).textOrNull(), 20))
            }
        }
        places.sortBy { it.paragraphNo }

        val cast = mutableListOf<NovelCastMark>()
        for (raw in (answer["cast"] as? JsonArray).orEmpty()) {
            val entry = raw as? JsonObject ?: continue
            val name = markSafe(entry["name"].textOrNull(), 24)
            if (name.isEmpty() || name == "-" || cast.any { it.name == name }) continue
            val pick = clip(entry["pick"].textOrNull(), 250)
            cast += NovelCastMark(
                name = name,
                aliases = clip(entry["aliases"].textOrNull(), 120).replace(Regex("[【】|｜]"), ""),
                kind = entry["kind"].textOrNull()?.takeIf { it in KINDS } ?: "other",
                looks = clip(entry["looks"].textOrNull(), 600),
                outfit = clip(entry["outfit"].textOrNull(), 400),
                about = clip(entry["about"].textOrNull(), 120),
                voice = clip(entry["voice"].textOrNull(), 80),
                pick = if (pick in voiceRefs) pick else ""
            )
        }

        val cgArray = answer["cg"] as? JsonArray
        val cgAt = inside(cgArray?.getOrNull(0), from, to)
        val cgWhat = cgArray?.getOrNull(1).textOrNull()?.let { clip(it, 200) } ?: ""
        val cg = if (cgAt != null && cgWhat.isNotEmpty()) NovelCgMark(cgAt, cgWhat) else null

        val outfits = mutableListOf<NovelOutfitChange>()
        for (raw in (answer["outfits"] as? JsonArray).orEmpty()) {
            val entry = raw as? JsonObject ?: continue
            val name = markSafe(entry["name"].textOrNull(), 24)
            val outfit = clip(entry["outfit"].textOrNull(), 400)
            if (name.isEmpty() || name == "-" || outfit.isEmpty()) continue
            val summary = clip(entry["summary"].textOrNull(), 80)
            if (outfits.none { it.name == name && it.outfit.equals(outfit, ignoreCase = true) }) {
                outfits += NovelOutfitChange(name = name, outfit = outfit, summary = summary)
            }
        }

        return NovelMarkResult(lines, places, cast, cg, outfits)
    }

    /** 几片的标记合成一章：同名角色保留第一次出现的，CG 取第一个有效的。 */
    fun join(pieces: List<NovelMarkResult>): NovelMarkResult {
        val lines = linkedMapOf<Int, List<NovelQuoteMark?>>()
        val places = mutableListOf<NovelPlaceMark>()
        val cast = mutableListOf<NovelCastMark>()
        val outfits = mutableListOf<NovelOutfitChange>()
        var cg: NovelCgMark? = null
        for (piece in pieces) {
            lines.putAll(piece.lines)
            places += piece.places
            for (entry in piece.cast) if (cast.none { it.name == entry.name }) cast += entry
            for (change in piece.outfits) {
                if (outfits.none { it.name == change.name && it.outfit.equals(change.outfit, ignoreCase = true) }) {
                    outfits += change
                }
            }
            if (cg == null) cg = piece.cg
        }
        return NovelMarkResult(lines, places, cast, cg, outfits)
    }

    /** 第 n 章之前各章去过的地点（最近的在后，各一次）：同一个地方前后只用一个名字。 */
    fun placesBefore(marksByChapter: Map<Int, NovelMarkResult>, n: Int): List<String> {
        val seen = mutableListOf<String>()
        for (i in 0 until n) {
            for (where in marksByChapter[i]?.places.orEmpty()) {
                seen.remove(where.place)
                seen += where.place
            }
        }
        return seen
    }

    private fun inside(element: JsonElement?, from: Int, to: Int): Int? {
        val value = when (element) {
            is JsonPrimitive -> element.doubleOrNull ?: element.contentOrNull?.toDoubleOrNull()
            else -> null
        } ?: return null
        val n = kotlin.math.round(value)
        return if (n.isFinite() && n > from && n <= to) n.toInt() else null
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()

    /** 字符串值；不是字符串（或不是原始值）返回 null。 */
    private fun JsonElement?.textOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
}
