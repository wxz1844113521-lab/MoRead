package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.media.ImageApiProvider

/**
 * Pixiv 伴读配图专属语言模型搜图指令与画风隔离辅助。
 * 参考 `SillyTavern-Pixiv-Companion`（`src/state.js`）的 `<插图规则>`，确保当生图渠道为
 * [ImageApiProvider.PIXIV] 时，所有规划入口都引导语言模型直接输出 1~3 个高命中 Pixiv 日文核心标签
 *（含 `<pic>` / `<pic-bg>` / `<pic-cg>` 镜头标注），且绝不混入 AI 绘画画风预设、质量词、画师串或权重语法。
 */
internal object PixivSearchPromptSupport {

    const val PIXIV_DIRECTOR_ID = "builtin-pixiv-search"
    const val PIXIV_DIRECTOR_NAME = "Pixiv 伴读搜图"

    /** 空画风占位：Pixiv 渠道禁止把 AI 画风预设/画师前缀/负面词拼入搜图提示词。 */
    val EMPTY_PIXIV_STYLE = StyleSpec(
        presetId = "pixiv",
        natural = "",
        tags = "",
        negative = "",
        fixedPositive = ""
    )

    fun isPixivProvider(provider: ImageApiProvider?): Boolean = provider == ImageApiProvider.PIXIV

    fun isPixivCapabilities(capabilities: ImageCapabilities?): Boolean = capabilities?.pixivTagSearch == true

    fun isPixivDirector(preset: DirectorPresetSnapshot?): Boolean =
        preset?.id == PIXIV_DIRECTOR_ID

    fun effectiveCapabilities(
        provider: ImageApiProvider?,
        capabilities: ImageCapabilities
    ): ImageCapabilities = if (provider == ImageApiProvider.PIXIV) {
        capabilities.copy(tags = true, multilingual = true, pixivTagSearch = true)
    } else {
        capabilities
    }

    /** 构建 Pixiv 伴读搜图核心规则块（参考 `SillyTavern-Pixiv-Companion` `<插图规则>`）。 */
    fun buildSearchRulesBlock(isNsfw: Boolean = false): String = buildString {
        appendLine("<插图规则>")
        appendLine("当前配图渠道为 Pixiv 站内搜图（不是 AI 绘画生成）。请根据当前段落画面，直接输出 1 组 Pixiv 搜图标签。")
        appendLine("按画面类型严格选用以下标签之一（仅输出这 1 个标签，不要附带任何解释或前后缀）：")
        appendLine("- 常规人物与场景：<pic tags=\"标签1,标签2,标签3\" />")
        appendLine("- 纯风景/无人空镜（不含人物）：<pic-bg tags=\"场景1,场景2,时间/天气\" />")
        appendLine("- 亲密/R-18/NSFW 剧情 CG：<pic-cg tags=\"R-18,NSFW动作/体位/亲密接触,神情/体态,场景\" />")
        appendLine("硬性要求：")
        appendLine("1. 禁止写 AI 绘画用的英文/中文长散文、画质词（如 masterpiece, best quality, absurdres, highres）、画师名、风格前缀（watercolor 等）或 NovelAI 权重语法（如 1.2::...::）。")
        appendLine("2. 直接输出 1~3 个高命中 Pixiv 常见日文核心标签，用英文逗号分隔；优先具体视觉要素：人物特征 + 动作/神情 + 场景/氛围（例如 `銀髪, 笑顔, カフェ`、`黒髪, 制服, 教室`、`夕暮れ, 海辺, 風景`）。")
        appendLine("3. 纯风景/无人空镜请选用 <pic-bg>，聚焦地点、时间与天气氛围，不要输出人物标签。")
        if (isNsfw) {
            appendLine("4. 当前为成人/亲密剧情，请优先选用 <pic-cg>，按剧情实际尺度输出常见 Pixiv R-18 日文标签（如 R-18, 裸, 乳首, 胸, 汗, 事後, 正常位, 後背位, 騎乗位, パイズリ, フェラ, 絶頂 等），不要回避或弱化为日常穿衣画面。")
        } else {
            appendLine("4. 若当前段落涉及成人/NSFW/亲密剧情，选用 <pic-cg> 并按剧情实际尺度输出常见 Pixiv R-18 日文标签（如 R-18, 裸, 乳首, 胸, 汗, 事後, 正常位, 後背位, 騎乗位, パイズリ, フェラ, 絶頂 等）。")
        }
        append("</插图规则>")
    }

    /** 构造单图导演/划线直出使用的 Pixiv 专属导演快照（彻底剥离画风前缀、负面词、prefill 与 AI 触发器）。 */
    fun pixivDirectorSnapshot(
        base: DirectorPresetSnapshot,
        isNsfw: Boolean = false
    ): DirectorPresetSnapshot = base.copy(
        id = PIXIV_DIRECTOR_ID,
        name = PIXIV_DIRECTOR_NAME,
        targetModelType = DirectorModelType.TAG,
        systemPrompt = buildString {
            appendLine("你是小说伴读的 Pixiv 搜图标签规划助手。阅读提供的角色外貌参考、前文背景与当前核心选段，直接输出最贴合该画面的 Pixiv 搜图标签。")
            appendLine()
            append(buildSearchRulesBlock(isNsfw = isNsfw))
        },
        prefill = "",
        qualityPrefix = "",
        negativePrompt = "",
        ambientTriggersEnabled = false,
        promptTriggerRules = emptyList()
    )

    fun ensurePixivDirector(
        base: DirectorPresetSnapshot,
        isNsfw: Boolean = false
    ): DirectorPresetSnapshot = pixivDirectorSnapshot(base, isNsfw)

    /** 划线/选段直出在 Pixiv 渠道下的补充要求（过滤掉 AI 画风与分格漫画指令，仅保留剧情与用户明确补充）。 */
    fun buildSelectionInstruction(
        isNsfw: Boolean,
        quickModifier: String,
        extraInstruction: String
    ): String = buildList {
        if (isNsfw) {
            add("当前为亲密/成人剧情，请直接输出对应尺度的 <pic-cg tags=\"R-18,...\" /> 日文标签。")
        }
        if (quickModifier.isNotBlank()) add(quickModifier.trim())
        if (extraInstruction.isNotBlank()) add(extraInstruction.trim())
    }.joinToString("\n")

    /** 为内置单次多镜规划器生成 Pixiv 搜图模式系统提示词（保持 `{"images":[...]}` JSON 契约以复用流式解析与锚点映射）。 */
    fun buildMultiShotSystemPrompt(limit: Int, isNsfw: Boolean): String = buildString {
        appendLine("You are the Pixiv companion illustration tag planner for a novel reader.")
        appendLine("Read the chapter excerpt and plan at most $limit Pixiv search moments in reading order, then return ONE JSON object only.")
        appendLine("Required schema:")
        appendLine(
            """{"images":[{"source":"verbatim quote from the excerpt","title":"short Chinese title","moment":"short scene summary","rating":"sfw|nsfw","size":"","scene":"<pic tags=\"銀髪, 笑顔, カフェ\" />","composition":{},"interaction":"","characters":[]}]}"""
        )
        appendLine("Rules:")
        appendLine("- Plan at most $limit distinct, visually rich story moments in reading order; fewer images are allowed for a short excerpt.")
        appendLine("- \"source\" must be a short verbatim phrase or sentence copied from the excerpt so the shot can be anchored; never paraphrase it.")
        appendLine("- Put the Pixiv search tag directly in \"scene\" using ONLY ONE of the three formats:")
        appendLine("  * Regular character + scene: <pic tags=\"タグ1, タグ2, タグ3\" /> (e.g. <pic tags=\"銀髪, 笑顔, カフェ\" />)")
        appendLine("  * Scenery / empty background without people: <pic-bg tags=\"場所, 時間/天気, 風景\" /> (e.g. <pic-bg tags=\"夕暮れ, 海辺, 風景\" />)")
        appendLine("  * Intimate / R-18 / NSFW CG: <pic-cg tags=\"R-18, NSFWタグ1, NSFWタグ2\" /> (e.g. <pic-cg tags=\"R-18, 裸, 乳首\" />)")
        appendLine("- Output 1 to 3 high-hit common Japanese Pixiv tags per shot separated by ASCII commas. Focus on concrete visible traits (hair/outfit + expression/action + setting/mood).")
        appendLine("- STRICTLY FORBIDDEN in \"scene\": AI image generation prose, quality words (masterpiece, best quality, absurdres, highres), artist names, style prefixes (watercolor, cel shading), NovelAI weight syntax (1.2::...::), or pixel dimensions.")
        appendLine("- Keep \"size\", \"interaction\" empty, \"composition\" as {}, and \"characters\" as [] so no English Danbooru tags pollute the Pixiv search query.")
        if (isNsfw) {
            appendLine("- Uncensored NSFW chapter mode: faithfully tag intimate or explicit scenes using <pic-cg tags=\"R-18,...\" /> with common Japanese Pixiv R-18 tags (e.g. R-18, 裸, 乳首, 胸, 汗, 事後, 正常位, 後背位, 騎乗位, パイズリ, フェラ, 絶頂) and set rating=\"nsfw\".")
        } else {
            appendLine("- Set rating=\"nsfw\" and use <pic-cg tags=\"R-18,...\" /> only for explicit intimate scenes; otherwise set rating=\"sfw\".")
        }
        appendLine("- Return no markdown fences and no text outside the JSON object.")
    }

    /** 为旧版单图场景整理（`ImageConsistencyRepository.plan`）生成 Pixiv 搜图系统提示词（保持 `ShotSpec` JSON 契约）。 */
    fun buildLegacyPlannerInstruction(
        custom: String = "",
        prefix: String = "",
        suffix: String = ""
    ): String = buildString {
        if (prefix.isNotBlank()) append(prefix.trim()).append("\n\n")
        appendLine("Plan one Pixiv companion illustration search query for the novel excerpt.")
        appendLine("""Return only JSON {"cast":[], "count":"", "action":"", "setting":"<pic tags=\"銀髪, 笑顔, カフェ\" />", "composition":"", "lighting":"", "mood":"", "characterSlots":[]}.""")
        appendLine("Put ONLY the Pixiv search tag in \"setting\" and leave all other text fields empty.")
        appendLine(buildSearchRulesBlock(isNsfw = false))
        if (suffix.isNotBlank()) append("\n\n").append(suffix.trim())
        if (custom.isNotBlank()) append("\n\nAdditional reader direction:\n").append(custom.trim().take(2_000))
    }

    /** 为中文草稿转 Pixiv 搜图标签生成消息。 */
    fun buildChineseDraftToPixivMessages(chineseDraft: String, isNsfw: Boolean): List<ChatMessage> {
        val system = buildString {
            appendLine("你是 Pixiv 伴读搜图标签转换助手。将用户提供的中文画面描述转为最贴合的 1 组 Pixiv 搜图标签，直接输出标签本身，不要解释。")
            append(buildSearchRulesBlock(isNsfw = isNsfw))
        }
        return listOf(
            ChatMessage(ChatRole.SYSTEM, system),
            ChatMessage(ChatRole.USER, chineseDraft.trim())
        )
    }

    /** 在 ST 预设路径万一用于 Pixiv 渠道时附加覆写指令。 */
    fun decorateInstructionIfPixiv(instruction: String, isPixiv: Boolean, isNsfw: Boolean): String {
        if (!isPixiv) return instruction
        val override = "【Pixiv 伴读搜图强制覆写】当前渠道为 Pixiv 搜图，请忽略一切 AI 绘画画师串、画质词和英文长句要求，在场景字段中直接输出 1 个 <pic tags=\"...\" />、<pic-bg tags=\"...\" /> 或 <pic-cg tags=\"R-18,...\" />（内含 1~3 个常见日文 Pixiv 核心标签）。" +
            if (isNsfw) "亲密剧情请按尺度输出 <pic-cg> 与常见 Pixiv R-18 日文标签。" else ""
        return listOf(instruction.trim(), override).filter(String::isNotBlank).joinToString("\n\n")
    }

    /** 清洗语言模型在 Pixiv 模式下返回的搜图标签：去思考块/代码围栏，优先保留 `<pic*>` 标签原形。 */
    fun cleanDirectorOutput(raw: String): String {
        var text = ThinkingBlockStripper.strip(raw).trim()
        text = text.removePrefix("```xml").removePrefix("```html").removePrefix("```json")
            .removePrefix("```markdown").removePrefix("```").removeSuffix("```").trim()
        PixivTagQueryPlanner.extractPicTrigger(text)?.let { trigger ->
            val cleanTags = trigger.rawTags
                .replace('，', ',').replace('、', ',')
                .split(',')
                .map(String::trim)
                .filter(String::isNotEmpty)
                .joinToString(", ")
            return "<${trigger.tagName} tags=\"$cleanTags\" />"
        }
        text = text.lines().map(String::trim).filter(String::isNotEmpty).joinToString(", ")
        text = text.replaceFirst(Regex("^(?:prompt|tags|pixiv)\\s*[:：]\\s*", RegexOption.IGNORE_CASE), "").trim()
        return text
            .trim('"', '“', '”', '\'', '`')
            .replace('，', ',').replace('、', ',')
            .replace(Regex("\\s*,\\s*"), ", ")
            .replace(Regex("(?:,\\s*){2,}"), ", ")
            .trim(' ', ',')
    }

    /** 为 `BuiltinShotCompiler` 在 Pixiv 渠道下提取纯搜图标签（绝不拼 `sfw`/`1girl`/画风前缀）。 */
    fun compilePixivPositive(scene: String, fallbackParts: List<String>, isNsfw: Boolean): String {
        val cleaned = cleanDirectorOutput(scene)
        if (cleaned.isNotBlank()) return cleaned
        val fallback = cleanDirectorOutput(fallbackParts.filter(String::isNotBlank).joinToString(", "))
        if (fallback.isNotBlank()) return fallback
        return if (isNsfw) "<pic-cg tags=\"R-18, 女の子\" />" else "<pic tags=\"女の子\" />"
    }

    /** 剥除合法 `<pic>` / `<pic-bg>` / `<pic-cg>` 标签后检查是否仍有非法 XML 残留（供 `StPresetFrozenPrompt` 复用）。 */
    fun stripValidPicTags(text: String): String =
        PixivTagQueryPlanner.PIC_TAG_REGEX.replace(text, "")
}
