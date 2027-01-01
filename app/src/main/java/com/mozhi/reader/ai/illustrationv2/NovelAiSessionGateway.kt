package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.database.entity.ModelRole
import kotlinx.serialization.Serializable
import com.mozhi.reader.ai.media.ImageGenerationEvent
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.configurationHash
import com.mozhi.reader.ai.media.withImageGenerationObserver
import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.ai.novel.workbenchSize
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.isNovelAiDialectModel
import com.mozhi.reader.core.retrieval.ReadingScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

class NovelAiSessionGateway(
    private val clients: AiClientFactory,
    private val media: AiMediaGenerationService,
    private val illustrations: IllustrationRepository,
    private val planner: SessionPlanner = VisualDirectorPlanner(clients)
) : SessionGateway {
    suspend fun configurationFingerprint(schemeId: String): String {
        val resolved = clients.imageGeneration(schemeId)
        requireNotNull(resolved.settings) { "方案缺少有效配置。" }
        return resolved.configurationHash()
    }

    private suspend fun resolve(input: GenerationSessionInput): ResolvedImageGeneration {
        val resolved = clients.imageGeneration(input.schemeId)
        requireNotNull(resolved.settings) { "方案缺少有效配置，请重新选择生图方案。" }
        require(resolved.configurationHash() == input.configFingerprint) { "生图配置已变化，请重新分析审核。" }
        return resolved
    }

    /** NovelAI-only validation applies to NovelAI provider schemes; other providers use generic capabilities. */
    private fun ResolvedImageGeneration.usesNovelAiNativeProtocol(): Boolean {
        val api = settings ?: return false
        return api.provider == ImageApiProvider.NOVELAI && isNovelAiDialectModel(api.model)
    }

    private fun ResolvedImageGeneration.effectiveCapabilities() =
        PixivSearchPromptSupport.effectiveCapabilities(settings?.provider, client.capabilities)

    override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): FrozenPrompt {
        val resolved = resolve(input)
        val effectiveCaps = resolved.effectiveCapabilities()
        if (input.stDirector != null) {
            // ST multi-image route: the chapter-level reply already contains every shot's prompt;
            // per-shot analysis only freezes it (multi-character slots, weights, UC) without another LLM call.
            val frozen = com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt.freeze(input, shot, effectiveCaps)
            resolve(input)
            val boundRecipe = frozen.recipe.bindGenerationParameters(input, resolved)
            return frozen.copy(
                recipe = boundRecipe,
                baseRecipe = boundRecipe,
                fingerprint = fingerprint(sessionFingerprint(input) + boundRecipe.encode())
            )
        }
        val plan = planner.analyze(input, shot)
        val recipe = plan.recipe.bindGenerationParameters(input, resolved)
        resolve(input)
        return freezeDirectedPrompt(input, plan.copy(recipe = recipe), effectiveCaps,
            novelAiProtocol = resolved.usesNovelAiNativeProtocol()) { messages ->
            val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
            ChatStreamSupport.chatStreamingWithRetry(chat.client, messages, chat.options.copy(reasoning = null))
        }
    }

    /** 统一冻结生成参数（ST/内置多镜与单图导演共用）：绑定授权后的 size、backend、seed 与
     * generation 采样参数，确保与 [AiMediaGenerationService] 计算出的实际请求配方逐字段一致。 */
    internal suspend fun ImageRecipe.bindGenerationParameters(
        input: GenerationSessionInput,
        resolved: ResolvedImageGeneration
    ): ImageRecipe {
        val api = resolved.settings!!
        val aspectOnly = api.provider in setOf(ImageApiProvider.GEMINI, ImageApiProvider.GROK, ImageApiProvider.PIXIV)
        val requested = size?.let(api::workbenchSize).orEmpty().ifBlank { api.workbenchSize(api.effectiveSize) }
        require(requested.isNotBlank() || aspectOnly) { "尺寸无效，请重新选择尺寸。" }
        val authorizedSize = if (requested.isNotBlank()) {
            media.authorizeImageRequest(requested, resolved = resolved).effectiveSize
        } else {
            ""
        }
        val source = generation
        val effective = api.copy(
            steps = source?.steps ?: api.steps,
            scale = source?.scale ?: api.scale,
            sampler = source?.sampler ?: api.sampler,
            aspectRatio = source?.aspectRatio ?: api.aspectRatio,
            resolution = source?.resolution ?: api.resolution
        )
        val sampling = api.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) ||
            isNovelAiDialectModel(api.model)
        val boundSeed = if (resolved.client.capabilities.seed) {
            (seed ?: Random.nextLong(0x100000000L)) and 0xffffffffL
        } else {
            null
        }
        return copy(
            size = authorizedSize,
            backend = resolved.label,
            seed = boundSeed,
            seedIsAutomatic = false,
            generation = RecipeGenerationParameters(
                steps = effective.effectiveSteps().takeIf { sampling },
                sampler = effective.sampler.trim().ifBlank { "k_euler_ancestral" }.takeIf { sampling },
                scale = effective.scale.coerceIn(0f, 10f).takeIf { sampling },
                aspectRatio = effective.aspectRatio.takeIf(String::isNotBlank),
                resolution = effective.resolution.takeIf(String::isNotBlank)
            ),
            generationChannelBound = true,
            generationChannelPresetId = input.schemeId,
            generationChannelConfigHash = input.configFingerprint
        )
    }

    override suspend fun split(input: GenerationSessionInput, passages: List<SelectedPassage>): List<ProposedShot> {
        require(inputIssues(input).none { it.code != "STAGE_UNSUPPORTED" }) { "输入存在阻断项，请先修复。" }
        require(passages.isNotEmpty() && passages.all { passage -> input.passages.any { it.id == passage.id } }) {
            "请先选择有效的正文选段。"
        }
        val system = "You split user-selected novel excerpts into storyboard illustration shots. " +
            "Return only JSON: {\"shots\":[{\"passageIds\":[\"supplied id\"],\"summary\":\"short Chinese scene summary\"," +
            "\"framing\":\"close_up|upper_body|full_body|wide_shot\",\"characters\":[\"supplied key\"]}]}. " +
            "Always return at least one shot and cover every supplied excerpt exactly once; when only one excerpt is supplied, return exactly one shot. " +
            "Splitting a single passage into multiple shots is not supported in this version. " +
            "If no character keys are supplied, characters must be an empty array; never invent a character key. " +
            "Never invent events, characters or facts not in the supplied excerpts. " +
            "framing must be one of the four English keys; characters may only use supplied keys."
        val user = "Character keys: " + input.characterSnapshot.joinToString { "${it.key}=${it.name}" } +
            "\nExcerpts:\n" + passages.joinToString("\n\n") { "Excerpt ${it.id}:\n${it.text}" }
        val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
        val result = ChatStreamSupport.chatStreamingWithRetry(
            chat.client,
            listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, user)),
            chat.options.copy(reasoning = null)
        )
        return parseSplitProposals(input, passages, com.mozhi.reader.ai.client.ThinkingBlockStripper.strip(result))
    }

    override suspend fun validateReview(input: GenerationSessionInput, prompt: FrozenPrompt) {
        val resolved = resolve(input)
        val effectiveCaps = resolved.effectiveCapabilities()
        require(prompt.approvedInputFingerprint == sessionFingerprint(input)) { "审核快照已变化。" }
        if (input.stDirector != null) {
            com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt.validate(
                prompt.positive, prompt.negative, prompt.character, effectiveCaps,
                allowNonTag = true
            )
        } else {
            validateDirectedFields(prompt.positive, prompt.negative, prompt.targetModelType, effectiveCaps)
            if (prompt.character.isNotEmpty()) {
                require(effectiveCaps.perCharacterPrompt && prompt.character.size <= effectiveCaps.maxCharacters) {
                    "当前生图方案不支持所选角色槽位数量，请调整角色或切换方案。"
                }
                prompt.character.forEach { slot ->
                    if (!effectiveCaps.multilingual) {
                        com.mozhi.reader.ai.client.ImageClientSupport.requireEnglishTags(slot, "角色提示词")
                    }
                    val limit = effectiveCaps.maxCharacterPromptChars
                    require(limit == null || slot.length <= limit) { "角色提示词超出模型预算，请缩短后重新审核。" }
                }
            }
        }
        if (resolved.usesNovelAiNativeProtocol()) {
            validateNovelAiReferences(prompt.recipe, effectiveCaps)
        } else {
            validateGeneralReferences(prompt.recipe, effectiveCaps)
        }
        require(prompt.recipe.references.all { selected ->
            input.recipe.references.any { it == selected } &&
                input.recipe.referenceVersions[selected.assetId] == prompt.recipe.referenceVersions[selected.assetId]
        }) { "审核中的参考图已不属于当前选择，请重新分析。" }
        require(!prompt.draft) { "当前提示词仍是草稿，请点击编辑修正后重新审核。" }
        require(prompt.recipe.exactRequest && prompt.recipe.promptOverride == prompt.positive &&
            prompt.recipe.style.negative == prompt.negative && prompt.recipe.frozenCharacterPrompts == prompt.character &&
            prompt.recipe.characterNegativePrompts == prompt.characterNegativePrompts)
    }

    override suspend fun generate(input: GenerationSessionInput, shot: PlannedShot, prompt: FrozenPrompt,
        beforeSend: suspend () -> Unit, onSending: suspend () -> Unit): SessionAsset {
        beforeSend()
        validateReview(input, prompt)
        val original = resolve(input)
        val parameters = prompt.recipe.generation ?: error("配方尚未冻结参数。")
        val snapshot = GenerationRequestSnapshot(prompt.recipe, emptyList(), parameters.steps ?: 0,
            parameters.sampler.orEmpty(), parameters.scale ?: 0f, parameters.aspectRatio.orEmpty(),
            parameters.resolution.orEmpty(), billingConfirmed = true)
        val passages = input.passages.filter { it.id in shot.passageIds }
        val first = passages.minBy { it.startOffset }
        val dispatch = media.currentDispatchSettings()
        val concurrency = media.currentImageConcurrency()
        val requirements = com.mozhi.reader.ai.media.ImageGenerationChannelRequirements(
            backend = original.label,
            characterCount = prompt.recipe.cast.size,
            referenceCount = prompt.recipe.references.size,
            characterReferenceCount = prompt.recipe.references.count { it.kind == com.mozhi.reader.ai.media.ReferenceKind.CHARACTER },
            needsSeed = prompt.recipe.seed != null && !prompt.recipe.seedIsAutomatic,
            preferredPresetId = input.schemeId,
            purpose = prompt.recipe.purpose,
            nsfw = prompt.recipe.nsfw,
            automatic = dispatch.enabled,
            promptDialectTags = prompt.recipe.promptDialectTags,
            imageToImage = false
        )
        val entity = com.mozhi.reader.ai.media.ImageDispatchExecutor.executeAcrossSchemePool(
            clients = clients,
            settingsStore = media.imageSettingsStore(),
            dispatch = dispatch,
            primaryPresetId = input.schemeId,
            primaryResolved = original,
            requirements = requirements,
            globalConcurrency = concurrency,
            requestSnapshot = snapshot
        ) { _, keyResolved, isRotatedScheme ->
            var checked = false
            withImageGenerationObserver({ event ->
                when (event) {
                    is ImageGenerationEvent.Request -> {
                        val actual = event.frozenRecipe ?: error("底层未返回冻结请求。")
                        require(event.audit.prompt == prompt.positive && event.audit.negative == prompt.negative &&
                            event.audit.characterPrompts == prompt.character &&
                            event.audit.characterNegativePrompts == prompt.characterNegativePrompts &&
                            event.audit.size == prompt.recipe.size &&
                            event.audit.seed == prompt.recipe.seed && actual.generation == prompt.recipe.generation &&
                            actual.characterCenters == prompt.recipe.characterCenters &&
                            actual.characterNegativePrompts == prompt.characterNegativePrompts &&
                            actual.references == prompt.recipe.references &&
                            actual.referenceVersions == prompt.recipe.referenceVersions &&
                            event.audit.references == prompt.recipe.references.map { reference ->
                                com.mozhi.reader.ai.media.ImageReferenceAudit(reference.assetId, reference.kind, reference.strength)
                            }) {
                            "底层请求与审核配方不同，已阻止发送，请重新分析。"
                        }
                        checked = true
                    }
                    is ImageGenerationEvent.Phase -> if (event.phase == ImageGenerationPhase.Requesting) {
                        check(checked) { "请求尚未核对，已阻止发送。" }
                        beforeSend()
                        resolve(input)
                        onSending()
                    }
                    else -> Unit
                }
            }) {
                media.generateIllustration(input.bookId, input.chapterIndex, first.startOffset,
                    passages.joinToString("\n…\n") { it.text }, prompt.positive, null,
                    textAnchorJson = shotAnchor(input, shot), persist = false,
                    beforePaidRequest = { beforeSend(); resolve(input); true }, recipe = prompt.recipe,
                    size = prompt.recipe.size, castKeys = prompt.recipe.cast.map { it.characterKey },
                    resolvedClient = keyResolved,
                    authorizedScope = ReadingScope.upto(input.chapterIndex, input.authorizedEndOffsets.getValue(input.chapterIndex)),
                    allowPaidRequest = true, allowRotatedChannel = isRotatedScheme)
            }
        }
        return entity.toSessionAsset()
    }

    override suspend fun adopt(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset,
        replaceAssetId: Long?): SessionAsset {
        val passages = input.passages.filter { it.id in shot.passageIds }
        val offset = passages.minOf { it.startOffset }
        val replace = replaceAssetId?.let { id ->
            illustrations.observeForReader(input.bookId).first().firstOrNull {
                it.id == id && it.chapterIndex == input.chapterIndex && it.charOffset == offset &&
                    it.textAnchorJson == shotAnchor(input, shot)
            } ?: error("正文引用已变化，请重新核对替换位置。")
        }
        if (asset.assetId != null) {
            val formal = illustrations.get(asset.assetId) ?: error("历史正式资产不存在。")
            require(formal.bookId == input.bookId && formal.imagePath == asset.path && formal.recipeJson == asset.recipeJson) {
                "历史版本资产已变化，请重新核对。"
            }
            requireNotNull(replace) { "当前采用引用不存在，不能切换历史版本。" }
            return illustrations.switchReaderReference(replace, formal.id).toSessionAsset()
        }
        val recipe = com.mozhi.reader.ai.media.ImageRecipeCodec.decode(asset.recipeJson) ?: error("候选配方不可读取。")
        val candidate = IllustrationEntity(bookId = input.bookId, chapterIndex = input.chapterIndex,
            charOffset = offset, textAnchorJson = shotAnchor(input, shot), sourceText = passages.joinToString("\n…\n") { it.text },
            prompt = recipe.promptOverride, castKeys = sessionJson.encodeToString(recipe.cast.map { it.characterKey }),
            imagePath = asset.path, mediaType = asset.mediaType, pixelWidth = asset.width, pixelHeight = asset.height,
            recipeJson = asset.recipeJson, createdAt = System.currentTimeMillis())
        return illustrations.keepStudioCandidate(candidate, replace = replace).toSessionAsset()
    }

    override suspend fun assetExists(asset: SessionAsset): Boolean = withContext(Dispatchers.IO) {
        File(asset.path).let { it.isFile && it.length() > 0 }
    }

    override suspend fun confirmAdoption(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset): Boolean {
        val entity = asset.assetId?.let { illustrations.get(it) } ?: return false
        val offset = input.passages.filter { it.id in shot.passageIds }.minOf { it.startOffset }
        val readerImages = illustrations.observeForReader(input.bookId).first()
        return entity.bookId == input.bookId && entity.imagePath == asset.path &&
            entity.recipeJson == asset.recipeJson && readerImages.any {
                it.id == entity.id &&
                it.chapterIndex == input.chapterIndex && it.charOffset == offset && it.textAnchorJson == shotAnchor(input, shot)
            }
    }
}

@Serializable
private data class SplitResponse(val shots: List<SplitShot> = emptyList())
@Serializable
private data class SplitShot(val passageIds: List<String> = emptyList(), val summary: String = "",
    val framing: String = "", val characters: List<String> = emptyList())

internal fun parseSplitProposals(input: GenerationSessionInput, passages: List<SelectedPassage>, result: String): List<ProposedShot> {
    val raw = extractJsonPayload(result)
    val shots = runCatching { sessionJson.decodeFromString<SplitResponse>(raw) }.getOrNull()?.shots?.takeIf { it.isNotEmpty() }
        ?: runCatching { sessionJson.decodeFromString<List<SplitShot>>(raw) }.getOrNull()
        ?: emptyList()
    require(shots.isNotEmpty() && shots.size <= 16) { "分镜结果为空或过多，请重试。" }
    val passageIds = passages.map { it.id }.toSet()
    val characterKeys = input.characterSnapshot.map { it.key }.toSet()
    val proposals = shots.map { shot ->
        require(shot.passageIds.isNotEmpty() && shot.passageIds.all { it in passageIds }) { "分镜引用了未选择的选段，请重试。" }
        require(shot.characters.all { it in characterKeys }) { "分镜包含未绑定角色，请重试。" }
        val framing = shot.framing.takeIf { it in setOf("close_up", "upper_body", "full_body", "wide_shot") }.orEmpty()
        ProposedShot(shot.passageIds.distinct(), shot.summary.trim().take(200), framing, shot.characters.distinct())
    }
    require(proposals.flatMap { it.passageIds }.toSet() == passageIds) { "分镜没有覆盖全部选段，请重试。" }
    require(proposals.sumOf { it.passageIds.size } == passageIds.size) { "首版不支持把同一选段拆进多个镜头，请调整选段后重试。" }
    return proposals
}

internal fun shotAnchor(input: GenerationSessionInput, shot: PlannedShot): String {
    val passages = input.passages.filter { it.id in shot.passageIds }
    val first = passages.minBy { it.startOffset }
    require(input.passages.size == 1 || first.stableAnchor.isNotBlank()) { "多选段镜头须由总控传入各选段稳定锚点。" }
    return first.stableAnchor.ifBlank { input.stableAnchor }
}

private fun IllustrationEntity.toSessionAsset() = SessionAsset(imagePath, id.takeIf { it > 0 }, mediaType,
    pixelWidth, pixelHeight, recipeJson, createdAt)
