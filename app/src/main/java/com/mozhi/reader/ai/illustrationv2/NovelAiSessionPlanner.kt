package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.core.database.entity.ModelRole
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

fun sessionFingerprint(input: GenerationSessionInput): String = fingerprint(sessionJson.encodeToString(input))

internal fun fingerprint(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal val sessionJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

/** 从模型输出中取出 JSON 主体：容忍代码围栏与前后解释文字（仍用于分镜拆分等 JSON 任务）。 */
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

/** 分镜拆分调用的 system 提示词：单选段默认成一镜，仅在场景/时间/主体实质切换时才拆镜。 */
internal fun storyboardSplitSystemPrompt(): String =
    "You split user-selected novel excerpts into storyboard illustration shots. " +
        "Treat each continuous selection as one visual Scene Beat: one selected passage defaults to one shot. " +
        "When a selection describes only one scene, one action highlight or one continuous interaction, " +
        "keep it as exactly one shot; never split it into multiple shots just to increase the shot count. " +
        "Only create separate shots when the selection explicitly switches location, time or core visual subject. " +
        "Return only JSON: {\"shots\":[{\"passageIds\":[\"supplied id\"],\"summary\":\"short Chinese scene summary\"," +
        "\"framing\":\"close_up|upper_body|full_body|wide_shot\",\"characters\":[\"supplied key\"]}]}. " +
        "Always return at least one shot and cover every supplied excerpt exactly once; when only one excerpt is supplied, return exactly one shot. " +
        "Splitting a single passage into multiple shots is not supported in this version. " +
        "If no character keys are supplied, characters must be an empty array; never invent a character key. " +
        "Never invent events, characters or facts not in the supplied excerpts. " +
        "framing must be one of the four English keys; characters may only use supplied keys."

fun inputIssues(input: GenerationSessionInput): List<GenerationIssue> = buildList {
    if (input.bookId <= 0 || input.stableAnchor.isBlank() || input.bodyHash.isBlank() ||
        input.configFingerprint.isBlank() || input.lore.fingerprint.isBlank()) {
        add(GenerationIssue("INVALID_INPUT", "请重新选择正文、设定集和生图方案。"))
    }
    if (input.director.systemPrompt.isBlank()) {
        add(GenerationIssue("INVALID_DIRECTOR", "请选择可用的导演预设。"))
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
    val referenceIds = input.recipe.references.map { it.assetId }
    val castReferenceIds = input.recipe.cast.flatMap { it.referenceIds.take(1) }
    val styleReferenceIds = input.recipe.style.referenceIds.take(3)
    if (referenceIds.any(String::isBlank) || referenceIds.distinct().size != referenceIds.size ||
        (castReferenceIds + styleReferenceIds).toSet() != referenceIds.toSet() ||
        input.recipe.references.any { reference ->
            reference.strength !in 0f..1f || reference.informationExtracted !in 0f..1f ||
                reference.fidelity !in 0f..1f || (reference.kind == com.mozhi.reader.ai.media.ReferenceKind.CHARACTER &&
                (reference.characterKey == null || input.recipe.cast.none { it.characterKey == reference.characterKey }))
        } || input.recipe.referenceVersions.keys != referenceIds.toSet() && referenceIds.isNotEmpty() ||
        input.recipe.referenceVersions.values.any { !it.matches(Regex("[0-9a-fA-F]{64}")) }) {
        add(GenerationIssue("INVALID_REFERENCES", "参考图身份、参数或文件版本无效，请重新选择并更新参考图。"))
    }
}

fun List<GenerationIssue>.hasBlockingIssues(): Boolean = any { it.code != "STAGE_UNSUPPORTED" }

/** Output of one director call: the scene description returned by the LLM plus lorebook hits used for its prompt. */
data class DirectorPlan(
    val recipe: ImageRecipe,
    val scene: String,
    val hits: LoreHits
)

interface SessionPlanner {
    suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): DirectorPlan
}

/**
 * Replaces the former JSON-shot planner. Assembles the strict five-slot director request
 * (preset → constant lore → triggered lore → user context/excerpt → assistant prefill), calls the
 * text model once and returns the cleaned scene description + matched lorebook entries.
 */
class VisualDirectorPlanner(
    private val clients: AiClientFactory,
    private val promptResolver: IllustrationPromptClientResolver? = null
) : SessionPlanner {
    override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): DirectorPlan {
        require(inputIssues(input).none { it.code != "STAGE_UNSUPPORTED" }) {
            inputIssues(input).joinToString("；") { it.message }
        }
        val selected = input.passages.filter { it.id in shot.passageIds }
        require(selected.isNotEmpty() && selected.size == shot.passageIds.size) { "分镜选段已失效，请重新选择。" }
        val selection = selected.joinToString("\n\n") { it.text.trim() }
        val window = shot.loreWindow.trim()
        val visibleLore = input.lore.entries.filterNot {
            com.mozhi.reader.core.illustration.vision.StylePresetStore.isStyleLoreEntry(it.id)
        }
        val hits = LoreMatcher.match(visibleLore, selection, window)
        val characterNotes = input.characterSnapshot.map { snapshot ->
            val note = if (input.recipe.nsfw) {
                NsfwPromptSanitizer.stripWardrobeTokens(snapshot.appearance, tags = !snapshot.appearance.containsHan())
            } else {
                listOf(snapshot.appearance, snapshot.wardrobe).filter(String::isNotBlank).joinToString(", ")
            }
            snapshot.name.ifBlank { snapshot.key } to note
        }
        val isPixiv = PixivSearchPromptSupport.isPixivDirector(input.director) ||
            runCatching { clients.imageGeneration(input.schemeId).settings?.provider == ImageApiProvider.PIXIV }.getOrDefault(false)
        val effectiveDirector = if (isPixiv) PixivSearchPromptSupport.ensurePixivDirector(input.director, input.recipe.nsfw) else input.director
        val messages = DirectorPromptBuilder.build(effectiveDirector, hits.constant, hits.triggered,
            characterNotes, window, selection, input.recipe.taskInstruction)
        val raw = if (promptResolver != null) {
            promptResolver.runWithContentFilterFallback(isNsfw = input.recipe.nsfw) { chat ->
                val options = chat.options.copy(
                    temperature = effectiveDirector.temperature ?: chat.options.temperature,
                    topP = effectiveDirector.topP ?: chat.options.topP,
                    maxTokens = effectiveDirector.maxTokens ?: chat.options.maxTokens,
                    reasoning = null
                )
                callDirector(chat, messages, options, effectiveDirector)
            }
        } else {
            val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
            val options = chat.options.copy(
                temperature = effectiveDirector.temperature ?: chat.options.temperature,
                topP = effectiveDirector.topP ?: chat.options.topP,
                maxTokens = effectiveDirector.maxTokens ?: chat.options.maxTokens,
                reasoning = null
            )
            callDirector(chat, messages, options, effectiveDirector)
        }
        val scene = if (isPixiv) PixivSearchPromptSupport.cleanDirectorOutput(raw) else DirectorPromptBuilder.cleanOutput(effectiveDirector, raw)
        AsyncStatusReplyGuard.requireNotStatusReply(scene, "画面描述")
        require(scene.isNotBlank()) { "导演层未返回可用的画面描述，请重试或调整导演预设。" }
        val allowedKeys = input.characterSnapshot.map { it.key }.toSet()
        val activeCharacterKeys: Set<String> = when {
            shot.characterKeys.isNotEmpty() -> shot.characterKeys.filter { it in allowedKeys }.toSet()
            scene.contains("no humans", ignoreCase = true) -> emptySet()
            input.characterSnapshot.size > 1 -> {
                val mentioned = input.characterSnapshot.filter { snapshot ->
                    snapshot.name.isNotBlank() && selection.contains(snapshot.name, ignoreCase = true) ||
                        selection.contains(snapshot.key, ignoreCase = true)
                }.map { it.key }.toSet()
                if (mentioned.isNotEmpty()) mentioned else allowedKeys
            }
            else -> allowedKeys
        }
        val references = input.recipe.references.filter { reference ->
            reference.kind == com.mozhi.reader.ai.media.ReferenceKind.STYLE ||
                reference.characterKey in activeCharacterKeys
        }
        val referenceVersions = input.recipe.referenceVersions.filterKeys { id -> references.any { it.assetId == id } }
        val recipe = input.recipe.copy(
            style = input.recipe.style.copy(tags = "", natural = "", fixedPositive = "", negative = ""),
            cast = emptyList(), shot = ShotSpec(), frozenCharacterPrompts = null, characterCenters = emptyList(),
            promptOverride = "", exactRequest = false, savedAudit = null, automaticRouting = false,
            useAdvancedRules = false, references = references, referenceVersions = referenceVersions
        )
        return DirectorPlan(recipe, scene, hits)
    }

    private suspend fun callDirector(
        chat: ResolvedChatClient, messages: List<ChatMessage>, options: ChatOptions, preset: DirectorPresetSnapshot
    ): String {
        return try {
            ChatStreamSupport.chatStreamingWithRetry(chat.client, messages, options)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val last = messages.lastOrNull()
            if (last?.role != ChatRole.ASSISTANT) throw error
            // Some OpenAI-compatible endpoints reject a trailing assistant message: retry once without it
            // and prepend the prefill locally so the output contract stays identical.
            val raw = ChatStreamSupport.chatStreamingWithRetry(
                chat.client,
                messages.dropLast(1),
                options
            ).trim()
            val prefill = preset.prefill.trim()
            if (prefill.isNotEmpty() && !raw.startsWith(prefill, ignoreCase = true)) prefill + raw else raw
        }
    }
}

/** Rewrite request when the director returned non-English text. Pure text call, never generates images. */
internal fun buildDirectedRewriteRequest(preset: DirectorPresetSnapshot, scene: String): List<ChatMessage> {
    val contract = when (preset.targetModelType) {
        DirectorModelType.TAG -> "Rewrite it as lowercase English Danbooru tags separated by commas. ASCII only: " +
            "no Chinese characters, no sentences, no explanations, no markdown, no quotes."
        DirectorModelType.NATURAL_LANGUAGE -> "Rewrite it as 2-4 fluent English sentences. ASCII only: " +
            "no Chinese characters, no explanations, no markdown, no bullet lists."
    }
    val system = "You translate and normalize an image prompt into English. $contract " +
        "Preserve every visible subject, action, expression, clothing, lighting and environment detail; " +
        "never add new subjects or facts. Return only the rewritten prompt."
    return listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, scene.trim()))
}

internal fun cleanDirectedRewrite(preset: DirectorPresetSnapshot, raw: String): String =
    DirectorPromptBuilder.cleanOutput(preset, raw)

/**
 * Freezes the directed prompt. When the director returned non-English text, [rewrite] is called at most once;
 * if that still fails the original text is kept as an editable [FrozenPrompt.draft] that rejects review until edited.
 */
internal suspend fun freezeDirectedPrompt(
    input: GenerationSessionInput,
    plan: DirectorPlan,
    capabilities: ImageCapabilities,
    novelAiProtocol: Boolean = capabilities.exclusiveCharacterAndStyle,
    rewrite: suspend (List<ChatMessage>) -> String
): FrozenPrompt {
    val preset = input.director
    AsyncStatusReplyGuard.requireNotStatusReply(plan.scene, "画面描述")
    fun build(positive: String, negative: String, draft: Boolean): FrozenPrompt {
        // Length overrun keeps a draft so the freshly planned prompt stays visible and editable.
        val overBudget = directedPromptBudgetMessage(positive, negative, capabilities) != null
        return buildFrozen(input, plan, positive, negative, draft || overBudget)
    }
    val pixivMode = capabilities.pixivTagSearch || PixivSearchPromptSupport.isPixivDirector(preset)
    fun attempt(scene: String, allowDraft: Boolean): FrozenPrompt {
        var positive = if (pixivMode) PixivSearchPromptSupport.cleanDirectorOutput(scene)
        else DirectorPromptBuilder.composePositive(preset, scene)
        var negative = if (pixivMode) "" else DirectorPromptBuilder.composeNegative(preset, capabilities)
        if (!pixivMode && (input.recipe.nsfw || NsfwPromptSanitizer.containsNsfwSignal(scene))) {
            negative = NsfwPromptSanitizer.sanitizeNegativePrompt(negative)
        }
        if (!pixivMode && (preset.ambientTriggersEnabled || preset.promptTriggerRules.isNotEmpty())) {
            val triggered = com.mozhi.reader.ai.director.PromptTriggerEngine.apply(
                positive = positive,
                negative = negative,
                rules = preset.promptTriggerRules,
                includeDefaultRules = preset.ambientTriggersEnabled && capabilities.tags
            )
            positive = triggered.positive
            negative = triggered.negative
        }
        if (novelAiProtocol) validateNovelAiReferences(plan.recipe, capabilities)
        else validateGeneralReferences(plan.recipe, capabilities)
        return try {
            validateDirectedFields(positive, negative, preset.targetModelType, capabilities,
                requireEnglish = !allowDraft, enforceBudget = false)
            build(positive, negative, allowDraft)
        } catch (invalid: IllegalArgumentException) {
            if (allowDraft) throw invalid
            // Residual sanitizer mismatches are repaired locally once instead of throwing away the paid
            // planning result; blanks still fail strictly and status replies were rejected above.
            val sanitized = sanitizeDirectedFields(preset, positive, negative, capabilities)
            when {
                sanitized != null -> build(sanitized.first, sanitized.second, false)
                positive.isNotBlank() -> build(positive, negative, true)
                else -> throw invalid
            }
        }
    }
    return try {
        attempt(plan.scene, false)
    } catch (unsupported: com.mozhi.reader.ai.client.AiClientException.Unsupported) {
        val rewritten = runCatching {
            val reply = rewrite(buildDirectedRewriteRequest(preset, plan.scene))
            cleanDirectedRewrite(preset, reply)
        }.getOrNull()?.takeIf { it.isNotBlank() && !AsyncStatusReplyGuard.isStatusReply(it) }
        val fixed = rewritten?.let { candidate -> runCatching { attempt(candidate, false) }.getOrNull() }
        fixed ?: attempt(plan.scene, true)
    }
}

/** Local sanitizer repair for TAG prompts; returns null when repair is impossible or still invalid. */
private fun sanitizeDirectedFields(
    preset: DirectorPresetSnapshot,
    positive: String,
    negative: String,
    capabilities: ImageCapabilities
): Pair<String, String>? {
    if (preset.targetModelType != DirectorModelType.TAG || capabilities.multilingual || !capabilities.tags) return null
    if (positive.isBlank()) return null
    val fixedPositive = runCatching { ImageClientSupport.sanitizeEnglishTags(positive, "主提示词") }
        .getOrNull()?.takeIf(String::isNotBlank) ?: return null
    val fixedNegative = if (negative.isBlank()) negative else runCatching {
        ImageClientSupport.sanitizeEnglishTags(negative, "负面提示词")
    }.getOrNull() ?: return null
    return runCatching {
        validateDirectedFields(fixedPositive, fixedNegative, preset.targetModelType, capabilities,
            requireEnglish = true, enforceBudget = false)
        fixedPositive to fixedNegative
    }.getOrNull()
}

private fun buildFrozen(input: GenerationSessionInput, plan: DirectorPlan, positive: String, negative: String,
    allowDraft: Boolean): FrozenPrompt {
    val preset = input.director
    val exact = plan.recipe.copy(
        promptOverride = positive,
        frozenCharacterPrompts = emptyList(),
        characterCenters = emptyList(),
        style = plan.recipe.style.copy(tags = "", natural = "", fixedPositive = "", negative = negative),
        exactRequest = true,
        savedAudit = null
    )
    val hits = (plan.hits.constant + plan.hits.triggered).map {
        FrozenLoreHit(it.id, it.title, it.constant, it.matchedKeys, it.content.take(200))
    }
    return FrozenPrompt(
        recipe = exact,
        positive = positive,
        negative = negative,
        character = emptyList(),
        loreFingerprint = input.lore.fingerprint,
        configFingerprint = input.configFingerprint,
        bodyHash = input.bodyHash,
        fingerprint = fingerprint(sessionFingerprint(input) + exact.encode()),
        approvedInputFingerprint = sessionFingerprint(input),
        baseRecipe = plan.recipe,
        promptSources = directedPromptSources(input, preset, plan.hits, positive, negative),
        draft = allowDraft,
        directorPresetId = preset.id,
        directorPresetName = preset.name,
        targetModelType = preset.targetModelType,
        loreHits = hits,
        qualityPrefix = preset.qualityPrefix
    )
}

private fun directedPromptSources(input: GenerationSessionInput, preset: DirectorPresetSnapshot, hits: LoreHits,
    positive: String, negative: String): List<FrozenPromptSource> = buildList {
    fun add(id: String, kind: PromptSourceKind, label: String, field: PromptSourceField, text: String) {
        val tags = promptTags(text).take(48)
        if (tags.isNotEmpty()) add(FrozenPromptSource(id, kind, label, field, tags))
    }
    add("preset:quality", PromptSourceKind.QUALITY_PREFIX, "导演预设画质前缀", PromptSourceField.POSITIVE, preset.qualityPrefix)
    add("director:${preset.id}", PromptSourceKind.DIRECTOR_PRESET, "导演预设：${preset.name}", PromptSourceField.POSITIVE, positive)
    hits.constant.forEach { add("lore:${it.id}", PromptSourceKind.LORE_CONSTANT, it.title.ifBlank { it.id },
        PromptSourceField.POSITIVE, it.content) }
    hits.triggered.forEach { add("lore:${it.id}", PromptSourceKind.LORE_TRIGGERED,
        it.title.ifBlank { it.id } + if (it.matchedKeys.isNotEmpty()) "（命中：${it.matchedKeys.joinToString("/")}）" else "",
        PromptSourceField.POSITIVE, it.content) }
    input.characterSnapshot.forEach { snapshot ->
        add("snapshot:character:${snapshot.key}", PromptSourceKind.CHARACTER_SNAPSHOT, "${snapshot.name}·已锁定设定",
            PromptSourceField.POSITIVE, listOf(snapshot.appearance, snapshot.wardrobe).filter(String::isNotBlank).joinToString(", "))
    }
    add("preset:negative", PromptSourceKind.NEGATIVE_PRESET, "导演预设负面词", PromptSourceField.NEGATIVE, preset.negativePrompt)
    add("model-default", PromptSourceKind.MODEL_DEFAULT, "模型默认负面词", PromptSourceField.NEGATIVE, negative)
}.distinct()

/** Capability-driven guard for non-NovelAI providers: reference count and image-to-image support only. */
internal fun validateGeneralReferences(recipe: ImageRecipe, capabilities: ImageCapabilities) {
    val references = recipe.references
    if (references.isEmpty()) return
    require(capabilities.maxReferences > 0 && references.size <= capabilities.maxReferences) {
        "当前生图方案不支持所选参考图数量，请减少参考图或切换支持参考图的方案。"
    }
    require(capabilities.imageToImage) {
        "当前生图方案不支持图生图参考，请移除参考图或切换支持图生图的方案。"
    }
    require(recipe.referenceVersions.keys == references.map { it.assetId }.toSet() &&
        recipe.referenceVersions.values.all { it.matches(Regex("[0-9a-fA-F]{64}")) }) {
        "参考图文件版本未绑定，请刷新参考图快照后重新审核。"
    }
}

internal fun validateNovelAiReferences(recipe: ImageRecipe, capabilities: ImageCapabilities) {
    val references = recipe.references
    if (references.isEmpty()) return
    require(capabilities.maxReferences > 0 && references.size <= capabilities.maxReferences) {
        "当前 NovelAI 模型或渠道不支持所选参考图数量，请减少参考图或切换官方兼容模型。"
    }
    val characterReferences = references.filter { it.kind == com.mozhi.reader.ai.media.ReferenceKind.CHARACTER }
    val styleReferences = references.filter { it.kind == com.mozhi.reader.ai.media.ReferenceKind.STYLE }
    require(characterReferences.size <= capabilities.maxCharacterReferences &&
        (characterReferences.isEmpty() || capabilities.perCharacterPrompt)) {
        "当前 NovelAI 模型不支持角色参考图，请切换支持 Director Reference 的官方模型或移除角色参考。"
    }
    require(styleReferences.isEmpty() || capabilities.vibe) {
        "当前 NovelAI 模型或渠道不支持 Vibe Transfer，请切换支持 Vibe 的官方模型或移除风格参考。"
    }
    require(!(characterReferences.isNotEmpty() && styleReferences.isNotEmpty() && capabilities.exclusiveCharacterAndStyle)) {
        "NovelAI 角色参考与 Vibe Transfer 不能同时发送，请选择其中一种参考模式后重新审核。"
    }
    require(recipe.referenceVersions.keys == references.map { it.assetId }.toSet() &&
        recipe.referenceVersions.values.all { it.matches(Regex("[0-9a-fA-F]{64}")) }) {
        "参考图文件版本未绑定，请刷新参考图快照后重新审核。"
    }
}

private fun promptTags(text: String): List<String> = text.split(',', '\n').map(String::trim).filter(String::isNotBlank)

fun userOverridePromptSources(positive: String, negative: String): List<FrozenPromptSource> = buildList {
    fun addSource(id: String, label: String, field: PromptSourceField, text: String) {
        val tags = promptTags(text).distinct()
        if (tags.isNotEmpty()) add(FrozenPromptSource(id, PromptSourceKind.USER_OVERRIDE, label, field, tags))
    }
    addSource("user:manual-positive", "手动编辑正向提示词", PromptSourceField.POSITIVE, positive)
    addSource("user:manual-negative", "手动编辑负向提示词", PromptSourceField.NEGATIVE, negative)
}

/** Normalizes hand-edited tags to the exact `, ` format used by the NovelAI request serializer. */
internal fun normalizeEditedTags(text: String): String =
    text.trim().split(',', '\uFF0C', '\n')
        .map { it.trim().replace(Regex("\\s+"), " ") }
        .filter { it.isNotEmpty() }
        .joinToString(", ")

internal fun directedPromptBudgetMessage(positive: String, negative: String, caps: ImageCapabilities): String? {
    val checks = listOf(
        Triple("主提示词", positive, caps.maxPromptChars),
        Triple("负面提示词", negative, caps.maxNegativePromptChars)
    )
    return checks.firstNotNullOfOrNull { (label, text, limit) ->
        if (limit != null && text.length > limit) {
            "${label}超出模型预算（当前 ${text.length} / 上限 $limit 字符），请点击编辑缩短后重新审核。"
        } else null
    }
}

internal fun validateDirectedFields(positive: String, negative: String, mode: DirectorModelType,
    caps: ImageCapabilities, requireEnglish: Boolean = true, enforceBudget: Boolean = true) {
    require(positive.isNotBlank()) { "主提示词不能为空。" }
    val checkEnglish = requireEnglish && !caps.multilingual
    listOf(Triple("主提示词", positive, caps.maxPromptChars),
        Triple("负面提示词", negative, caps.maxNegativePromptChars)).forEach { (label, text, limit) ->
        if (checkEnglish) {
            ImageClientSupport.requireEnglishTags(text)
            if (mode == DirectorModelType.TAG && caps.tags) {
                require(ImageClientSupport.sanitizeEnglishTags(text) == text) {
                    "提示词包含底层会清理的重复词、多余空白或非英文标点；请改为英文 tags，用英文逗号加一个空格分隔（例如 1girl, solo）后重新审核。"
                }
            }
        }
        require(!enforceBudget || limit == null || text.length <= limit) {
            "${label}超出模型预算（当前 ${text.length} / 上限 ${limit ?: 0} 字符），请点击编辑缩短后重新审核。"
        }
    }
}

/** Legacy tag-mode validator kept for existing review/edit paths and fixtures. */
internal fun validateFrozenFields(positive: String, negative: String, characters: List<String>, caps: ImageCapabilities,
    requireEnglish: Boolean = true) {
    require(positive.isNotBlank()) { "主提示词不能为空。" }
    require(characters.size <= caps.maxCharacters && (characters.isEmpty() || caps.perCharacterPrompt))
    val checkEnglish = requireEnglish && !caps.multilingual
    listOf(positive to caps.maxPromptChars, negative to caps.maxNegativePromptChars).plus(
        characters.map { it to caps.maxCharacterPromptChars }).forEach { (text, limit) ->
        if (checkEnglish) {
            ImageClientSupport.requireEnglishTags(text)
            if (caps.tags) {
                require(ImageClientSupport.sanitizeEnglishTags(text) == text) {
                    "提示词包含底层会清理的重复词、多余空白或非英文标点；请改为英文 tags，用英文逗号加一个空格分隔（例如 1girl, solo）后重新审核。"
                }
            }
        }
        require(limit == null || text.length <= limit) { "提示词超出模型预算，请缩短后重新审核。" }
    }
}
