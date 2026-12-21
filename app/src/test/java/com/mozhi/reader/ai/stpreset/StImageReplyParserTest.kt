package com.mozhi.reader.ai.stpreset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StImageReplyParserTest {

    private val happyReply = """
<thinking>模型先思考了一番，这段文字不参与 XML 解析。</thinking>
<IMAGES>
  <image>
    <regex>夕阳落在江面上</regex>
    <title_styled>江畔暮色</title_styled>
    <Tag_think>远景构图，江面反光细碎</Tag_think>
    <size>832x1216</size>
    <prompts>
      <scene_composition>开阔江面，远山剪影</scene_composition>
      <character_1>
        <prompt>1.3::少女，白色长裙::, 黑色长发, 侧脸望向江面</prompt>
        <centers>画面中央</centers>
        <uc>冗余背景</uc>
      </character_1>
      <character_2>
        <prompt>1.2::少年，浅色外套::, 背对镜头</prompt>
        <centers>左侧</centers>
      </character_2>
    </prompts>
  </image>
  <image>
    <regex>巷口的灯笼亮起</regex>
    <title_styled>夜巷灯笼</title_styled>
    <Tag_think>近景，暖光笼罩</Tag_think>
    <size>1024x1024</size>
    <prompts>
      <scene_composition>青石板巷，两侧木屋</scene_composition>
      <character_2>
        <prompt>旅人，斗笠，布包</prompt>
        <centers>右侧</centers>
        <uc>多余杂物</uc>
      </character_2>
      <character_1>
        <prompt>1.1::花猫::, 蹲在门槛上</prompt>
      </character_1>
    </prompts>
  </image>
</IMAGES>
""".trimIndent()

    @Test
    fun `解析带思考前缀与大小写标签的多图多角色回复`() {
        val result = StImageReplyParser.parse(happyReply)

        assertEquals(2, result.images.size)
        val first = result.images[0]
        assertEquals(0, first.order)
        assertEquals("夕阳落在江面上", first.regex)
        assertEquals("江畔暮色", first.titleStyled)
        assertEquals("远景构图，江面反光细碎", first.tagThink)
        assertEquals("832x1216", first.size)
        assertEquals("开阔江面，远山剪影", first.sceneComposition)
        assertEquals(2, first.characters.size)
        assertEquals(1, first.characters[0].index)
        assertEquals("画面中央", first.characters[0].centers)
        assertEquals("冗余背景", first.characters[0].uc)
        assertEquals(2, first.characters[1].index)

        val second = result.images[1]
        assertEquals(1, second.order)
        // 角色块源文件乱序，输出按数字升序：1 在前、2 在后。
        assertEquals(1, second.characters[0].index)
        assertEquals("1.1::花猫::, 蹲在门槛上", second.characters[0].prompt)
        assertEquals(2, second.characters[1].index)
        assertEquals("旅人，斗笠，布包", second.characters[1].prompt)
        assertEquals("右侧", second.characters[1].centers)
    }

    @Test
    fun `权重标记与内部空白原样保留不压缩不截断`() {
        val result = StImageReplyParser.parse(happyReply)
        val prompt = result.images[0].characters[0].prompt
        assertEquals("1.3::少女，白色长裙::, 黑色长发, 侧脸望向江面", prompt)
        assertTrue(prompt.startsWith("1.3::"))
        assertTrue(prompt.contains("::"))
    }

    @Test
    fun `缺少 images 标签抛异常`() {
        assertThrowsIllegal { StImageReplyParser.parse("这是一段普通回复，没有任何 XML 标签。") }
    }

    @Test
    fun `images 尾部截断时挽救已完整闭合的 image 块并记录警告`() {
        val raw = """
<images>
  <image><regex>锚点</regex><prompts><scene_composition>景</scene_composition></prompts></image>
  <image><regex>被截断的第二张</regex><prompts><scene_composition>未闭合
""".trimIndent()
        val result = StImageReplyParser.parse(raw)
        assertEquals(1, result.images.size)
        assertEquals("锚点", result.images[0].regex)
        assertTrue(result.warnings.any { it.contains("截断") && it.contains("挽救") })
    }

    @Test
    fun `images 未闭合且无完整 image 块时抛异常`() {
        val raw = """
<images>
  <image><regex>锚点</regex><prompts><scene_composition>未闭合
""".trimIndent()
        assertThrowsIllegal { StImageReplyParser.parse(raw) }
    }

    @Test
    fun `缺少 regex 标签抛异常`() {
        val raw = """
<images><image><title_styled>标题</title_styled>
<prompts><scene_composition>景</scene_composition></prompts></image></images>
""".trimIndent()
        assertThrowsIllegal { StImageReplyParser.parse(raw) }
    }

    @Test
    fun `空 prompt 抛异常`() {
        val raw = """
<images><image><regex>锚点</regex>
<prompts><character_1><prompt>   </prompt></character_1></prompts></image></images>
""".trimIndent()
        assertThrowsIllegal { StImageReplyParser.parse(raw) }
    }

    @Test
    fun `regex 含换行自动取首个非空行并记录警告`() {
        val raw = """
<images><image><regex>
第一行
第二行</regex>
<prompts><scene_composition>景</scene_composition></prompts></image></images>
""".trimIndent()
        val result = StImageReplyParser.parse(raw)
        assertEquals("第一行", result.images[0].regex)
        assertTrue(result.warnings.any { it.contains("多行") })
    }

    @Test
    fun `prompts 内裸写英文 tags 视作 sceneComposition 并记录警告`() {
        val raw = """
<images><image><regex>锚点</regex>
<prompts>1girl, silver hair, rainy night</prompts></image></images>
""".trimIndent()
        val result = StImageReplyParser.parse(raw)
        assertEquals("1girl, silver hair, rainy night", result.images[0].sceneComposition)
        assertTrue(result.images[0].characters.isEmpty())
        assertTrue(result.warnings.any { it.contains("<scene_composition>") })
    }

    @Test
    fun `超过图片数量上限只保留前 N 个镜头并记录警告`() {
        val result = StImageReplyParser.parse(happyReply, maxImages = 1)
        assertEquals(1, result.images.size)
        assertEquals("夕阳落在江面上", result.images.single().regex)
        assertTrue(result.warnings.any { it.contains("超过上限") })
    }

    @Test
    fun `十一个 image 在上限四时硬截断为前四个`() {
        val raw = buildString {
            append("<images>")
            repeat(11) { index ->
                append("<image><regex>锚点$index</regex><title_styled>第${index + 1}镜</title_styled>")
                append("<prompts><scene_composition>场景$index</scene_composition></prompts></image>")
            }
            append("</images>")
        }
        val result = StImageReplyParser.parse(raw, maxImages = 4)
        assertEquals(listOf("锚点0", "锚点1", "锚点2", "锚点3"), result.images.map { it.regex })
        assertEquals(listOf(0, 1, 2, 3), result.images.map { it.order })
        assertTrue(result.warnings.any { it.contains("11") && it.contains("4") })
    }

    @Test
    fun `prompts 内既无场景也无角色抛异常`() {
        val raw = """
<images><image><regex>锚点</regex><prompts></prompts></image></images>
""".trimIndent()
        assertThrowsIllegal { StImageReplyParser.parse(raw) }
    }

    @Test
    fun `单字段超长抛异常不截断`() {
        val long = "词".repeat(20_001)
        val raw = """
<images><image><regex>锚点</regex>
<prompts><character_1><prompt>$long</prompt><centers>中</centers></character_1></prompts></image></images>
""".trimIndent()
        assertThrowsIllegal { StImageReplyParser.parse(raw) }
    }

    @Test
    fun `重复 regex 取第一个并记录警告`() {
        val raw = """
<images><image><regex>第一个锚点</regex><regex>第二个锚点</regex>
<prompts><scene_composition>景</scene_composition></prompts></image></images>
""".trimIndent()
        val result = StImageReplyParser.parse(raw)
        assertEquals("第一个锚点", result.images[0].regex)
        assertTrue(result.warnings.any { it.contains("多个 <regex>") })
    }

    @Test
    fun `缺少可选字段记入警告且置空`() {
        val raw = """
<images><image><regex>锚点</regex>
<prompts><character_1><prompt>角色提示词</prompt></character_1></prompts></image></images>
""".trimIndent()
        val result = StImageReplyParser.parse(raw)
        val image = result.images[0]
        assertEquals("", image.titleStyled)
        assertEquals("", image.tagThink)
        assertEquals("", image.size)
        assertTrue(result.warnings.any { it == "第 1 张图缺少 <title_styled>" })
        assertTrue(result.warnings.any { it == "第 1 张图缺少 <Tag_think>" })
        assertTrue(result.warnings.any { it == "第 1 张图缺少 <size>" })
        assertTrue(result.warnings.any { it == "第 1 张图缺少 <centers>" })
        assertTrue(result.warnings.any { it == "第 1 张图缺少 <uc>" })
    }

    @Test
    fun `无 prompts 包裹时直接解析 character 块`() {
        val raw = """
<images><image><regex>锚点</regex><scene_composition>街边景色</scene_composition>
<character_1><prompt>独行旅人</prompt><centers>右侧</centers><uc>杂物</uc></character_1>
</image></images>
""".trimIndent()
        val result = StImageReplyParser.parse(raw)
        assertEquals(1, result.images.size)
        assertEquals("街边景色", result.images[0].sceneComposition)
        assertEquals("独行旅人", result.images[0].characters[0].prompt)
    }

    private fun assertThrowsIllegal(block: () -> Unit) {
        var thrown: IllegalArgumentException? = null
        try {
            block()
        } catch (e: IllegalArgumentException) {
            thrown = e
        }
        assertTrue("应抛出 IllegalArgumentException", thrown != null)
    }
}
