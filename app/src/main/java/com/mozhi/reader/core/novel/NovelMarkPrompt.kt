package com.mozhi.reader.core.novel

/** 送给整理模型的音色：id 与一行说明。 */
data class NovelVoiceOffer(val ref: String, val label: String)

/** 已经认识的人物（名册 + 本书已整理出的）：名字、别称、占用的音色。 */
data class NovelKnownCast(val name: String, val aliases: String = "", val voiceRef: String = "")

/**
 * 章节整理请求的构造，移植自 CicaTavern server/novel-vn.mjs 的 MARK_SYSTEM 与
 * markRequest（AGPL-3.0）：系统提示词原样保留，用户消息按 <cast>/<places>/<voices>/<text>
 * 组装，段号 [n] 与回答里的段号同轨。
 */
object NovelMarkPrompt {
    const val MAX_TOKENS = 6000
    const val MAX_KNOWN = 120
    const val MAX_PLACES = 60
    const val MAX_VOICES = 60

    val SYSTEM: String = """你在把一部小说做成视觉小说：画面上有背景、说话人的立绘和名字，文字照原文一句一句显示。原文一个字都不改，你只回答演出需要知道的几件事。

<text> 是其中一章（或一章的一部分），每段前面有段号 [n]。<cast> 是前面已经认识的人物，<places> 是前面出现过的地点，<voices> 是可以选的配音音色。

回答一个 JSON 对象，对象外不写别的：
{
  "lines": [[段号, "说话人/表情", …], …],
  "places": [[段号, "地点", "时间"], …],
  "cast": [{"name": "…", "aliases": "…", "kind": "girl", "looks": "…", "outfit": "…", "about": "…", "voice": "…", "pick": "…"}],
  "outfits": [{"name": "…", "outfit": "…", "summary": "…"}],
  "cg": [段号, "这一幕画什么"]
}

lines：每个有引号对白的段写一项，段里有几处引号，就按先后写几个「说话人/表情」。
- 说话人用 <cast> 里的名字，或者这次 cast 里新写的名字。没名字的人用称呼当名字（店小二、老者、少年）。第一人称的「我」说话时写「我」在书里的名字，不知道就写「我」。
- 表情从这几个里选：平静、微笑、开心、害羞、生气、难过、惊讶、思考。看原文写的神态和语气，看不出就写平静。
- 引号里不是有人在说话（书名、引用的诗句、强调的词、心里想的）写 "-"。
- 没有引号对白的段不写。

places：故事在哪一段到了一个新地点就写一项，这一部分开头所在的地方也写（段号写 1 或它第一次出现的段）。地点用短名（「青石镇·老茶馆」「沈府后院」）；<places> 里有的地方照抄那个名字，同一个地方前后只用一个名字；时间照原文（清晨、傍晚、深夜、三日后的午后），看不出就写 ""。只是回忆或者转述别处的事，不算换地点。

cast：这一部分里第一次说话或者露面、<cast> 里还没有的人物，一人一项。路过一下、以后不会再出现的人不写。
- name：最常用的名字；aliases：别的叫法，用逗号隔开，没有写 ""。只写专指这个人的叫法，「公子」「姑娘」「师父」这类谁都能叫的不写。
- kind：girl、boy 或 other（动物、妖怪、看不出男女的）。
- looks：8 到 20 个英文 booru 标签，写不会变的长相：看上去的年龄、发色发型、瞳色、身材、明显的特征。原文没写的，按他的身份、年龄和性别给最普通的样子。
- outfit：5 到 15 个英文 booru 标签，平时穿什么。
- about：性格，一句中文。
- voice：声线，一句中文（男女、年龄感、音色、说话的样子），比如「少女，清亮，语速快，爱笑」。
- pick：从 <voices> 里挑一个最像的，写它的 id；没有 <voices> 或者都不合适就写 ""。同一章的几个人不要挑同一个；标着「已经给了某某」的是前面的人在用，先挑没人用的，都不合适才用它。

outfits：已经在 <cast> 里出现过的角色，如果这一部分明确换穿了一套与平时明显不同的新服装（例如更换校服、礼服、盔甲、睡衣；不是单纯弄乱、脱掉外套或淋湿），再写一项：{"name": "角色在 <cast> 里的名字", "outfit": "5 到 15 个英文 booru 新服装标签", "summary": "一句中文说明，如：换上黑色晚礼服"}；没有换装就写 [] 或省略。

cg：这一部分里最值得画成一整张图的一幕（打斗、重逢、离别、第一次见面这类），写它所在的段号和一句画面（谁、在哪、在做什么、什么样的光）。都平平淡淡的就写 []。"""

    /**
     * 一片的请求正文。[paragraphs] 是全章段落，[from]/[to] 是这片在其中的 [from, to)
     * （0 起）；段号沿用全章的 1 起编号。[cast] 是已认识的人物，[places] 是之前出现过的
     * 地点（含本章前面片里新出现的），[voices] 是可挑的音色。
     */
    fun userContent(
        bookName: String,
        chapterTitle: String,
        paragraphs: List<NovelChapterParagraph>,
        from: Int,
        to: Int,
        cast: List<NovelKnownCast>,
        places: List<String>,
        voices: List<NovelVoiceOffer>
    ): String {
        val known = cast.take(MAX_KNOWN)
            .joinToString("\n") { if (it.aliases.isNotBlank()) "${it.name}（${it.aliases}）" else it.name }
        // 每个音色已经给了谁（前面章节认识的人）：新人物优先挑没人用的。
        val holders = linkedMapOf<String, MutableList<String>>()
        for (entry in cast) {
            if (entry.voiceRef.isNotBlank()) holders.getOrPut(entry.voiceRef) { mutableListOf() } += entry.name
        }
        val offered = voices.take(MAX_VOICES).joinToString("\n") { voice ->
            val held = holders[voice.ref]
            "${voice.ref}：${voice.label}" + if (held != null) "（已经给了${held.joinToString("、")}）" else ""
        }
        val body = paragraphs.subList(from, to).mapIndexed { index, paragraph ->
            "[${from + index + 1}] ${paragraph.text}"
        }.joinToString("\n")
        val name = NovelMarks.clip("$bookName · $chapterTitle", 80).replace("\"", "'")
        return listOfNotNull(
            if (known.isNotEmpty()) "<cast>\n$known\n</cast>" else "<cast>（还没有）</cast>",
            if (places.isNotEmpty()) "<places>\n${places.takeLast(MAX_PLACES).joinToString("\n")}\n</places>" else null,
            if (offered.isNotEmpty()) "<voices>\n$offered\n</voices>" else null,
            "<text title=\"$name\">\n$body\n</text>",
            "照上面说的格式回答这一部分。"
        ).joinToString("\n\n")
    }
}
