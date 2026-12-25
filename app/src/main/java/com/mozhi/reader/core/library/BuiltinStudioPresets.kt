package com.mozhi.reader.core.library

import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.media.PromptChannel

/**
 * 内置预设库：把 ST-DrawAssistant 的社区配置整理成可一键安装的几组资料。
 *
 * 与「整包预设」不同，这里不带词库二进制，也不覆盖用户已有内容：安装时按名称去重，
 * 重名条目跳过，用户改过的同名条目不会被替换。
 */
data class BuiltinChannelDraft(
    val id: String,
    val name: String,
    val kind: String,
    val triggerMode: String,
    val keywords: String,
    val position: Int,
    val content: String,
    val enabled: Boolean = true
)

data class BuiltinMaterialDraft(
    val name: String,
    val kind: String,
    val aliases: String,
    val description: String,
    val trigger: String,
    val parts: Map<String, String>,
    val boundOutfitNames: List<String> = emptyList()
)

data class BuiltinStyleDraft(val name: String, val style: StyleSpec)

data class BuiltinPresetPack(
    val id: String,
    val name: String,
    val description: String,
    val channels: List<BuiltinChannelDraft> = emptyList(),
    val materials: List<BuiltinMaterialDraft> = emptyList(),
    val styles: List<BuiltinStyleDraft> = emptyList()
) {
    val itemCount: Int get() = channels.size + materials.size + styles.size
}

data class BuiltinInstallSummary(
    val channels: Int = 0,
    val materials: Int = 0,
    val styles: Int = 0,
    val skipped: Int = 0
) {
    val total: Int get() = channels + materials + styles
}

object BuiltinStudioPresets {
    private val storyStandard = """
        <illustration_direction>
        这一张插图用标准 Danbooru 标签表达，写入 JSON 的 action / setting / composition / lighting / mood 字段。

        先在心里按顺序过一遍：
        1. 景别与机位：close-up、upper_body、cowboy_shot、full_body、wide_shot，配合 from_below、from_above、from_side、from_behind、pov。
        2. 人物与着装：只写当前画面可见的状态；已收录素材用 ${'$'}名称-宏-状态${'$'} 引用，未收录角色按画面所见描述。
        3. 动作与神情：姿态、肢体接触、表情、视线关系。
        4. 环境与光影：地点、陈设、道具、天气、时段、光线方向与冷暖。

        标签写法：全小写英文，半角逗号加空格分隔，复合词用下划线；作品来源与原作角色名保留官方拼写。
        单人依次写人数与 solo、人物标识、当前服装、动作神情、景别机位、环境光影。
        多人先写总人数，再按人物分别写标识、服装、动作，最后写互动与共同构图。
        画质、画风与通用负向词由绘图预设提供，这里只组织画面主体。
        </illustration_direction>
    """.trimIndent()

    private val storyNovelAi = """
        <illustration_direction>
        这一张插图用 NovelAI V4.5 的写法表达，写入 JSON 的 action / setting / composition / lighting / mood 字段。

        常规外貌、服装、场景与动作用英文短语和空格分词；作品来源与原作角色名保留官方拼写，如 chen_(arknights)。
        需要强调的元素用 1.2::dramatic rim lighting:: 这样的权重语法；要抑制角色宏带出的多余特征时用 -1::glasses::。
        单人或纯景用一条平铺描述；多人时在 composition 里写清站位，并用 source# / target# / mutual# 标明动作归属。
        景别、机位、光影与道具按画面焦点组织，画师与画质标签交给绘图预设。
        </illustration_direction>
    """.trimIndent()

    private val storyNatural = """
        <illustration_direction>
        这一张插图用连贯的英文自然语言表达，写入 JSON 的 action / setting / composition / lighting / mood 字段。

        围绕同一场景中的一个明确瞬间，按景别机位、空间布局、人物方位、肢体动作、神情视线、环境道具、材质、光线的顺序组织。
        人物用姓名或代词衔接，不重复外貌卡里已有的基础描述；复杂多人互动可分段写前中后景与空间关系，各段仍属同一幅画面。
        需要画入画面的文字严格依据正文，用英文双引号写出，并说明文字所在物件与画面位置。
        画风与画质修饰交给绘图预设，这里只写这一幅画面的内容。
        </illustration_direction>
    """.trimIndent()

    private val materialDesign = """
        <character_design_instruction>
        这段规范只在用户明确要求新增或修改角色档案、服装档案时生效，不要用它改写正文或插图镜头。

        角色档案只记录体型、平时外貌、身体特征与长期固定配饰，不写可更换衣物；服装档案记录具体套装的衣物、鞋袜、头饰、内衣与随套装变化的配饰。
        身体与服饰标签使用 通用标签|[状态]标签 的分层写法，同一层的共有特征写在状态标记之前。
        角色状态：covered 表示私密部位由当前衣物遮挡；exposed 表示衣物敞开、滑落或撩开后实际显露；nude 表示全身衣物已脱下。
        服装状态：intact 表示按套装正常穿着；disheveled 表示衣物敞开、撩起、半褪、滑落或破损。

        标签用全小写 Danbooru 英文，逗号分隔，复合词用下划线；名称、别名与描述用当前对话语言。
        未提及或不适用的栏目留空，不要编造。
        </character_design_instruction>
    """.trimIndent()

    private val aliceParts = mapOf(
        "appearance" to "fair_skin, slender, petite",
        "hair" to "blonde_hair, long_hair",
        "face" to "blue_eyes, delicate_face",
        "accessories" to "hair_ribbon, gold_pendant",
        "neck_shoulders" to "|[covered]collarbone|[nude]bare_shoulders, collarbone",
        "breasts" to "medium_breasts|[exposed]cleavage, nipples|[nude]nipples, areolae",
        "upper_back" to "|[nude]bare_back",
        "abdomen" to "|[exposed]midriff, navel|[nude]narrow_waist, navel",
        "arms" to "slender_arms",
        "hands" to "slender_fingers",
        "hips" to "|[exposed]gentle_hips|[nude]gentle_hips",
        "legs" to "slender_legs|[nude]bare_legs, slender_thighs",
        "feet" to "|[exposed]barefoot, slender_ankles, toes|[nude]barefoot, slender_ankles, toes"
    )

    private val schoolUniformParts = mapOf(
        "style" to "school_uniform, serafuku",
        "headwear" to "white_headband",
        "top" to "sailor_collar, short_sleeves, white_shirt|[disheveled]open_shirt, shirt_lift",
        "bottom" to "blue_skirt, pleated_skirt|[disheveled]skirt_lift",
        "bra" to "white_bra",
        "panties" to "white_panties|[disheveled]panties_aside",
        "legwear" to "white_socks",
        "shoes" to "brown_loafers",
        "accessories" to "red_neckerchief"
    )

    private val casualParts = mapOf(
        "top" to "oversized_hoodie, grey_hoodie|[disheveled]unzipped, off_shoulder",
        "bottom" to "blue_jeans, denim_pants|[disheveled]pants_down",
        "bra" to "black_bra",
        "panties" to "black_panties",
        "legwear" to "ankle_socks",
        "shoes" to "sneakers"
    )

    private fun tags(name: String, prefix: String, negative: String = ""): BuiltinStyleDraft = BuiltinStyleDraft(
        name, StyleSpec(presetId = "custom", natural = prefix, tags = prefix, negative = negative)
    )

    private fun natural(name: String, text: String, negative: String = ""): BuiltinStyleDraft = BuiltinStyleDraft(
        name, StyleSpec(presetId = "custom", natural = text, tags = "", negative = negative)
    )

    val PACKS: List<BuiltinPresetPack> = listOf(
        BuiltinPresetPack(
            id = "story-modes",
            name = "故事插画 · 三种写法",
            description = "标准标签、NovelAI 多人分块、英文自然语言三套画面规范，默认只启用标准标签，可在提示词通道里切换。",
            channels = listOf(
                BuiltinChannelDraft(
                    id = "builtin-story-standard",
                    name = "画面规范 · 标准标签",
                    kind = PromptChannel.KIND_STORY,
                    triggerMode = PromptChannel.TRIGGER_ALWAYS,
                    keywords = "",
                    position = 0,
                    content = storyStandard
                ),
                BuiltinChannelDraft(
                    id = "builtin-story-novelai",
                    name = "画面规范 · NovelAI 分块",
                    kind = PromptChannel.KIND_STORY,
                    triggerMode = PromptChannel.TRIGGER_ALWAYS,
                    keywords = "",
                    position = 0,
                    content = storyNovelAi,
                    enabled = false
                ),
                BuiltinChannelDraft(
                    id = "builtin-story-natural",
                    name = "画面规范 · 自然语言",
                    kind = PromptChannel.KIND_STORY,
                    triggerMode = PromptChannel.TRIGGER_ALWAYS,
                    keywords = "",
                    position = 0,
                    content = storyNatural,
                    enabled = false
                )
            )
        ),
        BuiltinPresetPack(
            id = "material-design",
            name = "素材创作规范",
            description = "新增或修改角色、服装档案时使用的分层写法说明，默认关闭，需要时在提示词通道里打开。",
            channels = listOf(
                BuiltinChannelDraft(
                    id = "builtin-material-design",
                    name = "素材创作 · 档案规范",
                    kind = PromptChannel.KIND_CHARACTER,
                    triggerMode = PromptChannel.TRIGGER_ALWAYS,
                    keywords = "",
                    position = 1,
                    content = materialDesign,
                    enabled = false
                )
            )
        ),
        BuiltinPresetPack(
            id = "sample-materials",
            name = "样例角色与服装",
            description = "一个分层写法的角色「爱丽丝」与两套绑定服装，用来对照格式或直接改造成自己的素材。",
            materials = listOf(
                BuiltinMaterialDraft(
                    name = "爱丽丝",
                    kind = MaterialParts.KIND_CHARACTER,
                    aliases = "alice",
                    description = "样例角色：金发蓝眼的见习魔法使，展示分层状态写法与服装绑定",
                    trigger = "",
                    parts = aliceParts,
                    boundOutfitNames = listOf("学院制服", "日常便服")
                ),
                BuiltinMaterialDraft(
                    name = "学院制服",
                    kind = MaterialParts.KIND_OUTFIT,
                    aliases = "school_uniform|制服",
                    description = "样例服装：经典日系深蓝水手服与百褶短裙",
                    trigger = "",
                    parts = schoolUniformParts
                ),
                BuiltinMaterialDraft(
                    name = "日常便服",
                    kind = MaterialParts.KIND_OUTFIT,
                    aliases = "casual|便服",
                    description = "样例服装：宽松连帽卫衣与牛仔裤",
                    trigger = "",
                    parts = casualParts
                )
            )
        ),
        BuiltinPresetPack(
            id = "styles-tags",
            name = "画风 · 标签模型",
            description = "Illustrious / NoobAI、Pony、SDXL 写实与 Flux 四档正负向起手式，适合 ComfyUI、SD-WebUI 与标签型中转。",
            styles = listOf(
                tags(
                    "Illustrious / NoobAI 二次元",
                    "masterpiece, best quality, newest, absurdres, highres",
                    "worst quality, low quality, lowres, bad anatomy, bad hands, extra digits, fewer digits, blurry, signature, watermark, text"
                ),
                tags(
                    "Pony 二次元",
                    "score_9, score_8_up, score_7_up, score_6_up, score_5_up, score_4_up",
                    "score_6, score_5, score_4, worst quality, low quality, lowres, bad anatomy, bad hands, extra digits, blurry, text, watermark, signature"
                ),
                tags(
                    "SDXL 写实摄影",
                    "natural skin texture, realistic lighting, depth of field",
                    "anime, cartoon, illustration, painting, 3d render, drawing, sketch, lowres, blurry, bad anatomy, watermark, signature"
                ),
                natural(
                    "Flux 自然语言",
                    "Natural lighting and sharp focus."
                )
            )
        ),
        BuiltinPresetPack(
            id = "styles-natural",
            name = "画风 · 自然语言模型",
            description = "日系二次元、半写实厚涂、电影感摄影、唯美水彩四档，适合 GPT-Image、Gemini、Grok 等自然语言模型。",
            styles = listOf(
                natural(
                    "自然语言 · 日系二次元",
                    "Japanese anime illustration style with clean lineart and expressive cel shading. Cohesive color palette with soft atmospheric lighting."
                ),
                natural(
                    "自然语言 · 半写实厚涂",
                    "Semi-realistic digital painting style with rich painterly brushwork. Soft directional lighting, nuanced skin texture, and balanced visual depth."
                ),
                natural(
                    "自然语言 · 电影感摄影",
                    "Candid cinematic photography style shot on a 35mm lens with natural ambient lighting. Realistic skin texture, subtle natural film grain, and shallow depth of field."
                ),
                natural(
                    "自然语言 · 唯美水彩",
                    "Delicate watercolor and gouache illustration style with soft translucent washes. Gentle paper texture, airy pastel lighting, and lyrical atmosphere."
                )
            )
        ),
        BuiltinPresetPack(
            id = "styles-novelai",
            name = "画风 · NovelAI V4.5",
            description = "柔和日系平涂、清透日系插画、冷色调写实厚涂三档画师混合配方，配合 nai-diffusion-4-5-full 使用。",
            styles = listOf(
                tags(
                    "NovelAI 柔和日系平涂",
                    "1.3::artist:hoshi_(snacherubi)::, 0.9::artist:chen_bin::, 0.7::artist:amashiro_natsuki::, 0.8::sonao::, 0.8::sparrowl::, 1::parsley::, 1::lunch_(shin_new)::, 0.9::artist:rurudo::, year 2025, year 2024, anime coloring, 1.3::Masterpiece, best illustration, hyper detail, 8k render, low saturation, soft colors, warm gentle palette, best quality, amazing quality, highres, absurdres::, -0.8::simple illustration::",
                    "lowres, artistic error, film grain, scan artifacts, worst quality, bad quality, jpeg artifacts, very displeasing, chromatic aberration, dithering, halftone, screentone, multiple views, logo, too many watermarks, negative space, blank page, text"
                ),
                tags(
                    "NovelAI 清透日系插画",
                    "0.9::artist:gomennasai::, 1.1::artist:mannack::, 1.4::artist:higashiyama shou::, 1.2::artist:horideiyasumi::, 1.3::artist:hiro (dismaless)::, 0.9::artist:healthyman::, year 2025, 1::extremely detailed 8k wallpaper::, 1.1::ultra detailed::, best quality, amazing quality, high resolution, masterpiece, incredibly absurdres, intricate details, highres, 1.2::ambient occlusion::, ray tracing reflections, 1::skin detail::, 1.1::volumetric lighting::, micro details, realistic shading, complex lighting, intricate linework, realistic textures, smooth skin details, natural shadows, subtle bloom, soft shading, crisp outlines, vibrant colors, rich saturation, color harmony, balanced contrast, very aesthetic"
                ),
                tags(
                    "NovelAI 冷色调写实厚涂",
                    "1.25::konya_karasue::, 0.85::wlop, zombie_ke, ciloranko::, 0.7::junpaku_karen, achiki::, 0.65::dizi930::, year 2025, 1.3::hyperrealistic::, film_grain, -0.6::warm color::, 1.2::realistic::, amazing quality, very aesthetic, absurdres, masterpiece, amazing, best quality",
                    "lowres, artistic error, film grain, scan artifacts, worst quality, bad quality, jpeg artifacts, very displeasing, chromatic aberration, dithering, halftone, screentone, multiple views, logo, too many watermarks, negative space, blank page, censored, bad anatomy, bad hands, extra digits, watermark, unfinished, signature"
                )
            )
        )
    )

    fun pack(id: String): BuiltinPresetPack? = PACKS.firstOrNull { it.id == id }

    /** 画风模板落库时用到的 JSON；放在这里，避免界面层再拼一次序列化。 */
    fun styleJson(style: StyleSpec): String = ImageRecipeCodec.json.encodeToString(StyleSpec.serializer(), style)
}
