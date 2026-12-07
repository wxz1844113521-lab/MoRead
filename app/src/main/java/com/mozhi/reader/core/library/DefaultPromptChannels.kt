package com.mozhi.reader.core.library

import com.mozhi.reader.core.media.PromptChannel

/**
 * 内置提示词通道。内容改编自 ST-DrawAssistant 的 prompt-channels 预设，
 * 但只保留与 MoRead 单次规划调用相关的部分：写作规范、素材档案、宏调用。
 */
object DefaultPromptChannels {
    data class Draft(
        val id: String,
        val name: String,
        val kind: String,
        val triggerMode: String,
        val keywords: String,
        val scanDepth: Int,
        val position: Int,
        val depth: Int,
        val role: Int,
        val content: String,
        val enabled: Boolean = true
    )

    private val storyCore = """
        <image_generation_instruction>
        你正在为小说正文规划一张插图。只输出一个画面，先想清楚再写：
        1. 景别与视角：close-up、upper_body、cowboy_shot、full_body、wide_shot 等景别，以及 from_below、from_above、from_side、from_behind、pov 等机位。
        2. 人物与着装：确认画面中出现的角色身份、当前可见外观与着装；已收录素材用 `${'$'}名称-宏-状态${'$'}` 引用。
        3. 动作与神情：当前瞬间的姿态、动作、肢体接触、表情和视线关系。
        4. 环境与光影：场景地点、陈设、道具、天气、时段、光线方向与冷暖。

        标签写法：全小写英文标签，半角逗号加空格分隔，复合词用下划线。作品来源与原作角色名保留官方拼写。
        标签顺序：人数与 solo → 人物标识 → 当前服装 → 动作神情与视线 → 景别机位 → 环境道具 → 光影。
        画质、画风与通用负向词由外部绘图预设提供，这里只组织画面主体。
        </image_generation_instruction>
    """.trimIndent()

    private val storyNatural = """
        <image_generation_instruction>
        你正在为小说正文规划一张插图。只输出一个画面，用自然语言描述：
        1. 景别、视角与构图：镜头范围、拍摄角度、主体位置与视觉焦点。
        2. 人物与着装：人物身份、当前外观与可见着装，以及各自在画面中的位置。
        3. 空间、动作与材质：姿态、动作关系、肢体接触、表情、视线，以及衣物、皮肤、物件与环境的材质。
        4. 光影与画面文字：光源、色温与光影效果；需要画入画面的文字记录原文与位置。

        画风由外部绘图预设提供，这里只写这一幅画面的内容。
        </image_generation_instruction>
    """.trimIndent()

    private val materialDatabase = """
        <image_database>
          <character_database>
        {{角色启用列表}}
          </character_database>

          <outfit_database>
        {{服装启用列表}}
          </outfit_database>
        </image_database>
    """.trimIndent()

    private val macroInstruction = """
        <drawing_macro_instruction>
        根据 <image_database> 和可用宏列表，为已收录角色及其当前穿着的服装调用素材宏；同时补充当前画面的动作、表情、衣物状态、环境和光影。

        素材宏严格写为 `${'$'}名称-宏-状态${'$'}`，宏内不添加空格。名称采用可用宏列表中实际定义的名称；<image_database> 中的主名称与别名用于识别对应素材。

        角色状态：covered 表示私密部位由当前衣物遮挡；exposed 表示衣物敞开、滑落或撩开后实际显露；nude 表示全身衣物已脱下。
        服装状态：intact 表示按套装正常穿着；disheveled 表示衣物敞开、撩起、半褪、滑落或破损。

        常规穿着使用 covered 角色宏与 intact 服装宏。衣物仍穿在身上但状态变化时，按实际可见状态使用 covered 或 exposed，并调用对应的 disheveled 服装宏。全裸时只调用 nude 角色宏。
        服装宏只展开当前仍穿着的衣物；已脱下的衣物用当前穿着描述呈现。角色已收录但穿着临时服装时，调用角色宏并手写服装；未收录角色按画面所见描述外貌与衣着。

        <character_macros>
        {{角色可用宏列表}}
        </character_macros>

        <outfit_macros>
        {{服装可用宏列表}}
        </outfit_macros>
        </drawing_macro_instruction>
    """.trimIndent()

    fun all(): List<Draft> = listOf(
        Draft(
            id = "story-tags",
            name = "画面规范 · 标准标签",
            kind = PromptChannel.KIND_STORY,
            triggerMode = PromptChannel.TRIGGER_ALWAYS,
            keywords = "",
            scanDepth = 2,
            position = 0,
            depth = 0,
            role = 0,
            content = storyCore
        ),
        Draft(
            id = "story-natural",
            name = "画面规范 · 自然语言",
            kind = PromptChannel.KIND_STORY,
            triggerMode = PromptChannel.TRIGGER_ALWAYS,
            keywords = "",
            scanDepth = 2,
            position = 0,
            depth = 0,
            role = 0,
            content = storyNatural,
            enabled = true
        ),
        Draft(
            id = "material-database",
            name = "素材档案注入",
            kind = PromptChannel.KIND_MATERIAL,
            triggerMode = PromptChannel.TRIGGER_ALWAYS,
            keywords = "",
            scanDepth = 2,
            position = 1,
            depth = 0,
            role = 0,
            content = materialDatabase
        ),
        Draft(
            id = "material-macros",
            name = "素材宏调用规范",
            kind = PromptChannel.KIND_MATERIAL,
            triggerMode = PromptChannel.TRIGGER_ALWAYS,
            keywords = "",
            scanDepth = 2,
            position = 1,
            depth = 0,
            role = 0,
            content = macroInstruction
        )
    )
}
