package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull

/** Candidate cast member supplied to the built-in planner (appearance + fixed outfit). */
data class BuiltinCastMember(
    val key: String = "",
    val name: String,
    val appearance: String = "",
    val outfit: String = "",
    val aliases: List<String> = emptyList()
)

data class BuiltinPlanRequest(
    val text: String,
    val imageLimit: Int,
    val chapterTitle: String = "",
    val characters: List<BuiltinCastMember> = emptyList(),
    val previousChapterSummary: String = "",
    val instruction: String = "",
    /** Constant + matched visual lorebook settings rendered as prompt context. */
    val visualLore: String = "",
    /** True for Danbooru-tag models (e.g. NovelAI); false for natural-language models (GPT-Image/Gemini/Flux). */
    val useTags: Boolean = true,
    /** True when the chapter is routed in uncensored NSFW mode. */
    val isNsfw: Boolean = false,
    /** Framing/camera summaries already used in earlier floors so later floors vary composition. */
    val previousCompositions: List<String> = emptyList(),
    /** True when targeting Pixiv companion tag search instead of AI image generation. */
    val pixivSearchMode: Boolean = false
)

data class BuiltinCharacterPosition(
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val depth: String = ""
)

data class BuiltinComposition(
    val shot: String = "",
    val camera: String = "",
    val layout: String = "",
    val lighting: String = ""
)

data class BuiltinCharacterPlan(
    val name: String = "",
    val registered: Boolean = false,
    val gender: String = "",
    val appearance: String = "",
    val pose: String = "",
    val action: String = "",
    val expression: String = "",
    val gaze: String = "",
    val outfit: String = "",
    val position: BuiltinCharacterPosition = BuiltinCharacterPosition(),
    val tags: List<String> = emptyList()
)

data class BuiltinPlannedShot(
    val source: String = "",
    val title: String = "",
    val moment: String = "",
    val rating: String = "sfw",
    val size: String = "",
    val scene: String = "",
    val composition: BuiltinComposition = BuiltinComposition(),
    val interaction: String = "",
    val characters: List<BuiltinCharacterPlan> = emptyList()
)

/**
 * Default single-call multi-shot storyboard planner for users without a SillyTavern preset.
 * It builds one compact JSON planning prompt and parses the reply leniently, skipping only broken shots.
 */
object BuiltinMultiShotPlanner {
    const val MAX_IMAGES = 16

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val CODE_FENCE = Regex("```[A-Za-z0-9_+-]*")
    private val IMAGES_KEY = Regex("\"images\"\\s*:")

    fun buildMessages(request: BuiltinPlanRequest): List<ChatMessage> {
        require(request.text.isNotBlank()) { "待规划正文不能为空" }
        val limit = request.imageLimit.coerceIn(1, MAX_IMAGES)
        val system = if (request.pixivSearchMode) {
            PixivSearchPromptSupport.buildMultiShotSystemPrompt(limit, request.isNsfw)
        } else {
            buildSystemPrompt(limit, request.useTags, request.isNsfw)
        }
        val user = buildUserPrompt(request, limit)
        return listOf(
            ChatMessage(ChatRole.SYSTEM, system),
            ChatMessage(ChatRole.USER, user)
        )
    }

    private fun buildSystemPrompt(limit: Int, useTags: Boolean, isNsfw: Boolean): String = buildString {
        appendLine("You are the storyboard planner of a novel illustration engine.")
        appendLine("Read the chapter excerpt and plan at most $limit illustrations, then return ONE JSON object only.")
        appendLine("Required schema:")
        if (useTags) {
            appendLine(
                """{"images":[{"source":"verbatim quote from the excerpt","title":"short title","moment":"the depicted moment","rating":"sfw|nsfw","size":"832x1216|1216x832|1024x1024","scene":"English Danbooru tags for setting and mood","composition":{"shot":"framing","camera":"camera angle","layout":"layout","lighting":"lighting"},"interaction":"source#/target#/mutual# interaction or empty","characters":[{"name":"name","registered":true,"gender":"girl|boy|other","appearance":"English appearance tags","pose":"pose tags","action":"action tags or 3-6 word phrase","expression":"expression tags","gaze":"gaze tags","outfit":"outfit tags","position":{"x":0.5,"y":0.5,"depth":"foreground|midground|background"},"tags":["extra English tags"]}]}]}"""
            )
            appendLine("Rules:")
            appendLine("- Plan at most $limit images at distinct, visually rich story moments in reading order; fewer images are allowed for a short excerpt.")
            appendLine("- \"source\" must be a short verbatim phrase or sentence copied from the excerpt so the shot can be anchored; never paraphrase it.")
            appendLine("- \"scene\", \"composition\", \"interaction\" and every character visual field must use concise lowercase English Danbooru-style tags; never use Chinese in visual fields. For specific story actions, handheld props, and spatial relations, concise 3-6 word English visual phrases (e.g., leaning against rain-streaked window) and NovelAI V4/V4.5 source# / target# / mutual# interaction tags are allowed alongside core tags.")
            appendLine("- Choose \"size\" by scene composition: \"832x1216\" portrait, \"1216x832\" landscape, or \"1024x1024\" square.")
            appendLine("- Prioritize dramatic plot peaks, physical actions, gaze interactions, and atmosphere shifts over static talking heads.")
            appendLine("- Vary framing and camera angles across shots (e.g., close-up, upper body, cowboy shot, wide shot, from below, from above, over-the-shoulder, side view, from behind, dutch angle); avoid default front-facing standing poses or \"looking at viewer\" unless the text explicitly describes confronting the viewer.")
            if (isNsfw) {
                appendLine("- Uncensored NSFW chapter mode: faithfully depict intimate, sensual, undressing, or explicit moments described in the excerpt without softening, censoring, or re-adding everyday clothes; set rating=\"nsfw\" for intimate/explicit shots and leave \"outfit\" empty or describe actual undressed/lingerie state.")
            } else {
                appendLine("- Use \"nsfw\" only for explicit adult scenes; otherwise use \"sfw\".")
            }
            appendLine("- For a character from the candidate cast list, set registered=true and keep the exact candidate name; if candidate appearance/outfit is non-English, translate it accurately into concise lowercase English Danbooru tags in \"appearance\"/\"outfit\" unless overridden by the excerpt's current state.")
        } else {
            appendLine(
                """{"images":[{"source":"verbatim quote from the excerpt","title":"short title","moment":"the depicted moment","rating":"sfw|nsfw","size":"","scene":"fluent English natural-language description of setting, atmosphere, and composition","composition":{"shot":"natural framing cue","camera":"camera perspective","layout":"spatial composition","lighting":"lighting mood"},"interaction":"natural description of how subjects interact or empty","characters":[{"name":"name","registered":true,"gender":"girl|boy|other","appearance":"fluent English description of hair, eyes, physique, and features","pose":"pose phrase","action":"action phrase","expression":"expression phrase","gaze":"gaze direction","outfit":"clothing description","position":{"x":0.5,"y":0.5,"depth":"foreground|midground|background"},"tags":["concise visual details"]}]}]}"""
            )
            appendLine("Rules:")
            appendLine("- Plan at most $limit images at distinct, visually rich story moments in reading order; fewer images are allowed for a short excerpt.")
            appendLine("- \"source\" must be a short verbatim phrase or sentence copied from the excerpt so the shot can be anchored; never paraphrase it.")
            appendLine("- Write \"scene\", \"composition\", \"interaction\" and character fields as fluent natural English phrases/descriptions for a natural-language image model; avoid fragmented Danbooru tag soup, ratings like sfw/1girl, or arbitrary pixel dimensions.")
            appendLine("- Leave \"size\" empty unless the composition strictly requires portrait/landscape ratio.")
            appendLine("- Prioritize dramatic plot peaks, dynamic gestures, gaze interplay, and environmental shifts; vary shot scale and camera perspective across shots (close-up, over-the-shoulder, low angle, high angle, side profile, wide establishing shot) and avoid repetitive front-facing standing portraits unless the text calls for one.")
            if (isNsfw) {
                appendLine("- Uncensored NSFW chapter mode: faithfully depict intimate or explicit moments from the excerpt without softening or restoring everyday clothing; set rating=\"nsfw\" for intimate shots.")
            }
            appendLine("- For a character from the candidate cast list, set registered=true and keep the exact candidate name; express any non-English candidate appearance/outfit in natural English unless overridden by the excerpt's current state.")
        }
        appendLine("- Visual distillation & literal metaphor guard: depict only visible facts (subjects, actions, expressions, clothing, key props, spatial placement, lighting, environment). Drop inner thoughts, dialogue content, and narration explanations; never render figurative metaphors or idioms literally (e.g., anger \"burning inside\" is not fire; \"falling into an ice cave\" is not an ice cavern).")
        appendLine("- Explicit props and physical traces: handheld items, weapons/objects, scars or bloodstains, rain/snow wetness, and clear light-source directions stated in the excerpt must be included in \"scene\" or the matching character's \"action\"/\"tags\"; never omit them.")
        appendLine("- State override: keep constant traits (hair color, eye color, facial features, physique) consistent with the candidate cast list, but temporary clothing, disheveled/wet clothes, injuries, or accessory changes described in the current excerpt must override the candidate's default \"outfit\" (use the default \"outfit\" only when the excerpt does not specify clothing).")
        appendLine("- Multi-character ordering: in interactive shots, order \"characters\" with the actor/initiator first and the recipient or target being looked at/acted upon after, preventing reversed action direction.")
        appendLine("- For any other person set registered=false and describe their appearance directly. For scenery without people use an empty characters array.")
        appendLine("- Keep character appearances, outfits, props and world details consistent with the supplied visual settings; never contradict them.")
        appendLine("- Use at most 3 characters per image. Return no markdown fences and no text outside the JSON object.")
    }

    private fun buildUserPrompt(request: BuiltinPlanRequest, limit: Int): String = buildString {
        if (request.visualLore.isNotBlank()) {
            appendLine("【视觉设定（常驻与本章命中，画面必须保持）】")
            appendLine(request.visualLore.trim())
            appendLine()
        }
        if (request.previousChapterSummary.isNotBlank()) {
            appendLine("【上一章镜头摘要】")
            appendLine(request.previousChapterSummary.trim())
            appendLine()
        }
        if (request.previousCompositions.isNotEmpty()) {
            appendLine("【前序已用构图（请主动错开景别与机位，避免重复正面站姿）】")
            appendLine(request.previousCompositions.takeLast(6).joinToString(" | "))
            appendLine()
        }
        if (request.characters.isNotEmpty()) {
            appendLine("【候选角色名单】")
            request.characters.forEach { member ->
                val detail = buildList {
                    if (member.aliases.isNotEmpty()) add("aliases=${member.aliases.joinToString("/")}")
                    if (member.appearance.isNotBlank()) add("appearance=${member.appearance.trim()}")
                    if (member.outfit.isNotBlank()) add("outfit=${member.outfit.trim()}")
                }.joinToString("; ")
                appendLine("- ${member.name}" + if (detail.isNotEmpty()) ": $detail" else "")
            }
            appendLine()
        }
        if (request.chapterTitle.isNotBlank()) {
            appendLine("【章节标题】${request.chapterTitle.trim()}")
        }
        appendLine("【期望张数】$limit")
        if (request.instruction.isNotBlank()) {
            appendLine("【补充要求】${request.instruction.trim()}")
        }
        appendLine("【本章正文】")
        append(request.text.trim())
    }

    /** Leniently parses a complete reply into valid shots, skipping any broken individual shot. */
    fun parse(raw: String, maxImages: Int = MAX_IMAGES): List<BuiltinPlannedShot> {
        if (raw.isBlank() || maxImages <= 0) return emptyList()
        val cleaned = cleanReply(raw)
        val blocks = extractShotBlocks(cleaned)
        return blocks.asSequence()
            .mapNotNull { parseShot(it) }
            .take(maxImages)
            .toList()
    }

    /** Parses one JSON shot object block; returns null when the block is malformed. */
    fun parseShot(rawBlock: String): BuiltinPlannedShot? {
        val cleaned = cleanReply(rawBlock).trim().trim(',').trim()
        if (cleaned.isEmpty() || !cleaned.startsWith("{")) return null
        val element = runCatching {
            json.parseToJsonElement(removeTrailingCommas(cleaned))
        }.getOrNull() as? JsonObject ?: return null
        val shot = shotFromJson(element) ?: return null
        val meaningful = shot.source.isNotBlank() || shot.title.isNotBlank() || shot.moment.isNotBlank() ||
            shot.scene.isNotBlank() || shot.interaction.isNotBlank() || shot.characters.isNotEmpty() ||
            shot.composition != BuiltinComposition()
        return shot.takeIf { meaningful }
    }

    internal fun cleanReply(raw: String): String {
        val text = com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(raw)
        return CODE_FENCE.replace(text, "").trim()
    }

    private fun shotFromJson(obj: JsonObject): BuiltinPlannedShot? {
        val compositionObject = obj["composition"] as? JsonObject
        val composition = BuiltinComposition(
            shot = compositionObject.string("shot"),
            camera = compositionObject.string("camera"),
            layout = compositionObject.string("layout"),
            lighting = compositionObject.string("lighting")
        )
        val charactersArray = obj["characters"] as? JsonArray
        val characters = charactersArray?.mapNotNull { element ->
            (element as? JsonObject)?.let(::characterFromJson)
        }.orEmpty()
        return BuiltinPlannedShot(
            source = obj.string("source"),
            title = obj.string("title"),
            moment = obj.string("moment"),
            rating = obj.string("rating").ifBlank { "sfw" },
            size = obj.string("size"),
            scene = obj.string("scene"),
            composition = composition,
            interaction = obj.string("interaction"),
            characters = characters
        )
    }

    private fun characterFromJson(obj: JsonObject): BuiltinCharacterPlan {
        val positionObject = obj["position"] as? JsonObject
        val position = BuiltinCharacterPosition(
            x = positionObject.float("x", 0.5f),
            y = positionObject.float("y", 0.5f),
            depth = positionObject.string("depth")
        )
        val tags = when (val raw = obj["tags"]) {
            is JsonArray -> raw.mapNotNull { (it as? JsonPrimitive)?.contentOrNullSafe()?.trim() }
                .filter(String::isNotEmpty)
            is JsonPrimitive -> raw.contentOrNullSafe().orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)
            else -> emptyList()
        }
        return BuiltinCharacterPlan(
            name = obj.string("name"),
            registered = obj.boolean("registered", false),
            gender = obj.string("gender"),
            appearance = obj.string("appearance"),
            pose = obj.string("pose"),
            action = obj.string("action"),
            expression = obj.string("expression"),
            gaze = obj.string("gaze"),
            outfit = obj.string("outfit"),
            position = position,
            tags = tags
        )
    }

    private fun extractShotBlocks(cleaned: String): List<String> {
        val keyMatch = IMAGES_KEY.find(cleaned)
        val arrayStart = if (keyMatch != null) {
            var index = keyMatch.range.last + 1
            while (index < cleaned.length && cleaned[index] != '[') {
                if (!cleaned[index].isWhitespace()) return emptyList()
                index++
            }
            if (index >= cleaned.length) -1 else index
        } else {
            val first = cleaned.indexOfFirst { !it.isWhitespace() }
            if (first >= 0 && cleaned[first] == '[') first else -1
        }
        if (arrayStart < 0) return emptyList()
        val blocks = ArrayList<String>()
        var cursor = arrayStart + 1
        while (cursor < cleaned.length) {
            val c = cleaned[cursor]
            when {
                c.isWhitespace() || c == ',' -> cursor++
                c == ']' -> return blocks
                c == '{' -> {
                    val end = findMatchingBrace(cleaned, cursor)
                    if (end < 0) return blocks
                    blocks += cleaned.substring(cursor, end + 1)
                    cursor = end + 1
                }
                else -> cursor++
            }
        }
        return blocks
    }

    private fun findMatchingBrace(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        var index = start
        while (index < text.length) {
            val c = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return index
                    }
                }
            }
            index++
        }
        return -1
    }

    internal fun removeTrailingCommas(text: String): String {
        val out = StringBuilder(text.length)
        var inString = false
        var escaped = false
        var index = 0
        while (index < text.length) {
            val c = text[index]
            if (inString) {
                out.append(c)
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                if (c == '"') {
                    inString = true
                    out.append(c)
                } else if (c == ',') {
                    var look = index + 1
                    while (look < text.length && text[look].isWhitespace()) look++
                    if (look < text.length && (text[look] == '}' || text[look] == ']')) {
                        // drop trailing comma
                    } else {
                        out.append(c)
                    }
                } else {
                    out.append(c)
                }
            }
            index++
        }
        return out.toString()
    }

    private fun JsonObject?.string(key: String): String =
        (this?.get(key) as? JsonPrimitive)?.contentOrNullSafe()?.trim().orEmpty()

    private fun JsonObject?.float(key: String, fallback: Float): Float {
        val primitive = this?.get(key) as? JsonPrimitive ?: return fallback
        if (primitive is JsonNull) return fallback
        return primitive.floatOrNull ?: primitive.contentOrNullSafe().orEmpty().trim().toFloatOrNull() ?: fallback
    }

    private fun JsonObject?.boolean(key: String, fallback: Boolean): Boolean {
        val primitive = this?.get(key) as? JsonPrimitive ?: return fallback
        if (primitive is JsonNull) return fallback
        return primitive.booleanOrNull ?: primitive.contentOrNullSafe().orEmpty().trim().toBooleanStrictOrNull() ?: fallback
    }

    private fun JsonPrimitive.contentOrNullSafe(): String? = if (this is JsonNull) null else content
}