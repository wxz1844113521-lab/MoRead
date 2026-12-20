package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.ThinkingBlockStripper
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.client.httpStatusCodeOf
import com.mozhi.reader.ai.client.ImageClientSupport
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
class ImagePromptComposer @Inject constructor(
    private val clientFactory: AiClientFactory,
    private val imageSettings: ImageApiSettingsStore
) {
    suspend fun revise(
        currentPrompt: String,
        advice: String,
        planSettings: ImageApiSettings? = null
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
        val result = requestPrompt(listOf(
            ChatMessage(ChatRole.SYSTEM, system),
            ChatMessage(ChatRole.USER, "Current prompt:\n$prompt\n\nRequested changes:\n$changes")
        )).trim()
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
            )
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

    suspend fun translateToChinese(englishPrompt: String): String {
        val clean = englishPrompt.trim()
        require(clean.isNotEmpty()) { "生图提示词不能为空" }
        val result = requestPrompt(listOf(
            ChatMessage(ChatRole.SYSTEM, "Translate the image prompt into concise Simplified Chinese. Preserve all visual details, names, quantities and relationships. Output only the Chinese prompt."),
            ChatMessage(ChatRole.USER, clean)
        )).trim()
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

    /** 生图专用模型优先；未分配时兼容旧的主对话、翻译和批量任务分配。 */
    private suspend fun requestPrompt(messages: List<ChatMessage>): String {
        val attempted = mutableSetOf<Pair<Long, String>>()
        var rejected: AiClientException.PromptPreparation? = null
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
                    chat.client,
                    messages,
                    chat.options.copy(reasoning = null)
                )
                return ThinkingBlockStripper.strip(raw).trim()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is IllegalArgumentException) throw error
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
