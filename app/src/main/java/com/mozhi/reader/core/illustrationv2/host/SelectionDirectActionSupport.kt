package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.ThinkingBlockStripper
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.director.MultiCharacterInteractionSupport
import com.mozhi.reader.ai.director.MultiCharacterProfile
import com.mozhi.reader.ai.director.PromptTriggerEngine
import com.mozhi.reader.ai.illustrationv2.AsyncStatusReplyGuard
import com.mozhi.reader.ai.illustrationv2.CharacterSlotGuard
import com.mozhi.reader.ai.illustrationv2.DirectorPlan
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt

/** One parsed `<char>` slot returned by a structured single-shot action director. */
internal data class ParsedSelectionCharacter(
    val prompt: String,
    val center: String = "",
    val negative: String = ""
)

/** Structured `<scene>` + `<char>` reply for NovelAI 4.5 native multi-character selection direct generation. */
internal data class ParsedSelectionReply(
    val scene: String,
    val characters: List<ParsedSelectionCharacter>
)

internal object SelectionDirectActionSupport {
    const val DEFAULT_CONTEXT_WINDOW_CHARS = 600
    const val DEFAULT_CONTEXT_MAX_PARAGRAPHS = 5
    private const val MAX_SLOTS = 6

    private val SCENE_BLOCK_REGEX = Regex(
        """<(?:scene|base)\b[^>]*>(.*?)</(?:scene|base)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val CHAR_BLOCK_REGEX = Regex(
        """<(?:char|character)\b([^>]*)>(.*?)</(?:char|character)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val CENTER_ATTR_REGEX = Regex(
        """center\s*=\s*["']?([01](?:\.\d+)?\s*,\s*[01](?:\.\d+)?)["']?""",
        RegexOption.IGNORE_CASE
    )
    private val NEGATIVE_ATTR_REGEX = Regex(
        """(?:uc|neg|negative)\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val NO_XML_HINT_REGEX = Regex(
        """\bno\s+xml\b|\bonly\s+one\s+comma-separated\b""",
        RegexOption.IGNORE_CASE
    )

    /** Returns true when the selected director preset welcomes `<scene>/<char>` structured slots. */
    fun supportsStructuredSlots(
        director: DirectorPreset,
        capabilities: ImageCapabilities,
        isMultiPanel: Boolean
    ): Boolean {
        if (isMultiPanel || !capabilities.perCharacterPrompt || !capabilities.tags) return false
        if (director.id == DirectorPresets.ACTION_MULTICHAR_ID) return true
        val sys = director.systemPrompt
        if (sys.contains("<char", ignoreCase = true) || sys.contains("<character", ignoreCase = true)) return true
        return !NO_XML_HINT_REGEX.containsMatchIn(sys)
    }

    /** Baseline kinetic action, anatomy, pose and silhouette guidance applied to selection direct planning. */
    fun buildActionMorphGuidance(useTags: Boolean, structuredSlots: Boolean): String = buildString {
        if (useTags) {
            append(
                "人物动作与形态强化：刻画动作正在发生的动态瞬间（重心倾角、扭身/迈步/腾跃/弯腰/倚靠弧度、衣袂裙摆与发丝飘动方向）；" +
                    "具体写出每只手与双腿的姿态和接触落点（托抱、紧握、轻抚、扶撑等），禁止用泛泛词敷衍或无依据正面站桩；" +
                    "写清体态比例、身高差、表情微动作与视线落点，并配以有叙事张力的电影感机位。"
            )
            if (structuredSlots) {
                append(
                    "\n多角色结构化输出：请用 <scene>公共场景/总人数/机位/动态光影</scene> 与每个人物独立的 " +
                        "<char center=\"x,y\">性别, 体态, 外貌, 服装, 具体身体朝向与动作, 双手双腿落点, 微表情, source#/target#互动标签</char> 输出。"
                )
            }
        } else {
            append(
                "人物动作与形态强化：生动刻画动作进行时的身体重心、肢体角度、双手与双腿的具体接触落点、体态曲线、衣料褶皱动势、微表情与视线交互，" +
                    "采用富有叙事张力的镜头角度，避免静态正面站姿。"
            )
        }
    }

    /** Parses `<scene>` + `<char>` blocks; returns null when the reply is a plain single-string prompt. */
    fun parseStructuredReply(raw: String): ParsedSelectionReply? {
        val stripped = ThinkingBlockStripper.strip(raw)
            .removePrefix("```xml")
            .removePrefix("```markdown")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val charMatches = CHAR_BLOCK_REGEX.findAll(stripped).toList()
        if (charMatches.isEmpty()) return null
        val characters = charMatches.take(MAX_SLOTS).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val body = match.groupValues[2].trim()
            if (body.isBlank()) return@mapNotNull null
            val center = CENTER_ATTR_REGEX.find(attrs)?.groupValues?.get(1)?.replace(" ", "").orEmpty()
            val neg = NEGATIVE_ATTR_REGEX.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
            ParsedSelectionCharacter(prompt = body, center = center, negative = neg)
        }
        if (characters.isEmpty()) return null
        val sceneMatch = SCENE_BLOCK_REGEX.find(stripped)
        val scene = sceneMatch?.groupValues?.get(1)?.trim().orEmpty().ifBlank {
            stripped.substring(0, charMatches.first().range.first).trim()
        }
        if (scene.isBlank()) return null
        return ParsedSelectionReply(scene = scene, characters = characters)
    }

    /** Freezes a structured `<scene>/<char>` reply into a NovelAI 4.5 native multi-character [FrozenPrompt]. */
    fun freezeStructuredReply(
        input: GenerationSessionInput,
        parsed: ParsedSelectionReply,
        hits: LoreHits,
        selectionText: String,
        capabilities: ImageCapabilities
    ): FrozenPrompt {
        val preset = input.director
        val tagPreset = preset.copy(targetModelType = DirectorModelType.TAG)
        val cleanScene = DirectorPromptBuilder.cleanOutput(tagPreset, parsed.scene)
        AsyncStatusReplyGuard.requireNotStatusReply(cleanScene, "画面描述")
        val cleanChars = parsed.characters.map { ch ->
            DirectorPromptBuilder.cleanOutput(tagPreset, ch.prompt)
        }
        val rawCenters = parsed.characters.map { it.center }
        val rawCharNegs = parsed.characters.map { it.negative }
        val profiles = input.characterSnapshot.map { snap ->
            MultiCharacterProfile(
                key = snap.key,
                name = snap.name,
                outfitHint = snap.wardrobe
            )
        }
        val guarded = CharacterSlotGuard.guard(
            positive = cleanScene,
            characterPrompts = cleanChars,
            characterCenters = rawCenters,
            characterKeys = List(cleanChars.size) { "" },
            useTags = capabilities.tags
        )
        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = guarded.positive,
            characters = guarded.characterPrompts,
            centers = guarded.characterCenters,
            characterNegatives = rawCharNegs.take(guarded.characterPrompts.size),
            profiles = profiles,
            interactionHint = selectionText,
            perCharacterPrompt = capabilities.perCharacterPrompt,
            useTags = capabilities.tags,
            multilingual = capabilities.multilingual,
            isNsfw = input.recipe.nsfw
        )
        var positive = DirectorPromptBuilder.composePositive(preset, refined.positive)
        var negative = DirectorPromptBuilder.composeNegative(preset, capabilities)
        if (input.recipe.nsfw || NsfwPromptSanitizer.containsNsfwSignal(positive)) {
            negative = NsfwPromptSanitizer.sanitizeNegativePrompt(negative)
        }
        if (preset.ambientTriggersEnabled || preset.promptTriggerRules.isNotEmpty()) {
            val triggered = PromptTriggerEngine.apply(
                positive = positive,
                negative = negative,
                rules = preset.promptTriggerRules,
                includeDefaultRules = preset.ambientTriggersEnabled && capabilities.tags
            )
            positive = triggered.positive
            negative = triggered.negative
        }
        val shouldSanitizeAsciiTags = !capabilities.multilingual && capabilities.tags
        if (shouldSanitizeAsciiTags) {
            positive = ImageClientSupport.sanitizeEnglishTags(positive)
            negative = ImageClientSupport.sanitizeEnglishTags(negative)
        }
        val finalChars = if (capabilities.perCharacterPrompt) {
            refined.characters.map { slot ->
                if (shouldSanitizeAsciiTags) ImageClientSupport.sanitizeEnglishTags(slot) else slot.trim()
            }
        } else emptyList()
        val sanitizedCharNegs = if (capabilities.perCharacterPrompt && finalChars.isNotEmpty()) {
            List(finalChars.size) { idx ->
                val rawNeg = refined.characterNegatives.getOrNull(idx).orEmpty()
                if (rawNeg.isBlank()) ""
                else if (shouldSanitizeAsciiTags) ImageClientSupport.sanitizeEnglishTags(rawNeg)
                else rawNeg.trim()
            }
        } else emptyList()
        val finalCharNegs = if (sanitizedCharNegs.any { it.isNotBlank() }) sanitizedCharNegs else emptyList()
        val finalCenters = if (finalChars.isEmpty()) emptyList()
        else StPresetFrozenPrompt.parseCenters(refined.centers).ifEmpty {
            if (finalChars.size > 1) ImagePromptQuality.defaultCentersFor(finalChars.size).map { listOf(it) }
            else emptyList()
        }
        val isDraft = positive.isBlank() ||
            (!capabilities.multilingual && (positive.containsHan() || negative.containsHan())) ||
            (capabilities.maxPromptChars != null && positive.length > capabilities.maxPromptChars) ||
            (capabilities.maxNegativePromptChars != null && negative.length > capabilities.maxNegativePromptChars)

        val exact = input.recipe.copy(
            cast = emptyList(),
            style = input.recipe.style.copy(tags = "", natural = "", fixedPositive = "", negative = negative),
            promptOverride = positive,
            frozenCharacterPrompts = finalChars,
            characterCenters = finalCenters,
            characterNegativePrompts = finalCharNegs,
            exactRequest = true,
            savedAudit = null
        )
        val loreHits = (hits.constant + hits.triggered).map {
            FrozenLoreHit(it.id, it.title, it.constant, it.matchedKeys, it.content.take(200))
        }
        val sources = buildStructuredSources(input, preset, hits, positive, negative, finalChars)
        return FrozenPrompt(
            recipe = exact,
            positive = positive,
            negative = negative,
            character = finalChars,
            characterNegativePrompts = finalCharNegs,
            loreFingerprint = input.lore.fingerprint,
            configFingerprint = input.configFingerprint,
            bodyHash = input.bodyHash,
            fingerprint = fingerprint(sessionFingerprint(input) + exact.encode()),
            approvedInputFingerprint = sessionFingerprint(input),
            baseRecipe = exact,
            promptSources = sources,
            draft = isDraft,
            directorPresetId = preset.id,
            directorPresetName = preset.name,
            targetModelType = preset.targetModelType,
            loreHits = loreHits,
            qualityPrefix = preset.qualityPrefix
        )
    }

    private fun buildStructuredSources(
        input: GenerationSessionInput,
        preset: DirectorPresetSnapshot,
        hits: LoreHits,
        positive: String,
        negative: String,
        characters: List<String>
    ): List<FrozenPromptSource> = buildList {
        fun add(id: String, kind: PromptSourceKind, label: String, field: PromptSourceField, text: String) {
            val tags = text.split(',', '\n').map(String::trim).filter(String::isNotBlank).take(48)
            if (tags.isNotEmpty()) add(FrozenPromptSource(id, kind, label, field, tags))
        }
        add("preset:quality", PromptSourceKind.QUALITY_PREFIX, "导演预设画质前缀", PromptSourceField.POSITIVE, preset.qualityPrefix)
        add("director:${preset.id}", PromptSourceKind.DIRECTOR_PRESET, "导演预设：${preset.name}", PromptSourceField.POSITIVE, positive)
        characters.forEachIndexed { idx, slot ->
            add("director:char:$idx", PromptSourceKind.DIRECTOR_PRESET, "角色分栏 #${idx + 1}", PromptSourceField.CHARACTER, slot)
        }
        hits.constant.forEach {
            add("lore:${it.id}", PromptSourceKind.LORE_CONSTANT, it.title.ifBlank { it.id }, PromptSourceField.POSITIVE, it.content)
        }
        hits.triggered.forEach {
            add(
                "lore:${it.id}",
                PromptSourceKind.LORE_TRIGGERED,
                it.title.ifBlank { it.id } + if (it.matchedKeys.isNotEmpty()) "（命中：${it.matchedKeys.joinToString("/")}）" else "",
                PromptSourceField.POSITIVE,
                it.content
            )
        }
        input.characterSnapshot.forEach { snapshot ->
            add(
                "snapshot:character:${snapshot.key}",
                PromptSourceKind.CHARACTER_SNAPSHOT,
                "${snapshot.name}·已锁定设定",
                PromptSourceField.POSITIVE,
                listOf(snapshot.appearance, snapshot.wardrobe).filter(String::isNotBlank).joinToString(", ")
            )
        }
        add("preset:negative", PromptSourceKind.NEGATIVE_PRESET, "导演预设负面词", PromptSourceField.NEGATIVE, negative)
    }

    /** Convenience check so Pixiv provider never gets XML slot instructions. */
    fun shouldSkipForPixiv(isPixiv: Boolean, preset: DirectorPresetSnapshot): Boolean =
        isPixiv || PixivSearchPromptSupport.isPixivDirector(preset)
}
