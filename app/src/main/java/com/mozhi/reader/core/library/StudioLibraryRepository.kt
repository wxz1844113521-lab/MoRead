package com.mozhi.reader.core.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.StudioLexiconEntryEntity
import com.mozhi.reader.core.database.entity.StudioLexiconPackEntity
import com.mozhi.reader.core.database.entity.StudioMacroRuleEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.database.entity.StudioPromptChannelEntity
import com.mozhi.reader.core.media.LexiconImport
import com.mozhi.reader.core.media.MacroMaterial
import com.mozhi.reader.core.media.MaterialMacros
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.media.PromptChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class LexiconImportOutcome(
    val pack: StudioLexiconPackEntity,
    val imported: Int,
    val skipped: Int,
    val truncated: Boolean
)

/**
 * 素材与词库共用的持久化入口。
 *
 * 图片二进制仍由共享图片库负责；这里只保存引用 ID。词库导入先在内存完成解析，
 * 再在一个事务里替换同名分片，导入失败不会留下半套标签。
 */
@Singleton
class StudioLibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MoReadDatabase
) {
    private val dao get() = database.studioLibraryDao()
    private val json = Json { ignoreUnknownKeys = true }
    private val idSerializer = ListSerializer(String.serializer())

    fun observeMaterials(bookId: Long): Flow<List<StudioMaterialEntity>> = dao.observeMaterials(bookId)

    fun observeLexiconPacks(): Flow<List<StudioLexiconPackEntity>> = dao.observeLexiconPacks()

    fun observeMacroRules(): Flow<List<StudioMacroRuleEntity>> = dao.observeMacroRules()

    fun observePromptChannels(): Flow<List<StudioPromptChannelEntity>> = dao.observePromptChannels()

    suspend fun saveMaterial(material: StudioMaterialEntity) = dao.saveMaterial(material)

    suspend fun deleteMaterial(id: String) = dao.deleteMaterial(id)

    suspend fun touchMaterial(id: String, now: Long = System.currentTimeMillis()) = dao.touchMaterial(id, now)

    suspend fun getMaterial(id: String): StudioMaterialEntity? = dao.getMaterial(id)

    /** 首次进入工作台时写入内置宏规则；已有规则时不覆盖用户改动。 */
    suspend fun ensureDefaults() = withContext(Dispatchers.IO) {
        if (dao.allMacroRules().isEmpty()) restoreDefaultMacros()
        if (dao.listPromptChannels().isEmpty()) restoreDefaultChannels()
    }

    suspend fun restoreDefaultMacros() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val rows = ArrayList<StudioMacroRuleEntity>()
        listOf(MaterialParts.KIND_CHARACTER, MaterialParts.KIND_OUTFIT).forEach { kind ->
            MaterialMacros.defaultRules(kind).forEachIndexed { index, rule ->
                rows += StudioMacroRuleEntity(
                    id = "builtin-${kind.lowercase()}-${rule.name}",
                    kind = kind,
                    name = rule.name,
                    description = rule.description,
                    targetPartsJson = json.encodeToString(idSerializer, rule.targetParts),
                    sortOrder = index,
                    builtin = true,
                    createdAt = now,
                    updatedAt = now
                )
            }
        }
        database.withTransaction {
            dao.clearMacroRules()
            rows.forEach { dao.saveMacroRule(it) }
        }
    }

    suspend fun restoreDefaultChannels() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val rows = DefaultPromptChannels.all().mapIndexed { index, draft ->
            StudioPromptChannelEntity(
                id = "builtin-${draft.id}",
                name = draft.name,
                kind = draft.kind,
                triggerMode = draft.triggerMode,
                keywords = draft.keywords,
                scanDepth = draft.scanDepth,
                position = draft.position,
                depth = draft.depth,
                role = draft.role,
                sortOrder = index * 10,
                content = draft.content,
                enabled = draft.enabled,
                builtin = true,
                createdAt = now,
                updatedAt = now
            )
        }
        database.withTransaction {
            dao.clearPromptChannels()
            rows.forEach { dao.savePromptChannel(it) }
        }
    }

    suspend fun saveMacroRule(rule: StudioMacroRuleEntity) = dao.saveMacroRule(rule)

    suspend fun deleteMacroRule(id: String) = dao.deleteMacroRule(id)

    fun decodeMacroParts(raw: String): List<String> = runCatching {
        json.decodeFromString(idSerializer, raw)
    }.getOrDefault(emptyList())

    fun encodeMacroParts(parts: List<String>): String =
        json.encodeToString(idSerializer, parts.filter(String::isNotBlank).distinct())

    suspend fun savePromptChannel(channel: StudioPromptChannelEntity) = dao.savePromptChannel(channel)

    suspend fun deletePromptChannel(id: String) = dao.deletePromptChannel(id)

    suspend fun promptChannels(): List<PromptChannel> = dao.listPromptChannels().map { row ->
        PromptChannel(
            id = row.id, name = row.name, kind = row.kind, triggerMode = row.triggerMode,
            keywords = row.keywords, scanDepth = row.scanDepth, position = row.position,
            depth = row.depth, role = row.role, sortOrder = row.sortOrder,
            content = row.content, enabled = row.enabled
        )
    }

    suspend fun macroMaterials(bookId: Long): List<MacroMaterial> =
        dao.observeMaterials(bookId).first().map { it.toMacroMaterial() }

    private fun StudioMaterialEntity.toMacroMaterial() = MacroMaterial(
        id = id,
        kind = kind,
        name = name,
        aliases = aliases.split(',', '，', '|', '｜').map(String::trim).filter(String::isNotEmpty),
        description = description,
        trigger = trigger,
        parts = MaterialParts.decodeParts(partsJson)
    )

    suspend fun customLexiconPack(): StudioLexiconPackEntity = withContext(Dispatchers.IO) {
        val existing = dao.listLexiconPacks().firstOrNull { it.category == "CUSTOM" && it.name == CUSTOM_PACK_NAME }
        existing ?: run {
            val now = System.currentTimeMillis()
            val pack = StudioLexiconPackEntity(
                id = "custom-lexicon",
                name = CUSTOM_PACK_NAME,
                category = "CUSTOM",
                sourceName = "手动添加",
                entryCount = 0,
                enabled = true,
                createdAt = now,
                updatedAt = now
            )
            dao.saveLexiconPack(pack)
            pack
        }
    }

    suspend fun customEntries(): List<StudioLexiconEntryEntity> {
        val pack = customLexiconPack()
        return dao.listEntries(pack.id, 500)
    }

    suspend fun addCustomEntry(tag: String, label: String, aliases: String = "", weight: Int = 0) =
        withContext(Dispatchers.IO) {
            val clean = tag.trim()
            require(clean.isNotEmpty()) { "标签不能为空" }
            val pack = customLexiconPack()
            val existing = dao.findEntry(pack.id, clean)
            if (existing != null) {
                dao.updateEntry(existing.id, clean, label.trim(), aliases.trim(), weight.coerceAtLeast(0))
            } else {
                dao.insertEntries(listOf(StudioLexiconEntryEntity(
                    packId = pack.id, tag = clean, label = label.trim(),
                    aliases = aliases.trim(), category = "CUSTOM", weight = weight.coerceAtLeast(0)
                )))
            }
            val count = dao.countEntries(pack.id)
            dao.saveLexiconPack(pack.copy(entryCount = count, updatedAt = System.currentTimeMillis()))
        }

    suspend fun deleteCustomEntry(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteEntry(id)
        val pack = customLexiconPack()
        dao.saveLexiconPack(pack.copy(entryCount = dao.countEntries(pack.id), updatedAt = System.currentTimeMillis()))
    }

    /** 把 assets/lexicon 下的内置分片按需安装；已安装的分片跳过。 */
    suspend fun installBuiltinLexicons(onProgress: (String) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        val manifest = runCatching {
            context.assets.open("lexicon/manifest.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return@withContext 0
        val root = runCatching { json.parseToJsonElement(manifest) }.getOrNull() ?: return@withContext 0
        val packs = (root as? kotlinx.serialization.json.JsonObject)
            ?.get("packs") as? kotlinx.serialization.json.JsonArray ?: return@withContext 0
        val installed = dao.listLexiconPacks().map { it.name }.toSet()
        var count = 0
        packs.forEach { element ->
            val obj = element as? kotlinx.serialization.json.JsonObject ?: return@forEach
            val fileName = obj["fileName"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                ?: return@forEach
            val displayName = obj["displayName"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                ?: fileName
            if (displayName in installed) return@forEach
            onProgress(displayName)
            val text = runCatching {
                context.assets.open("lexicon/$fileName").bufferedReader().use { it.readText() }
            }.getOrNull() ?: return@forEach
            runCatching {
                importLexiconText(fileName, text)
                count += 1
            }
        }
        count
    }

    suspend fun suggestions(prefix: String, limit: Int = 8): List<StudioLexiconEntryEntity> {
        val needle = prefix.trim().replace("%", "")
        if (needle.length < 2) return emptyList()
        return dao.suggestEnabledEntries("$needle%", limit.coerceIn(1, 24))
    }

    suspend fun setLexiconPackEnabled(id: String, enabled: Boolean) =
        dao.setLexiconPackEnabled(id, enabled, System.currentTimeMillis())

    suspend fun deleteLexiconPack(id: String) = dao.deleteLexiconPack(id)

    /* ============================== 整包预设 ============================== */

    /**
     * 导出工作台的全部「怎么写提示词」资料。
     *
     * 素材的服装绑定在包内改存名称，导入后按名称重建；包内不含任何 bookId、
     * 主键或图片二进制，因此同一份包可以在另一台设备上直接使用。
     */
    suspend fun exportPresetBundle(): String = withContext(Dispatchers.IO) {
        val materials = dao.allMaterials()
        val materialNames = materials.associate { it.id to it.name }
        val packs = dao.listLexiconPacks()
        val bundle = StudioPresetBundle(
            exportedAt = System.currentTimeMillis(),
            materials = materials.map { row ->
                PresetMaterial(
                    name = row.name,
                    category = row.category,
                    kind = row.kind,
                    partsJson = row.partsJson,
                    trigger = row.trigger,
                    aliases = row.aliases,
                    description = row.description,
                    boundOutfitNames = decodeReferenceIds(row.boundOutfitIds)
                        .mapNotNull(materialNames::get),
                    triggerMode = row.triggerMode,
                    enabled = row.enabled,
                    positive = row.positive,
                    negative = row.negative,
                    notes = row.notes,
                    tags = row.tags,
                    referenceIds = decodeReferenceIds(row.referenceIds),
                    favorite = row.favorite
                )
            },
            macroRules = dao.allMacroRules().map { row ->
                PresetMacroRule(row.kind, row.name, row.description, row.targetPartsJson, row.sortOrder)
            },
            promptChannels = dao.listPromptChannels().map { row ->
                PresetPromptChannel(
                    name = row.name, kind = row.kind, triggerMode = row.triggerMode,
                    keywords = row.keywords, scanDepth = row.scanDepth, position = row.position,
                    depth = row.depth, role = row.role, sortOrder = row.sortOrder,
                    content = row.content, enabled = row.enabled
                )
            },
            lexiconPacks = packs.map { pack ->
                PresetLexiconPack(
                    name = pack.name, category = pack.category, sourceName = pack.sourceName,
                    enabled = pack.enabled,
                    entries = dao.allEntries(pack.id).map { entry ->
                        PresetLexiconEntry(entry.tag, entry.label, entry.aliases, entry.category, entry.weight)
                    }
                )
            },
            styleTemplates = database.imageConsistencyDao().allTemplates().map { row ->
                PresetStyleTemplate(row.name, row.specJson)
            },
            prompts = database.studioKnowledgeDao().allPrompts().map { row ->
                PresetPrompt(
                    title = row.title, positive = row.positive, negative = row.negative,
                    kind = row.kind, sourceText = row.sourceText,
                    styleTemplateName = styleTemplateName(row.stylePresetId),
                    recipeJson = row.recipeJson, useCount = row.useCount
                )
            }
        )
        StudioPresetCodec.encode(bundle)
    }

    private suspend fun styleTemplateName(stylePresetId: String): String {
        if (stylePresetId.isBlank()) return ""
        return database.imageConsistencyDao().allTemplates()
            .firstOrNull { it.id == stylePresetId }?.name.orEmpty()
    }

    /**
     * 导入整包预设。重名一律追加序号，不覆盖既有资料；单事务写入，失败不留半套数据。
     */
    suspend fun importPresetBundle(uri: Uri): PresetImportSummary {
        val text = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("无法读取预设文件")
            input.use { stream ->
                val bytes = stream.readBytes()
                require(bytes.size <= MAX_PRESET_BYTES) { "预设文件过大，超过 32 MB" }
                String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            }
        }
        return importPresetBundle(text)
    }

    suspend fun importPresetBundle(text: String): PresetImportSummary = withContext(Dispatchers.IO) {
        val bundle = StudioPresetCodec.decode(text)
        val now = System.currentTimeMillis()
        var skipped = 0
        var materials = 0
        var macros = 0
        var channels = 0
        var packs = 0
        var entries = 0
        var styles = 0
        var prompts = 0
        database.withTransaction {
            val existingMacroKeys = dao.allMacroRules().map { it.kind to it.name }.toSet()
            val macroRows = ArrayList<StudioMacroRuleEntity>()
            bundle.macroRules.forEach { preset ->
                val name = preset.name.trim()
                if (name.isBlank() || (preset.kind to name) in existingMacroKeys) {
                    skipped += 1
                    return@forEach
                }
                macroRows += StudioMacroRuleEntity(
                    id = UUID.randomUUID().toString(), kind = preset.kind, name = name,
                    description = preset.description, targetPartsJson = preset.targetPartsJson,
                    sortOrder = preset.sortOrder, builtin = false, createdAt = now, updatedAt = now
                )
            }
            macroRows.forEach { dao.saveMacroRule(it) }
            macros = macroRows.size

            val existingChannels = dao.listPromptChannels().map { it.name.lowercase() }.toSet()
            val channelRows = ArrayList<StudioPromptChannelEntity>()
            bundle.promptChannels.forEach { preset ->
                val name = preset.name.trim()
                if (name.isBlank() || name.lowercase() in existingChannels) {
                    skipped += 1
                    return@forEach
                }
                channelRows += StudioPromptChannelEntity(
                    id = UUID.randomUUID().toString(), name = name, kind = preset.kind,
                    triggerMode = preset.triggerMode, keywords = preset.keywords,
                    scanDepth = preset.scanDepth, position = preset.position, depth = preset.depth,
                    role = preset.role, sortOrder = preset.sortOrder, content = preset.content,
                    enabled = preset.enabled, builtin = false, createdAt = now, updatedAt = now
                )
            }
            channelRows.forEach { dao.savePromptChannel(it) }
            channels = channelRows.size

            val existingPacks = dao.listLexiconPacks().map { it.name.lowercase() }.toMutableSet()
            val packIdByName = HashMap<String, String>()
            bundle.lexiconPacks.forEach { preset ->
                val base = preset.name.trim().ifBlank { "导入词库" }
                val name = uniqueName(base, existingPacks)
                existingPacks += name.lowercase()
                val packId = UUID.randomUUID().toString()
                packIdByName[preset.name] = packId
                val rows = preset.entries.mapNotNull { entry ->
                    val tag = entry.tag.trim()
                    if (tag.isBlank()) {
                        skipped += 1
                        return@mapNotNull null
                    }
                    StudioLexiconEntryEntity(
                        packId = packId, tag = tag, label = entry.label.trim(),
                        aliases = entry.aliases.trim(), category = entry.category,
                        weight = entry.weight
                    )
                }.distinctBy { it.tag }
                dao.saveLexiconPack(StudioLexiconPackEntity(
                    id = packId, name = name, category = preset.category,
                    sourceName = preset.sourceName.take(120), entryCount = rows.size,
                    enabled = preset.enabled, createdAt = now, updatedAt = now
                ))
                rows.chunked(500).forEach { dao.insertEntries(it) }
                entries += rows.size
                packs += 1
            }

            val existingStyles = database.imageConsistencyDao().allTemplates()
                .map { it.name.lowercase() }.toMutableSet()
            val styleIdByName = HashMap<String, String>()
            bundle.styleTemplates.forEach { preset ->
                val base = preset.name.trim()
                if (base.isBlank() || preset.specJson.isBlank()) {
                    skipped += 1
                    return@forEach
                }
                val name = uniqueName(base, existingStyles)
                existingStyles += name.lowercase()
                val id = UUID.randomUUID().toString()
                styleIdByName[preset.name] = id
                database.imageConsistencyDao().saveTemplate(
                    com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity(
                        id = id, name = name, specJson = preset.specJson, updatedAt = now
                    )
                )
                styles += 1
            }

            // 素材最后写：服装绑定要引用本次导入后新建的素材 id。
            val existingMaterials = dao.allMaterials().map { it.name.lowercase() }.toMutableSet()
            val materialIdByName = HashMap<String, String>()
            val materialRows = ArrayList<Pair<StudioMaterialEntity, List<String>>>()
            bundle.materials.forEach { preset ->
                val base = preset.name.trim()
                if (base.isBlank()) {
                    skipped += 1
                    return@forEach
                }
                val name = uniqueName(base, existingMaterials)
                existingMaterials += name.lowercase()
                val id = UUID.randomUUID().toString()
                materialIdByName[preset.name] = id
                val row = StudioMaterialEntity(
                    id = id, bookId = null, name = name, category = preset.category,
                    kind = preset.kind, partsJson = preset.partsJson, trigger = preset.trigger,
                    aliases = preset.aliases, description = preset.description,
                    boundOutfitIds = "[]", triggerMode = preset.triggerMode,
                    enabled = preset.enabled, positive = preset.positive, negative = preset.negative,
                    notes = preset.notes, tags = preset.tags,
                    referenceIds = encodeReferenceIds(preset.referenceIds),
                    favorite = preset.favorite, useCount = 0, createdAt = now, updatedAt = now
                )
                materialRows += row to preset.boundOutfitNames
            }
            materialRows.forEach { (row, outfitNames) ->
                val bound = outfitNames.mapNotNull(materialIdByName::get)
                dao.saveMaterial(row.copy(boundOutfitIds = encodeReferenceIds(bound)))
            }
            materials = materialRows.size

            val existingPrompts = database.studioKnowledgeDao().allPrompts()
                .map { it.positive.trim() to it.negative.trim() }.toMutableSet()
            bundle.prompts.forEach { preset ->
                val positive = preset.positive.trim()
                if (positive.isBlank() || (positive to preset.negative.trim()) in existingPrompts) {
                    skipped += 1
                    return@forEach
                }
                existingPrompts += positive to preset.negative.trim()
                database.studioKnowledgeDao().savePrompt(
                    com.mozhi.reader.core.database.entity.ImagePromptEntity(
                        id = UUID.randomUUID().toString(), bookId = null,
                        title = preset.title.take(80), positive = positive,
                        negative = preset.negative.trim(), kind = preset.kind,
                        sourceText = preset.sourceText, 
                        stylePresetId = styleIdByName[preset.styleTemplateName].orEmpty(),
                        recipeJson = preset.recipeJson, useCount = preset.useCount,
                        createdAt = now, updatedAt = now
                    )
                )
                prompts += 1
            }
        }
        PresetImportSummary(materials, macros, channels, packs, entries, styles, prompts, skipped)
    }

    private fun uniqueName(base: String, existing: Set<String>): String =
        uniquePresetName(base, existing)

    /* ============================== 内置预设库 ============================== */

    /**
     * 安装一组内置预设。
     *
     * 与整包导入不同，这里不做重名追加：内置资料重复安装时，同名的通道、素材和画风
     * 一律跳过，用户改过的条目不会被覆盖，也不会出现「爱丽丝 (2)」这种副本。
     */
    suspend fun installBuiltinPreset(packId: String): BuiltinInstallSummary =
        withContext(Dispatchers.IO) {
            val pack = BuiltinStudioPresets.pack(packId)
                ?: throw IllegalArgumentException("没有找到内置预设：$packId")
            val now = System.currentTimeMillis()
            var channels = 0
            var materials = 0
            var styles = 0
            var skipped = 0
            database.withTransaction {
                val existingChannels = dao.listPromptChannels().map { it.name.lowercase() }.toMutableSet()
                pack.channels.forEachIndexed { index, draft ->
                    val name = draft.name.trim()
                    if (name.isBlank() || name.lowercase() in existingChannels) {
                        skipped += 1
                        return@forEachIndexed
                    }
                    existingChannels += name.lowercase()
                    dao.savePromptChannel(
                        StudioPromptChannelEntity(
                            id = draft.id.ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            kind = draft.kind,
                            triggerMode = draft.triggerMode,
                            keywords = draft.keywords,
                            scanDepth = 2,
                            position = draft.position,
                            depth = 0,
                            role = 0,
                            sortOrder = index * 10,
                            content = draft.content,
                            enabled = draft.enabled,
                            builtin = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    channels += 1
                }

                val existingStyles = database.imageConsistencyDao().allTemplates()
                    .map { it.name.lowercase() }.toMutableSet()
                pack.styles.forEach { draft ->
                    val name = draft.name.trim()
                    if (name.isBlank() || name.lowercase() in existingStyles) {
                        skipped += 1
                        return@forEach
                    }
                    existingStyles += name.lowercase()
                    database.imageConsistencyDao().saveTemplate(
                        com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            specJson = BuiltinStudioPresets.styleJson(draft.style),
                            updatedAt = now
                        )
                    )
                    styles += 1
                }

                // 服装先落库，角色再按名称把绑定解析成本次写入的 id。
                val existingMaterials = dao.allMaterials().map { it.name.lowercase() }.toMutableSet()
                val idByName = HashMap<String, String>()
                val rows = ArrayList<Pair<StudioMaterialEntity, List<String>>>()
                pack.materials.sortedBy { if (it.kind == MaterialParts.KIND_OUTFIT) 0 else 1 }
                    .forEach { draft ->
                        val name = draft.name.trim()
                        if (name.isBlank() || name.lowercase() in existingMaterials) {
                            skipped += 1
                            return@forEach
                        }
                        existingMaterials += name.lowercase()
                        val id = UUID.randomUUID().toString()
                        idByName[draft.name] = id
                        rows += StudioMaterialEntity(
                            id = id,
                            bookId = null,
                            name = name,
                            category = if (draft.kind == MaterialParts.KIND_CHARACTER ||
                                draft.kind == MaterialParts.KIND_OUTFIT) "CHARACTER" else "OTHER",
                            kind = draft.kind,
                            partsJson = MaterialParts.encodeParts(draft.parts),
                            trigger = draft.trigger,
                            aliases = draft.aliases,
                            description = draft.description,
                            boundOutfitIds = "[]",
                            triggerMode = PromptChannel.TRIGGER_ALWAYS,
                            enabled = true,
                            createdAt = now,
                            updatedAt = now
                        ) to draft.boundOutfitNames
                    }
                rows.forEach { (row, outfitNames) ->
                    val bound = outfitNames.mapNotNull(idByName::get)
                    dao.saveMaterial(row.copy(boundOutfitIds = encodeReferenceIds(bound)))
                }
                materials = rows.size
            }
            BuiltinInstallSummary(channels = channels, materials = materials,
                styles = styles, skipped = skipped)
        }

    suspend fun importLexicon(uri: Uri): LexiconImportOutcome = withContext(Dispatchers.IO) {
        val fileName = displayName(uri) ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
            .ifBlank { "自定义词库.txt" }
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_FILE_BYTES) { "词库文件超过 16 MB" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("无法读取词库文件")
        require(bytes.isNotEmpty()) { "词库文件为空" }
        val text = decodeText(bytes)
        importLexiconText(fileName, text)
    }

    suspend fun importLexiconText(fileName: String, text: String): LexiconImportOutcome =
        withContext(Dispatchers.IO) {
            val preview = LexiconImport.parse(fileName, text)
            require(preview.entries.isNotEmpty()) { "没有识别到可用标签" }
            val name = LexiconImport.packName(fileName)
            val now = System.currentTimeMillis()
            val existing = dao.listLexiconPacks().firstOrNull { it.name.equals(name, ignoreCase = true) }
            val packId = existing?.id ?: UUID.randomUUID().toString()
            val pack = StudioLexiconPackEntity(
                id = packId,
                name = name,
                category = preview.category,
                sourceName = fileName.take(120),
                entryCount = preview.count,
                enabled = existing?.enabled ?: true,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            database.withTransaction {
                dao.saveLexiconPack(pack)
                dao.clearEntries(packId)
                preview.entries.chunked(500).forEach { chunk ->
                    dao.insertEntries(chunk.map { entry ->
                        StudioLexiconEntryEntity(
                            packId = packId,
                            tag = entry.tag,
                            label = entry.label,
                            aliases = entry.aliases,
                            category = entry.category,
                            weight = entry.weight
                        )
                    })
                }
                val stored = dao.countEntries(packId)
                if (stored != pack.entryCount) {
                    dao.saveLexiconPack(pack.copy(entryCount = stored, updatedAt = now))
                }
            }
            LexiconImportOutcome(pack.copy(entryCount = dao.countEntries(packId)),
                preview.count, preview.skipped, preview.truncated)
        }

    fun decodeReferenceIds(raw: String): List<String> = runCatching {
        json.decodeFromString(idSerializer, raw)
    }.getOrDefault(emptyList()).filter(String::isNotBlank).distinct()

    fun encodeReferenceIds(ids: List<String>): String =
        json.encodeToString(idSerializer, ids.filter(String::isNotBlank).distinct())

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

    private fun decodeText(bytes: ByteArray): String {
        // 严格 UTF-8 解码；失败的旧中文词库回退 GB18030，避免把乱码写进数据库。
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()
        if (utf8 != null && !utf8.contains('\uFFFD')) return utf8
        return runCatching { String(bytes, charset("GB18030")) }
            .getOrDefault(String(bytes, Charsets.UTF_8))
    }

    companion object {
        const val MAX_FILE_BYTES = 16L * 1024 * 1024
        const val MAX_PRESET_BYTES = 32L * 1024 * 1024
        const val CUSTOM_PACK_NAME = "自定义词条"
    }
}
