package com.mozhi.reader.core.security

import java.security.MessageDigest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Encrypted multi-key pool manager layered cleanly on top of [ApiKeyStore].
 *
 * Storage layout inside EncryptedSharedPreferences (zero Room schema changes):
 * - `[alias]`: primary single API key (100% backward compatible with legacy callers).
 * - `["$alias#pool"]`: JSON array of unique keys in priority order (primary first).
 *
 * No plaintext key is ever returned by [maskApiKey] or [keySlotHash].
 */
class ImageApiKeyPoolStore(
    private val getter: (String) -> String?,
    private val putter: (String, String) -> Unit,
    private val remover: (String) -> Unit
) {
    constructor(apiKeyStore: ApiKeyStore) : this(
        getter = apiKeyStore::get,
        putter = apiKeyStore::put,
        remover = apiKeyStore::remove
    )

    fun loadKeys(alias: String): List<String> {
        val primary = getter(alias)?.trim()?.takeIf(String::isNotEmpty)
        val rawPool = getter(poolAlias(alias))?.takeIf(String::isNotBlank)
        val poolList = if (rawPool == null) {
            emptyList()
        } else {
            runCatching {
                poolJson.decodeFromString(ListSerializer(String.serializer()), rawPool)
            }.getOrDefault(emptyList())
        }
        return buildList {
            if (primary != null) add(primary)
            poolList.forEach { entry ->
                val clean = entry.trim()
                if (clean.isNotEmpty()) add(clean)
            }
        }.distinct()
    }

    fun saveKeys(alias: String, keys: List<String>): List<String> {
        val cleaned = keys.map { it.trim() }.filter(String::isNotEmpty).distinct()
        if (cleaned.isEmpty()) {
            clearPool(alias)
            return emptyList()
        }
        putter(alias, cleaned.first())
        putter(poolAlias(alias), poolJson.encodeToString(ListSerializer(String.serializer()), cleaned))
        return cleaned
    }

    /** Parses newline/comma/semicolon separated keys, merges deduplicated, and persists. */
    fun appendRawKeys(alias: String, rawInput: String): Pair<List<String>, Int> {
        val existing = loadKeys(alias)
        val incoming = parseRawApiKeys(rawInput)
        if (incoming.isEmpty()) return existing to 0
        val merged = (existing + incoming).distinct()
        val addedCount = merged.size - existing.size
        if (addedCount > 0 || getter(poolAlias(alias)) == null) {
            saveKeys(alias, merged)
        }
        return merged to addedCount
    }

    fun removeKey(alias: String, keyToRemove: String): List<String> {
        val target = keyToRemove.trim()
        val remaining = loadKeys(alias).filterNot { it == target }
        return saveKeys(alias, remaining)
    }

    fun removeKeyByHash(alias: String, keyHash: String): List<String> {
        val remaining = loadKeys(alias).filterNot { keySlotHash(it) == keyHash }
        return saveKeys(alias, remaining)
    }

    fun clearPool(alias: String) {
        remover(alias)
        remover(poolAlias(alias))
    }

    fun copyPool(oldAlias: String, newAlias: String): List<String> {
        val existingTarget = loadKeys(newAlias)
        if (existingTarget.isNotEmpty()) return existingTarget
        val sourceKeys = loadKeys(oldAlias)
        if (sourceKeys.isEmpty()) return emptyList()
        return saveKeys(newAlias, sourceKeys)
    }

    fun forgetPool(alias: String) = clearPool(alias)

    companion object {
        const val POOL_SUFFIX = "#pool"
        private val RAW_SPLIT_REGEX = Regex("""[\r\n,;，；]+""")
        private val poolJson = Json { ignoreUnknownKeys = true }

        fun poolAlias(alias: String): String = "$alias$POOL_SUFFIX"

        fun parseRawApiKeys(rawInput: String): List<String> =
            rawInput.split(RAW_SPLIT_REGEX)
                .map { it.trim() }
                .filter(String::isNotEmpty)
                .distinct()

        /** Masked display label keeping first 4 and last 4 chars (short keys become all asterisks). */
        fun maskApiKey(key: String): String {
            val clean = key.trim()
            if (clean.length <= 8) return "****"
            return "${clean.take(4)}***${clean.takeLast(4)}"
        }

        /** Non-reversible slot identifier used in logs/locks/UI health snapshots instead of raw keys. */
        fun keySlotHash(key: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(key.trim().toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}
