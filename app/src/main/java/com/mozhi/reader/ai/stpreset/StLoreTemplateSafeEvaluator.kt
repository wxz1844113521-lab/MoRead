package com.mozhi.reader.ai.stpreset

/**
 * 视觉设定正文的只读安全子集求值器。
 *
 * 只读取调用时刻的变量快照，支持：
 * - `{@getvar::key@}` / `{{getvar::key}}`：读取预设变量，未定义时输出空串并记录 warning；
 * - `{@if cond@}...{@/if@}`：复用 [StPresetTemplateEngine] 的条件求值语义，支持嵌套；
 * - 其他文本原样保留。
 *
 * 严格禁止：不执行 `{@setvar::...@}`（不修改任何变量），不执行 JS / EJS / `<script>`。
 */
internal object StLoreTemplateSafeEvaluator {

    private const val SETVAR_WARNING = "视觉设定中的写变量指令不会执行"

    fun render(
        text: String,
        readOnlyVars: Map<String, String>,
        warnings: MutableList<String>
    ): String {
        if (text.isEmpty()) return text
        val lower = text.lowercase()
        if (lower.contains("<script") || lower.contains("<%")) {
            warnings.addOnce("视觉设定包含脚本或 EJS 标记，应用不会执行，已按普通文本保留")
        }
        return renderSegment(text, readOnlyVars, warnings)
    }

    private fun renderSegment(
        text: String,
        vars: Map<String, String>,
        warnings: MutableList<String>
    ): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("{@", i) -> {
                    val close = StChatu8Compat.findDirectiveClose(text, i)
                    if (close < 0) {
                        warnings.addOnce("视觉设定中存在未闭合的指令标记，已保留原文")
                        out.append(text.substring(i))
                        break
                    }
                    val inner = text.substring(i + 2, close)
                    when {
                        inner.startsWith("if ") -> {
                            val block = StPresetTemplateEngine.extractIfBlock(text, close + 2)
                            if (block == null) {
                                warnings.addOnce("视觉设定中的 if 条件块未闭合，已保留原文")
                                if (text.substring(i).contains("{@setvar::", ignoreCase = true)) {
                                    warnings.addOnce(SETVAR_WARNING)
                                }
                                out.append(text.substring(i))
                                break
                            }
                            val condition = inner.removePrefix("if ").trim()
                            if (condition.isEmpty()) {
                                warnings.addOnce("视觉设定中的 if 条件为空，已按假处理")
                            }
                            if (StPresetTemplateEngine.evalCondition(condition, vars)) {
                                out.append(renderSegment(block.inner, vars, warnings))
                            }
                            i = block.after
                        }
                        inner == "/if" -> {
                            warnings.addOnce("视觉设定中存在多余的 if 结束标记，已忽略")
                            i = close + 2
                        }
                        inner.startsWith("getvar::") || inner.startsWith("getglobalvar::") -> {
                            val key = inner.substringAfter("::").trim()
                            val value = vars[key]
                            if (value == null) {
                                warnings.addOnce(undefinedVarWarning(key))
                            } else {
                                out.append(value)
                            }
                            i = close + 2
                        }
                        inner.startsWith("setvar::") || inner.startsWith("setglobalvar::") -> {
                            val body = inner.substringAfter("::")
                            val sep = body.indexOf("::")
                            if (sep < 0) {
                                warnings.addOnce("$SETVAR_WARNING（格式非法，已忽略）")
                            } else {
                                val key = body.substring(0, sep).trim()
                                warnings.addOnce("$SETVAR_WARNING，已忽略「$key」")
                            }
                            i = close + 2
                        }
                        else -> {
                            warnings.addOnce("视觉设定中的未知指令「{@$inner@}」不会执行，已保留原文")
                            out.append(text.substring(i, close + 2))
                            i = close + 2
                        }
                    }
                }
                text.startsWith("{{", i) -> {
                    val close = text.indexOf("}}", i)
                    if (close < 0) {
                        warnings.addOnce("视觉设定中存在未闭合的占位符 {{...}}，已保留原文")
                        out.append(text.substring(i))
                        break
                    }
                    val inner = text.substring(i + 2, close)
                    val trimmed = inner.trim()
                    if (trimmed.startsWith("getvar::", ignoreCase = true) ||
                        trimmed.startsWith("getglobalvar::", ignoreCase = true)
                    ) {
                        val key = trimmed.substringAfter("::").trim()
                        val value = vars[key]
                        if (value == null) {
                            warnings.addOnce(undefinedVarWarning(key))
                        } else {
                            out.append(value)
                        }
                    } else {
                        warnings.addOnce("视觉设定中未识别的占位符「$inner」已保留原文")
                        out.append("{{$inner}}")
                    }
                    i = close + 2
                }
                else -> {
                    out.append(text[i])
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun undefinedVarWarning(key: String): String =
        if (key.isEmpty()) {
            "视觉设定中的变量名称为空，已按空字符串处理"
        } else {
            "视觉设定中的变量「$key」未定义，已按空字符串处理"
        }

    private fun MutableList<String>.addOnce(message: String) {
        if (none { it == message }) add(message)
    }
}