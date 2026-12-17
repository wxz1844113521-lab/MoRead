package com.mozhi.reader.ai.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StPresetImportRouterTest {

    private val multiImageFixture = """
        {
          "合成多图模板": {
            "entries": [
              {
                "identifier": "sys-1",
                "name": "系统",
                "role": "system",
                "enabled": true,
                "content": "输出 <images><image anchor=\"a1\"></image></images>"
              },
              {
                "identifier": "usr-1",
                "name": "正文",
                "role": "user",
                "enabled": true,
                "content": "正文：{{正文}}"
              }
            ]
          }
        }
    """.trimIndent()

    private val directiveFixture = """
        {
          "directive-template": {
            "entries": [
              {
                "identifier": "sys-1",
                "name": "系统",
                "role": "system",
                "enabled": true,
                "content": "{@setvar::生图数量::2@}{@if {@getvar::生图数量@}@}数量={{@getvar::生图数量@}}{@/if@}"
              },
              {
                "identifier": "usr-1",
                "name": "用户",
                "role": "user",
                "enabled": true,
                "content": "根据正文生成画面"
              }
            ]
          }
        }
    """.trimIndent()

    private val lightweightPromptOrderFixture = """
        {
          "name": "合成轻量预设",
          "prompts": [
            {"identifier": "plot", "name": "Plot", "role": "system", "content": "按画面需求写英文提示词", "enabled": true},
            {"identifier": "style", "name": "Style", "role": "user", "content": "只输出一行英文标签", "enabled": true},
            {"identifier": "off", "name": "Off", "role": "system", "content": "不应导入", "enabled": false}
          ],
          "prompt_order": [
            {
              "character_id": 100001,
              "order": [
                {"identifier": "plot", "enabled": true},
                {"identifier": "style", "enabled": true},
                {"identifier": "off", "enabled": true}
              ]
            }
          ],
          "temperature": 0.8,
          "top_p": 0.9,
          "max_tokens": 512
        }
    """.trimIndent()

    private val lightweightEntriesFixture = """
        {
          "name": "普通条目预设",
          "entries": [
            {"id": "e1", "name": "指令一", "role": "system", "enabled": true, "content": "保持角色一致性"},
            {"id": "e2", "name": "指令二", "role": "user", "enabled": true, "content": "只输出最终提示词"}
          ]
        }
    """.trimIndent()

    @Test
    fun classifiesEntriesWithRolesAndImagesProtocolAsMultiImageTemplate() {
        assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, StPresetImportRouter.classify(multiImageFixture))
        val result = StPresetImportRouter.parse(multiImageFixture)
        assertTrue(result is StPresetImportResult.MultiImageTemplate)
        val document = (result as StPresetImportResult.MultiImageTemplate).document
        assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, result.kind)
        assertEquals("合成多图模板", document.name)
        assertEquals(listOf("sys-1", "usr-1"), document.entries.map { it.identifier })
        assertEquals(listOf("system", "user"), document.entries.map { it.role })
        assertTrue(document.entries[0].content.contains("<images>"))
        assertTrue(document.entries[1].content.contains("{{正文}}"))
    }

    @Test
    fun classifiesEntriesWithTemplateDirectivesAsMultiImageTemplateAndKeepsMacros() {
        assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, StPresetImportRouter.classify(directiveFixture))
        val result = StPresetImportRouter.parse(directiveFixture)
        assertTrue(result is StPresetImportResult.MultiImageTemplate)
        val document = (result as StPresetImportResult.MultiImageTemplate).document
        assertTrue(document.entries[0].content.contains("{@setvar::"))
        assertTrue(document.entries[0].content.contains("{@if "))
        assertTrue(document.entries[0].content.contains("{@getvar::"))
        assertFalse(document.entries.any { !it.enabled })
    }

    @Test
    fun classifiesWorldbookTriggerPlaceholderEntriesAsMultiImageTemplate() {
        val fixture = """
            {
              "worldbook-template": {
                "entries": [
                  {"id": "a", "role": "system", "content": "世界设定：{{世界书触发}}"},
                  {"id": "b", "role": "user", "content": "{{正文}}"}
                ]
              }
            }
        """.trimIndent()
        assertEquals(StPresetImportKind.MULTI_IMAGE_TEMPLATE, StPresetImportRouter.classify(fixture))
        val result = StPresetImportRouter.parse(fixture)
        assertTrue(result is StPresetImportResult.MultiImageTemplate)
        assertEquals(2, (result as StPresetImportResult.MultiImageTemplate).document.entries.size)
    }

    @Test
    fun classifiesPromptsWithPromptOrderAsLightweightDirectorPreset() {
        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, StPresetImportRouter.classify(lightweightPromptOrderFixture))
        val result = StPresetImportRouter.parse(lightweightPromptOrderFixture)
        assertTrue(result is StPresetImportResult.LightweightDirector)
        val preview = (result as StPresetImportResult.LightweightDirector).preview
        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, result.kind)
        assertEquals("合成轻量预设", preview.preset.name)
        assertTrue(preview.preset.systemPrompt.contains("按画面需求写英文提示词"))
        assertTrue(preview.preset.systemPrompt.contains("只输出一行英文标签"))
        assertFalse(preview.preset.systemPrompt.contains("不应导入"))
        assertEquals(0.8f, preview.preset.temperature!!, 0.0001f)
        assertEquals(0.9f, preview.preset.topP!!, 0.0001f)
        assertEquals(512, preview.preset.maxTokens)
    }

    @Test
    fun classifiesEntriesWithoutTemplateFeaturesAsLightweightDirectorPreset() {
        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, StPresetImportRouter.classify(lightweightEntriesFixture))
        val result = StPresetImportRouter.parse(lightweightEntriesFixture)
        assertTrue(result is StPresetImportResult.LightweightDirector)
        val preview = (result as StPresetImportResult.LightweightDirector).preview
        assertEquals("普通条目预设", preview.preset.name)
        assertTrue(preview.preset.systemPrompt.contains("保持角色一致性"))
        assertTrue(preview.preset.systemPrompt.contains("只输出最终提示词"))
    }

    @Test
    fun singleRoleEntryWithTemplateFeatureStaysOnLightweightRoute() {
        val fixture = """
            {
              "name": "单条目",
              "entries": [
                {"id": "only", "role": "system", "content": "输出 <images></images>"}
              ]
            }
        """.trimIndent()
        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, StPresetImportRouter.classify(fixture))
        val result = StPresetImportRouter.parse(fixture)
        assertTrue(result is StPresetImportResult.LightweightDirector)
    }

    @Test
    fun promptsShapeWithImagesProtocolStaysOnLightweightRoute() {
        val fixture = """
            {
              "name": "提示词数组",
              "prompts": [
                {"identifier": "a", "role": "system", "content": "输出 <images></images>"},
                {"identifier": "b", "role": "user", "content": "{{正文}}"}
              ],
              "prompt_order": [{"character_id": 1, "order": [{"identifier": "a", "enabled": true}, {"identifier": "b", "enabled": true}]}]
            }
        """.trimIndent()
        assertEquals(StPresetImportKind.LIGHTWEIGHT_DIRECTOR, StPresetImportRouter.classify(fixture))
        val result = StPresetImportRouter.parse(fixture)
        assertTrue(result is StPresetImportResult.LightweightDirector)
    }

    @Test
    fun topLevelEntriesPreservePresetNameField() {
        val fixture = """
            {
              "name": "顶层命名模板",
              "entries": [
                {"id": "a", "role": "system", "content": "输出 <images></images>"},
                {"id": "b", "role": "user", "content": "{{正文}}"}
              ]
            }
        """.trimIndent()
        val result = StPresetImportRouter.parse(fixture)
        assertTrue(result is StPresetImportResult.MultiImageTemplate)
        assertEquals("顶层命名模板", (result as StPresetImportResult.MultiImageTemplate).document.name)
    }

    @Test
    fun invalidJsonIsRejectedWithClearMessage() {
        val error = runCatching { StPresetImportRouter.classify("{not-json") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message.orEmpty().contains("JSON"))
    }
}