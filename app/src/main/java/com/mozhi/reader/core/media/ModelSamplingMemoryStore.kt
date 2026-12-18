package com.mozhi.reader.core.media

import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Sampling parameters remembered per normalized image model name. */
@Serializable
data class ModelSamplingSnapshot(
    val steps: Int,
    val scale: Float,
    val sampler: String
)

/**
 * Persists per-model sampling parameters in files/nai-vision/model-params-v1.json.
 * When enabled, switching models saves the outgoing model's parameters and recalls the target
 * model's last known steps/scale/sampler without touching the global scheme defaults.
 */
class ModelSamplingMemoryStore(private val file: File) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    private data class ModelSamplingFile(
        val schemaVersion: Int = SCHEMA_VERSION,
        val enabled: Boolean = true,
        val models: Map<String, ModelSamplingSnapshot> = emptyMap()
    )

    fun isEnabled(): Boolean = read().enabled

    fun setEnabled(enabled: Boolean) {
        AtomicFileStore.withFileLock(file) {
            val snapshot = read()
            if (snapshot.enabled != enabled) write(snapshot.copy(enabled = enabled))
        }
    }

    fun snapshotFor(model: String): ModelSamplingSnapshot? {
        val key = normalizeModel(model)
        if (key.isEmpty()) return null
        return read().models[key]
    }

    fun remember(model: String, snapshot: ModelSamplingSnapshot) {
        val key = normalizeModel(model)
        if (key.isEmpty()) return
        AtomicFileStore.withFileLock(file) {
            val current = read()
            if (current.models[key] == snapshot) return@withFileLock
            write(current.copy(models = current.models + (key to snapshot)))
        }
    }

    /**
     * Records [current] under [fromModel] and returns the stored snapshot for [toModel].
     * Returns null (and writes nothing) when memory is disabled or either model is blank/same.
     */
    fun recallOnSwitch(
        fromModel: String,
        toModel: String,
        current: ModelSamplingSnapshot
    ): ModelSamplingSnapshot? = AtomicFileStore.withFileLock(file) {
        val state = read()
        if (!state.enabled) return@withFileLock null
        val fromKey = normalizeModel(fromModel)
        val toKey = normalizeModel(toModel)
        if (fromKey.isEmpty() || toKey.isEmpty() || fromKey == toKey) return@withFileLock null
        val models = state.models + (fromKey to current)
        write(state.copy(models = models))
        models[toKey]
    }

    /** Clears one model's memory, or every model when [model] is null. */
    fun clear(model: String? = null) {
        AtomicFileStore.withFileLock(file) {
            val current = read()
            if (model == null) {
                if (current.models.isNotEmpty()) write(current.copy(models = emptyMap()))
            } else {
                val key = normalizeModel(model)
                if (key in current.models) write(current.copy(models = current.models - key))
            }
        }
    }

    private fun read(): ModelSamplingFile {
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(file) { target ->
                json.decodeFromString(ModelSamplingFile.serializer(), target.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull() ?: ModelSamplingFile()
        val models = linkedMapOf<String, ModelSamplingSnapshot>()
        loaded.models.forEach { (rawKey, snapshot) ->
            val key = normalizeModel(rawKey)
            if (key.isNotEmpty()) models[key] = snapshot
        }
        return ModelSamplingFile(SCHEMA_VERSION, loaded.enabled, models)
    }

    private fun write(value: ModelSamplingFile) {
        val payload = json.encodeToString(ModelSamplingFile.serializer(), value.copy(schemaVersion = SCHEMA_VERSION))
        AtomicFileStore.writeText(file, payload)
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun normalizeModel(model: String): String = model.trim().lowercase()
    }
}