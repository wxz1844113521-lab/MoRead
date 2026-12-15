package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.RecipeAssembler
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.core.database.entity.ModelRole
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

fun sessionFingerprint(input: GenerationSessionInput): String = fingerprint(sessionJson.encodeToString(input))

internal fun fingerprint(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal val sessionJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

/** 从模型输出中取出 JSON 主体：容忍代码围栏与前后解释文字。 */
internal fun extractJsonPayload(raw: String): String {
    val trimmed = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val objStart = trimmed.indexOf('{')
    val arrStart = trimmed.indexOf('[')
    return when {
        arrStart >= 0 && (objStart < 0 || arrStart < objStart) -> {
            val end = trimmed.lastIndexOf(']')
            if (end > arrStart) trimmed.substring(arrStart, end + 1) else trimmed
        }
        objStart >= 0 -> {
            val end = trimmed.lastIndexOf('}')
            if (end > objStart) trimmed.substring(objStart, end + 1) else trimmed
        }
        else -> trimmed
    }
}

fun inputIssues(input: GenerationSessionInput): List<GenerationIssue> = buildList {
    if (input.bookId <= 0 || input.stableAnchor.isBlank() || input.bodyHash.isBlank() ||
        input.configFingerprint.isBlank() || input.ruleSnapshot.fingerprint.isBlank()) {
        add(GenerationIssue("INVALID_INPUT", "请重新选择正文、规则集和 NovelAI 方案。"))
    }
    if (input.passages.isEmpty() || input.passages.map { it.id }.distinct().size != input.passages.size ||
        input.passages.any { it.id.isBlank() || it.text.isBlank() || it.startOffset < 0 ||
            it.endOffset <= it.startOffset || it.text.length != it.endOffset - it.startOffset ||
            it.chapterIndex != input.chapterIndex || it.chapterIndex < 0 }) {
        add(GenerationIssue("INVALID_SELECTION", "请保留同章离散选段及原始 UTF-16 坐标，重新选择镜头。"))
    }
    fun authorized(chapter: Int, end: Int): Boolean = chapter in input.authorizedChapterIndexes &&
        end >= 0 && end <= (input.authorizedEndOffsets[chapter] ?: -1)
    if (input.passages.any { !authorized(it.chapterIndex, it.endOffset) } ||
        input.characterSnapshot.any { !authorized(it.sourceChapterIndex, it.sourceEndOffset) }) {
        add(GenerationIssue("OUTSIDE_SCOPE", "正文或角色快照超过已读授权范围，请缩小选择并重新绑定角色。"))
    }
    if (input.characterSnapshot.map { it.key }.distinct().size != input.characterSnapshot.size) {
        add(GenerationIssue("DUPLICATE_CHARACTER", "角色绑定重复，请重新绑定。"))
    }
    if (input.characterSnapshot.any { it.key.isBlank() || it.appearance.isBlank() || it.sourceChapterIndex < 0 }) {
        add(GenerationIssue("INVALID_CHARACTER", "请绑定有已读来源的锁定外貌。"))
    }
    input.ruleSnapshot.rules.filter { it.effectiveEnabled }.forEach { rule ->
        if (rule.unresolvedVariables.isNotEmpty() || Regex("\\{\\{[^}]+\\}\\}|\\$\\{[^}]+\\}").containsMatchIn(rule.text)) {
            add(GenerationIssue("UNRESOLVED_VARIABLE", "请绑定规则「${rule.title}」的未解析变量。", rule.id))
        }
        if (rule.stage == RuleStage.UNSUPPORTED) {
            add(GenerationIssue(if (rule.required) "REQUIRED_STAGE_UNSUPPORTED" else "STAGE_UNSUPPORTED",
                "规则「${rule.title}」未映射阶段，请显式映射或禁用。", rule.id))
        }
    }
    if (input.recipe.references.isNotEmpty() || input.recipe.cast.any { it.referenceIds.isNotEmpty() } ||
        input.recipe.style.referenceIds.isNotEmpty()) {
        add(GenerationIssue("REFERENCES_DEFERRED", "首版不支持参考图或 Vibe，请移除参考图后审核。"))
    }
}

fun List<GenerationIssue>.hasBlockingIssues(): Boolean = any {
    it.code !in setOf("STAGE_UNSUPPORTED")
}

interface SessionPlanner {
    suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): ImageRecipe
}

class NovelAiSessionPlanner(private val clients: AiClientFactory) : SessionPlanner {
    override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): ImageRecipe {
        require(inputIssues(input).none { it.code != "STAGE_UNSUPPORTED" }) { "输入存在阻断项，请先修复。" }
        val selected = input.passages.filter { it.id in shot.passageIds }
        require(selected.isNotEmpty() && selected.size == shot.passageIds.size)
        val rules = input.ruleSnapshot.rules.filter { it.effectiveEnabled && it.stage == RuleStage.PLANNING }
        val characterRules = input.ruleSnapshot.rules.filter { it.effectiveEnabled && it.stage == RuleStage.CHARACTER }
        val system = "You plan exactly one user-selected NovelAI illustration shot. Return only JSON: " +
            "{\"shot\":{\"cast\":[],\"count\":\"\",\"action\":\"\",\"setting\":\"\",\"composition\":\"\"," +
            "\"lighting\":\"\",\"mood\":\"\",\"characterSlots\":[]}," +
            "\"characters\":[{\"key\":\"supplied key\",\"appearance\":\"English tags\",\"wardrobe\":\"English tags\"}]}. " +
            "Use English Danbooru tags, only supplied character keys and only selected facts. " +
            "Always fill action, setting, composition, lighting and mood with English tags describing what is visible in the excerpt, even when there are no characters. " +
            "If no character keys are supplied, cast, characters and characterSlots must all be empty arrays; never invent a character key. " +
            "Translate every cast member's supplied locked appearance and current wardrobe faithfully; never invent or alter them. " +
            "CharacterSlots may contain characterKey, pose, action, expression and center (x,y). " +
            "Never infer events from gaps between separate excerpts. Do not put appearance or clothing in global shot fields.\n" +
            rules.joinToString("\n") { "Planning rule ${it.id}:\n${it.text}" } +
            "\nCharacter guidance:\n" + characterRules.joinToString("\n") { it.text }
        val user = sessionJson.encodeToString(input.characterSnapshot) + "\nSeparate selected excerpts:\n" +
            selected.joinToString("\n\n") { "Excerpt ${it.id} [${it.startOffset},${it.endOffset}):\n${it.text}" }
        val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
        val result = chat.client.chat(listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, user)),
            chat.options.copy(reasoning = null))
        return parseSessionPlan(input, result)
    }
}

@Serializable
private data class SessionPlanResponse(val shot: ShotSpec, val characters: List<TranslatedCharacter> = emptyList())

@Serializable
private data class TranslatedCharacter(val key: String, val appearance: String, val wardrobe: String = "")

internal fun parseSessionPlan(input: GenerationSessionInput, result: String): ImageRecipe {
        val raw = extractJsonPayload(result)
        val response = sessionJson.decodeFromString<SessionPlanResponse>(raw)
        val parsed = response.shot
        val allowed = input.characterSnapshot.map { it.key }.toSet()
        require(parsed.sceneText().isNotBlank() || parsed.characterSlots.any { it.hasContent() }) {
            "规划结果缺少画面内容，请重新分析。"
        }
        require(parsed.cast.distinct().size == parsed.cast.size && parsed.cast.all { it in allowed }) { "规划包含未绑定角色，请重新分析。" }
        require(response.characters.map { it.key }.distinct().size == response.characters.size)
        require(response.characters.map { it.key }.toSet() == parsed.cast.toSet()) { "规划缺少角色外貌翻译，请重新分析。" }
        require(parsed.characterSlots.all { it.characterKey in parsed.cast } &&
            parsed.characterSlots.map { it.characterKey }.distinct().size == parsed.characterSlots.size)
        val cast = input.characterSnapshot.filter { it.key in parsed.cast }.map {
            val translated = response.characters.first { character -> character.key == it.key }
            require(translated.appearance.isNotBlank() && (it.wardrobe.isBlank() || translated.wardrobe.isNotBlank()))
            LookSpec(id = "session-${it.key}", characterKey = it.key, name = it.name,
                sinceChapter = it.sourceChapterIndex, tags = translated.appearance, natural = it.appearance)
        }
        val slots = parsed.cast.map { key ->
            val slot = parsed.slotFor(key) ?: com.mozhi.reader.ai.media.CharacterSlot(key)
            slot.copy(appearanceDelta = "", wardrobe = response.characters.first { it.key == key }.wardrobe)
        }
        return input.recipe.copy(cast = cast, shot = parsed.copy(wardrobe = "", characterSlots = slots), references = emptyList(),
            exactRequest = false, promptOverride = "", frozenCharacterPrompts = null,
            automaticRouting = false, useAdvancedRules = false)
}

fun freezePrompt(input: GenerationSessionInput, planned: ImageRecipe, capabilities: ImageCapabilities,
    baseRecipe: ImageRecipe? = null): FrozenPrompt {
    require(inputIssues(input).none { it.code != "STAGE_UNSUPPORTED" }) { "输入存在阻断项，请先修复。" }
    require(capabilities.tags) { "本会话只支持 NovelAI tags 方案。" }
    val enabled = input.ruleSnapshot.rules.filter { it.effectiveEnabled }
    fun stage(stage: RuleStage): String = enabled.filter { it.stage == stage }.joinToString(", ") { it.text }
    val characters = planned.cast.map { look ->
        require(input.characterSnapshot.any { it.key == look.characterKey })
        val slot = planned.shot.slotFor(look.characterKey)
        listOf(look.tags, slot?.wardrobe.orEmpty(), slot?.pose.orEmpty(), slot?.action.orEmpty(),
            slot?.expression.orEmpty(), stage(RuleStage.CHARACTER)).filter(String::isNotBlank).joinToString(", ")
    }
    val recipe = planned.copy(frozenCharacterPrompts = characters,
        references = emptyList(), automaticRouting = false, useAdvancedRules = false)
    val assembled = RecipeAssembler.assemble(recipe, capabilities)
    require(assembled.prompt.isNotBlank())
    require(capabilities.perCharacterPrompt || assembled.characterPrompts.isEmpty()) {
        "当前模型不支持独立角色字段，请选择支持角色字段的 NovelAI 模型。"
    }
    val positive = listOf(assembled.prompt, stage(RuleStage.POSITIVE)).filter(String::isNotBlank).joinToString(", ")
    val negative = listOf(assembled.negative, stage(RuleStage.NEGATIVE)).filter(String::isNotBlank).joinToString(", ")
    validateFrozenFields(positive, negative, characters, capabilities)
    val exact = recipe.copy(promptOverride = positive, frozenCharacterPrompts = characters,
        characterCenters = assembled.characterCenters, style = recipe.style.copy(negative = negative),
        exactRequest = true, savedAudit = null)
    return FrozenPrompt(exact, positive, negative, characters,
        input.ruleSnapshot.fingerprint, input.configFingerprint, input.bodyHash,
        fingerprint(sessionFingerprint(input) + exact.encode()), sessionFingerprint(input),
        baseRecipe = baseRecipe ?: planned)
}

internal fun validateFrozenFields(positive: String, negative: String, characters: List<String>, caps: ImageCapabilities) {
    require(positive.isNotBlank()) { "主提示词不能为空。" }
    require(characters.size <= caps.maxCharacters && (characters.isEmpty() || caps.perCharacterPrompt))
    listOf(positive to caps.maxPromptChars, negative to caps.maxNegativePromptChars).plus(
        characters.map { it to caps.maxCharacterPromptChars }).forEach { (text, limit) ->
        ImageClientSupport.requireEnglishTags(text)
        require(ImageClientSupport.sanitizeEnglishTags(text) == text) {
            "提示词包含底层会清理的重复词、空白或非英文符号，请整理为实际英文 tags 后重新审核。"
        }
        require(limit == null || text.length <= limit) { "提示词超出模型预算，请缩短后重新审核。" }
    }
}
