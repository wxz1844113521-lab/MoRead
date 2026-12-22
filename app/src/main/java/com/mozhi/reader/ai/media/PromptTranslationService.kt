package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ThinkingBlockStripper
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
 * [com.mozhi.reader.ai.client.AiClientFactory]), strips `<think>` blocks, routes NSFW prompts
 * straight to the configured uncensored model when available, guards against HTTP 200 soft refusals
 * (retrying once on uncensored and never caching refusals), and persists valid entries in a bounded
 * SHA-256 LRU disk cache.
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
        val hasNsfw = NsfwPromptSanitizer.containsNsfwSignal(clean)
        val uncensored = promptResolver.resolveUncensoredClientOrNull()
        var usedUncensored = false
        var translated = if (hasNsfw && uncensored != null) {
            usedUncensored = true
            ThinkingBlockStripper.strip(
                uncensored.client.chat(messages, uncensored.options.copy(reasoning = null))
            ).trim()
        } else {
            promptResolver.runWithContentFilterFallback(
                isNsfw = false,
                role = ModelRole.TRANSLATION,
                preferUncensored = false
            ) { resolved ->
                if (uncensored != null &&
                    resolved.provider.id == uncensored.provider.id &&
                    resolved.modelName.equals(uncensored.modelName, ignoreCase = true)
                ) {
                    usedUncensored = true
                }
                ThinkingBlockStripper.strip(
                    resolved.client.chat(messages, resolved.options.copy(reasoning = null))
                ).trim()
            }
        }
        if (isSoftRefusal(translated) && !usedUncensored && uncensored != null) {
            translated = ThinkingBlockStripper.strip(
                uncensored.client.chat(messages, uncensored.options.copy(reasoning = null))
            ).trim()
        }
        if (translated.isBlank() || isSoftRefusal(translated)) {
            return@withContext ""
        }
        mutex.withLock {
            ensureLoadedLocked()
            memoryCache[key] = translated
            persistLocked()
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
            map.entries
                .filter { (_, v) -> v.isNotBlank() && !isSoftRefusal(v) }
                .take(maxEntries)
                .forEach { (k, v) -> memoryCache[k] = v }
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

        private val SOFT_REFUSAL_PATTERNS = listOf(
            Regex("""(?:抱歉|对不起|很遗憾).{0,16}(?:无法|不能|不便).{0,12}(?:翻译|处理|协助|生成|提供)"""),
            Regex("""(?:无法|不能|不便)(?:翻译|处理)(?:此|该|这|露骨|敏感|成人)"""),
            Regex("""(?:违反|不符合).{0,8}(?:安全政策|内容政策|安全准则|使用政策)"""),
            Regex("""(?i)\b(?:i(?:'m|\s+am)\s+sorry|i\s+apologize)\b.{0,40}\b(?:can'?t|cannot|unable)\b"""),
            Regex("""(?i)\b(?:i\s+cannot|unable\s+to|can'?t)\s+(?:translate|assist|fulfill|process|comply)\b"""),
            Regex("""(?i)\b(?:violates?|against)\s+(?:my|our)\s+(?:safety|content|usage)?\s*polic"""),
            Regex("""(?i)\b(?:safety\s+guidelines|content\s+policy)\b""")
        )

        internal fun isSoftRefusal(text: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return false
            return SOFT_REFUSAL_PATTERNS.any { it.containsMatchIn(trimmed) }
        }
    }
}
