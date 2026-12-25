package com.mozhi.reader.core.datastore

import com.mozhi.reader.core.stage.StageIntensity
import com.mozhi.reader.core.stage.StageNarrationRhythm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class StageTheme { XUAN, PAPER, THEATER }

/** 一拍文字怎么出现：直接显示（默认，最符合阅读直觉）、墨晕（字像墨落进纸里一样洇开再收清）、整句淡入、逐行浮现、逐字打出。 */
enum class StageTextReveal { NONE, INK, FADE, LINES, TYPE }

/** 版式：整页（旁白与对白在一页里累积，读满翻页）或一句一屏。 */
enum class StageLayoutMode { PAGE, SINGLE }

/** 背景光晕的位置；星点是主光晕加散落的小光点。 */
enum class StageHalo { NONE, TOP, CENTER, BOTTOM, STARRY }

/** 纸面质感：都是本地程序生成的纹理，不带图片资源。 */
enum class StagePaperTexture { NONE, GRAIN, FIBER, LINEN, SPECKLE, CRUMPLED }

/** 舞台字体：书宋（默认，更有书卷气）、跟随阅读页、黑体。 */
enum class StageTypeface { SONG, FOLLOW, SANS }

/** 天气：跟随原文（读到下雨就下雨）、关闭，或固定一种。 */
enum class StageWeather { AUTO, OFF, RAIN, SNOW, PETALS, LEAVES, FIREFLIES, DUST }

/** 视觉小说素材生成范围：关闭、仅独立视觉小说模式生成、或全部阅读模式均生成。 */
enum class NovelArtMode { OFF, VISUAL_NOVEL_ONLY, ALWAYS }

/** 视觉小说角色换装策略：默认手动按需收录衣柜、仅主角自动画、或全部自动画。 */
enum class NovelOutfitPolicy { MANUAL, PROTAGONIST_ONLY, ALL_AUTO }

@Serializable
data class StageSettings(
    val theme: StageTheme = StageTheme.XUAN,
    val intensity: StageIntensity = StageIntensity.STANDARD,
    /** 打字速度倍率 0.5–2（只在逐字打出时生效）。 */
    val typingSpeed: Float = 1f,
    /** 自动播放速度：0.75 / 1 / 1.5。 */
    val autoSpeed: Float = 1f,
    /** 上一拍余影（一句一屏时）。 */
    val ghost: Boolean = true,
    /** 提示语旁注；关掉时只显示名牌。 */
    val showAsides: Boolean = true,
    /** 名牌头像：说话人有定妆图时，名牌旁放一枚小像。 */
    val showPortraits: Boolean = true,
    /** 已生成的插图（读者自己画的、伴读配的）演到那一句时展示。 */
    val generatedArt: Boolean = true,
    /** 默认直接显示：点一下下一句就在那里；墨晕、淡入、逐行、逐字是可选的显示效果。 */
    val textReveal: StageTextReveal = StageTextReveal.NONE,
    val layout: StageLayoutMode = StageLayoutMode.PAGE,
    /** 整页时，之前的段落与气泡压淡，视线落在最新一拍。 */
    val focusDim: Boolean = true,
    /** 精排书沿用书里的字体、颜色与边框。 */
    val bookStyles: Boolean = true,
    /** 背景图：图片库里的图片 id；为空用纸色或暗场。 */
    val backgroundImageId: String? = null,
    /** 背景图压暗（纸页是向纸色褪），0–0.9。 */
    val backgroundDim: Float = 0.55f,
    /** 背景图模糊，0–1（Android 12 起生效）。 */
    val backgroundBlur: Float = 0.25f,
    val halo: StageHalo = StageHalo.NONE,
    /** 光晕颜色：预设色板里的序号。 */
    val haloColor: Int = 1,
    /** 光晕浓淡，0–1。 */
    val haloStrength: Float = 0.45f,
    val texture: StagePaperTexture = StagePaperTexture.GRAIN,
    /** 泛黄，0–1：整屏染成旧书页的奶黄。 */
    val aging: Float = 0f,
    val weather: StageWeather = StageWeather.AUTO,
    /** 粒子密度，0–1。 */
    val weatherDensity: Float = 0.5f,
    /** 按原文的昼夜与情绪给背景染一层淡色。 */
    val moodTint: Boolean = true,
    val typeface: StageTypeface = StageTypeface.SONG,
    /** 水墨布景：按原文写到的地点、时段与天气画远山、江水、城市、窗影…… */
    val scenery: Boolean = true,
    /** 书法题字：章名、海报、拟声与书信用内置的行书。 */
    val brush: Boolean = true,
    /** 声景：环境声与配乐（默认关，工具栏一键打开）。 */
    val sound: Boolean = false,
    /** 环境声音量，0–1。 */
    val ambienceVolume: Float = 0.7f,
    /** 配乐音量，0–1。 */
    val musicVolume: Float = 0.45f,
    /** 提示音：开章的水滴、雷声、心跳、冲击。 */
    val soundCues: Boolean = true,
    /** 配音跟读：这一章做过有声书时，演到哪句放哪句的配音；自动播放等配音念完再走。 */
    val voiceOver: Boolean = true,
    /** 对白气泡上的声波键：点一句就按这个人的音色读出来；默认仅对白显示，可切换含旁白。 */
    val speakButtons: Boolean = true,
    /** 是否同时在旁白段落显示小波浪朗读键（默认关闭：仅对话显示小波浪）。 */
    val speakNarrationButtons: Boolean = false,
    /** AI 导演：用廉价模型按章校准布景、天气与情绪并挑金句（只返回标签，费用走自带 Key，默认关）。 */
    val aiDirector: Boolean = false,
    /**
     * 读小说叠加层：整理好的章在普通正文上叠说话人名牌、表情与地点行；原文排版不动。
     * 自 v5 起默认关闭，推荐在独立的「视觉小说模式」中体验完整背景与立绘演出。
     */
    val novelOverlay: Boolean = false,
    /** 小说整理：auto 翻到哪章整理哪章（并提前几章），off 只用已有的整理结果。费用走自带 Key，默认关。 */
    val novelMarking: Boolean = false,
    /** 整理时提前几章（0–3），在后台悄悄整理好。 */
    val novelAhead: Int = 1,
    /** 同时整理几章（1–4）。 */
    val novelParallel: Int = 2,
    /** 地点背景生成策略：默认仅在独立视觉小说模式开启时生成，普通正文阅读不生成背景。 */
    val novelBackgroundMode: NovelArtMode = NovelArtMode.VISUAL_NOVEL_ONLY,
    /** 角色立绘生成策略：默认仅在独立视觉小说模式开启时生成。 */
    val novelSpriteMode: NovelArtMode = NovelArtMode.VISUAL_NOVEL_ONLY,
    /** 整理时顺带挑出最值得画的一幕（CG）；画好后嵌进正文并进图库。 */
    val novelCg: Boolean = true,
    /** 提前画：整理到哪章就把那章缺的可用素材（受模式开关约束）提前画出来（默认只在翻到时画）。 */
    val novelPregenerateArt: Boolean = false,
    /** 角色换装策略：默认手动按需（静默收录衣柜，本章安静露出「画这身」，不自动扣费）。 */
    val novelOutfitPolicy: NovelOutfitPolicy = NovelOutfitPolicy.MANUAL,
    /** 角色衣柜中手动选定的优先立绘映射：key = "$bookId:$characterKey"，value = 服装签名或 BASE_OUTFIT_CHOICE。 */
    val novelPreferredOutfits: Map<String, String> = emptyMap(),
    /** 独立视觉小说的逐字显示，默认关闭；不跟随舞台阅读的文字效果。 */
    val novelTypewriter: Boolean = false,
    /** 独立 VN 的画面偏好，与普通舞台阅读的全屏设置分开。 */
    val novelFullscreen: Boolean = true,
    val novelMotion: Boolean = true,
    val novelEnsemble: Boolean = true,
    val novelTextSize: Float = 18f,
    /** 开启自动翻拍时等待当前句语音播完并预加载后续句。 */
    val novelVoiceFollow: Boolean = false,
    /** 旁白默认合句；对白、心声与版式特写仍按原拍演出。 */
    val narrationRhythm: StageNarrationRhythm = StageNarrationRhythm.MERGE,
    /** 全屏演出：隐藏顶栏与底栏，全屏点按都走下一拍；上滑呼出工具栏，几秒不碰自己淡出。 */
    val fullscreen: Boolean = false,
    /** 手势引导看过一次就不再自动出现。 */
    val guideSeen: Boolean = false,
    /** 设置格式的版本：旧版本存下的默认值在读取时换成新的默认。 */
    val revision: Int = CURRENT_REVISION
) {
    fun showSpeakButtonFor(isNarration: Boolean): Boolean =
        speakButtons && (!isNarration || speakNarrationButtons)

    fun cycleSpeakButtonMode(): StageSettings = when {
        !speakButtons -> copy(speakButtons = true, speakNarrationButtons = false)
        !speakNarrationButtons -> copy(speakButtons = true, speakNarrationButtons = true)
        else -> copy(speakButtons = false, speakNarrationButtons = false)
    }

    fun backgroundEnabledFor(owner: String): Boolean = when (novelBackgroundMode) {
        NovelArtMode.OFF -> false
        NovelArtMode.VISUAL_NOVEL_ONLY -> owner == OWNER_VISUAL_NOVEL
        NovelArtMode.ALWAYS -> true
    }

    fun spriteEnabledFor(owner: String): Boolean = when (novelSpriteMode) {
        NovelArtMode.OFF -> false
        NovelArtMode.VISUAL_NOVEL_ONLY -> owner == OWNER_VISUAL_NOVEL
        NovelArtMode.ALWAYS -> true
    }

    fun preferredOutfitFor(bookId: Long, characterKey: String): String? =
        novelPreferredOutfits["$bookId:$characterKey"]

    fun withPreferredOutfit(bookId: Long, characterKey: String, signature: String?): StageSettings {
        val key = "$bookId:$characterKey"
        val next = if (signature == null) novelPreferredOutfits - key else novelPreferredOutfits + (key to signature)
        return copy(novelPreferredOutfits = next)
    }

    fun normalized(): StageSettings = copy(
        typingSpeed = typingSpeed.finiteIn(.5f, 2f, 1f),
        autoSpeed = autoSpeed.finiteIn(.5f, 2f, 1f),
        backgroundDim = backgroundDim.finiteIn(0f, .9f, .55f),
        backgroundBlur = backgroundBlur.finiteIn(0f, 1f, .25f),
        haloColor = haloColor.coerceIn(0, HALO_COLORS - 1),
        haloStrength = haloStrength.finiteIn(0f, 1f, .45f),
        aging = aging.finiteIn(0f, 1f, 0f),
        weatherDensity = weatherDensity.finiteIn(0f, 1f, .5f),
        ambienceVolume = ambienceVolume.finiteIn(0f, 1f, .7f),
        musicVolume = musicVolume.finiteIn(0f, 1f, .45f),
        novelAhead = novelAhead.coerceIn(0, MAX_NOVEL_AHEAD),
        novelParallel = novelParallel.coerceIn(1, MAX_NOVEL_PARALLEL),
        novelTextSize = novelTextSize.finiteIn(14f, 26f, 18f),
        revision = CURRENT_REVISION
    )

    companion object {
        /** 光晕预设色的个数（颜色值在界面层）。 */
        const val HALO_COLORS = 6
        /** 小说整理提前章数的上限（与 Cica 的 MAX_AHEAD 一致）。 */
        const val MAX_NOVEL_AHEAD = 3
        /** 同时整理章数的上限（与 Cica 的 MAX_PARALLEL 一致）。 */
        const val MAX_NOVEL_PARALLEL = 4
        /** 2：墨戏改版，不再默认顶部光晕；3：文字显示效果默认关；4：读小说叠加层；5：三模式拆分与独立背景/立绘开关。 */
        const val CURRENT_REVISION = 5
        const val OWNER_VISUAL_NOVEL = "visual_novel"
        const val BASE_OUTFIT_CHOICE = "__BASE__"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun decode(raw: String?): StageSettings =
            raw?.let { text ->
                runCatching {
                    val value = json.decodeFromString(serializer(), text)
                    // 旧版本存下的默认值换成新的默认：整句淡入 / 墨晕（旧默认）→ 直接显示，顶部光晕（旧默认）→ 无，
                    // 旧版读小说叠加层（v4）默认开 → v5 拆分独立视觉小说模式后默认收起，正文保持干净。
                    val revision = if ("\"revision\"" in text) value.revision else 1
                    var migrated = value
                    if (revision < 2 && value.halo == StageHalo.TOP) migrated = migrated.copy(halo = StageHalo.NONE)
                    if (revision < 3 && (value.textReveal == StageTextReveal.FADE || value.textReveal == StageTextReveal.INK)) {
                        migrated = migrated.copy(textReveal = StageTextReveal.NONE)
                    }
                    if (revision < 5 && "\"novelOverlay\"" !in text) {
                        migrated = migrated.copy(novelOverlay = false)
                    }
                    migrated.normalized()
                }.getOrNull()
            } ?: StageSettings()

        fun encode(value: StageSettings): String = json.encodeToString(serializer(), value.normalized())
    }
}

private fun Float.finiteIn(min: Float, max: Float, fallback: Float): Float =
    if (isFinite()) coerceIn(min, max) else fallback
