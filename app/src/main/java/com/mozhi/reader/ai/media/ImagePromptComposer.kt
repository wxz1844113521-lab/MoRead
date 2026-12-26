package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.ThinkingBlockStripper
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.client.httpStatusCodeOf
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.UncensoredPromptBudgetGuard
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.usesNovelAiDialect
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

enum class ImagePromptFormat { NATURAL_LANGUAGE, NOVELAI_DANBOORU }

/**
 * 把选段或 Agent 给出的画面意图统一改写为当前生图后端真正需要的提示词方言。
 * NovelAI 使用英文 Danbooru tags；其它后端使用紧凑的英文自然语言提示词。
 */
@Singleton
class ImagePromptComposer private constructor(
    private val clientFactory: AiClientFactory,
    private val imageSettings: ImageApiSettingsStore,
    private val promptClientResolver: IllustrationPromptClientResolver?,
    @Suppress("UNUSED_PARAMETER") testMarker: Boolean
) {
    @Inject
    constructor(
        clientFactory: AiClientFactory,
        imageSettings: ImageApiSettingsStore,
        promptClientResolver: IllustrationPromptClientResolver
    ) : this(clientFactory, imageSettings, promptClientResolver, false)

    constructor(
        clientFactory: AiClientFactory,
        imageSettings: ImageApiSettingsStore
    ) : this(clientFactory, imageSettings, null, true)

    suspend fun revise(
        currentPrompt: String,
        advice: String,
        planSettings: ImageApiSettings? = null
    ): String = revise(currentPrompt, advice, planSettings, preferUncensored = false)

    suspend fun revise(
        currentPrompt: String,
        advice: String,
        planSettings: ImageApiSettings?,
        preferUncensored: Boolean
    ): String {
        val prompt = currentPrompt.trim()
        val changes = advice.trim()
        require(prompt.isNotEmpty()) { "生图提示词不能为空" }
        require(changes.isNotEmpty()) { "请先填写修改意见" }
        val settings = planSettings ?: imageSettings.current()
        val target = formatFor(settings)
        val system = systemInstruction(target, custom = settings.promptAssistant,
            backendSystemPrompt = settings.systemPrompt.takeIf {
                target == ImagePromptFormat.NOVELAI_DANBOORU
            }.orEmpty()) + "\n\nRevise the current prompt according to the user's change request. Preserve all unchanged characters, scene facts and visual style. Do not add events beyond the source scene. Output only the complete replacement prompt in the required format."
        val result = requestPrompt(
            listOf(
                ChatMessage(ChatRole.SYSTEM, system),
                ChatMessage(ChatRole.USER, "Current prompt:\n$prompt\n\nRequested changes:\n$changes")
            ),
            preferUncensored = preferUncensored
        ).trim()
        return when (target) {
            ImagePromptFormat.NATURAL_LANGUAGE -> result.takeIf(String::isNotBlank)?.also {
                require(!it.containsHan()) { "对话模型没有返回英文提示词" }
            } ?: throw AiClientException.Empty()
            ImagePromptFormat.NOVELAI_DANBOORU -> validatedDanbooruTags(result)
        }
    }

    suspend fun compose(
        source: String,
        format: ImagePromptFormat? = null,
        negative: Boolean = false,
        planSettings: ImageApiSettings? = null
    ): String = compose(source, format, negative, planSettings, preferUncensored = false)

    suspend fun compose(
        source: String,
        format: ImagePromptFormat?,
        negative: Boolean,
        planSettings: ImageApiSettings?,
        preferUncensored: Boolean
    ): String {
        val clean = source.trim()
        require(clean.isNotEmpty()) { "生图提示词不能为空" }
        val settings = planSettings ?: imageSettings.current()
        val target = format ?: formatFor(settings)
        if (!clean.containsHan()) {
            if (target == ImagePromptFormat.NATURAL_LANGUAGE) return clean
            normalizeDanbooruTags(clean)
                .takeIf(::isDanbooruTagList)
                ?.let { return it }
        }
        val result = requestPrompt(
            listOf(
                ChatMessage(
                    ChatRole.SYSTEM,
                    systemInstruction(
                        format = target,
                        custom = settings.promptAssistant,
                        negative = negative,
                        backendSystemPrompt = settings.systemPrompt.takeIf {
                            target == ImagePromptFormat.NOVELAI_DANBOORU
                        }.orEmpty()
                    )
                ),
                ChatMessage(ChatRole.USER, clean)
            ),
            preferUncensored = preferUncensored
        ).trim()
        return when (target) {
            ImagePromptFormat.NATURAL_LANGUAGE ->
                result.takeIf(String::isNotBlank)?.also {
                    require(!it.containsHan()) {
                        "对话模型没有把提示词转换成英文，请检查自定义提示词助手的要求"
                    }
                } ?: throw AiClientException.Empty()
            ImagePromptFormat.NOVELAI_DANBOORU -> validatedDanbooruTags(result)
        }
    }

    suspend fun currentFormat(): ImagePromptFormat = formatFor(imageSettings.current())

    suspend fun translateToChinese(englishPrompt: String): String =
        translateToChinese(englishPrompt, preferUncensored = false)

    suspend fun translateToChinese(englishPrompt: String, preferUncensored: Boolean): String {
        val clean = englishPrompt.trim()
        require(clean.isNotEmpty()) { "生图提示词不能为空" }
        val result = requestPrompt(
            listOf(
                ChatMessage(ChatRole.SYSTEM, "Translate the image prompt into concise Simplified Chinese. Preserve all visual details, names, quantities and relationships. Output only the Chinese prompt."),
                ChatMessage(ChatRole.USER, clean)
            ),
            preferUncensored = preferUncensored
        ).trim()
        require(result.isNotBlank() && result.containsHan()) { "未能翻译成中文" }
        return result
    }

    private fun formatFor(settings: ImageApiSettings): ImagePromptFormat {
        return if (settings.configured && settings.usesNovelAiDialect()) {
            ImagePromptFormat.NOVELAI_DANBOORU
        } else {
            ImagePromptFormat.NATURAL_LANGUAGE
        }
    }

    /**
     * When [preferUncensored] is true and an uncensored model is configured, tries it first with
     * budget protection and smoothly falls back to IMAGE_PROMPT -> CHAT -> TRANSLATION -> CHEAP.
     * Primary-role ContentFiltered errors also retry once on the uncensored model if enabled.
     */
    private suspend fun requestPrompt(
        messages: List<ChatMessage>,
        preferUncensored: Boolean = false
    ): String {
        val attempted = mutableSetOf<Pair<Long, String>>()
        var rejected: AiClientException.PromptPreparation? = null
        val uncensored = runCatching { promptClientResolver?.resolveUncensoredClientOrNull() }.getOrNull()
        val uncensoredMessages = if (uncensored != null) {
            UncensoredPromptBudgetGuard.fitWithinCharLimit(messages).messages
        } else {
            messages
        }
        if (preferUncensored && uncensored != null && attempted.add(uncensored.provider.id to uncensored.modelName)) {
            try {
                val raw = ChatStreamSupport.chatStreamingWithRetry(
                    uncensored.client, uncensoredMessages, uncensored.options.copy(reasoning = null)
                )
                return ThinkingBlockStripper.strip(raw).trim()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is IllegalArgumentException) throw error
                rejected = AiClientException.PromptPreparation(uncensored.provider.name, uncensored.modelName, error)
            }
        }
        for (role in listOf(ModelRole.IMAGE_PROMPT, ModelRole.CHAT, ModelRole.TRANSLATION, ModelRole.CHEAP)) {
            val chat = try {
                clientFactory.forRole(role)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            if (!attempted.add(chat.provider.id to chat.modelName)) continue
            try {
                val raw = ChatStreamSupport.chatStreamingWithRetry(
                    chat.client, messages, chat.options.copy(reasoning = null)
                )
                return ThinkingBlockStripper.strip(raw).trim()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is IllegalArgumentException) throw error
                if (error is AiClientException.ContentFiltered && uncensored != null) {
                    val autoFallback = runCatching {
                        promptClientResolver?.currentSettings()?.autoFallbackOnContentFilter == true
                    }.getOrDefault(false)
                    if (autoFallback && attempted.add(uncensored.provider.id to uncensored.modelName)) {
                        val raw = ChatStreamSupport.chatStreamingWithRetry(
                            uncensored.client, uncensoredMessages, uncensored.options.copy(reasoning = null)
                        )
                        return ThinkingBlockStripper.strip(raw).trim()
                    }
                }
                val failure = AiClientException.PromptPreparation(chat.provider.name, chat.modelName, error)
                val statusCode = httpStatusCodeOf(error)
                val shouldTryAlternateRole = error is AiClientException.InvalidKey ||
                    statusCode in setOf(401, 403) ||
                    (statusCode != null && statusCode in 500..599)
                if (!shouldTryAlternateRole) throw failure
                if (rejected == null) rejected = failure
            }
        }
        rejected?.let { throw it }
        throw AiClientException.Unsupported(
            "需要先分配生图提示词或对话模型才能整理生图提示词。请到「设置 → AI 服务 → 模型分配 → 生图提示词」选择一个可用模型；" +
                "也可以直接在生图面板手动填写英文 tags"
        )
    }

    companion object {
        internal fun systemInstruction(
            format: ImagePromptFormat,
            custom: String = "",
            negative: Boolean = false,
            backendSystemPrompt: String = ""
        ): String {
            val base = when (format) {
                ImagePromptFormat.NATURAL_LANGUAGE ->
                    "You are a novel illustration prompt editor. Output one concise English image-generation prompt only. " +
                        "Preserve the supplied characters and scene, and specify composition, lighting, atmosphere and visual style. " +
                        "Do not add later plot events. No explanation, Markdown, captions, text or watermark."
                ImagePromptFormat.NOVELAI_DANBOORU -> if (negative) {
                    "Translate the supplied negative constraints into NovelAI-compatible English Danbooru negative tags. " +
                        "Output only comma-separated negative tags. Do not add positive quality tags or describe a scene. " +
                        "No Chinese, sentences, explanation, Markdown, captions or text."
                } else {
                    "Convert the supplied novel scene into NovelAI-compatible English Danbooru tags. " +
                        "Output only comma-separated tags, ordered as quality, subject count, characters, appearance/action, setting, " +
                        "composition, lighting and style. Use underscores for multi-word Danbooru tags when appropriate. " +
                        "No Chinese, sentences, explanation, Markdown, captions, text or watermark."
                }
            }
            val assistantExtra = custom.trim().take(MAX_CUSTOM_INSTRUCTION_CHARS)
            val backendExtra = backendSystemPrompt.trim().take(MAX_CUSTOM_INSTRUCTION_CHARS)
            if (assistantExtra.isEmpty() && backendExtra.isEmpty()) return base
            return buildString {
                append(base)
                if (assistantExtra.isNotEmpty()) {
                    append("\n\nAdditional direction for the prompt-writing assistant. Follow it when choosing wording, framing and mood, ")
                    append("but never change the required output format or add explanations:\n")
                    append(assistantExtra)
                }
                if (backendExtra.isNotEmpty()) {
                    append("\n\nAdditional system prompt for this NovelAI image plan. Use it while selecting and ordering tags, ")
                    append("while preserving the required comma-separated output format and avoiding explanations:\n")
                    append(backendExtra)
                }
            }
        }

        internal fun normalizeDanbooruTags(value: String): String {
            val cleaned = ThinkingBlockStripper.strip(value)
                .replace("```", "")
                .lineSequence()
                .map { it.trim().removePrefix("Tags:").removePrefix("tags:").trim() }
                .filter(String::isNotBlank)
                .joinToString(", ")
            return ImageClientSupport.splitWeightAwareTags(cleaned)
                .map { it.trim().trimEnd('.', ';') }
                .filter(String::isNotBlank)
                .distinct()
                .joinToString(", ")
        }

        private fun isDanbooruTagList(tags: String): Boolean =
            tags.isNotBlank() && !tags.containsHan() && (',' in tags || tags.none(Char::isWhitespace))

        private fun validatedDanbooruTags(value: String): String {
            val tags = ImageClientSupport.sanitizeEnglishTags(normalizeDanbooruTags(value))
            require(isDanbooruTagList(tags)) {
                "NovelAI 需要英文 Danbooru tags；请先分配主对话模型用于转换提示词"
            }
            return tags
        }

        private const val MAX_CUSTOM_INSTRUCTION_CHARS = 6_000
    }
}
