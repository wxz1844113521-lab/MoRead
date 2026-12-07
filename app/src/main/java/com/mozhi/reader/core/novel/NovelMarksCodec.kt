package com.mozhi.reader.core.novel

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 存库用的可序列化标记；与运行时的 [NovelMarkResult] 互转。 */
@Serializable
internal data class StoredQuote(val who: String, val face: String)

@Serializable
internal data class StoredLine(val n: Int, val quotes: List<StoredQuote?>)

@Serializable
internal data class StoredPlace(val n: Int, val place: String, val time: String)

@Serializable
internal data class StoredCast(
    val name: String,
    val aliases: String = "",
    val kind: String = "other",
    val looks: String = "",
    val outfit: String = "",
    val about: String = "",
    val voice: String = "",
    val pick: String = ""
)

@Serializable
internal data class StoredCg(val n: Int, val what: String)

@Serializable
internal data class StoredOutfitChange(val name: String, val outfit: String, val summary: String = "")

@Serializable
internal data class StoredMarks(
    val lines: List<StoredLine> = emptyList(),
    val places: List<StoredPlace> = emptyList(),
    val cast: List<StoredCast> = emptyList(),
    val cg: StoredCg? = null,
    val outfits: List<StoredOutfitChange> = emptyList()
)

/** [NovelMarkResult] 与 [StoredMarks] 的互转；存进 chapter_stage_marks.marksJson。 */
object NovelMarksCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun encode(marks: NovelMarkResult): String {
        val stored = StoredMarks(
            lines = marks.lines.entries.sortedBy { it.key }.map { (n, quotes) ->
                StoredLine(n, quotes.map { it?.let { q -> StoredQuote(q.who, q.face) } })
            },
            places = marks.places.map { StoredPlace(it.paragraphNo, it.place, it.time) },
            cast = marks.cast.map {
                StoredCast(it.name, it.aliases, it.kind, it.looks, it.outfit, it.about, it.voice, it.pick)
            },
            cg = marks.cg?.let { StoredCg(it.paragraphNo, it.description) },
            outfits = marks.outfits.map { StoredOutfitChange(it.name, it.outfit, it.summary) }
        )
        return json.encodeToString(StoredMarks.serializer(), stored)
    }

    fun decode(raw: String): NovelMarkResult? = runCatching {
        val stored = json.decodeFromString(StoredMarks.serializer(), raw)
        NovelMarkResult(
            lines = stored.lines.associate { line ->
                line.n to line.quotes.map { it?.let { q -> NovelQuoteMark(q.who, q.face) } }
            },
            places = stored.places.map { NovelPlaceMark(it.n, it.place, it.time) },
            cast = stored.cast.map {
                NovelCastMark(it.name, it.aliases, it.kind, it.looks, it.outfit, it.about, it.voice, it.pick)
            },
            cg = stored.cg?.let { NovelCgMark(it.n, it.what) },
            outfits = stored.outfits.map { NovelOutfitChange(it.name, it.outfit, it.summary) }
        )
    }.getOrNull()
}
