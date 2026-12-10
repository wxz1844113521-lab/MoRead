package com.mozhi.reader.core.novel

/** Stable identity and slot belong to the character, never to an expression image. */
data class NovelVnActor(
    val name: String,
    val spritePath: String,
    val face: String = "",
    val slot: Int = 0,
    val active: Boolean = false,
    val lastSpokeBeat: Int = 0
)

/** Rebuilt from chapter text on every load, so jumping back restores the same cast snapshot. */
internal fun attachVnActors(beats: List<NovelVnBeat>): List<NovelVnBeat> {
    val cast = linkedMapOf<String, NovelVnActor>()
    var place = ""
    var narration = 0
    return beats.map { beat ->
        if (beat.place != place) { cast.clear(); narration = 0; place = beat.place }
        val speaker = beat.speaker
        if (speaker != null) {
            narration = 0
            if (beat.isSpeakerActive && beat.spritePath != null) {
                var slot = cast[speaker]?.slot
                if (slot == null) {
                    if (cast.size == 3) cast.minBy { it.value.lastSpokeBeat }.let { cast.remove(it.key) }
                    slot = (0..2).first { candidate -> cast.values.none { it.slot == candidate } }
                }
                cast[speaker] = NovelVnActor(speaker, beat.spritePath, beat.face, slot,
                    active = true, lastSpokeBeat = beat.index)
            }
        } else {
            narration++
            if (narration > 3) cast.clear()
        }
        beat.copy(actors = cast.values.sortedBy { it.slot }.map { it.copy(active = it.name == speaker) })
    }
}

/** Always keep the speaking actor on a narrow screen. */
fun visibleVnActors(actors: List<NovelVnActor>, maximum: Int): List<NovelVnActor> =
    actors.sortedWith(compareByDescending<NovelVnActor> { it.active }.thenByDescending { it.lastSpokeBeat })
        .take(maximum.coerceIn(1, 3)).sortedBy { it.slot }
