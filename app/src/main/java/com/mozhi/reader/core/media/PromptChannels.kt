package com.mozhi.reader.core.media

/**
 * 生图提示词通道：把一段说明按触发条件拼进「写提示词的助手」的系统提示词。
 *
 * 与 ST-DrawAssistant 的 prompt-injector 对齐的部分是触发方式（always / keyword / regex）、
 * 扫描最近 N 条正文、按 (position, depth, role) 聚合、桶内按 sortOrder 升序拼接。
 * MoRead 只有一次规划调用，因此 position=0 进系统提示词前段，position=1 进后段，
 * position=2 进用户消息前缀。
 */
data class PromptChannel(
    val id: String,
    val name: String,
    val kind: String = KIND_STORY,
    val triggerMode: String = TRIGGER_ALWAYS,
    val keywords: String = "",
    val scanDepth: Int = 2,
    val position: Int = 1,
    val depth: Int = 0,
    val role: Int = 0,
    val sortOrder: Int = 10,
    val content: String = "",
    val enabled: Boolean = true
) {
    companion object {
        const val KIND_STORY = "STORY"
        const val KIND_CHARACTER = "CHARACTER"
        const val KIND_OUTFIT = "OUTFIT"
        const val KIND_MATERIAL = "MATERIAL"

        const val TRIGGER_ALWAYS = "ALWAYS"
        const val TRIGGER_KEYWORD = "KEYWORD"
        const val TRIGGER_REGEX = "REGEX"
    }
}

data class PromptChannelContext(
    val recentText: String = "",
    val placeholders: Map<String, String> = emptyMap(),
    val materials: List<MacroMaterial> = emptyList(),
    val characterRules: List<MaterialMacroRule> = MaterialMacros.CHARACTER_RULES,
    val outfitRules: List<MaterialMacroRule> = MaterialMacros.OUTFIT_RULES,
    val macroTemplate: String = MaterialMacros.TEMPLATE_MACRO,
    val purpose: String = PURPOSE_SCENE,
    val preferTags: Boolean? = null,
    val preferNovelAi: Boolean = false
) {
    companion object {
        const val PURPOSE_SCENE = "SCENE"
        const val PURPOSE_ARCHIVE = "ARCHIVE"
        const val PURPOSE_ALL = "ALL"
    }
}

data class RenderedChannel(
    val channel: PromptChannel,
    val content: String
)

data class PromptChannelResult(
    val systemPrefix: String = "",
    val systemSuffix: String = "",
    val userPrefix: String = "",
    val matched: List<String> = emptyList(),
    val skipped: List<String> = emptyList()
)

object PromptChannels {
    private enum class StoryDialect { NOVELAI, TAGS, NATURAL }

    private val materialListPlaceholders = listOf("{{角色启用列表}}", "{{服装启用列表}}")
    private val macroListPlaceholders = listOf("{{角色可用宏列表}}", "{{服装可用宏列表}}")

    fun matches(channel: PromptChannel, context: PromptChannelContext): Boolean {
        if (!channel.enabled || channel.content.isBlank()) return false
        if (!isApplicable(channel, context)) return false
        if (channel.kind == PromptChannel.KIND_STORY && context.preferTags != null && storyDialect(channel) != null) {
            return true
        }
        return when (channel.triggerMode.uppercase()) {
            PromptChannel.TRIGGER_ALWAYS -> true
            PromptChannel.TRIGGER_KEYWORD -> keywordHit(channel.keywords, scanText(context.recentText, channel.scanDepth))
            PromptChannel.TRIGGER_REGEX -> regexHit(channel.keywords, scanText(context.recentText, channel.scanDepth))
            else -> false
        }
    }

    private fun isApplicable(channel: PromptChannel, context: PromptChannelContext): Boolean {
        if (context.purpose == PromptChannelContext.PURPOSE_SCENE) {
            val isArchiveKind = channel.kind == PromptChannel.KIND_CHARACTER || channel.kind == PromptChannel.KIND_OUTFIT
            if (isArchiveKind && !hasMacroInstruction(channel.content)) return false
        }
        if (channel.kind == PromptChannel.KIND_MATERIAL ||
            materialListPlaceholders.any { it in channel.content } ||
            macroListPlaceholders.any { it in channel.content }
        ) {
            if (!hasRelevantMaterials(channel.content, context)) return false
        }
        if (channel.kind == PromptChannel.KIND_STORY && context.preferTags != null) {
            val dialect = storyDialect(channel) ?: return true
            return when (dialect) {
                StoryDialect.NOVELAI -> context.preferTags && context.preferNovelAi
                StoryDialect.TAGS -> context.preferTags
                StoryDialect.NATURAL -> !context.preferTags
            }
        }
        return true
    }

    private fun hasMacroInstruction(content: String): Boolean =
        "<drawing_macro_instruction>" in content || macroListPlaceholders.any { it in content }

    private fun hasRelevantMaterials(content: String, context: PromptChannelContext): Boolean {
        val active = context.materials.filter { it.name.isNotBlank() }
        if (active.isEmpty()) return false
        val needsChar = "{{角色启用列表}}" in content || "{{角色可用宏列表}}" in content
        val needsOutfit = "{{服装启用列表}}" in content || "{{服装可用宏列表}}" in content
        if (!needsChar && !needsOutfit) return true
        val hasChar = needsChar && active.any { it.kind == PromptChannel.KIND_CHARACTER }
        val hasOutfit = needsOutfit && active.any { it.kind == PromptChannel.KIND_OUTFIT }
        return hasChar || hasOutfit
    }

    private fun storyDialect(channel: PromptChannel): StoryDialect? {
        val id = channel.id.lowercase()
        val name = channel.name.lowercase()
        val content = channel.content
        val lowerContent = content.lowercase()
        return when {
            id.contains("novelai") || name.contains("novelai") || "artist:" in content || "novelai" in lowerContent -> StoryDialect.NOVELAI
            id.contains("natural") || name.contains("自然语言") || "Natural Language" in content || "自然语言" in content -> StoryDialect.NATURAL
            id.contains("story-tags") || id.contains("story-standard") || name.contains("标准标签") ||
                "danbooru" in lowerContent || "Standard Tags" in content -> StoryDialect.TAGS
            else -> null
        }
    }

    private fun scanText(text: String, depth: Int): String {
        if (text.isBlank()) return ""
        if (depth <= 0) return text
        val lines = text.lines().filter(String::isNotBlank)
        return lines.takeLast(depth.coerceAtMost(40)).joinToString("\n")
    }

    fun keywordHit(raw: String, text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return splitKeywords(raw).any { it.isNotBlank() && lower.contains(it.lowercase()) }
    }

    fun regexHit(raw: String, text: String): Boolean {
        if (text.isBlank()) return false
        return splitKeywords(raw).any { pattern ->
            runCatching { Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrDefault(false)
        }
    }

    /** 关键词与正则都按逗号/换行分隔；`/pattern/flags` 形式取中间部分。 */
    fun splitKeywords(raw: String): List<String> = raw.split(',', '，', '\n')
        .map(String::trim)
        .filter(String::isNotEmpty)
        .map { token ->
            if (token.length > 2 && token.startsWith('/')) {
                val last = token.lastIndexOf('/')
                if (last > 0) token.substring(1, last) else token
            } else token
        }

    fun render(
        channels: List<PromptChannel>,
        context: PromptChannelContext
    ): PromptChannelResult {
        val matched = ArrayList<RenderedChannel>()
        val skipped = ArrayList<String>()
        val candidates = channels.sortedWith(compareBy({ it.position }, { it.sortOrder }, { it.name }))
            .filter { channel ->
                val hit = matches(channel, context)
                if (!hit) skipped += channel.name
                hit
            }
        val hasNovelAiStory = candidates.any {
            it.kind == PromptChannel.KIND_STORY && storyDialect(it) == StoryDialect.NOVELAI
        }
        val seenDialects = HashSet<StoryDialect>()
        val seenContents = HashSet<String>()
        candidates.forEach { channel ->
            val dialect = if (channel.kind == PromptChannel.KIND_STORY) storyDialect(channel) else null
            if (dialect != null && ((dialect == StoryDialect.TAGS && hasNovelAiStory) || !seenDialects.add(dialect))) {
                skipped += channel.name
                return@forEach
            }
            val rendered = renderContent(channel.content, context).trim()
            if (rendered.isEmpty() || !seenContents.add(rendered)) {
                skipped += channel.name
                return@forEach
            }
            matched += RenderedChannel(channel, rendered)
        }
        fun bucket(position: Int) = matched.filter { it.channel.position == position }
            .sortedWith(compareBy({ it.channel.sortOrder }, { it.channel.name }))
            .joinToString("\n\n") { it.content }
        return PromptChannelResult(
            systemPrefix = bucket(0),
            systemSuffix = bucket(1),
            userPrefix = bucket(2),
            matched = matched.map { it.channel.name },
            skipped = skipped
        )
    }

    /** 替换内置占位符；未知占位符原样保留，方便用户自己发现写错的名字。 */
    fun renderContent(content: String, context: PromptChannelContext): String {
        var text = content
        context.placeholders.forEach { (key, value) ->
            text = text.replace("{{$key}}", value)
        }
        if ("{{角色启用列表}}" in text) {
            text = text.replace("{{角色启用列表}}", materialRows(PromptChannel.KIND_CHARACTER, context))
        }
        if ("{{服装启用列表}}" in text) {
            text = text.replace("{{服装启用列表}}", materialRows(PromptChannel.KIND_OUTFIT, context))
        }
        if ("{{角色可用宏列表}}" in text) {
            text = text.replace("{{角色可用宏列表}}", macroRows(PromptChannel.KIND_CHARACTER, context))
        }
        if ("{{服装可用宏列表}}" in text) {
            text = text.replace("{{服装可用宏列表}}", macroRows(PromptChannel.KIND_OUTFIT, context))
        }
        return text
    }

    /** 素材档案行：名称 + 别名 + 描述，只列已填内容的素材。 */
    private fun materialRows(kind: String, context: PromptChannelContext): String {
        val rows = context.materials.filter { it.kind == kind && it.name.isNotBlank() }.map { material ->
            val parts = ArrayList<String>()
            parts += material.name
            if (material.aliases.isNotEmpty()) parts += "别名: ${material.aliases.joinToString("|")}"
            if (material.description.isNotBlank()) parts += "描述: ${material.description}"
            "- " + parts.joinToString(" · ")
        }
        return if (rows.isEmpty()) "（暂无）" else rows.joinToString("\n")
    }

    private fun macroRows(kind: String, context: PromptChannelContext): String {
        val rules = if (kind == PromptChannel.KIND_OUTFIT) context.outfitRules else context.characterRules
        val rows = ArrayList<String>()
        context.materials.filter { it.kind == kind && it.name.isNotBlank() }.forEach { material ->
            val applicableRules = rules.filter { rule ->
                rule.name.isNotBlank() &&
                    rule.targetParts.any { part -> material.parts[part].orEmpty().isNotBlank() }
            }
            applicableRules.forEach { rule ->
                rows += context.macroTemplate
                    .replace("{{macro}}", "\$${material.name}-${rule.name}-<状态>\$")
                    .replace("{{key}}", rule.name)
                    .replace("{{description}}", rule.description)
                    .replace("{{parts}}", rule.targetParts.joinToString(", "))
            }
        }
        if (rows.isEmpty()) return "（暂无可用素材宏）"
        return rows.joinToString("\n")
    }
}
