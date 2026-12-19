package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.NovelAiPromptGuard
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.SlotCenter

/**
 * ST multi-image director output contract: unlike the single-tag
 * [com.mozhi.reader.ai.director.DirectorPromptBuilder.cleanOutput] path this keeps NovelAI
 * `1.3::tag block::` weights, per-character slots and the model-level `<uc>` negatives verbatim.
 * Validation is strict and never truncates or rewrites the prompt.
 */
object StPresetFrozenPrompt {

    fun freeze(input: GenerationSessionInput, shot: PlannedShot, capabilities: ImageCapabilities): FrozenPrompt {
        val snapshot = input.stDirector ?: error("这不是 ST 多图导演会话。")
        val allowNonTag = snapshot.presetId == "builtin-multi-shot"
        require(capabilities.tags || allowNonTag) { "ST 多图导演仅支持 NovelAI tags 方案。" }
        val preset = input.director
        val image = stImageForShot(input, shot)
        val scene = image.sceneComposition.trim()
        var characters = image.characters.sortedBy { it.index }.map { it.prompt.trim() }
        var positive = DirectorPromptBuilder.composePositive(preset, scene)
        if (!capabilities.perCharacterPrompt && characters.isNotEmpty()) {
            positive = NovelAiPromptGuard.mergeCharacterPrompts(positive, characters).trim()
            characters = emptyList()
        }
        val ucParts = image.characters.sortedBy { it.index }.map { sanitizeUc(it.uc, capabilities) }
            .filter(String::isNotBlank)
        val presetNegative = preset.negativePrompt.trim().ifBlank { DirectorPresets.DEFAULT_NEGATIVE }
        val negative = ImagePromptQuality.mergeUniqueTags(
            presetNegative, ucParts.joinToString(", "), ImagePromptQuality.defaultNegativeFor(capabilities.modelFamily)
        )
        // Length overruns alone keep an editable draft (instead of throwing away the paid planning result);
        // XML residue, broken weights, non-English tags and blanks still fail fast above.
        validateStFields(positive, negative, characters, capabilities, enforceBudget = false)
        val overBudget = stPromptBudgetError(positive, negative, characters, capabilities) != null
        val centers = if (characters.isEmpty()) emptyList()
        else parseCenters(image.characters.sortedBy { it.index }.map { it.centers })
        val sizeMatch = Regex("""(\d{2,5})\s*[xX×]\s*(\d{2,5})""").find(image.size.trim())
        val shotSize = sizeMatch?.let { "${it.groupValues[1]}x${it.groupValues[2]}" }
        val recipe = input.recipe.copy(
            cast = emptyList(),
            style = input.recipe.style.copy(tags = "", natural = "", negative = negative),
            size = shotSize ?: input.recipe.size,
            promptOverride = positive,
            frozenCharacterPrompts = characters,
            characterCenters = centers,
            exactRequest = true,
            savedAudit = null
        )
        val sources = buildList {
            fun add(id: String, kind: PromptSourceKind, label: String, field: PromptSourceField, text: String) {
                val tags = text.split(',', '\n').map(String::trim).filter(String::isNotBlank).take(48)
                if (tags.isNotEmpty()) add(FrozenPromptSource(id, kind, label, field, tags))
            }
            add("st:scene", PromptSourceKind.DIRECTOR_PRESET, "ST 导演：${snapshot.presetName}·场景", PromptSourceField.POSITIVE, positive)
            snapshot.loreHits.forEach { hit ->
                if (hit.constant) {
                    add("lore:${hit.id}", PromptSourceKind.LORE_CONSTANT, hit.title.ifBlank { hit.id },
                        PromptSourceField.POSITIVE, hit.contentPreview)
                } else {
                    add("lore:${hit.id}", PromptSourceKind.LORE_TRIGGERED,
                        hit.title.ifBlank { hit.id } +
                            if (hit.matchedKeys.isNotEmpty()) "（命中：${hit.matchedKeys.joinToString("/")}）" else "",
                        PromptSourceField.POSITIVE, hit.contentPreview)
                }
            }
            characters.forEachIndexed { i, text -> add("st:character:$i", PromptSourceKind.CHARACTER_SNAPSHOT,
                "ST 角色槽位 ${i + 1}", PromptSourceField.CHARACTER, text) }
            add("st:negative", PromptSourceKind.NEGATIVE_PRESET, "ST 负面/UC", PromptSourceField.NEGATIVE, negative)
        }
        return FrozenPrompt(
            recipe = recipe,
            positive = positive,
            negative = negative,
            character = characters,
            loreFingerprint = input.lore.fingerprint,
            configFingerprint = input.configFingerprint,
            bodyHash = input.bodyHash,
            fingerprint = fingerprint(sessionFingerprint(input) + recipe.encode()),
            approvedInputFingerprint = sessionFingerprint(input),
            baseRecipe = recipe,
            promptSources = sources,
            draft = overBudget,
            directorPresetId = "st:" + snapshot.presetId,
            directorPresetName = snapshot.presetName.ifBlank { preset.name },
            targetModelType = preset.targetModelType,
            loreHits = snapshot.loreHits,
            qualityPrefix = preset.qualityPrefix
        )
    }

    /** Review-time validation for the ST path (also re-run after manual prompt edits). */
    fun validate(
        positive: String,
        negative: String,
        characters: List<String>,
        capabilities: ImageCapabilities,
        allowNonTag: Boolean = false
    ) {
        require(capabilities.tags || allowNonTag) { "ST 多图导演仅支持 NovelAI tags 方案。" }
        validateStFields(positive, negative, characters, capabilities)
    }

    fun validateStFields(positive: String, negative: String, characters: List<String>, caps: ImageCapabilities,
        enforceBudget: Boolean = true) {
        com.mozhi.reader.ai.illustrationv2.AsyncStatusReplyGuard.requireNotStatusReply(positive, "场景提示词")
        require(positive.isNotBlank()) { "ST 导演场景提示词不能为空。" }
        require(characters.all { it.isNotBlank() }) { "ST 角色槽位提示词不能为空。" }
        require(characters.size <= caps.maxCharacters && (characters.isEmpty() || caps.perCharacterPrompt)) {
            "当前 NovelAI 模型不支持 ${characters.size} 个角色槽位，请减少人数或切换支持多角色提示词（V4.5）的模型。"
        }
        stPromptChecks(positive, negative, characters, caps).forEach { (label, text, limit) ->
            require(text.none { it == '<' || it == '>' }) { "${label}包含 XML 标签字符，疑似多图输出残留；已停止审核。" }
            require(balancedWeights(text)) {
                "${label}的 NovelAI 权重语法（1.3::…::）不完整，请修正后重新审核。"
            }
            if (!caps.multilingual) {
                ImageClientSupport.requireEnglishTags(text, label)
                require(text.all { it == '\n' || it == '\r' || it == '\t' || it in ' '..'~' }) {
                    "${label}包含英文 tags 之外的控制或非 ASCII 字符，请整理后重新审核。"
                }
            }
            require(!enforceBudget || limit == null || text.length <= limit) {
                stBudgetMessage(label, text.length, limit ?: 0)
            }
        }
    }

    /** Returns the first length-budget overrun for ST prompt fields, or null when all fields fit. */
    fun stPromptBudgetError(positive: String, negative: String, characters: List<String>,
        caps: ImageCapabilities): String? = stPromptChecks(positive, negative, characters, caps)
        .firstNotNullOfOrNull { (label, text, limit) ->
            if (limit != null && text.length > limit) stBudgetMessage(label, text.length, limit) else null
        }

    private fun stPromptChecks(positive: String, negative: String, characters: List<String>,
        caps: ImageCapabilities): List<Triple<String, String, Int?>> = buildList {
        add(Triple("场景提示词", positive, caps.maxPromptChars))
        add(Triple("负面提示词", negative, caps.maxNegativePromptChars))
        characters.forEachIndexed { index, text ->
            add(Triple("角色槽位 ${index + 1}", text, caps.maxCharacterPromptChars))
        }
    }

    private fun stBudgetMessage(label: String, current: Int, limit: Int): String =
        "${label}超出模型预算（当前 $current / 上限 $limit 字符），不会静默截断，请点击编辑缩短后重新审核。"

    /** True when every `weight::…::` group is closed and non-overlapping. */
    internal fun balancedWeights(text: String): Boolean {
        var depth = 0
        var index = 0
        while (index < text.length - 1) {
            if (text[index] == ':' && text[index + 1] == ':') {
                depth = if (depth == 0) 1 else 0
                index += 2
            } else {
                index += 1
            }
        }
        return depth == 0
    }

    private fun stripCharacterPrefix(uc: String): String =
        uc.trim().replace(Regex("^第\\s*\\d+\\s*个?角色\\s*[:：]\\s*"), "").trim()

    /** 非多语言模型下静默过滤模型抄进 `<uc>` 的中文占位词（如“路人屏蔽”），避免整张图失败。 */
    private fun sanitizeUc(uc: String, caps: ImageCapabilities): String {
        val stripped = stripCharacterPrefix(uc)
        if (caps.multilingual || stripped.isEmpty()) return stripped
        return stripped.split(',', '，', '\n')
            .map(String::trim)
            .filter { segment ->
                segment.isNotEmpty() && segment.none {
                    Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN
                }
            }
            .joinToString(", ")
    }

    private val CENTER = Regex("""(-?\d+(?:\.\d+)?)\s*[,，]\s*(-?\d+(?:\.\d+)?)""")

    /** Parses `x,y` or `x,y;x,y` center strings; any unparseable slot yields no explicit centers. */
    internal fun parseCenters(raw: List<String>): List<List<SlotCenter>> {
        if (raw.isEmpty() || raw.any { it.isBlank() }) return emptyList()
        val parsed = mutableListOf<List<SlotCenter>>()
        for (text in raw) {
            val centers = CENTER.findAll(text).map { match ->
                SlotCenter(match.groupValues[1].toFloat(), match.groupValues[2].toFloat())
            }.toList()
            if (centers.isEmpty() || centers.any { it.x !in 0f..1f || it.y !in 0f..1f }) return emptyList()
            parsed += centers
        }
        return parsed
    }
}