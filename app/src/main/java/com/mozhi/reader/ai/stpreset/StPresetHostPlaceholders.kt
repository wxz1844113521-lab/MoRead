package com.mozhi.reader.ai.stpreset

/**
 * 宿主占位符解析：普通占位符直接取值，世界书占位符（`世界书触发` / `worldInfoBefore` /
 * `worldInfoAfter` 及其下划线别名）先按当前变量快照做只读安全求值，再记录通道使用情况。
 */
internal object StPresetHostPlaceholders {

    class Usage {
        var usedMerged = false
        var usedConstant = false
        var usedTriggered = false
    }

    fun resolve(
        key: String,
        host: StDirectorVariables,
        usage: Usage,
        vars: Map<String, String>,
        warnings: MutableList<String>
    ): String? {
        val mapped = when (key) {
            "上下文" -> host.context
            "正文" -> host.body
            "用户需求" -> host.userRequest
            "世界书触发" -> host.worldbookTrigger
            "角色启用列表" -> host.characters
            "通用角色启用列表", "通用角色列表" -> host.genericCharacters
            "通用服装启用列表" -> host.genericOutfits
            "分镜账本" -> host.prevLedger
            "分镜账本_上一份" -> host.prevPrevLedger
            "楼层信息" -> host.context
            "user" -> host.userName
            else -> when (key.lowercase()) {
                "worldinfobefore", "world_info_before" -> host.constantLoreText
                "worldinfoafter", "world_info_after" -> host.triggeredLoreText
                else -> null
            }
        } ?: return null
        if (isLorePlaceholder(key)) {
            markWorldbookPlaceholder(key, usage)
            return StPresetTemplateEngine.renderLoreContent(mapped, vars, warnings)
        }
        return mapped
    }

    fun expand(
        text: String,
        host: StDirectorVariables,
        usage: Usage,
        vars: Map<String, String>,
        warnings: MutableList<String>
    ): String {
        var out = text
        listOf(
            "上下文" to host.context,
            "正文" to host.body,
            "用户需求" to host.userRequest,
            "世界书触发" to host.worldbookTrigger,
            "worldInfoBefore" to host.constantLoreText,
            "world_info_before" to host.constantLoreText,
            "worldInfoAfter" to host.triggeredLoreText,
            "world_info_after" to host.triggeredLoreText,
            "角色启用列表" to host.characters,
            "通用角色启用列表" to host.genericCharacters,
            "通用角色列表" to host.genericCharacters,
            "通用服装启用列表" to host.genericOutfits,
            "分镜账本" to host.prevLedger,
            "分镜账本_上一份" to host.prevPrevLedger,
            "楼层信息" to host.context,
            "user" to host.userName
        ).forEach { (key, repl) ->
            val token = "{{$key}}"
            if (out.contains(token)) {
                val replacement = if (isLorePlaceholder(key)) {
                    markWorldbookPlaceholder(key, usage)
                    StPresetTemplateEngine.renderLoreContent(repl, vars, warnings)
                } else {
                    repl
                }
                out = out.replace(token, replacement)
            }
        }
        return out
    }

    private fun isLorePlaceholder(key: String): Boolean = when (key.lowercase()) {
        "世界书触发", "worldinfobefore", "world_info_before", "worldinfoafter", "world_info_after" -> true
        else -> false
    }

    private fun markWorldbookPlaceholder(key: String, usage: Usage) {
        when (key.lowercase()) {
            "世界书触发" -> usage.usedMerged = true
            "worldinfobefore", "world_info_before" -> usage.usedConstant = true
            "worldinfoafter", "world_info_after" -> usage.usedTriggered = true
        }
    }
}