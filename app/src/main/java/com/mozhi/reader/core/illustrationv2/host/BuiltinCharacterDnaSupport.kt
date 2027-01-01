package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Ensures Chinese-only character appearance descriptions are translated into concise English
 * Danbooru appearance tags once and cached, so [com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler]
 * never silently drops character DNA for English-only image models.
 */
internal object BuiltinCharacterDnaSupport {
    private const val MAX_CACHE_ENTRIES = 256
    private const val FAILURE_COOLDOWN_MS = 60_000L
    private const val CACHE_RELATIVE_PATH = "nai-vision/dna-translation-cache-v1.json"
    private val cacheJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val cacheMapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val cacheLock = Any()
    private val loadedFiles = mutableSetOf<String>()
    private val englishTagCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val failureCooldownUntilMs = LinkedHashMap<String, Long>(32, 0.75f, true)

    internal fun cacheFileFor(runtime: NovelAiIllustrationRuntime): File? =
        runCatching { runtime.directorPresets }.getOrNull()?.let {
            // Derive filesDir via maskFile(0L): <filesDir>/nai-vision/masks/mask-book0.png
            runCatching { runtime.maskFile(0L).parentFile?.parentFile?.parentFile?.let { dir -> File(dir, CACHE_RELATIVE_PATH) } }.getOrNull()
        }

    internal fun loadCacheFromFile(file: File) {
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(file) { actual ->
                cacheJson.decodeFromString(cacheMapSerializer, actual.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: return
        synchronized(cacheLock) {
            loaded.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank() && !v.containsHan()) {
                    englishTagCache.putIfAbsent(k, v)
                }
            }
            loadedFiles += file.absolutePath
        }
    }

    internal fun persistCacheToFile(file: File) {
        val snapshot = synchronized(cacheLock) { LinkedHashMap(englishTagCache) }
        runCatching {
            AtomicFileStore.withFileLock(file) {
                AtomicFileStore.writeText(file, cacheJson.encodeToString(cacheMapSerializer, snapshot))
            }
        }
    }

    internal fun cacheKey(bookId: Long, characterKey: String, rawAppearance: String): String =
        "$bookId:$characterKey:${rawAppearance.trim()}"

    internal fun seedCacheForTest(bookId: Long, characterKey: String, rawAppearance: String, englishTags: String) {
        synchronized(cacheLock) {
            val key = cacheKey(bookId, characterKey, rawAppearance)
            englishTagCache[key] = englishTags
            failureCooldownUntilMs.remove(key)
        }
    }

    internal fun clearCacheForTest() {
        synchronized(cacheLock) {
            englishTagCache.clear()
            failureCooldownUntilMs.clear()
            loadedFiles.clear()
        }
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

        val diskFile = cacheFileFor(runtime)
        if (diskFile != null) {
            val needLoad = synchronized(cacheLock) { diskFile.absolutePath !in loadedFiles }
            if (needLoad) loadCacheFromFile(diskFile)
        }
        val key = cacheKey(bookId, characterKey, natural)
        val now = System.currentTimeMillis()
        synchronized(cacheLock) {
            englishTagCache[key]?.let { return it }
            val cooldownUntil = failureCooldownUntilMs[key]
            if (cooldownUntil != null && cooldownUntil > now) return natural
        }

        val translated = translateToEnglishTags(runtime, natural)
        var shouldPersist = false
        synchronized(cacheLock) {
            if (translated.isNotBlank()) {
                englishTagCache[key] = translated
                failureCooldownUntilMs.remove(key)
                shouldPersist = true
            } else {
                if (failureCooldownUntilMs.size >= MAX_CACHE_ENTRIES) {
                    failureCooldownUntilMs.entries.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
                }
                failureCooldownUntilMs[key] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
            }
        }
        if (shouldPersist) {
            if (diskFile != null) persistCacheToFile(diskFile)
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
