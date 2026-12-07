package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.core.database.entity.ModelRole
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
    suspend fun compose(
        source: String,
        format: ImagePromptFormat? = null,
        negative: Boolean = false
    ): String {
        val clean = source.trim()
        require(clean.isNotEmpty()) { "生图提示词不能为空" }
        val target = format ?: currentFormat()
        if (!clean.containsHan()) {
            if (target == ImagePromptFormat.NATURAL_LANGUAGE) return clean
            normalizeDanbooruTags(clean)
                .takeIf(::isDanbooruTagList)
                ?.let { return it }
        }
        val custom = imageSettings.current().promptAssistant
        val chat = resolvePromptChat()
        return try {
            val result = chat.client.chat(
                messages = listOf(
                    ChatMessage(ChatRole.SYSTEM, systemInstruction(target, custom, negative)),
                    ChatMessage(ChatRole.USER, clean)
                ),
                options = chat.options.copy(reasoning = null)
            ).trim()
            when (target) {
                ImagePromptFormat.NATURAL_LANGUAGE ->
                    result.takeIf(String::isNotBlank)?.also {
                        require(!it.containsHan()) {
                            "对话模型没有把提示词转换成英文，请检查自定义提示词助手的要求"
                        }
                    } ?: throw AiClientException.Empty()
                ImagePromptFormat.NOVELAI_DANBOORU -> validatedDanbooruTags(result)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (error is AiClientException || error is IllegalArgumentException) throw error
            throw AiClientException.Unsupported(
                "自动转换英文生图提示词失败：${error.message ?: error.javaClass.simpleName}；请检查对话模型是否可用"
            )
        }
    }

    suspend fun currentFormat(): ImagePromptFormat {
        val settings = imageSettings.current()
        return if (settings.configured && settings.usesNovelAiDialect()) {
            ImagePromptFormat.NOVELAI_DANBOORU
        } else {
            ImagePromptFormat.NATURAL_LANGUAGE
        }
    }

    /** 优先主对话，其次阅读翻译与批量任务；它们都是 chat 模型，能胜任英文改写。 */
    private suspend fun resolvePromptChat(): ResolvedChatClient {
        for (role in listOf(ModelRole.CHAT, ModelRole.TRANSLATION, ModelRole.CHEAP)) {
            try {
                return clientFactory.forRole(role)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
            }
        }
        throw AiClientException.Unsupported(
            "需要先分配对话模型才能把中文转换成英文生图提示词。请到「设置 → AI 服务 → 模型分配 → 主对话」选择一个可用模型；" +
                "也可以直接在生图面板手动填写英文 tags"
        )
    }

    companion object {
        internal fun systemInstruction(
            format: ImagePromptFormat,
            custom: String = "",
            negative: Boolean = false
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
            val extra = custom.trim().take(MAX_CUSTOM_INSTRUCTION_CHARS)
            return if (extra.isEmpty()) base else buildString {
                append(base)
                append("\n\nAdditional direction from the reader. Follow it when choosing wording, framing and mood, ")
                append("but never change the required output format or add explanations:\n")
                append(extra)
            }
        }

        internal fun normalizeDanbooruTags(value: String): String = value
            .replace("```", "")
            .lineSequence()
            .map { it.trim().removePrefix("Tags:").removePrefix("tags:").trim() }
            .filter(String::isNotBlank)
            .joinToString(", ")
            .split(',')
            .map { it.trim().trimEnd('.', ';') }
            .filter(String::isNotBlank)
            .distinct()
            .joinToString(", ")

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
