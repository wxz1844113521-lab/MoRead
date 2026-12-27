package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.core.director.StDirectorPresetStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StPresetQuickControlTest {

    @get:Rule val temporary = TemporaryFolder()

    private fun entry(
        id: String,
        name: String,
        enabled: Boolean,
        content: String = "synthetic body",
        role: String = "system"
    ) = StPresetEntry(
        identifier = id,
        name = name,
        role = role,
        enabled = enabled,
        content = content
    )

    /** 构造模拟复杂双核预设的跨槽门控结构（不依赖真实外部预设文件）。 */
    private fun dualCoreSampleDoc(): StPresetDocument = StPresetDocument(
        id = "dual-core-sample",
        name = "合成双核体验模板",
        entries = listOf(
            entry(
                "params-01",
                "[#01·参数面板]",
                enabled = true,
                content = listOf(
                    "{@setvar::生图数量::4@}",
                    "{@setvar::高潮页数量::1@}",
                    "{@setvar::彩蛋数量::0@}",
                    "{@setvar::创作模式::单格@}",
                    "{@setvar::气泡开关::开@}",
                    "{@setvar::彩蛋开关::关@}",
                    "{@setvar::画风倾向::赛璐璐@}",
                    "{@setvar::输出协议说明::<images><shot>请严格按照以下多行规范输出\n并保证人物外观一致</shot></images>@}"
                ).joinToString("\n")
            ),
            // 引擎跨槽门控：#05 + #08 + #10
            entry("zhjgate__engine_single__05", "[#05·互斥2选1｜引擎：单格]", true, "{@setvar::创作模式::单格@}单格导语"),
            entry("zhjgate__engine_multi__05", "[#05·互斥2选1｜引擎：多格]", false, "{@setvar::创作模式::多格@}多格导语"),
            entry("zhjgate__engine_single__08", "[#08·互斥2选1｜引擎：单格]", true, "单格构图"),
            entry("zhjgate__engine_multi__08", "[#08·互斥2选1｜引擎：多格]", false, "多格分镜"),
            entry("zhjgate__engine_single__10", "[#10·互斥2选1｜引擎：单格]", true, "单格收尾"),
            entry("zhjgate__engine_multi__10", "[#10·互斥2选1｜引擎：多格]", false, "多格收尾"),
            // 三级门控：单格载体与多格载体（应自动拆分为两个独立互斥维度）
            entry("zhjgate__carrier_single_cg__12", "[#12·单格载体｜插画]", true, "单格插画"),
            entry("zhjgate__carrier_single_poster__12", "[#12·单格载体｜海报]", false, "单格海报"),
            entry("zhjgate__carrier_multi_manga__13", "[#13·多格载体｜黑白漫]", true, "黑白漫"),
            entry("zhjgate__carrier_multi_strip__13", "[#13·多格载体｜条漫]", false, "彩色条漫"),
            // 气泡开关跨槽门控：#09 + #14
            entry("zhjgate__bubble_on__09", "[#09·气泡｜开启]", true, "气泡规范开"),
            entry("zhjgate__bubble_off__09", "[#09·气泡｜关闭]", false, "气泡规范关"),
            entry("zhjgate__bubble_on__14", "[#14·气泡｜开启]", true, "气泡校验开"),
            entry("zhjgate__bubble_off__14", "[#14·气泡｜关闭]", false, "气泡校验关"),
            // 彩蛋开关门控：#17
            entry("zhjgate__egg_on__17", "[#17·彩蛋｜开启]", false, "彩蛋开"),
            entry("zhjgate__egg_off__17", "[#17·彩蛋｜关闭]", true, "彩蛋关"),
            // 含 if 候选值的常规条目
            entry("style-rule", "[#18·画风分支]", true, "{@if 画风倾向 == \"水彩\"@}水彩{@/if@}{@if 画风倾向 == \"厚涂\"@}厚涂{@/if@}")
        )
    )

    @Test
    fun detectsCrossSlotGateGroupsAndSwitchesEngineCarriersAndTogglesInSync() {
        val doc = dualCoreSampleDoc()
        val summary = StPresetQuickControlAnalyzer.analyze(doc)

        assertTrue(summary.hasQuickControls)
        val engineGroup = summary.mutexGroups.firstOrNull { it.id == "gate:zhjgate:engine" }
        assertNotNull("应识别跨槽引擎互斥组", engineGroup)
        assertEquals("引擎", engineGroup!!.label)
        assertEquals(2, engineGroup.options.size)
        assertEquals(listOf("zhjgate__engine_single__05", "zhjgate__engine_single__08", "zhjgate__engine_single__10"),
            engineGroup.options.first { it.label == "单格" }.entryIdentifiers)
        assertEquals("创作模式", engineGroup.linkedVariableKey)
        assertFalse(engineGroup.isMixed)
        assertEquals("单格", engineGroup.selectedOption?.label)

        // 三级载体自动拆分为单格载体、多格载体两个独立组
        val singleCarrier = summary.mutexGroups.firstOrNull { it.id == "gate:zhjgate:carrier_single" }
        val multiCarrier = summary.mutexGroups.firstOrNull { it.id == "gate:zhjgate:carrier_multi" }
        assertNotNull(singleCarrier)
        assertNotNull(multiCarrier)
        assertEquals("插画", singleCarrier!!.selectedOption?.label)
        assertEquals("黑白漫", multiCarrier!!.selectedOption?.label)

        // 切换引擎到多格：跨槽 3 条单格全关、3 条多格全开、且变量「创作模式」同步为「多格」
        val multiOpt = engineGroup.options.first { it.label == "多格" }
        val switched = StPresetQuickControlApplier.selectMutexOption(doc, engineGroup.id, multiOpt.id)
        val byId = switched.entries.associateBy { it.identifier }
        assertFalse(byId["zhjgate__engine_single__05"]!!.enabled)
        assertFalse(byId["zhjgate__engine_single__08"]!!.enabled)
        assertFalse(byId["zhjgate__engine_single__10"]!!.enabled)
        assertTrue(byId["zhjgate__engine_multi__05"]!!.enabled)
        assertTrue(byId["zhjgate__engine_multi__08"]!!.enabled)
        assertTrue(byId["zhjgate__engine_multi__10"]!!.enabled)
        assertEquals("多格", switched.variableOverrides["创作模式"])

        // 切换单格载体为海报
        val posterOpt = singleCarrier.options.first { it.label == "海报" }
        val withPoster = StPresetQuickControlApplier.selectMutexOption(switched, singleCarrier.id, posterOpt.id)
        assertTrue(withPoster.entries.first { it.identifier == "zhjgate__carrier_single_poster__12" }.enabled)
        assertFalse(withPoster.entries.first { it.identifier == "zhjgate__carrier_single_cg__12" }.enabled)

        // 翻转变量「气泡开关」为关：跨槽 #09/#14 的气泡开启条目全关、关闭条目全开
        val bubbleOff = StPresetQuickControlApplier.toggleVariable(withPoster, "气泡开关", checked = false)
        assertEquals("关", bubbleOff.variableOverrides["气泡开关"])
        val bMap = bubbleOff.entries.associateBy { it.identifier }
        assertFalse(bMap["zhjgate__bubble_on__09"]!!.enabled)
        assertFalse(bMap["zhjgate__bubble_on__14"]!!.enabled)
        assertTrue(bMap["zhjgate__bubble_off__09"]!!.enabled)
        assertTrue(bMap["zhjgate__bubble_off__14"]!!.enabled)

        // 反向通过开关型互斥组打开「彩蛋」：同步写入变量「彩蛋开关=开」并启用 #17 彩蛋开
        val eggGroup = summary.mutexGroups.first { it.id == "gate:zhjgate:egg" }
        assertTrue(eggGroup.isBinaryToggle)
        assertEquals("彩蛋开关", eggGroup.linkedVariableKey)
        val eggOn = StPresetQuickControlApplier.toggleMutexGroup(bubbleOff, eggGroup.id, checked = true)
        assertEquals("开", eggOn.variableOverrides["彩蛋开关"])
        assertTrue(eggOn.entries.first { it.identifier == "zhjgate__egg_on__17" }.enabled)
        assertFalse(eggOn.entries.first { it.identifier == "zhjgate__egg_off__17" }.enabled)
    }

    @Test
    fun classifiesVariablesIntoToggleNumberChoiceAndAdvancedLongText() {
        val summary = StPresetQuickControlAnalyzer.analyze(dualCoreSampleDoc())

        assertEquals(setOf("气泡开关", "彩蛋开关"), summary.toggleVars.map { it.key }.toSet())
        // 0/1 在数量类变量中必须按 NUMBER 分类，而非误判成 TOGGLE
        assertEquals(listOf("生图数量", "高潮页数量", "彩蛋数量"), summary.numberVars.map { it.key })
        assertEquals(4, summary.numberVars.first { it.key == "生图数量" }.numberValue)
        assertTrue(4 in summary.numberVars.first { it.key == "生图数量" }.suggestedRange!!)

        assertTrue(summary.choiceVars.any { it.key == "画风倾向" })
        val styleChoice = summary.choiceVars.first { it.key == "画风倾向" }
        assertTrue(styleChoice.choiceOptions.containsAll(listOf("赛璐璐", "水彩", "厚涂")))

        assertEquals(listOf("输出协议说明"), summary.advancedVars.map { it.key })
    }

    @Test
    fun detectsNamedMutexGroupsAndSupportsCustomMutexGroupCreationAndSwitching() {
        val doc = StPresetDocument(
            id = "named-mutex-doc",
            name = "命名互斥模板",
            entries = listOf(
                entry("m1", "[#04·互斥3选1｜轻小说叙事]", true, "轻小说"),
                entry("m2", "[#04·互斥3选1｜电影分镜]", false, "电影"),
                entry("m3", "[#04·互斥3选1｜舞台剧]", false, "舞台"),
                entry("loose-a", "柔光滤镜", true, "柔光"),
                entry("loose-b", "胶片颗粒", false, "胶片")
            )
        )
        val initial = StPresetQuickControlAnalyzer.analyze(doc)
        assertTrue(initial.hasQuickControls)
        val namedGroup = initial.mutexGroups.single()
        assertEquals(StMutexGroupSource.AUTO_NAMED, namedGroup.source)
        assertEquals(3, namedGroup.options.size)
        assertEquals("轻小说叙事", namedGroup.selectedOption?.label)

        // 切换命名互斥组到「电影分镜」
        val cinemaOpt = namedGroup.options.first { it.label == "电影分镜" }
        val afterSwitch = StPresetQuickControlApplier.selectMutexOption(doc, namedGroup.id, cinemaOpt.id)
        assertFalse(afterSwitch.entries.first { it.identifier == "m1" }.enabled)
        assertTrue(afterSwitch.entries.first { it.identifier == "m2" }.enabled)
        assertFalse(afterSwitch.entries.first { it.identifier == "m3" }.enabled)

        // 创建自定义互斥组，把两条散装词条圈进「画面质感」
        val withCustom = StPresetQuickControlApplier.addCustomMutexGroup(
            afterSwitch,
            label = "画面质感",
            entryIdentifiers = listOf("loose-a", "loose-b")
        )
        val afterCustom = StPresetQuickControlAnalyzer.analyze(withCustom)
        val customGroup = afterCustom.mutexGroups.firstOrNull { it.source == StMutexGroupSource.CUSTOM }
        assertNotNull(customGroup)
        assertEquals("画面质感", customGroup!!.label)
        assertEquals("柔光滤镜", customGroup.selectedOption?.label)

        val filmOpt = customGroup.options.first { it.label == "胶片颗粒" }
        val switchedCustom = StPresetQuickControlApplier.selectMutexOption(withCustom, customGroup.id, filmOpt.id)
        assertFalse(switchedCustom.entries.first { it.identifier == "loose-a" }.enabled)
        assertTrue(switchedCustom.entries.first { it.identifier == "loose-b" }.enabled)
    }

    @Test
    fun snapshotsSaveApplyMatchDeleteAndPersistBackwardCompatibly() {
        val base = dualCoreSampleDoc()
        // 保存搭配 1：「日常单格」
        val withSnap1 = StPresetQuickControlApplier.saveSnapshot(base, "日常单格", nowMillis = 1000L)
        val snap1 = withSnap1.snapshots.single()
        assertEquals(snap1.id, StPresetQuickControlAnalyzer.analyze(withSnap1).matchedSnapshotId)

        // 切换为多格 + 彩蛋开 + 生图数量 6 -> 状态不再匹配快照 1（显示自定义）
        val summary1 = StPresetQuickControlAnalyzer.analyze(withSnap1)
        val engineGroup = summary1.mutexGroups.first { it.id == "gate:zhjgate:engine" }
        val multiOpt = engineGroup.options.first { it.label == "多格" }
        var edited = StPresetQuickControlApplier.selectMutexOption(withSnap1, engineGroup.id, multiOpt.id)
        edited = StPresetQuickControlApplier.toggleVariable(edited, "彩蛋开关", checked = true)
        edited = StPresetQuickControlApplier.setVariableValue(edited, "生图数量", "6")
        assertNull(StPresetQuickControlAnalyzer.analyze(edited).matchedSnapshotId)

        // 保存搭配 2：「漫画高潮」
        val withSnap2 = StPresetQuickControlApplier.saveSnapshot(edited, "漫画高潮", nowMillis = 2000L)
        val snap2 = withSnap2.snapshots.last()
        assertEquals(2, withSnap2.snapshots.size)
        assertEquals(snap2.id, StPresetQuickControlAnalyzer.analyze(withSnap2).matchedSnapshotId)

        // 持久化到 StDirectorPresetStore 后重开读取，快照与自定义互斥组完整保留
        val dir = temporary.newFolder("st-quick-store")
        val withCustom = StPresetQuickControlApplier.addCustomMutexGroup(
            withSnap2, "自定义组", listOf("params-01", "style-rule")
        )
        StDirectorPresetStore(dir).savePreset(withCustom)
        val reloaded = StDirectorPresetStore(dir).getPreset(withCustom.id)
        assertNotNull(reloaded)
        assertEquals(2, reloaded!!.snapshots.size)
        assertEquals(1, reloaded.customMutexGroups.size)

        // 一键回切到搭配 1：「日常单格」
        val restored = StPresetQuickControlApplier.applySnapshot(reloaded, snap1.id)
        assertEquals(snap1.id, StPresetQuickControlAnalyzer.analyze(restored).matchedSnapshotId)
        assertTrue(restored.entries.first { it.identifier == "zhjgate__engine_single__05" }.enabled)
        assertFalse(restored.entries.first { it.identifier == "zhjgate__engine_multi__05" }.enabled)
        assertNull(restored.variableOverrides["生图数量"])

        // 删除搭配 1
        val afterDelete = StPresetQuickControlApplier.deleteSnapshot(restored, snap1.id)
        assertEquals(1, afterDelete.snapshots.size)
        assertNull(StPresetQuickControlAnalyzer.analyze(afterDelete).matchedSnapshotId)

        // 验证旧版 st-director-presets-v1.json（不含 customMutexGroups 与 snapshots）100% 向后兼容
        val legacyJson = """{"schemaVersion":1,"presets":[{"id":"legacy-1","name":"旧预设","entries":[{"identifier":"e1","name":"主提示","role":"system","enabled":true,"content":"正文","order":0,"triggerMode":"always","triggerWords":[],"andTriggerWords":[]}],"sourceSha256":"abc","createdAt":1}],"activePresetId":"legacy-1"}"""
        val legacyDir = temporary.newFolder("st-legacy-store")
        File(legacyDir, "st-director-presets-v1.json").writeText(legacyJson, Charsets.UTF_8)
        val legacyDoc = StDirectorPresetStore(legacyDir).getPreset("legacy-1")
        assertNotNull(legacyDoc)
        assertTrue(legacyDoc!!.customMutexGroups.isEmpty())
        assertTrue(legacyDoc.snapshots.isEmpty())
    }

    @Test
    fun lightweightPresetWithoutQuickControlsStaysInClassicEntriesMode() {
        val lightDoc = StPresetDocument(
            id = "light-preset",
            name = "轻量纯文本模板",
            entries = listOf(
                entry(
                    "sys-1",
                    "导演系统指令",
                    enabled = true,
                    content = "{@setvar::长规范::这是一段写给大模型看的多行规范说明\n超过二十四个字并且包含<rules>标签</rules>@}\n请输出分镜"
                ),
                entry("usr-1", "正文输入", enabled = true, content = "{{正文}}", role = "user")
            )
        )
        val summary = StPresetQuickControlAnalyzer.analyze(lightDoc)
        assertFalse(summary.hasQuickControls)
        assertTrue(summary.mutexGroups.isEmpty())
        assertTrue(summary.toggleVars.isEmpty())
        assertTrue(summary.numberVars.isEmpty())
        assertTrue(summary.choiceVars.isEmpty())
        assertEquals(1, summary.advancedVars.size)

        // 用户手动圈选自定义互斥组后，自动开启快捷调节模式
        val upgraded = StPresetQuickControlApplier.addCustomMutexGroup(
            lightDoc, "自定义切换", listOf("sys-1", "usr-1")
        )
        assertTrue(StPresetQuickControlAnalyzer.analyze(upgraded).hasQuickControls)
    }
}
