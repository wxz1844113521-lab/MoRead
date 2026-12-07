package com.mozhi.reader.core.media

/**
 * 素材宏：把 `$名称-宏-状态$` 展开成该素材选定部位在指定状态下的标签。
 *
 * 与 ST-DrawAssistant 的解析规则一致：先精确匹配名称/别名（展开专属触发词），
 * 再做 `名称-宏-状态` 前缀匹配；未命中或后缀非法的宏会被清空，避免把 `$...$`
 * 原样送进出图模型。
 */
data class MaterialMacroRule(
    val name: String,
    val description: String,
    val targetParts: List<String>
)

data class MacroMaterial(
    val id: String,
    val kind: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val description: String = "",
    val trigger: String = "",
    val parts: Map<String, String> = emptyMap()
) {
    val matchNames: List<String>
        get() = (listOf(name) + aliases).map(String::trim).filter(String::isNotEmpty).distinct()
}

data class MacroSuffixAnalysis(
    val matchedTokens: List<String> = emptyList(),
    val unknownSuffixes: List<String> = emptyList(),
    val partSegments: List<String> = emptyList(),
    val stateFallback: Boolean = false
) {
    val valid: Boolean get() = unknownSuffixes.isEmpty() && matchedTokens.isNotEmpty()
}

data class MacroExpansion(
    val text: String,
    val resolved: List<String> = emptyList(),
    val unresolved: List<String> = emptyList()
)

data class MacroDiagnostic(
    val rawToken: String,
    val innerToken: String,
    val valid: Boolean,
    val kind: String? = null,
    val materialName: String? = null,
    val expandedTags: String = "",
    val unknownSuffixes: List<String> = emptyList(),
    val reason: String = ""
)

object MaterialMacros {
    const val KIND_CHARACTER = MaterialParts.KIND_CHARACTER
    const val KIND_OUTFIT = MaterialParts.KIND_OUTFIT

    val CHARACTER_RULES: List<MaterialMacroRule> = listOf(
        MaterialMacroRule("closeup", "头部与面部特写构图，包含整体外貌、发型发色、面部五官、特殊特征与常驻配饰。",
            listOf("appearance", "hair", "face", "features", "accessories")),
        MaterialMacroRule("upper", "上半身构图，包含外貌、头部五官、颈肩、胸部、腰腹、手臂、手部与常驻配饰。",
            listOf("appearance", "hair", "face", "features", "accessories", "neck_shoulders", "breasts", "abdomen", "arms", "hands")),
        MaterialMacroRule("cowboy", "膝上七分身构图，包含上半身全部部位、臀部、大腿与生殖器（按当前穿戴遮蔽状态呈现）。",
            listOf("appearance", "hair", "face", "features", "accessories", "neck_shoulders", "breasts", "abdomen", "arms", "hands", "hips", "genitals", "legs")),
        MaterialMacroRule("full", "全身或大场景构图，包含从头到脚全套身体部位（按所选状态呈现对应部位）。",
            listOf("appearance", "hair", "face", "features", "accessories", "neck_shoulders", "breasts", "abdomen", "arms", "hands", "hips", "genitals", "anus", "legs", "feet")),
        MaterialMacroRule("back", "背影或背面视角构图，省略正面五官与胸部，包含外貌、发型、颈肩、背部、手臂、手部、臀部、肛门与腿足。",
            listOf("appearance", "hair", "features", "accessories", "neck_shoulders", "upper_back", "arms", "hands", "hips", "anus", "legs", "feet")),
        MaterialMacroRule("lower", "腰胯以下构图，包含臀部、生殖器、肛门/后庭、腿部与足部（按当前穿戴遮蔽状态呈现）。",
            listOf("hips", "genitals", "anus", "legs", "feet")),
        MaterialMacroRule("foot", "足部与下肢局部特写，包含腿部与足部特征。", listOf("legs", "feet")),
        MaterialMacroRule("bust", "胸部局部特写构图，聚焦颈肩与胸部特征。", listOf("neck_shoulders", "breasts")),
        MaterialMacroRule("crotch", "胯部与私密局部特写构图，包含下腹、臀胯、生殖器与肛门/后庭特征（不含胸部）。",
            listOf("abdomen", "hips", "genitals", "anus"))
    )

    val OUTFIT_RULES: List<MaterialMacroRule> = listOf(
        MaterialMacroRule("closeup", "头部与领口特写构图，包含头饰、上衣/领口与配饰。",
            listOf("headwear", "top", "accessories")),
        MaterialMacroRule("upper", "上半身构图，包含整体风格、头饰、外套、上衣与配饰。",
            listOf("style", "headwear", "outerwear", "top", "accessories")),
        MaterialMacroRule("cowboy", "膝上七分身构图，包含风格、头饰、外套、上衣、下装与配饰。",
            listOf("style", "headwear", "outerwear", "top", "bottom", "accessories")),
        MaterialMacroRule("full", "完整全身外衣构图，包含外衣全部部位（不含内衣）。",
            listOf("style", "headwear", "outerwear", "top", "bottom", "legwear", "shoes", "accessories")),
        MaterialMacroRule("undressed", "外衣敞开、撩起或半褪露出内衣时使用，同时包含外衣与文胸、内裤。",
            listOf("style", "headwear", "outerwear", "top", "bottom", "bra", "panties", "legwear", "shoes", "accessories")),
        MaterialMacroRule("indoor", "室内或居家穿着构图，省略外套与鞋子，保留风格、头饰、上衣、下装、袜子与配饰。",
            listOf("style", "headwear", "top", "bottom", "legwear", "accessories")),
        MaterialMacroRule("lower", "下半身与鞋袜构图，包含下装、袜子与鞋子。",
            listOf("bottom", "legwear", "shoes")),
        MaterialMacroRule("foot", "足部穿搭特写，包含袜子与鞋子。", listOf("legwear", "shoes")),
        MaterialMacroRule("lingerie", "脱去外衣、仅穿内衣状态构图，包含文胸、内裤与袜子。",
            listOf("bra", "panties", "legwear"))
    )

    val TEMPLATE_CHARACTER = "{{name}}:\n  - 别名: {{aliases}}\n  - 描述: {{description}}\n  - 专属服装:\n{{outfits}}"
    val TEMPLATE_OUTFIT = "[{{name}}]\n  - 别名: {{aliases}}\n  - 描述: {{description}}"
    val TEMPLATE_MACRO = "- {{macro}}: {{description}}"

    fun defaultRules(kind: String): List<MaterialMacroRule> =
        if (kind == KIND_OUTFIT) OUTFIT_RULES else CHARACTER_RULES

    fun ruleFor(kind: String, name: String): MaterialMacroRule? =
        defaultRules(kind).firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** 校验宏名：仅小写字母/数字/下划线，且不与部位名、状态名、已有规则冲突。 */
    fun validateMacroKey(
        key: String,
        kind: String,
        existing: List<String>,
        currentKey: String? = null
    ): String? {
        val clean = key.trim()
        if (clean.isEmpty()) return "宏名不能为空"
        if (!Regex("^[a-z0-9_]+$").matches(clean)) return "只能使用小写字母、数字和下划线"
        val reserved = MaterialParts.partsFor(kind).map { it.key }.toSet() +
            MaterialParts.statesFor(kind).toSet()
        if (clean in reserved) return "与部位名或状态名冲突"
        if (existing.any { it.equals(clean, ignoreCase = true) && !it.equals(currentKey, ignoreCase = true) }) {
            return "宏名已存在"
        }
        return null
    }

    private val nestedToken = Regex("""\$([^\r\n$,，;；:：!！?？]+?)\$""")
    private val numericToken = Regex("""^\d+(\.\d+)?$""")

    /** 剥离素材标签里混入的宏标记，避免单层展开形成循环引用。 */
    fun stripNestedMacroTokens(raw: String): String {
        if (raw.isBlank() || '$' !in raw) return raw.trim()
        val cleaned = nestedToken.replace(raw) { match ->
            if (numericToken.matches(match.groupValues[1].trim())) match.value else ""
        }
        return cleaned.split(',', '，').map(String::trim).filter(String::isNotEmpty).joinToString(", ")
    }

    fun analyzeSuffixes(
        kind: String,
        remainder: String,
        parts: Map<String, String>,
        rules: List<MaterialMacroRule>
    ): MacroSuffixAnalysis {
        val segments = remainder.split('-').map(String::trim).filter(String::isNotEmpty)
        if (segments.isEmpty()) return MacroSuffixAnalysis()
        val ruleMap = rules.associateBy { it.name.trim().lowercase() }
        val states = MaterialParts.statesFor(kind).toSet()
        val macroKey = segments[0].lowercase()
        val macroParts = ruleMap[macroKey]?.targetParts
        if (segments.size == 1) {
            if (macroParts == null) {
                return MacroSuffixAnalysis(unknownSuffixes = listOf(segments[0]))
            }
            val joined = MaterialParts.joinPartsForState(kind, parts, null, macroParts)
            return MacroSuffixAnalysis(
                matchedTokens = listOf(macroKey),
                partSegments = listOf(joined).filter(String::isNotEmpty),
                stateFallback = true
            )
        }
        val state = segments[1].lowercase()
        val matched = ArrayList<String>()
        val unknown = ArrayList<String>()
        if (macroParts != null) matched += macroKey else unknown += segments[0]
        if (state in states) matched += state else unknown += segments[1]
        if (segments.size > 2) unknown += segments.drop(2)
        if (unknown.isNotEmpty() || macroParts == null) {
            return MacroSuffixAnalysis(matchedTokens = matched, unknownSuffixes = unknown)
        }
        val joined = MaterialParts.joinPartsForState(kind, parts, state, macroParts)
        return MacroSuffixAnalysis(matchedTokens = matched, partSegments = listOf(joined).filter(String::isNotEmpty))
    }

    private data class Candidate(
        val material: MacroMaterial,
        val alias: String,
        val primary: Boolean,
        val analysis: MacroSuffixAnalysis
    )

    private fun pickCandidate(
        token: String,
        materials: List<MacroMaterial>,
        characterRules: List<MaterialMacroRule>,
        outfitRules: List<MaterialMacroRule>
    ): Candidate? {
        val lower = token.lowercase()
        val candidates = ArrayList<Candidate>()
        materials.forEach { material ->
            val rules = if (material.kind == KIND_OUTFIT) outfitRules else characterRules
            val primaryLower = material.name.lowercase()
            material.matchNames.forEach { alias ->
                val aliasLower = alias.lowercase()
                if (aliasLower.isEmpty() || !lower.startsWith("$aliasLower-")) return@forEach
                val remainder = token.substring(alias.length + 1)
                val analysis = analyzeSuffixes(material.kind, remainder, material.parts, rules)
                candidates += Candidate(material, alias, aliasLower == primaryLower, analysis)
            }
        }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareByDescending<Candidate> { it.analysis.valid }
                .thenByDescending { it.alias.length }
                .thenByDescending { it.primary }
        ).first()
    }

    private fun expandToken(
        rawToken: String,
        materials: List<MacroMaterial>,
        characterRules: List<MaterialMacroRule>,
        outfitRules: List<MaterialMacroRule>
    ): Pair<Boolean, String> {
        val token = rawToken.trim()
        if (token.isEmpty()) return false to ""
        val lower = token.lowercase()
        val exact = materials.firstOrNull { it.name.lowercase() == lower }
            ?: materials.firstOrNull { material -> material.matchNames.any { it.lowercase() == lower } }
        if (exact != null) {
            val trigger = MaterialParts.dedupeCommaTags(
                listOf(stripNestedMacroTokens(exact.trigger)).filter(String::isNotEmpty)
            )
            return (trigger.isNotEmpty()) to trigger
        }
        val best = pickCandidate(token, materials, characterRules, outfitRules) ?: return false to ""
        if (!best.analysis.valid) return false to ""
        val combined = MaterialParts.dedupeCommaTags(
            listOf(stripNestedMacroTokens(best.material.trigger)) + best.analysis.partSegments
        )
        return true to combined
    }

    private val wrappedMacro = Regex(
        """(\(\s*)\$([^\r\n$,，;；:：!！?？()（）]+?)\$(\s*\))|(（\s*)\$([^\r\n$,，;；:：!！?？()（）]+?)\$(\s*）)|\$([^\r\n$,，;；:：!！?？]+?)\$"""
    )

    fun resolve(
        text: String,
        materials: List<MacroMaterial>,
        characterRules: List<MaterialMacroRule> = CHARACTER_RULES,
        outfitRules: List<MaterialMacroRule> = OUTFIT_RULES
    ): MacroExpansion {
        if ('$' !in text) return MacroExpansion(text)
        val resolved = ArrayList<String>()
        val unresolved = ArrayList<String>()
        val result = wrappedMacro.replace(text) { match ->
            val values = match.groupValues
            val inner = listOf(values[2], values[5], values[7]).firstOrNull { it.isNotEmpty() }.orEmpty()
            val open = values[1].ifEmpty { values[4] }
            val close = values[3].ifEmpty { values[6] }
            val trimmed = inner.trim()
            if (trimmed.isEmpty() || numericToken.matches(trimmed)) return@replace match.value
            val (matched, expanded) = expandToken(trimmed, materials, characterRules, outfitRules)
            if (matched) {
                resolved += trimmed
                if (open.isNotEmpty() && close.isNotEmpty()) "$open$expanded$close" else expanded
            } else {
                unresolved += trimmed
                ""
            }
        }
        return MacroExpansion(result, resolved, unresolved)
    }

    private val diagnosticToken = Regex("""\$([^\r\n$,，;；:：!！?？]+?)\$""")

    fun inspect(
        text: String,
        materials: List<MacroMaterial>,
        characterRules: List<MaterialMacroRule> = CHARACTER_RULES,
        outfitRules: List<MaterialMacroRule> = OUTFIT_RULES
    ): List<MacroDiagnostic> {
        if ('$' !in text) return emptyList()
        val out = ArrayList<MacroDiagnostic>()
        diagnosticToken.findAll(text).forEach { match ->
            val raw = match.value
            val inner = match.groupValues[1].trim()
            if (inner.isEmpty() || numericToken.matches(inner)) return@forEach
            val lower = inner.lowercase()
            val exact = materials.firstOrNull { it.name.lowercase() == lower }
                ?: materials.firstOrNull { material -> material.matchNames.any { it.lowercase() == lower } }
            if (exact != null) {
                val trigger = MaterialParts.dedupeCommaTags(listOf(stripNestedMacroTokens(exact.trigger)))
                out += MacroDiagnostic(raw, inner, trigger.isNotEmpty(), exact.kind, exact.name, trigger,
                    reason = if (trigger.isEmpty()) "「${exact.name}」未配置专属触发词，请使用 $${exact.name}-宏-状态$ 格式" else "已匹配专属触发词")
                return@forEach
            }
            val best = pickCandidate(inner, materials, characterRules, outfitRules)
            if (best == null) {
                out += MacroDiagnostic(raw, inner, false, reason = "未找到同名角色或服装素材")
            } else {
                val expanded = MaterialParts.dedupeCommaTags(
                    listOf(stripNestedMacroTokens(best.material.trigger)) + best.analysis.partSegments
                )
                out += MacroDiagnostic(
                    rawToken = raw,
                    innerToken = inner,
                    valid = best.analysis.valid,
                    kind = best.material.kind,
                    materialName = best.material.name,
                    expandedTags = expanded,
                    unknownSuffixes = best.analysis.unknownSuffixes,
                    reason = when {
                        best.analysis.valid && best.analysis.stateFallback -> "缺少状态后缀，仅展开通用标签"
                        best.analysis.valid -> "展开成功"
                        else -> "无法识别的后缀: ${best.analysis.unknownSuffixes.joinToString(", ")}"
                    }
                )
            }
        }
        return out
    }

    /** 输入框联想：`$名称` → 素材，`$名称-宏-` → 状态后缀。 */
    data class Suggestion(
        val insertText: String,
        val label: String,
        val subLabel: String,
        val badge: String
    )

    fun suggest(
        rawToken: String,
        materials: List<MacroMaterial>,
        characterRules: List<MaterialMacroRule> = CHARACTER_RULES,
        outfitRules: List<MaterialMacroRule> = OUTFIT_RULES,
        limit: Int = 12
    ): List<Suggestion> {
        val trimmed = rawToken.trim()
        if (!trimmed.startsWith("$")) return emptyList()
        if (trimmed.length > 1 && trimmed.endsWith("$")) return emptyList()
        val inner = trimmed.trimStart('$')
        val lower = inner.lowercase()
        materials.forEach { material ->
            val rules = if (material.kind == KIND_OUTFIT) outfitRules else characterRules
            val alias = material.matchNames
                .filter { lower.startsWith("${it.lowercase()}-") }
                .maxByOrNull { it.length } ?: return@forEach
            val remainder = inner.substring(alias.length + 1)
            val remainderLower = remainder.lowercase()
            val matchedRule = rules
                .filter { it.name.isNotBlank() }
                .sortedByDescending { it.name.length }
                .firstOrNull { remainderLower.startsWith("${it.name.lowercase()}-") }
            if (matchedRule != null) {
                val stateQuery = remainderLower.removePrefix("${matchedRule.name.lowercase()}-").trim()
                return MaterialParts.statesFor(material.kind)
                    .filter { stateQuery.isEmpty() || it.contains(stateQuery) }
                    .map { state ->
                        Suggestion(
                            insertText = "\$$alias-${matchedRule.name}-$state\$",
                            label = "-$state",
                            subLabel = MaterialParts.stateLabelsFor(material.kind)[state].orEmpty(),
                            badge = "${material.name}·状态"
                        )
                    }
                    .take(limit)
            }
            return rules.filter { rule ->
                remainderLower.isEmpty() || rule.name.contains(remainderLower) || rule.description.contains(remainderLower)
            }.map { rule ->
                val defaultState = if (material.kind == KIND_CHARACTER) {
                    if (rule.name == "crotch") "nude" else "covered"
                } else "intact"
                Suggestion(
                    insertText = "\$$alias-${rule.name}-$defaultState\$",
                    label = "-${rule.name}-$defaultState",
                    subLabel = rule.description,
                    badge = "${material.name}·宏"
                )
            }.take(limit)
        }
        val scored = materials.mapNotNull { material ->
            val tier = when {
                lower.isEmpty() -> 2
                material.name.lowercase().startsWith(lower) -> 4
                material.matchNames.any { it.lowercase().startsWith(lower) } -> 3
                material.matchNames.any { it.lowercase().contains(lower) } ||
                    material.description.lowercase().contains(lower) -> 2
                else -> 0
            }
            if (tier == 0) null else tier to material
        }.sortedWith(compareByDescending<Pair<Int, MacroMaterial>> { it.first }
            .thenBy { if (it.second.kind == KIND_CHARACTER) 0 else 1 }
            .thenBy { it.second.name })
        return scored.take(limit).map { (_, material) ->
            Suggestion(
                insertText = "\$${material.name}\$",
                label = "\$${material.name}\$",
                subLabel = listOfNotNull(
                    material.aliases.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { "别名: $it" },
                    material.description.takeIf { it.isNotBlank() },
                    material.parts.values.count { it.isNotBlank() }.takeIf { it > 0 }?.let { "已填 $it 个部位" }
                ).joinToString(" · "),
                badge = if (material.kind == KIND_CHARACTER) "角色宏" else "服装宏"
            )
        }
    }

    /** 按状态汇总 Token 估算，供素材编辑页展示。 */
    fun tokenSummary(
        material: MacroMaterial,
        rules: List<MaterialMacroRule> = defaultRules(material.kind)
    ): Map<String, Int> {
        val upper = rules.firstOrNull { it.name == "upper" }
        val full = rules.firstOrNull { it.name == "full" }
        val state = if (material.kind == KIND_OUTFIT) "intact" else "covered"
        return mapOf(
            "trigger" to MaterialParts.estimateTagTokens(material.trigger),
            "upper" to MaterialParts.estimateTagTokens(
                MaterialParts.joinPartsForState(material.kind, material.parts, state, upper?.targetParts)
            ),
            "full" to MaterialParts.estimateTagTokens(
                MaterialParts.joinPartsForState(material.kind, material.parts, state, full?.targetParts)
            ),
            "total" to MaterialParts.estimateTagTokens(
                MaterialParts.joinPartsForState(material.kind, material.parts, state)
            )
        )
    }
}
