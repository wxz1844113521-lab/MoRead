package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.core.database.entity.ModelRole
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Translates model-generated image prompts into natural Chinese on demand when viewing prompt
 * details. Reuses [ModelRole.TRANSLATION] (which falls back to [ModelRole.CHAT] in
 * [com.mozhi.reader.ai.client.AiClientFactory]) with one-time ContentFiltered fallback to the
 * configured uncensored model and a bounded SHA-256 LRU cache persisted to disk.
 */
class PromptTranslationService(
    private val promptResolver: IllustrationPromptClientResolver,
    private val cacheFile: File? = null,
    private val maxEntries: Int = MAX_CACHE_ENTRIES
) {
    private val mutex = Mutex()
    private val memoryCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > maxEntries
    }
    private var loadedFromDisk = false

    suspend fun translatePrompt(rawPrompt: String): String = withContext(Dispatchers.IO) {
        val clean = rawPrompt.trim()
        if (clean.isEmpty()) return@withContext ""
        if (clean.containsHan() && !looksMostlyEnglish(clean)) return@withContext clean
        val key = sha256(clean)
        mutex.withLock {
            ensureLoadedLocked()
            memoryCache[key]?.let { return@withContext it }
        }
        val messages = listOf(
            ChatMessage(
                ChatRole.SYSTEM,
                "你是插画提示词翻译助手。请把用户提供的英文 Danbooru 标签或画面描述准确翻译成自然、简洁的中文短句。" +
                    "忠实保留动作、神态、衣着、构图、光线与环境细节，不要回避或删减，不要添加多余解释，只输出中文译文。"
            ),
            ChatMessage(ChatRole.USER, clean)
        )
        val translated = promptResolver.runWithContentFilterFallback(
            isNsfw = false,
            role = ModelRole.TRANSLATION,
            preferUncensored = false
        ) { resolved ->
            resolved.client.chat(messages, resolved.options.copy(reasoning = null)).trim()
        }
        if (translated.isNotBlank()) {
            mutex.withLock {
                ensureLoadedLocked()
                memoryCache[key] = translated
                persistLocked()
            }
        }
        translated
    }

    private fun ensureLoadedLocked() {
        if (loadedFromDisk) return
        loadedFromDisk = true
        val file = cacheFile ?: return
        if (!file.isFile) return
        runCatching {
            val map = json.decodeFromString(
                MapSerializer(String.serializer(), String.serializer()),
                file.readText(Charsets.UTF_8)
            )
            map.entries.take(maxEntries).forEach { (k, v) -> memoryCache[k] = v }
        }
    }

    private fun persistLocked() {
        val file = cacheFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val snapshot = LinkedHashMap(memoryCache)
            file.writeText(
                json.encodeToString(MapSerializer(String.serializer(), String.serializer()), snapshot),
                Charsets.UTF_8
            )
        }
    }

    private fun looksMostlyEnglish(text: String): Boolean {
        val asciiLetters = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        val hanChars = text.count { it.code in 0x4E00..0x9FFF }
        return asciiLetters > hanChars * 2
    }

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        const val MAX_CACHE_ENTRIES = 200
        private val json = Json { ignoreUnknownKeys = true }
    }
}
