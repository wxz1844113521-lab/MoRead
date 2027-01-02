package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.ThinkingBlockStripper
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.ai.media.AutoComicStrategy
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ComicPanelPromptSupport
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity

/**
 * Shared helpers for SceneWeave Batch 2 multi-panel comic planning and spacious Chinese draft
 * authoring. Keeps [SelectionDirectIllustrationEngine] concise and under governance caps.
 */
internal object SelectionDirectComicSupport {

    fun buildComicGuidance(
        overrides: SelectionDirectOverrides,
        useTags: Boolean,
        preservePermanentTraitsOnly: Boolean
    ): String {
        if (!overrides.panelMode.isMultiPanel) return ""
        return ComicPanelPromptSupport.buildComicInstructionBlock(
            mode = overrides.panelMode,
            panelDescriptions = overrides.panelDrafts,
            useTags = useTags,
            preservePermanentTraitsOnly = preservePermanentTraitsOnly
        )
    }

    fun resolveSizeForPanelMode(mode: ComicPanelMode, baseSize: String?): String? =
        ComicPanelPromptSupport.preferredCanvasSize(mode, baseSize)

    fun injectPanelStructure(
        positive: String,
        mode: ComicPanelMode,
        panelDescriptions: List<String>,
        useTags: Boolean,
        novelAiV5: Boolean
    ): String = ComicPanelPromptSupport.injectComicPromptStructure(
        basePrompt = positive,
        mode = mode,
        panelDescriptions = panelDescriptions,
        useTags = useTags,
        novelAiV5 = novelAiV5
    )

    fun buildChineseDraftMessages(
        excerpt: String,
        mode: ComicPanelMode,
        characterNotes: List<Pair<String, String>>,
        extraInstruction: String,
        isNsfw: Boolean,
        quickModifier: String
    ): List<ChatMessage> {
        val formatRule = if (mode.isMultiPanel) {
            "请按「第1格：……」「第2格：……」共 ${mode.panelCount} 格输出，每格 1~2 句具体可视化的中文画面描述（景别机位、站位朝向、具体肢体与双手动作落点、体态轮廓、表情眼神、光影氛围），确保人物外貌前后一致且节奏递进。不要输出任何英文、解释或标题。"
        } else {
            "请用 2~4 句自然、富有动态张力的中文直接描述这一幕：写清机位景别、动作正在发生的瞬间（重心倾角、双手与双腿的具体姿态和接触点、衣袂发丝动势）、人物体态外貌、眼神落点与微表情、环境光影，避免静态正面站姿。不要输出任何英文、解释或标题。"
        }
        val nsfwRule = if (isNsfw) {
            "\n这是无审查亲密场景，请忠实保留原文中的亲密动作、神态与着装/裸露细节，不要回避或添加日常常服。"
        } else ""
        val system = "你是小说插画的中文画面草稿助手，只负责把原文转写成大白话可视化中文画面描述。\n$formatRule$nsfwRule"
        val user = buildString {
            if (characterNotes.isNotEmpty()) {
                append("【角色设定参考】\n")
                characterNotes.filter { it.second.isNotBlank() }.forEach { (name, desc) ->
                    append("$name：$desc\n")
                }
                append('\n')
            }
            append("【原文选段】\n")
            append(excerpt.trim())
            if (extraInstruction.isNotBlank()) {
                append("\n\n【补充要求】\n")
                append(extraInstruction.trim())
            }
            if (quickModifier.isNotBlank()) {
                append("\n\n【氛围微调】\n")
                append(quickModifier.trim())
            }
        }
        return listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, user))
    }

    fun parseChineseDraftReply(raw: String, mode: ComicPanelMode): Pair<String, List<String>> {
        val clean = ThinkingBlockStripper.strip(raw)
            .removePrefix("```markdown")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (!mode.isMultiPanel) return clean to listOf(clean)
        val panels = ComicPanelPromptSupport.splitComicDraftPanels(clean, mode.panelCount)
        val normalized = ComicPanelPromptSupport.normalizePanelList(panels, mode.panelCount)
        return ComicPanelPromptSupport.composeComicDraftText(mode, normalized) to normalized
    }

    fun fallbackChineseDraft(excerpt: String, mode: ComicPanelMode): Pair<String, List<String>> {
        val snippet = excerpt.trim().replace(Regex("\\s+"), " ").take(240)
        if (!mode.isMultiPanel) return snippet to listOf(snippet)
        val sentences = excerpt.split(Regex("[。！？!?\\n]+")).map(String::trim).filter(String::isNotEmpty)
        val panels = List(mode.panelCount) { idx ->
            when {
                sentences.size >= mode.panelCount -> {
                    val start = idx * sentences.size / mode.panelCount
                    val end = ((idx + 1) * sentences.size / mode.panelCount).coerceAtLeast(start + 1)
                    sentences.subList(start, end.coerceAtMost(sentences.size)).joinToString("。")
                }
                idx < sentences.size -> sentences[idx]
                else -> snippet.take(60)
            }
        }
        return ComicPanelPromptSupport.composeComicDraftText(mode, panels) to panels
    }

    /** Optional auto-illustration instruction suffix when user enables multi-panel comic strategy. */
    fun buildAutoComicInstruction(
        strategyValue: Int,
        policy: IllustrationAutomationPolicy,
        chapterBody: String,
        chapterNsfw: Boolean
    ): String {
        val strategy = AutoComicStrategy.fromValue(strategyValue)
        if (strategy == AutoComicStrategy.OFF) return ""
        val effective = if (policy.density == IllustrationDensity.COMIC && strategy == AutoComicStrategy.ACTIVE) {
            ComicPanelMode.THREE_PANEL
        } else {
            ComicPanelPromptSupport.resolveAutoComicMode(strategy, chapterBody, isNsfw = chapterNsfw)
        }
        if (!effective.isMultiPanel) return ""
        return ComicPanelPromptSupport.buildComicInstructionBlock(
            mode = effective,
            useTags = true,
            preservePermanentTraitsOnly = chapterNsfw
        )
    }

    fun buildEffectiveInstruction(
        overrides: SelectionDirectOverrides,
        useTags: Boolean,
        preservePermanentTraitsOnly: Boolean,
        structuredSlots: Boolean = false
    ): String {
        val base = overrides.extraInstruction.trim()
        val parts = buildList {
            add(SelectionDirectActionSupport.buildActionMorphGuidance(useTags, structuredSlots))
            if (overrides.isNsfw) {
                add("NSFW 成人向无审查场景：忠实还原原文中的亲密动作、着装/裸露与神态细节，不要回避或软化描述。")
            }
            if (overrides.highFidelity) add(HighFidelityPromptSupport.buildGuidance(useTags))
            if (overrides.quickModifier.isNotBlank()) add(overrides.quickModifier.trim())
            val comic = buildComicGuidance(overrides, useTags, preservePermanentTraitsOnly)
            if (comic.isNotBlank()) add(comic)
            if (base.isNotBlank()) add(base)
        }
        return parts.joinToString("\n")
    }

    fun buildChineseToPromptMessages(
        chineseDraft: String,
        mode: ComicPanelMode,
        useTags: Boolean,
        isNsfw: Boolean
    ): List<ChatMessage> {
        val contract = if (useTags) {
            "Convert the Chinese scene description into rich, anatomically precise lowercase English Danbooru tags plus concise 3-6 word English action/pose phrases separated by commas. Faithfully preserve dynamic body tilt, weight shift, exact placement of both hands and legs, physique/silhouette, flowing hair/fabric motion, gaze direction, micro-expression, camera angle, and source#/target# interaction cues. ASCII only."
        } else {
            "Convert the Chinese scene description into 2-4 vivid, cinematic English sentences preserving exact body posture, hand/limb placement, physique silhouette, movement momentum, gaze interaction, micro-expression, lighting and camera angle. ASCII only."
        }
        val panelRule = if (mode.isMultiPanel) {
            " Preserve the ${mode.panelCount}-panel comic structure using 'Panel 1: ..., Panel 2: ...' lines."
        } else ""
        val nsfwRule = if (isNsfw) {
            " This is an uncensored intimate scene: faithfully preserve intimate details and do NOT add everyday clothing."
        } else ""
        val system = "You are a precise image prompt translator. $contract$panelRule$nsfwRule Return only the prompt."
        return listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, chineseDraft.trim()))
    }

    suspend fun compileChineseDraftPrompt(
        runtime: NovelAiIllustrationRuntime,
        promptResolver: com.mozhi.reader.ai.client.IllustrationPromptClientResolver,
        draft: SelectionDirectDraft,
        editedChineseOverview: String,
        editedPanels: List<String>,
        panelMode: ComicPanelMode
    ): String {
        val resolvedImage = runtime.clients.imageGeneration(draft.schemeId)
        val settingsApi = resolvedImage.settings
        val isPixiv = PixivSearchPromptSupport.isPixivProvider(settingsApi?.provider) || resolvedImage.client.capabilities.pixivTagSearch
        val useTags = resolvedImage.client.capabilities.tags
        val isV5 = ComicPanelPromptSupport.isNovelAiV5(settingsApi)
        val cleanText = if (panelMode.isMultiPanel) {
            ComicPanelPromptSupport.composeComicDraftText(panelMode, editedPanels)
        } else editedChineseOverview.trim()
        if (isPixiv) {
            return runCatching {
                val msgs = PixivSearchPromptSupport.buildChineseDraftToPixivMessages(cleanText, draft.isNsfw)
                val raw = promptResolver.runWithContentFilterFallback(
                    isNsfw = draft.isNsfw,
                    role = com.mozhi.reader.core.database.entity.ModelRole.IMAGE_PROMPT,
                    preferUncensored = draft.isNsfw
                ) { chat ->
                    com.mozhi.reader.ai.client.ChatStreamSupport.chatStreamingWithRetry(
                        chat.client, msgs, chat.options.copy(reasoning = null)
                    )
                }
                PixivSearchPromptSupport.cleanDirectorOutput(raw).ifBlank { draft.positive }
            }.getOrDefault(draft.positive)
        }
        val translated = if (isV5) {
            cleanText
        } else runCatching {
            val msgs = buildChineseToPromptMessages(cleanText, panelMode, useTags, draft.isNsfw)
            promptResolver.runWithContentFilterFallback(
                isNsfw = draft.isNsfw,
                role = com.mozhi.reader.core.database.entity.ModelRole.IMAGE_PROMPT,
                preferUncensored = draft.isNsfw
            ) { chat ->
                com.mozhi.reader.ai.client.ChatStreamSupport.chatStreamingWithRetry(
                    chat.client, msgs, chat.options.copy(reasoning = null)
                )
            }.trim()
        }.getOrDefault(draft.positive)
        return injectPanelStructure(
            positive = translated.ifBlank { draft.positive },
            mode = panelMode,
            panelDescriptions = if (panelMode.isMultiPanel) editedPanels else emptyList(),
            useTags = useTags,
            novelAiV5 = isV5
        )
    }
}
