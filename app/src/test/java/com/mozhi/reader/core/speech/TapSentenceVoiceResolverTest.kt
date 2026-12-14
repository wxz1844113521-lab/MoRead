package com.mozhi.reader.core.speech

import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRoleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapSentenceVoiceResolverTest {

    private fun role(
        id: Long,
        name: String,
        kind: AudiobookRoleKind,
        engine: AudiobookEngine,
        voiceId: String,
        aliases: String = ""
    ) = AudiobookRoleEntity(
        id = id,
        bookId = 1,
        name = name,
        aliases = aliases,
        kind = kind.name,
        engine = engine.name,
        voiceId = voiceId
    )

    private val roles = listOf(
        role(1, "旁白", AudiobookRoleKind.NARRATOR, AudiobookEngine.SYSTEM, "system-voice:ZGVmYXVsdA=="),
        role(2, "张三", AudiobookRoleKind.CHARACTER, AudiobookEngine.AI, "voice-zhang", aliases = "小张"),
        role(3, "李四", AudiobookRoleKind.CHARACTER, AudiobookEngine.AI, "")
    )

    @Test
    fun `说话人命中角色时用角色音色`() {
        val picked = TapSentenceVoiceResolver.resolve("张三", roles, TtsSettings())
        assertEquals("voice-zhang", picked.voiceId)
        assertEquals(AudiobookEngine.AI, picked.engine)
        assertEquals(2L, picked.roleId)
        assertTrue(picked.matchedRole)
        assertEquals("张三", picked.speakerName)
    }

    @Test
    fun `别名也能命中同一角色`() {
        val picked = TapSentenceVoiceResolver.resolve("小张", roles, TtsSettings())
        assertEquals("voice-zhang", picked.voiceId)
        assertEquals("张三", picked.speakerName)
    }

    @Test
    fun `显式绑定的人物身份优先于相同称呼`() {
        val bound = roles[1].copy(id = 4, name = "林玄言", voiceId = "voice-linked", characterKey = "lin-key")
        val otherNameMatch = roles[2].copy(id = 5, name = "林玄言", voiceId = "voice-name")
        val picked = TapSentenceVoiceResolver.resolve("林玄言", roles + bound + otherNameMatch, TtsSettings(), "lin-key")
        assertEquals(4L, picked.roleId)
        assertEquals("voice-linked", picked.voiceId)
    }

    @Test
    fun `角色未绑定音色时回落旁白`() {
        val picked = TapSentenceVoiceResolver.resolve("李四", roles, TtsSettings())
        assertEquals(1L, picked.roleId)
        assertEquals(AudiobookEngine.SYSTEM, picked.engine)
        assertTrue(picked.matchedRole)
    }

    @Test
    fun `旁白句用旁白音色`() {
        val picked = TapSentenceVoiceResolver.resolve(null, roles, TtsSettings())
        assertEquals(1L, picked.roleId)
        assertEquals("旁白", picked.speakerName)
    }

    @Test
    fun `无角色时回落听书默认音色`() {
        val system = TapSentenceVoiceResolver.resolve(null, emptyList(), TtsSettings(engineMode = TtsEngineMode.SYSTEM))
        assertEquals(AudiobookEngine.SYSTEM, system.engine)
        assertFalse(system.matchedRole)
        assertEquals("", system.voiceId)

        val ai = TapSentenceVoiceResolver.resolve(
            "王五",
            emptyList(),
            TtsSettings(engineMode = TtsEngineMode.AI, aiVoiceId = "voice-default")
        )
        assertEquals(AudiobookEngine.AI, ai.engine)
        assertEquals("voice-default", ai.voiceId)
        assertEquals("王五", ai.speakerName)
    }

    @Test
    fun `点句换音色写回时按姓名与别名合并角色`() {
        assertTrue(TapVoiceRoleNames.matches("张三", "小张,三哥", "小张"))
        assertTrue(TapVoiceRoleNames.matches("张三", "", " 张三 "))
        assertTrue(TapVoiceRoleNames.matches("张三", "", "张 三"))
        assertFalse(TapVoiceRoleNames.matches("张三", "小张", "李四"))
        assertFalse(TapVoiceRoleNames.matches("张三", "小张", "  "))
    }

    @Test
    fun `重复名字匹配保留大小写分隔符与完整别名边界`() {
        val separators = listOf(" ", "\t", "\n", "\r", "\u000B", "\u000C", "·", "•", ".", "_", "—", "-")
        repeat(100) {
            for (separator in separators) {
                assertTrue(TapVoiceRoleNames.matches("Lin${separator}Wan", "", "LINWAN"))
                assertFalse(TapVoiceRoleNames.matches("林晚", "小林", separator))
            }
            assertTrue(TapVoiceRoleNames.matches("林晚", "小林,晚晚，Lin Wan;林姑娘；阿晚", "LIN-WAN"))
            assertTrue(TapVoiceRoleNames.matches("林晚", "小林,晚晚，Lin Wan;林姑娘；阿晚", "阿晚"))
            assertFalse(TapVoiceRoleNames.matches("林晚", "小林,晚晚", "林"))
            assertFalse(TapVoiceRoleNames.matches("林晚", "小林,晚晚", "小林晚晚"))
        }
    }
}
