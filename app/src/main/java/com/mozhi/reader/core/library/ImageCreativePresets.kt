package com.mozhi.reader.core.library

import androidx.room.withTransaction
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity
import com.mozhi.reader.core.media.*
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString

/** Creative presets reuse the existing template table; service credentials never enter this boundary. */
@Singleton
class ImageCreativePresets @Inject constructor(
    private val database: MoReadDatabase,
    private val settings: ImageApiSettingsStore
) {
    private val migrationLock = Mutex()
    private val codec = ImageRecipeCodec.json

    /** Stable IDs + one Room transaction make interruption and re-import safe without overwriting edited templates. */
    suspend fun migrateLegacy() = migrationLock.withLock {
        val configurations = settings.legacyCreativeConfigurations()
        if (configurations.none { hasLegacyCreativeFields(it.third) }) return@withLock
        val dao = database.imageConsistencyDao()
        database.withTransaction {
            for ((id, name, config) in configurations) {
                if (dao.template(id) == null && hasLegacyCreativeFields(config)) {
                    dao.saveTemplate(ImageStyleTemplateEntity(id, name.take(80), codec.encodeToString(legacyStyle(config, id)),
                        System.currentTimeMillis()))
                }
            }
            val active = configurations.first().third
            if (hasLegacyCreativeFields(active)) for (row in dao.allStyles()) {
                val style = decode(row.specJson) ?: continue
                if (style.schemaVersion < 2) {
                    val legacy = legacyStyle(active, "legacy-original-active")
                    dao.saveStyle(row.copy(specJson = codec.encodeToString(style.copy(
                        fixedPositive = legacy.fixedPositive,
                        negative = listOf(style.negative, legacy.negative).filter(String::isNotBlank).distinct().joinToString(", "),
                        conversionInstruction = legacy.conversionInstruction, legacySystemInstruction = legacy.legacySystemInstruction,
                        schemaVersion = 2))))
                }
            }
        }
        // The old settings stay as a recoverable archive and for old queue fingerprints; factories stop fixed-word reads.
    }

    suspend fun resolve(bookId: Long, purpose: ImagePurpose, explicit: StyleSpec? = null): StyleSpec {
        if (explicit != null) return explicit
        migrateLegacy()
        val dao = database.imageConsistencyDao()
        val bookIdRef = settings.bookStyleTemplateId(bookId, purpose)
        if (bookIdRef == "") return emptyCreativePreset()
        if (bookIdRef != null) decode(dao.template(bookIdRef)?.specJson)?.let { return it.copy(sourceTemplateId = bookIdRef) }
        val global = settings.globalStyleTemplateId(purpose)
        if (global == "") return emptyCreativePreset()
        if (global != null) decode(dao.template(global)?.specJson)?.let { return it.copy(sourceTemplateId = global) }
        decode(dao.style(bookId)?.specJson)?.let { return it }
        decode(dao.template("legacy-original-active")?.specJson)?.let { return it }
        return originalTextPreset()
    }

    suspend fun resolveVisible(bookId: Long, purpose: ImagePurpose, explicit: StyleSpec? = null,
        hiddenBuiltinStyleIds: Set<String> = emptySet()): StyleSpec {
        val selected = resolve(bookId, purpose, explicit)
        if (explicit != null) return selected
        val id = selected.sourceTemplateId?.takeIf { it.startsWith("builtin:") }?.removePrefix("builtin:")
            ?: selected.presetId
        if (id in hiddenBuiltinStyleIds) return emptyCreativePreset()
        return database.imageConsistencyDao().template("builtin:$id")?.let { row ->
            decode(row.specJson)?.copy(sourceTemplateId = row.id)
        } ?: if (selected.sourceTemplateId?.startsWith("builtin:") == true) {
            IMAGE_STYLE_PRESETS.firstOrNull { it.id == id }?.let {
                StyleSpec(presetId = it.id, natural = it.natural, tags = it.tags)
            } ?: selected
        } else selected
    }

    suspend fun saveDefault(bookId: Long?, purpose: ImagePurpose, style: StyleSpec) {
        val id = "default-${bookId ?: "global"}-${ImageModelCategory.forPurpose(purpose).name.lowercase()}"
        val selectedId = style.sourceTemplateId?.takeIf { source -> database.imageConsistencyDao().template(source)?.let { row ->
            decode(row.specJson)?.copy(sourceTemplateId = source) == style
        } == true }
        if (selectedId != null) {
            if (bookId == null) settings.setGlobalStyleTemplateId(purpose, selectedId)
            else settings.setBookStyleTemplateId(bookId, purpose, selectedId)
            return
        }
        val row = database.imageConsistencyDao().template(id)
        database.imageConsistencyDao().saveTemplate(ImageStyleTemplateEntity(id, row?.name ?: "生图默认方案",
            codec.encodeToString(style.copy(sourceTemplateId = id, schemaVersion = 2)), System.currentTimeMillis()))
        if (bookId == null) settings.setGlobalStyleTemplateId(purpose, id)
        else settings.setBookStyleTemplateId(bookId, purpose, id)
    }

    private fun decode(raw: String?): StyleSpec? = raw?.let { runCatching { codec.decodeFromString<StyleSpec>(it) }.getOrNull() }
}

internal fun hasLegacyCreativeFields(config: ImageApiSettings): Boolean =
    listOf(config.positivePrompt, config.negativePrompt, config.userMessagePrefix,
        config.promptAssistant, config.systemPrompt).any(String::isNotBlank)

internal fun legacyStyle(config: ImageApiSettings, id: String): StyleSpec = StyleSpec(
    presetId = "custom", natural = "", tags = "", negative = config.negativePrompt,
    fixedPositive = listOf(config.userMessagePrefix, config.positivePrompt).filter(String::isNotBlank).joinToString(", "),
    conversionInstruction = config.promptAssistant, legacySystemInstruction = config.systemPrompt,
    generation = RecipeGenerationParameters(config.effectiveSteps(), config.sampler, config.scale,
        config.aspectRatio, config.resolution), size = config.effectiveSize, schemaVersion = 2, sourceTemplateId = id)

internal fun originalTextPreset(): StyleSpec = StyleSpec(presetId = "novel-scene",
    natural = "novel illustration, readable composition, one clear story moment, no text",
    tags = "novel illustration, readable composition, one clear story moment, no text",
    planningInstruction = "Choose one visible instant from the selected passage. Preserve current actions, clothing, pose, location, props and exact quantities. Never merge nearby events.",
    schemaVersion = 2)

internal fun emptyCreativePreset() = StyleSpec(presetId = "custom", natural = "", tags = "", negative = "", schemaVersion = 2)
