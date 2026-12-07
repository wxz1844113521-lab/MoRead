package com.mozhi.reader.core.media

/**
 * 从正文里提取素材档案。
 *
 * 与 ST-DrawAssistant 的 `archive-extractor` 保持同一套写法：模型或用户把档案写在
 * `<character>…</character>` / `<outfit>…</outfit>` 里，每行一个 `键: 值`。
 * 键支持部位英文键、部位中文名与常见别名，值沿用 `通用tags|[状态]tags` 分层语法。
 */
object MaterialArchiveExtractor {
    const val DEFAULT_CHARACTER_START = "<character>"
    const val DEFAULT_CHARACTER_END = "</character>"
    const val DEFAULT_OUTFIT_START = "<outfit>"
    const val DEFAULT_OUTFIT_END = "</outfit>"

    data class Archive(
        val kind: String,
        val name: String,
        val aliases: List<String> = emptyList(),
        val trigger: String = "",
        val description: String = "",
        /** 角色绑定的服装名称；只有角色档案使用。 */
        val boundOutfits: List<String> = emptyList(),
        val parts: Map<String, String> = emptyMap(),
        val rawBlock: String = ""
    )

    private val nameKeys = setOf("NAME", "名称", "名字", "姓名")
    private val aliasKeys = setOf("ALIASES", "ALIAS", "别名", "别称")
    private val triggerKeys = setOf("TRIGGER", "触发词", "专属触发词")
    private val descriptionKeys = setOf("DESCRIPTION", "DESC", "描述", "说明", "简介")
    private val outfitKeys = setOf("OUTFITS", "OUTFIT", "专属服装", "绑定服装", "服装")

    private val placeholder = Regex("^(?:无|无绑定|无专属服装|暂无|留空|none|null|n/a|-+|—+|/)$", RegexOption.IGNORE_CASE)

    /** 提取正文里全部档案，按出现顺序返回。 */
    fun extract(text: String): List<Archive> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Archive>()
        out += extractKind(text, MaterialParts.KIND_CHARACTER,
            DEFAULT_CHARACTER_START, DEFAULT_CHARACTER_END, DEFAULT_OUTFIT_START)
        out += extractKind(text, MaterialParts.KIND_OUTFIT,
            DEFAULT_OUTFIT_START, DEFAULT_OUTFIT_END, DEFAULT_CHARACTER_START)
        return out
    }

    private fun extractKind(
        text: String,
        kind: String,
        startTag: String,
        endTag: String,
        otherStart: String
    ): List<Archive> {
        val out = ArrayList<Archive>()
        var from = 0
        while (true) {
            val start = text.indexOf(startTag, from, ignoreCase = true)
            if (start < 0) break
            val bodyStart = start + startTag.length
            val end = text.indexOf(endTag, bodyStart, ignoreCase = true)
            if (end < 0) break
            // 档案块内部再出现另一类档案的起始符，说明这一块没有正常闭合，跳过避免跨块吞内容。
            val nested = text.indexOf(otherStart, bodyStart, ignoreCase = true)
            if (nested in bodyStart until end) {
                from = nested
                continue
            }
            val body = text.substring(bodyStart, end)
            parseBlock(kind, body, text.substring(start, end + endTag.length))?.let(out::add)
            from = end + endTag.length
        }
        return out
    }

    /** 解析单个档案块；没有名称时返回 null。 */
    fun parseBlock(kind: String, body: String, rawBlock: String = ""): Archive? {
        var name = ""
        val aliases = ArrayList<String>()
        var trigger = ""
        var description = ""
        val boundOutfits = ArrayList<String>()
        val parts = LinkedHashMap<String, String>()

        body.lineSequence().forEach { rawLine ->
            val line = preprocess(rawLine)
            if (line.isEmpty()) return@forEach
            val colon = findColon(line)
            if (colon <= 0) return@forEach
            val key = stripKeyNote(line.substring(0, colon))
            val value = unwrapValue(line.substring(colon + 1))
            if (key.isBlank() || value.isBlank() || isPlaceholder(value)) return@forEach
            val upper = key.uppercase()
            when {
                upper in nameKeys -> {
                    val segments = value.split('|', ',', '，', '、').map(String::trim)
                        .filter { it.isNotEmpty() && !isPlaceholder(it) }
                    if (segments.isNotEmpty()) {
                        if (name.isBlank()) {
                            name = segments.first()
                            segments.drop(1).forEach { pushAlias(aliases, it) }
                        } else segments.forEach { pushAlias(aliases, it) }
                    }
                }
                upper in aliasKeys -> splitTokens(value).forEach { pushAlias(aliases, it) }
                upper in triggerKeys -> trigger = value
                upper in descriptionKeys -> description = value
                upper in outfitKeys && kind == MaterialParts.KIND_CHARACTER ->
                    splitTokens(value).forEach { item ->
                        if (boundOutfits.none { it.equals(item, ignoreCase = true) }) boundOutfits += item
                    }
                else -> MaterialParts.normalizePartKey(kind, key)?.let { part ->
                    parts[part] = parts[part]?.let { MaterialParts.mergeLayeredPartTags(it, value, kind) } ?: value
                }
            }
        }
        if (name.isBlank() && aliases.isNotEmpty()) name = aliases.removeAt(0)
        if (name.isBlank()) return null
        val cleanAliases = aliases.filterNot { it.equals(name, ignoreCase = true) }.distinctBy { it.lowercase() }
        return Archive(
            kind = kind,
            name = name,
            aliases = cleanAliases,
            trigger = trigger,
            description = description,
            boundOutfits = boundOutfits,
            parts = parts,
            rawBlock = rawBlock
        )
    }

    private fun pushAlias(target: MutableList<String>, raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty() || isPlaceholder(clean)) return
        if (target.none { it.equals(clean, ignoreCase = true) }) target += clean
    }

    private fun splitTokens(raw: String): List<String> =
        raw.split('|', ',', '，', '、').map(String::trim).filter { it.isNotEmpty() && !isPlaceholder(it) }

    private fun isPlaceholder(raw: String): Boolean = placeholder.matches(raw.trim())

    /** 去掉列表符号、序号与加粗标记，便于解析模型输出的 Markdown 列表。 */
    private fun preprocess(raw: String): String {
        var line = raw.trim()
        line = line.replace(Regex("^(?:[-*•]+|\\d+[.)、])\\s+"), "")
        line = line.replace(Regex("^\\*\\*(.+?)\\*\\*(?=\\s*[:：])"), "$1")
        line = line.replace(Regex("^__(.+?)__(?=\\s*[:：])"), "$1")
        return line.trim()
    }

    /** 取括号外的第一个冒号，避免把 `(tag:1.2)` 里的冒号当成键值分隔。 */
    private fun findColon(line: String): Int {
        var paren = 0
        var square = 0
        line.forEachIndexed { index, ch ->
            when (ch) {
                '(', '（' -> paren++
                ')', '）' -> paren = (paren - 1).coerceAtLeast(0)
                '[', '【' -> square++
                ']', '】' -> square = (square - 1).coerceAtLeast(0)
                ':', '：' -> if (paren == 0 && square == 0) return index
            }
        }
        return -1
    }

    /** 剥离键名末尾的括号备注：`face(容貌)`、`NAME（名称）`、`top[上装]`。 */
    private fun stripKeyNote(raw: String): String = raw.trim()
        .replace(Regex("[`*]"), "")
        .trim('_', ' ')
        .replace(Regex("\\s*(?:\\([^)]*\\)|（[^）]*）|\\[[^\\]]*\\]|【[^】]*】)\\s*$"), "")
        .trim()

    private fun unwrapValue(raw: String): String {
        val value = raw.trim()
        return if (value.length >= 2 && value.startsWith('`') && value.endsWith('`')) {
            value.substring(1, value.length - 1).trim()
        } else value
    }
}

/** 档案导入时与同名素材的处理方式。 */
enum class ArchiveMergeStrategy { IMPORT_NEW, OVERWRITE, FILL_EMPTY }

/**
 * 把提取出的档案合并进已有素材。
 *
 * 三条规则与 ST-DrawAssistant 一致：
 * 1. [ArchiveMergeStrategy.IMPORT_NEW]：忽略同名，始终新建；
 * 2. [ArchiveMergeStrategy.OVERWRITE]：用档案里的非空字段覆盖，空字段保留原值；
 * 3. [ArchiveMergeStrategy.FILL_EMPTY]：只补原有素材里为空的说明、触发词与部位。
 *
 * 别名在所有策略下都取并集，避免丢失用户已经写过的叫法。
 */
object MaterialArchiveMerge {
    fun merge(
        existing: com.mozhi.reader.core.database.entity.StudioMaterialEntity?,
        archive: MaterialArchiveExtractor.Archive,
        strategy: ArchiveMergeStrategy,
        now: Long = System.currentTimeMillis()
    ): com.mozhi.reader.core.database.entity.StudioMaterialEntity {
        val newId = java.util.UUID.randomUUID().toString()
        if (existing == null || strategy == ArchiveMergeStrategy.IMPORT_NEW) {
            return com.mozhi.reader.core.database.entity.StudioMaterialEntity(
                id = newId,
                bookId = existing?.bookId,
                name = archive.name,
                category = if (archive.kind == MaterialParts.KIND_CHARACTER) "CHARACTER" else "STYLE",
                kind = archive.kind,
                partsJson = MaterialParts.encodeParts(archive.parts),
                trigger = archive.trigger,
                aliases = archive.aliases.joinToString(","),
                description = archive.description,
                boundOutfitIds = existing?.boundOutfitIds ?: "[]",
                referenceIds = existing?.referenceIds ?: "[]",
                favorite = existing?.favorite ?: false,
                useCount = existing?.useCount ?: 0,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
        }
        val overwrite = strategy == ArchiveMergeStrategy.OVERWRITE
        val fillEmpty = strategy == ArchiveMergeStrategy.FILL_EMPTY
        val parts = mergeParts(existing.partsJson, archive.parts, overwrite)
        val aliases = (splitAliases(existing.aliases) + archive.aliases)
            .filterNot { it.equals(existing.name, ignoreCase = true) }
            .distinctBy { it.lowercase() }
        return existing.copy(
            partsJson = MaterialParts.encodeParts(parts),
            trigger = when {
                overwrite && archive.trigger.isNotBlank() -> archive.trigger
                fillEmpty && existing.trigger.isBlank() -> archive.trigger
                else -> existing.trigger
            },
            description = when {
                overwrite && archive.description.isNotBlank() -> archive.description
                fillEmpty && existing.description.isBlank() -> archive.description
                else -> existing.description
            },
            aliases = aliases.joinToString(","),
            updatedAt = now
        )
    }

    private fun mergeParts(existingJson: String, incoming: Map<String, String>, overwrite: Boolean): Map<String, String> {
        val current = MaterialParts.decodeParts(existingJson).toMutableMap()
        incoming.forEach { (key, value) ->
            if (value.isBlank()) return@forEach
            val old = current[key]
            current[key] = when {
                old.isNullOrBlank() -> value
                overwrite -> value
                else -> old
            }
        }
        return current
    }

    private fun splitAliases(raw: String): List<String> =
        raw.split(',', '，', '|', '｜').map(String::trim).filter(String::isNotEmpty)
}
