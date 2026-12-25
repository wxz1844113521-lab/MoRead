package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.ModelRole
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/**
 * Ensures Chinese-only character appearance descriptions are translated into concise English
 * Danbooru appearance tags once and cached, so [com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler]
 * never silently drops character DNA for English-only image models.
 */
internal object BuiltinCharacterDnaSupport {
    private val englishTagCache = ConcurrentHashMap<String, String>()

    internal fun cacheKey(bookId: Long, characterKey: String, rawAppearance: String): String =
        "$bookId:$characterKey:${rawAppearance.trim().hashCode()}"

    internal fun seedCacheForTest(bookId: Long, characterKey: String, rawAppearance: String, englishTags: String) {
        englishTagCache[cacheKey(bookId, characterKey, rawAppearance)] = englishTags
    }

    internal fun clearCacheForTest() {
        englishTagCache.clear()
    }

    suspend fun resolveEnglishAppearanceTags(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        characterKey: String,
        look: LookSpec
    ): String {
        val existingTags = look.tags.trim()
        if (existingTags.isNotBlank() && !existingTags.containsHan()) return existingTags
        val natural = look.natural.trim()
        if (natural.isBlank()) return ""
        if (!natural.containsHan()) return natural

        val key = cacheKey(bookId, characterKey, natural)
        englishTagCache[key]?.let { return it }

        val translated = translateToEnglishTags(runtime, natural)
        if (translated.isNotBlank()) {
            englishTagCache[key] = translated
            return translated
        }
        return natural
    }

    private suspend fun translateToEnglishTags(
        runtime: NovelAiIllustrationRuntime,
        chineseAppearance: String
    ): String {
        val attempted = mutableSetOf<Pair<Long, String>>()
        for (role in listOf(ModelRole.IMAGE_PROMPT, ModelRole.CHEAP, ModelRole.CHAT)) {
            val model = try {
                runtime.clients.forRole(role)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            if (!attempted.add(model.provider.id to model.modelName)) continue
            val raw = try {
                model.client.chat(
                    listOf(
                        ChatMessage(
                            ChatRole.SYSTEM,
                            "Translate this fixed character physical appearance into concise comma-separated English Danbooru tags (hair, eyes, face, build, permanent features only). Output tags only."
                        ),
                        ChatMessage(ChatRole.USER, chineseAppearance)
                    ),
                    model.options.copy(reasoning = null)
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            val tags = ImagePromptComposer.normalizeDanbooruTags(raw)
            if (tags.isNotBlank() && !tags.containsHan()) return tags
        }
        return ""
    }
}
