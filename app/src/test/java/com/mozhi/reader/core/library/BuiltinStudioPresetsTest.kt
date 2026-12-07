package com.mozhi.reader.core.library

import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.media.MaterialParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置预设库是纯数据，安装逻辑依赖它的字段完整性。
 *
 * 这里守住四件事：包的 id 唯一、画风能反序列化回 StyleSpec、素材部位键合法、
 * 角色绑定的服装名都能在同一个包里找到。前两项坏了会在界面上报错，后两项坏了会静默丢数据。
 */
class BuiltinStudioPresetsTest {

    @Test
    fun `pack ids are unique and lookups resolve`() {
        val ids = BuiltinStudioPresets.PACKS.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(6, ids.size)
        ids.forEach { id ->
            assertEquals(id, BuiltinStudioPresets.pack(id)?.id)
        }
        assertEquals(null, BuiltinStudioPresets.pack("no-such-pack"))
    }

    @Test
    fun `every pack carries at least one item`() {
        BuiltinStudioPresets.PACKS.forEach { pack ->
            assertTrue("${pack.id} 是空的", pack.itemCount > 0)
            assertTrue("${pack.id} 缺少名称", pack.name.isNotBlank())
            assertTrue("${pack.id} 缺少说明", pack.description.isNotBlank())
        }
    }

    @Test
    fun `style json round trips`() {
        BuiltinStudioPresets.PACKS.flatMap { it.styles }.forEach { draft ->
            val json = BuiltinStudioPresets.styleJson(draft.style)
            val decoded = ImageRecipeCodec.json.decodeFromString(StyleSpec.serializer(), json)
            assertEquals(draft.style, decoded)
            // 自然语言画风只填 natural，标签模型只填 tags，两者至少有一个。
            assertTrue(
                "${draft.name} 既没有标签也没有自然语言描述",
                draft.style.tags.isNotBlank() || draft.style.natural.isNotBlank()
            )
        }
    }

    @Test
    fun `material part keys belong to their kind`() {
        BuiltinStudioPresets.PACKS.flatMap { it.materials }.forEach { draft ->
            val allowed = MaterialParts.partsFor(draft.kind).map { it.key }.toSet()
            draft.parts.keys.forEach { key ->
                assertTrue("${draft.name} 的部位 $key 不属于 ${draft.kind}", key in allowed)
            }
            assertTrue("${draft.name} 没有任何部位", draft.parts.isNotEmpty())
        }
    }

    @Test
    fun `character outfit bindings resolve inside the same pack`() {
        BuiltinStudioPresets.PACKS.forEach { pack ->
            val outfits = pack.materials
                .filter { it.kind == MaterialParts.KIND_OUTFIT }
                .map { it.name }
                .toSet()
            pack.materials
                .filter { it.kind == MaterialParts.KIND_CHARACTER }
                .forEach { character ->
                    character.boundOutfitNames.forEach { outfit ->
                        assertTrue(
                            "${pack.id} 里 ${character.name} 绑定的 $outfit 不存在",
                            outfit in outfits
                        )
                    }
                }
        }
    }

    @Test
    fun `names are unique within a pack`() {
        BuiltinStudioPresets.PACKS.forEach { pack ->
            val names = pack.channels.map { it.name } +
                pack.materials.map { it.name } +
                pack.styles.map { it.name }
            assertEquals("${pack.id} 内重名", names.size, names.toSet().size)
        }
    }
}
