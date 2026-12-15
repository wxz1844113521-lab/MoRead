package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.worldbook.EffectiveWorldbookSnapshot
import kotlinx.serialization.Serializable

@Serializable
data class HostCharacterSelection(val characterKey: String, val appearanceId: String, val outfitId: String? = null)

data class HostCharacter(val key: String, val name: String, val appearances: List<LookSpec>, val appearanceLocked: Boolean)
data class HostOutfit(val id: String, val name: String, val detail: String)
data class HostScheme(val id: String, val name: String, val model: String, val dimensions: String,
    val steps: Int, val sampler: String, val scale: Float)
data class HostChapterContext(val chapterTitle: String, val body: String, val readableEnd: Int,
    val characters: List<HostCharacter>, val outfits: List<HostOutfit>, val schemes: List<HostScheme>,
    val rules: EffectiveWorldbookSnapshot?, val mountedWorldbookTitle: String, val notices: List<String>)
