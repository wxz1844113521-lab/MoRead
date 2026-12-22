package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.NovelAiPromptGuard
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.director.PromptTriggerEngine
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
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.ReferenceKind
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
        val scene = normalizeStPromptText(image.sceneComposition, capabilities.multilingual)
        val sortedCharacters = image.characters.sortedBy { it.index }
        var characters = sortedCharacters
            .map { normalizeStPromptText(it.prompt, capabilities.multilingual) }
        var positive = DirectorPromptBuilder.composePositive(preset, scene)
        if (!capabilities.perCharacterPrompt && characters.isNotEmpty()) {
            // Relay/non-slot models merge character captions into the base prompt; weight-aware dedupe
            // removes repeated quality/general tags without breaking `weight::...::` blocks.
            positive = ImagePromptQuality.mergeUniqueTags(
                NovelAiPromptGuard.mergeCharacterPrompts(positive, characters).trim()
            )
            characters = emptyList()
        }
        val isNsfwShot = input.recipe.nsfw || NsfwPromptSanitizer.containsNsfwSignal(
            listOf(positive, image.sceneComposition, characters.joinToString(", ")).joinToString(", ")
        )
        val rawUcSlots = sortedCharacters.map { uc ->
            val sanitized = sanitizeUc(uc.uc, capabilities)
            if (isNsfwShot) NsfwPromptSanitizer.sanitizeNegativePrompt(sanitized) else sanitized
        }
        val perCharacterNegatives = if (capabilities.perCharacterPrompt && characters.isNotEmpty() &&
            rawUcSlots.any { it.isNotBlank() }
        ) {
            rawUcSlots
        } else {
            emptyList()
        }
        val globalUcExtra = if (capabilities.perCharacterPrompt && characters.isNotEmpty()) ""
        else rawUcSlots.filter(String::isNotBlank).joinToString(", ")
        val presetNegative = preset.negativePrompt.trim().ifBlank { DirectorPresets.DEFAULT_NEGATIVE }
        var negative = ImagePromptQuality.mergeUniqueTags(
            presetNegative, globalUcExtra, ImagePromptQuality.defaultNegativeFor(capabilities.modelFamily)
        )
        if (isNsfwShot) {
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
        // Blank prompts, XML residue, status replies and unsupported slot counts still fail fast.
        // Occasional Chinese/non-ASCII tags, unbalanced weights and over-budget fields keep the paid
        // chapter plan as an editable draft; review-time validate() enforces every rule again.
        requireStStructure(positive, negative, characters, capabilities)
        val needsEdit = stDraftDefects(positive, negative, characters + perCharacterNegatives.filter(String::isNotBlank), capabilities).isNotEmpty()
        val centers = if (characters.isEmpty()) emptyList()
        else parseCenters(sortedCharacters.map { it.centers })
        val sizeMatch = Regex("""(\d{2,5})\s*[xX×]\s*(\d{2,5})""").find(image.size.trim())
        val shotSize = sizeMatch?.let { "${it.groupValues[1]}x${it.groupValues[2]}" }
        val shotCharKeys = image.characterKeys.toSet()
        val filteredReferences = when {
            image.characters.isEmpty() -> input.recipe.references.filter { it.kind != ReferenceKind.CHARACTER }
            image.characterKeysResolved -> input.recipe.references.filter { ref ->
                ref.kind == ReferenceKind.STYLE || (ref.kind == ReferenceKind.CHARACTER && ref.characterKey in shotCharKeys)
            }
            else -> input.recipe.references
        }
        val filteredRefVersions = input.recipe.referenceVersions.filterKeys { id ->
            filteredReferences.any { it.assetId == id }
        }
        val recipe = input.recipe.copy(
            cast = emptyList(),
            style = input.recipe.style.copy(tags = "", natural = "", negative = negative),
            size = shotSize ?: input.recipe.size,
            promptOverride = positive,
            frozenCharacterPrompts = characters,
            characterCenters = centers,
            characterNegativePrompts = perCharacterNegatives,
            references = filteredReferences,
            referenceVersions = filteredRefVersions,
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
            draft = needsEdit,
            directorPresetId = "st:" + snapshot.presetId,
            directorPresetName = snapshot.presetName.ifBlank { preset.name },
            targetModelType = preset.targetModelType,
            loreHits = snapshot.loreHits,
            qualityPrefix = preset.qualityPrefix,
            characterNegativePrompts = perCharacterNegatives
        )
    }

    /** Structural checks that must always fail fast: blank fields, XML residue, status replies, slot overflow. */
    private fun requireStStructure(positive: String, negative: String, characters: List<String>,
        caps: ImageCapabilities) {
        com.mozhi.reader.ai.illustrationv2.AsyncStatusReplyGuard.requireNotStatusReply(positive, "场景提示词")
        require(positive.isNotBlank()) { "ST 导演场景提示词不能为空。" }
        require(characters.all { it.isNotBlank() }) { "ST 角色槽位提示词不能为空。" }
        require(characters.size <= caps.maxCharacters && (characters.isEmpty() || caps.perCharacterPrompt)) {
            "当前 NovelAI 模型不支持 ${characters.size} 个角色槽位，请减少人数或切换支持多角色提示词（V4.5）的模型。"
        }
        stPromptChecks(positive, negative, characters, caps).forEach { (label, text, _) ->
            require(text.none { it == '<' || it == '>' }) { "${label}包含 XML 标签字符，疑似多图输出残留；已停止审核。" }
        }
    }

    /** Draft-worthy defects (Chinese/non-ASCII tags, unbalanced weights, budget overrun) collected for freeze(). */
    private fun stDraftDefects(positive: String, negative: String, characters: List<String>,
        caps: ImageCapabilities): List<String> = buildList {
        stPromptChecks(positive, negative, characters, caps).forEach { (label, text, limit) ->
            if (!balancedWeights(text)) add("${label}的 NovelAI 权重语法（1.3::…::）不完整")
            if (!caps.multilingual) {
                if (text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) {
                    add("当前生图模型要求英文${label}；文本中仍有中文")
                } else if (text.any { it != '\n' && it != '\r' && it != '\t' && it !in ' '..'~' }) {
                    add("${label}包含英文 tags 之外的控制或非 ASCII 字符")
                }
            }
            if (limit != null && text.length > limit) add(stBudgetMessage(label, text.length, limit))
        }
    }

    /**
     * Safe punctuation normalization before validation: full-width commas become `, `, smart quotes become
     * ASCII quotes, full-width colons become ASCII colons (restoring weights like `1.2：：tag：：`),
     * zero-width characters are removed and comma separators are re-spaced/collapsed.
     * Multilingual models keep full-width commas verbatim so Chinese prose is never mangled.
     */
    internal fun normalizeStPromptText(raw: String, multilingual: Boolean = false): String {
        val cleaned = raw
            .replace("\u200B", "").replace("\uFEFF", "")
            .replace('“', '"').replace('”', '"')
            .replace('‘', '\'').replace('’', '\'')
            .replace('：', ':')
        val withCommas = if (multilingual) cleaned else cleaned.replace('，', ',').replace('、', ',')
        return withCommas
            .replace(Regex("\\s*,\\s*"), ", ")
            .replace(Regex("(?:,\\s*){2,}"), ", ")
            .trim()
            .trim(',')
            .trim()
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

    /** Repaired prompt fields produced by deterministic local cleanup for auto-illustration mode. */
    data class RepairedStPrompt(
        val positive: String,
        val negative: String,
        val characters: List<String>,
        val characterNegatives: List<String>,
        val changed: Boolean
    )

    /**
     * Deterministic local repair for minor ST/builtin prompt defects before failing a shot in
     * automatic mode: strips leftover Han/non-ASCII segments (for non-multilingual models), repairs
     * stray/unbalanced `::` weight markers, and normalizes punctuation/commas.
     */
    fun repairDraftPrompt(
        positive: String,
        negative: String,
        characters: List<String>,
        characterNegatives: List<String>,
        caps: ImageCapabilities
    ): RepairedStPrompt {
        fun cleanField(raw: String): String {
            var text = normalizeStPromptText(raw, multilingual = caps.multilingual)
            text = repairUnbalancedWeights(text)
            if (!caps.multilingual) {
                text = text.split(',', '\n', '\r')
                    .map { it.trim() }
                    .filter { segment ->
                        segment.isNotEmpty() &&
                            segment.none { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
                    }
                    .map { segment ->
                        segment.filter { it == '\t' || it in ' '..'~' }.trim()
                    }
                    .filter { it.isNotEmpty() }
                    .joinToString(", ")
                text = repairUnbalancedWeights(text)
            }
            return text.replace(Regex("(?:,\\s*){2,}"), ", ").trim().trim(',').trim()
        }

        val repairedPos = cleanField(positive)
        val repairedNeg = cleanField(negative)
        val repairedChars = characters.map(::cleanField)
        val repairedCharNegs = characterNegatives.map(::cleanField)
        val changed = repairedPos != positive || repairedNeg != negative ||
            repairedChars != characters || repairedCharNegs != characterNegatives
        return RepairedStPrompt(repairedPos, repairedNeg, repairedChars, repairedCharNegs, changed)
    }

    /** Removes a trailing orphan `::` marker when a prompt has an odd number of `::` delimiters. */
    internal fun repairUnbalancedWeights(text: String): String {
        if (balancedWeights(text)) return text
        val lastIdx = text.lastIndexOf("::")
        return if (lastIdx >= 0) {
            val fixed = text.removeRange(lastIdx, lastIdx + 2)
                .replace(Regex("\\s{2,}"), " ")
                .replace(Regex("\\s*,\\s*"), ", ")
                .trim()
                .trim(',')
                .trim()
            if (balancedWeights(fixed)) fixed else fixed.replace("::", "").trim()
        } else text
    }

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
        if (caps.multilingual) return stripCharacterPrefix(uc)
        val stripped = normalizeStPromptText(stripCharacterPrefix(uc), multilingual = false)
        if (stripped.isEmpty()) return stripped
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
    private val GRID_CENTER = Regex("""(?<![0-9A-Za-z])([A-Ea-e])\s*([1-5])(?![0-9A-Za-z])""")
    private val GRID_COORDS = floatArrayOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)

    /** Parses `x,y`, `x,y;x,y`, or `A1`..`E5` 5x5 grid center strings; any unparseable slot yields empty. */
    internal fun parseCenters(raw: List<String>): List<List<SlotCenter>> {
        if (raw.isEmpty() || raw.any { it.isBlank() }) return emptyList()
        val parsed = mutableListOf<List<SlotCenter>>()
        for (text in raw) {
            val numeric = CENTER.findAll(text).map { match ->
                SlotCenter(match.groupValues[1].toFloat(), match.groupValues[2].toFloat())
            }.toList()
            val centers = if (numeric.isNotEmpty()) {
                numeric
            } else {
                GRID_CENTER.findAll(text).map { match ->
                    val col = match.groupValues[1].uppercase()[0] - 'A'
                    val row = match.groupValues[2][0] - '1'
                    SlotCenter(GRID_COORDS[col], GRID_COORDS[row])
                }.toList()
            }
            if (centers.isEmpty() || centers.any { it.x !in 0f..1f || it.y !in 0f..1f }) return emptyList()
            parsed += centers
        }
        return parsed
    }
}