package com.mozhi.reader.ai.novel

import com.mozhi.reader.core.novel.*

/** An edit changes labels/content only; source paragraph/quote coordinates remain immutable. */
internal fun validChapterResultEdit(original: NovelMarkResult?, changed: NovelMarkResult): Boolean {
    if (original == null || original.cast.size != changed.cast.size || original.outfits != changed.outfits) return false
    if (original.cast.zip(changed.cast).any { (old, edit) ->
        old.copy(aliases = edit.aliases, looks = edit.looks, outfit = edit.outfit, about = edit.about) != edit ||
            edit.aliases.length > 120 || edit.looks.length > 600 || edit.outfit.length > 400 || edit.about.length > 120
    }) return false
    if (original.lines.keys != changed.lines.keys || original.places.map { it.paragraphNo } != changed.places.map { it.paragraphNo } ||
        original.cg?.paragraphNo != changed.cg?.paragraphNo) return false
    if (original.lines.any { (n, quotes) -> quotes.size != changed.lines[n]?.size }) return false
    fun safe(s: String, max: Int) = s.length <= max && s.none { it == '\n' || it == '\r' || it in "【】|｜" }
    return changed.lines.values.flatten().all { it == null || (it.who.isNotBlank() && safe(it.who, 24) && it.face in NOVEL_FACES + "") } &&
        changed.places.all { it.place.isNotBlank() && safe(it.place, 30) && safe(it.time, 20) } &&
        (changed.cg == null || (changed.cg.description.isNotBlank() && changed.cg.description.length <= 1000))
}
