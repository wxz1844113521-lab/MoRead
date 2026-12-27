package com.mozhi.reader.ai.media

import android.content.Context
import android.graphics.BitmapFactory
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.novel.workbenchSize
import com.mozhi.reader.ai.novel.workbenchAssetSize
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.di.ApplicationScope
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationParameters
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import com.mozhi.reader.core.media.ImageMetadataWriter
import com.mozhi.reader.core.media.ImageStorageSettingsStore
import com.mozhi.reader.core.media.ImageStorageTranscoder
import com.mozhi.reader.core.media.isNovelAiDialectModel
import com.mozhi.reader.core.media.isSfwOnly
import com.mozhi.reader.core.media.permitsInActiveRotation
import com.mozhi.reader.core.speech.SpeechCacheStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext

/** Agent 与划线菜单共用的媒体落盘服务。 */
@Singleton
class AiMediaGenerationService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clientFactory: AiClientFactory,
    private val imagePromptComposer: ImagePromptComposer,
    private val illustrations: IllustrationRepository,
    private val speechCache: SpeechCacheStore,
    private val imageConsistency: com.mozhi.reader.core.library.ImageConsistencyRepository,
    private val storageSettings: ImageStorageSettingsStore,
    private val imageApiSettings: ImageApiSettingsStore,
    private val executionSettings: IllustrationExecutionSettingsStore,
    @ApplicationScope applicationScope: CoroutineScope
) {
    private val sharedSpeechGenerations =
        SharedGenerationRegistry<String, CachedSpeech>(applicationScope)
    private val automaticRotation = SharedImageChannelRotation.instance
    internal suspend fun currentDispatchSettings() = imageApiSettings.currentGenerationDispatchSettings()
    internal suspend fun currentImageConcurrency() = executionSettings.current().imageConcurrency
    internal fun imageSettingsStore() = imageApiSettings

    /** 生图出口此刻能不能用（已配置且拿得到 Key）。只查配置，不发请求。 */
    suspend fun illustrationBackendReady(): Boolean = try {
        clientFactory.imageGeneration()
        true
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    /** Whether the currently selected image model accepts an input image for editing. */
    suspend fun readerImageCapabilities(): ImageCapabilities = try {
        val model = imageApiSettings.categoryPresetId(com.mozhi.reader.core.media.ImagePurpose.INLINE)
        (model?.let { clientFactory.imageGeneration(it) } ?: clientFactory.imageGeneration()).client.capabilities
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ImageCapabilities()
    }

    /** The explicit Keep action is the only path from the hidden preview directory into Room. */
    suspend fun keepSelectionIllustration(candidate: IllustrationEntity): IllustrationEntity =
        illustrations.keepStudioCandidate(candidate)

    suspend fun discardSelectionCandidate(bookId: Long, imagePath: String) =
        illustrations.discardStudioCandidate(bookId, imagePath)

    suspend fun billingDecision(requestedSize: String? = null): ImageBillingDecision =
        imageApiSettings.current().billingDecision(requestedSize)

    suspend fun billingDecision(
        requestedSize: String? = null,
        resolved: com.mozhi.reader.ai.client.ResolvedImageGeneration
    ): ImageBillingDecision =
        (resolved.settings ?: imageApiSettings.current()).billingDecision(requestedSize)

    suspend fun revisePrompt(currentPrompt: String, advice: String, style: StyleSpec? = null): String =
        imagePromptComposer.revise(currentPrompt, advice, style?.let { preset ->
            imageApiSettings.current().copy(promptAssistant = preset.conversionInstruction, systemPrompt = preset.legacySystemInstruction) })

    suspend fun composeImagePrompt(chinesePrompt: String, style: StyleSpec? = null): String =
        imagePromptComposer.compose(chinesePrompt, planSettings = style?.let { preset ->
            imageApiSettings.current().copy(promptAssistant = preset.conversionInstruction, systemPrompt = preset.legacySystemInstruction) })

    suspend fun translateImagePrompt(englishPrompt: String): String = imagePromptComposer.translateToChinese(englishPrompt)

    internal suspend fun freezeEditPrompt(prompt: String, advice: String, tags: Boolean, api: ImageApiSettings, style: StyleSpec): String =
        resolveImageEditPrompt(prompt, advice, tags) { current, changes -> imagePromptComposer.revise(current, changes,
            api.copy(promptAssistant = style.conversionInstruction, systemPrompt = style.legacySystemInstruction)) }

    /**
     * 统一生图费用边界。后台任务遇到已知或未知付费档时暂停。
     * 返回的 effectiveSize 必须传回生成服务，保证中转站和官方端点都先经过本地钳位。
     */
    suspend fun authorizeImageRequest(
        requestedSize: String? = null,
        @Suppress("UNUSED_PARAMETER") allowPaidRequest: Boolean = false,
        automation: Boolean = false,
        resolved: com.mozhi.reader.ai.client.ResolvedImageGeneration? = null
    ): ImageBillingDecision {
        val decision = resolved?.let { billingDecision(requestedSize, it) }
            ?: billingDecision(requestedSize)
        if (decision.pausesAutomation && automation) {
            throw IllegalStateException(context.getString(R.string.image_billing_automation_paused, decision.summary))
        }
        return decision
    }

    suspend fun generateIllustration(
        bookId: Long,
        chapterIndex: Int?,
        charOffset: Int?,
        sourceText: String,
        prompt: String,
        personaId: Long?,
        textAnchorJson: String = "",
        persist: Boolean = true,
        beforePaidRequest: suspend () -> Boolean = { true },
        beforePersist: suspend () -> Unit = {},
        recipe: ImageRecipe? = null,
        /** 期望尺寸（如 1536x1024 横版、1024x1536 竖版）；null 用生图服务的默认。 */
        size: String? = null,
        /** 显式指定参与出图的人物 key，跳过二次模型猜人并直接注入其定妆参考图。 */
        castKeys: List<String>? = null,
        /** 分发调度已解析的渠道；为空时保持原来的当前渠道行为。 */
        resolvedClient: com.mozhi.reader.ai.client.ResolvedImageGeneration? = null,
        /** Explicit workbench scope captured when the user plans this task. */
        authorizedScope: com.mozhi.reader.core.retrieval.ReadingScope? = null,
        /** Background automation must authorize the final resolved lane, including fixed single-lane jobs. */
        automation: Boolean = false,
        /** Kept for decoding/compatibility with older callers; manual generation no longer requires confirmation. */
        @Suppress("UNUSED_PARAMETER") allowPaidRequest: Boolean = false,
        /** One-shot source image for providers with native image-to-image support. Never added to the image library. */
        inputImagePath: String? = null,
        imageEditAdvice: String = "", redrawStrength: Float? = null,
        /** 局部重绘蒙版（白=重绘）；仅在图生图有原图时生效。 */
        maskPath: String? = null,
        /** True when [NovelAiSessionGateway] already verified primary hash and picked a compatible rotated scheme. */
        allowRotatedChannel: Boolean = false
    ): IllustrationEntity {
        observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Preparing))
        val cleanPrompt = prompt.trim()
        val cleanSource = sourceText.trim()
        require(cleanPrompt.isNotEmpty()) { "生图提示词不能为空" }
        val editInstruction = imageEditAdvice.trim().take(2_000)
        check(beforePaidRequest()) { "生成条件已改变" }
        val categoryId = if (recipe == null && resolvedClient == null && !automation)
            imageApiSettings.categoryPresetId(com.mozhi.reader.core.media.ImagePurpose.INLINE) else null
        val initialClient = resolvedClient ?: categoryId?.let { clientFactory.imageGeneration(it) }
        val initialApi = initialClient?.settings ?: imageApiSettings.current()
        val plannedRecipe = recipe ?: imageConsistency.plan(
            bookId,
            chapterIndex,
            cleanSource,
            castKeys = castKeys,
            size = initialApi.effectiveSizeFor(size),
            generationPresetId = categoryId
        )
        check(plannedRecipe.planStatus != ImagePlanStatus.DEGRADED_FALLBACK) {
            "场景整理失败，已阻止生图请求。请检查提示词模型配置后重新整理场景。"
        }
        val dispatch = imageApiSettings.currentGenerationDispatchSettings()
        val automaticDispatch = plannedRecipe.automaticRouting && dispatch.enabled
        check(!(plannedRecipe.automaticRouting && resolvedClient != null && !dispatch.enabled)) {
            context.getString(R.string.image_routing_blocked)
        }
        var usedFallbackChannel = false
        val resolved = if (automaticDispatch && resolvedClient == null && !plannedRecipe.generationChannelBound) {
            val candidates = ImageGenerationChannelResolver(clientFactory, imageApiSettings).resolve(dispatch,
                plannedRecipe.generationChannelRequirements().copy(imageToImage = inputImagePath != null))
            candidates.firstOrNull()?.resolved ?: clientFactory.imageGeneration().also { fallback ->
                check(!plannedRecipe.nsfw || !(fallback.settings ?: initialApi).isSfwOnly) { context.getString(R.string.image_routing_sfw_blocked) }
                usedFallbackChannel = true
            }
        } else initialClient ?: plannedRecipe.generationChannelPresetId?.let { clientFactory.imageGeneration(it) } ?: clientFactory.imageGeneration()
        val effectiveAutoDispatch = automaticDispatch && !usedFallbackChannel
        check(allowRotatedChannel || plannedRecipe.generationChannelConfigHash.isBlank() ||
            resolved.matchesSavedConfigurationHash(plannedRecipe.generationChannelConfigHash)) {
            context.getString(R.string.image_routing_blocked)
        }
        val serviceApi = resolved.settings ?: initialApi
        val frozen = plannedRecipe.generation
        val api = serviceApi.copy(steps = frozen?.steps ?: serviceApi.steps, sampler = frozen?.sampler ?: serviceApi.sampler,
            scale = frozen?.scale ?: serviceApi.scale, aspectRatio = frozen?.aspectRatio ?: serviceApi.aspectRatio,
            resolution = frozen?.resolution ?: serviceApi.resolution)
        observeImageGeneration(ImageGenerationEvent.Channel(resolved.label, api.model))
        check(!plannedRecipe.nsfw || !api.isSfwOnly) { context.getString(R.string.image_routing_sfw_blocked) }
        val requestedSize = if (plannedRecipe.automaticRouting) api.workbenchSize(size ?: plannedRecipe.size.orEmpty()).ifBlank {
            api.workbenchSize(api.provider.workbenchAssetSize(plannedRecipe.purpose.name).orEmpty())
        } else size ?: plannedRecipe.size
        val effectiveSize = api.effectiveSizeFor(requestedSize)
        val authorizedSize = authorizeImageRequest(effectiveSize, automation = automation,
            resolved = resolved.copy(settings = api)).effectiveSize
            .takeIf(String::isNotBlank) ?: effectiveSize
        val sampling = api.provider in setOf(com.mozhi.reader.core.media.ImageApiProvider.NOVELAI,
            com.mozhi.reader.core.media.ImageApiProvider.SD_WEBUI) || com.mozhi.reader.core.media.isNovelAiDialectModel(api.model)
        val actualRecipe = plannedRecipe.copy(
            editStrength = redrawStrength?.coerceIn(0f, 1f) ?: plannedRecipe.editStrength,
            generation = RecipeGenerationParameters(api.effectiveSteps().takeIf { sampling },
                (frozen?.sampler ?: api.sampler).takeIf { sampling && it.isNotBlank() },
                (frozen?.scale ?: api.scale).takeIf { sampling },
                api.aspectRatio.takeIf(String::isNotBlank), api.resolution.takeIf(String::isNotBlank)),
            size = authorizedSize.takeIf(String::isNotBlank) ?: plannedRecipe.size,
            generationChannelPresetId = if (plannedRecipe.automaticRouting) resolved.presetId
                else resolved.presetId ?: plannedRecipe.generationChannelPresetId,
            backend = if (plannedRecipe.automaticRouting) resolved.label else plannedRecipe.backend,
            generationChannelBound = true,
            seed = plannedRecipe.seed.takeIf { resolved.client.capabilities.seed || !plannedRecipe.seedIsAutomatic }
        )
        val activePresetId = imageApiSettings.current().activePresetId
        check(dispatch.permitsInActiveRotation(resolved.presetId, actualRecipe.purpose, actualRecipe.nsfw, effectiveAutoDispatch, api.isSfwOnly, activePresetId)) { context.getString(R.string.image_routing_blocked) }
        imageConsistency.validateRecipe(bookId, actualRecipe, chapterIndex, authorizedScope)
        // 分发到同一模型族的不同中转渠道时，后端 label 不同但请求方言一致；配方仍可按目标能力重新组装。
        require(actualRecipe.backend.isBlank() || actualRecipe.backend == resolved.label ||
            actualRecipe.backend.substringBefore(' ').equals(resolved.label.substringBefore(' '), ignoreCase = true)) {
            "生图服务已更换，请重新调整配方"
        }
        check(beforePaidRequest()) { "生成条件已改变" }
        val requestRecipe = if (inputImagePath == null) actualRecipe else {
            require(resolved.client.capabilities.imageToImage) { "当前生图模型不支持图生图" }
            actualRecipe.copy(cast = emptyList(), references = emptyList())
        }
        var request = imageConsistency.request(
            requestRecipe, resolved.client, bookId, planSettings = api, allowVibeTransfers = (inputImagePath == null)
        ).copy(generation = actualRecipe.generation, redrawStrength = actualRecipe.editStrength ?: 0.6f)
        val maskBytes = if (inputImagePath != null && !maskPath.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                File(maskPath).takeIf { it.isFile && it.length() in 1..10L * 1024 * 1024 }?.readBytes()
            }
        } else null
        if (inputImagePath != null) request = request.withEditImage(inputImagePath, editInstruction,
            resolved.client.capabilities.tags, actualRecipe.editSourceVersion) { current, advice -> imagePromptComposer.revise(current, advice, api.copy(promptAssistant = actualRecipe.style.conversionInstruction,
                systemPrompt = actualRecipe.style.legacySystemInstruction)) }
        if (maskBytes != null) request = request.copy(mask = maskBytes)
        val audit = ImageRequestAudit(
            prompt = request.prompt,
            negative = request.negative,
            characterPrompts = request.characterPrompts,
            characterNegativePrompts = request.characterNegativePrompts,
            size = authorizedSize,
            seed = actualRecipe.seed,
            references = request.references.map { ref -> ImageReferenceAudit(
                ref.spec.assetId, ref.spec.kind, ref.spec.strength) },
            imageToImageInput = request.imageToImage,
            preparation = request.preparation,
            evidence = request.evidence
        )
        val frozenRecipe = actualRecipe.copy(promptOverride = request.prompt, savedAudit = null,
            editSourceVersion = if (request.imageToImage) actualRecipe.editSourceVersion ?: editFingerprint(request.references.single().bytes) else null,
            style = actualRecipe.style.copy(negative = request.negative), frozenCharacterPrompts = request.characterPrompts,
            characterNegativePrompts = request.characterNegativePrompts, exactRequest = true)
        observeImageGeneration(ImageGenerationEvent.Request(audit, frozenRecipe, resolved.copy(settings = api)))
        var sent = audit
        val generatedPrompt = request.prompt
        check(beforePaidRequest()) { "生成条件已改变" }
        val concurrency = executionSettings.current().imageConcurrency
        ImageGenerationLanes.setConcurrency(concurrency)
        val execSend: suspend (com.mozhi.reader.ai.client.ResolvedImageGeneration) -> ByteArray = { target ->
            ImageGenerationLanes.withLane(target) {
                check(beforePaidRequest()) { "生成条件已改变" }
                val latestDispatch = imageApiSettings.currentGenerationDispatchSettings()
                check(!automaticDispatch || latestDispatch.enabled) { context.getString(R.string.image_routing_blocked) }
                val latestApi = if (target.presetId != null) imageApiSettings.settingsForPreset(target.presetId) else imageApiSettings.current()
                val latestActiveId = if (target.presetId != null) imageApiSettings.current().activePresetId else latestApi?.activePresetId
                check(latestDispatch.permitsInActiveRotation(target.presetId, actualRecipe.purpose, actualRecipe.nsfw, effectiveAutoDispatch, latestApi?.isSfwOnly ?: target.settings?.isSfwOnly ?: api.isSfwOnly, latestActiveId)) { context.getString(R.string.image_routing_blocked) }
                if (actualRecipe.nsfw) {
                    val checkedLatestApi = latestApi ?: error(context.getString(R.string.image_routing_blocked))
                    check(!(target.settings?.isSfwOnly ?: api.isSfwOnly) && !checkedLatestApi.isSfwOnly) { context.getString(R.string.image_routing_sfw_blocked) }
                }
                ImageRequestTrace.request(target) {
                    observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Requesting))
                    val generated = captureImageWire({ wire -> sent = audit.copy(serializedByProvider = true,
                        wireProvider = wire.provider, wireFields = wire.fields) }) { target.client.generateImages(request).first() }
                    target.client.materializeImage(generated)
                }
            }
        }
        val shouldRotateAtSend = effectiveAutoDispatch && !plannedRecipe.generationChannelBound
        val bytes = if (resolvedClient != null) execSend(resolved) else ImageDispatchExecutor.executeAcrossSchemePool(
            clients = clientFactory, settingsStore = imageApiSettings, dispatch = dispatch.copy(enabled = shouldRotateAtSend),
            primaryPresetId = if (shouldRotateAtSend) plannedRecipe.generationChannelPresetId else resolved.presetId,
            primaryResolved = resolved,
            requirements = actualRecipe.generationChannelRequirements().copy(
                backend = if (shouldRotateAtSend) "" else resolved.label,
                imageToImage = inputImagePath != null
            ),
            globalConcurrency = concurrency, rotation = automaticRotation
        ) { _, keyResolved, _ -> execSend(keyResolved) }
        require(bytes.size <= MAX_MEDIA_BYTES) { "生成图片超过 30 MB，已取消保存" }
        val storage = storageSettings.current()
        observeImageGeneration(ImageGenerationEvent.Phase(ImageGenerationPhase.Persisting))
        beforePersist()
        return withContext(Dispatchers.IO) {
            val directory = File(context.filesDir, if (persist) "illustrations/$bookId" else "illustrations/$bookId/annotations").apply { mkdirs() }
            val stored = ImageStorageTranscoder.transcode(bytes, storage.quality)
            val output = File(
                directory,
                "illustration-${System.currentTimeMillis()}-${System.nanoTime()}.${stored.extension}"
            )
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(stored.bytes, 0, stored.bytes.size, bounds)
            val parameters = if (storage.writeParameters) ImageGenerationParameters.format(
                prompt = generatedPrompt,
                negative = request.negative,
                steps = actualRecipe.generation?.steps,
                sampler = actualRecipe.generation?.sampler.orEmpty(),
                scale = actualRecipe.generation?.scale,
                seed = actualRecipe.seed,
                width = bounds.outWidth,
                height = bounds.outHeight,
                model = resolved.label,
                engine = resolved.label.substringBefore(' ')
            ) else ""
            output.writeBytes(
                if (parameters.isNotBlank()) ImageMetadataWriter.write(stored.bytes, parameters)
                else stored.bytes
            )
            try {
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "生图服务返回的内容不是可识别的图片" }
                val asset = IllustrationEntity(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    charOffset = charOffset,
                    textAnchorJson = textAnchorJson,
                    sourceText = sourceText,
                    prompt = generatedPrompt,
                    imagePath = output.absolutePath,
                    mediaType = stored.mimeType,
                    pixelWidth = bounds.outWidth.coerceAtLeast(0),
                    pixelHeight = bounds.outHeight.coerceAtLeast(0),
                    createdByPersonaId = personaId,
                    recipeJson = frozenRecipe.copy(savedAudit = sent).encode(),
                    castKeys = kotlinx.serialization.json.JsonArray(actualRecipe.cast.map { kotlinx.serialization.json.JsonPrimitive(it.characterKey) }).toString(),
                    createdAt = System.currentTimeMillis()
                )
                if (!persist) File("${output.absolutePath}.recipe.json").writeText(asset.recipeJson)
                if (persist) illustrations.insert(asset) else asset
            } catch (error: Throwable) {
                output.delete()
                throw error
            }
        }
    }

    /** 同一模型、文本、音色和参数命中同一文件，不重复向厂商计费。 */
    suspend fun synthesizeSpeech(
        bookId: Long,
        text: String,
        voiceId: String? = null,
        speed: Float? = null,
        volume: Float? = null,
        pitch: Int? = null,
        format: String? = null,
        emotion: String? = null,
        instruction: String? = null,
        beforePaidRequest: suspend () -> Boolean = { true }
    ): CachedSpeech {
        val cleanText = text.trim().take(MAX_SPEECH_CHARS)
        require(cleanText.isNotEmpty()) { "朗读文本不能为空" }
        val resolved = clientFactory.mediaForRole(ModelRole.TTS)
        val key = speechCacheKey(
            resolved = resolved,
            text = cleanText,
            voiceId = voiceId,
            speed = speed,
            volume = volume,
            pitch = pitch,
            format = format,
            emotion = emotion,
            instruction = instruction
        )
        // 注册表 key 包含书籍：缓存目录按书隔离，不能把另一本文本相同的音频路径直接返回。
        return sharedSpeechGenerations.await("$bookId:$key") {
            withContext(Dispatchers.IO) {
                val directory = speechCache.directoryFor(bookId)
                directory.listFiles()?.firstOrNull { it.nameWithoutExtension == key }?.let {
                    // 命中即续命：容量淘汰按最后使用时间来，常听的段落不该被先删。
                    it.setLastModified(System.currentTimeMillis())
                    return@withContext CachedSpeech(
                        it.absolutePath,
                        mediaTypeForExtension(it.extension),
                        true
                    )
                }
                null
            } ?: run {
                check(beforePaidRequest()) { "生成条件已改变" }
                val generated = try {
                    withTimeout(TTS_SYNTHESIS_TIMEOUT_MS) {
                        resolved.client.synthesizeSpeech(
                            text = cleanText,
                            voice = voiceId,
                            responseFormat = format,
                            speed = speed,
                            volume = volume,
                            pitch = pitch,
                            emotion = emotion,
                            instruction = instruction
                        )
                    }
                } catch (timeout: TimeoutCancellationException) {
                    throw com.mozhi.reader.ai.client.AiClientException.Timeout()
                }
                require(generated.bytes.size <= MAX_MEDIA_BYTES) { "生成语音超过 30 MB，已取消缓存" }
                withContext(Dispatchers.IO) {
                    val directory = speechCache.directoryFor(bookId)
                    val output = File(directory, "$key.${audioExtension(generated.mediaType, format)}")
                    output.writeBytes(generated.bytes)
                    // 淘汰按全局容量而不是每本书的文件数：听一章长篇就能把文件名额用光，
                    // 而「60 个文件」到底占多少空间用户也无从判断。
                    speechCache.enforceBudget()
                    CachedSpeech(output.absolutePath, generated.mediaType, false)
                }
            }
        }
    }

    /** 只查本地语音缓存，不触发网络请求，也不刷新文件的淘汰时间。 */
    suspend fun peekCachedSpeech(
        bookId: Long,
        text: String,
        voiceId: String? = null,
        speed: Float? = null,
        volume: Float? = null,
        pitch: Int? = null,
        format: String? = null,
        emotion: String? = null,
        instruction: String? = null
    ): CachedSpeech? {
        val cleanText = text.trim().take(MAX_SPEECH_CHARS)
        if (cleanText.isEmpty()) return null
        val resolved = clientFactory.mediaForRole(ModelRole.TTS)
        val key = speechCacheKey(
            resolved = resolved,
            text = cleanText,
            voiceId = voiceId,
            speed = speed,
            volume = volume,
            pitch = pitch,
            format = format,
            emotion = emotion,
            instruction = instruction
        )
        return withContext(Dispatchers.IO) {
            speechCache.directoryFor(bookId)
                .listFiles()
                ?.firstOrNull { it.nameWithoutExtension == key }
                ?.let { CachedSpeech(it.absolutePath, mediaTypeForExtension(it.extension), true) }
        }
    }

    private fun speechCacheKey(
        resolved: com.mozhi.reader.ai.client.ResolvedMediaClient,
        text: String, voiceId: String?, speed: Float?, volume: Float?, pitch: Int?, format: String?, emotion: String?, instruction: String?
    ): String = SpeechCacheKey.build(
        resolved.provider.id, resolved.provider.baseUrl, resolved.provider.extraJson,
        resolved.model.id, resolved.model.modelName, resolved.model.extraJson,
        text, voiceId, speed, volume, pitch, format, emotion, instruction
    )

    private fun audioExtension(mediaType: String?, requested: String?): String = when {
        mediaType?.contains("ogg", true) == true || mediaType?.contains("opus", true) == true -> "ogg"
        mediaType?.contains("wav", true) == true || requested == "wav" -> "wav"
        mediaType?.contains("flac", true) == true || requested == "flac" -> "flac"
        mediaType?.contains("aac", true) == true || requested == "aac" -> "aac"
        else -> "mp3"
    }

    private fun mediaTypeForExtension(extension: String): String = when (extension.lowercase()) {
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "aac" -> "audio/aac"
        else -> "audio/mpeg"
    }

    private companion object {
        const val MAX_SPEECH_CHARS = 8_000
        const val MAX_MEDIA_BYTES = 30 * 1024 * 1024
        /** Fish 冷启动实测可超过 30 秒；留足余量，但绝不无限停留在“正在合成”。 */
        const val TTS_SYNTHESIS_TIMEOUT_MS = 120_000L
    }
}
