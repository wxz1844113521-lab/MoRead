# 世界书（Worldbook）行为审计：现状 vs 预期

- 日期：2026-12-16
- 范围：`novelai-worldbook` 工作树的世界书相关实现（解析、存储、生效引擎、两套 UI、进入会话/提示词后的行为）
- 方法：代码审阅 + 真机复现（14:52 映射为正向提示导致“提示词超出模型预算”）+ 现有单测基线（`WorldbookEffectiveEngineTest` / `WorldbookParserTest` / `WorldbookRepositoryTest` / `HostInputMappingTest` 全部通过）
- 说明：以下“行为与预期不符”是笔者按产品设计（NAI-03/NAI-11 验收口径、UI 文案承诺、可恢复性与可诊断性）判断；每条给出严重度、当前表现、期望表现、复现、代码定位与原因、修改方案、验证步骤。

## 结论速览

| 编号 | 严重度 | 问题 | 一句话 |
|---|---|---|---|
| W1 | 高 | 智绘中心的世界书 tab 是另一套旧 UI | NAI-03（推荐阶段/批量确认）与 NAI-11（卡片信息/分隔线过滤/徽标）只落在旧宿主 `WorldbookScreen`，新主入口看不到；两套卡片文案也不一致 |
| W2 | 高（真机已撞到） | 正向/负向提示词阶段的规则原文被直接拼进生图提示词，中文/超长不预警 | 直到“重新分析”才报「英文提示词」或「提示词超出模型预算」；映射与生效预览阶段无提示 |
| W3 | 中 | 变量绑定被清空（空串）被当成“已解析” | 预览把 `{{变量}}` 静默替换为空并解除阻断，与「清除绑定」行为不一致 |
| W4 | 中 | 「条件触发未支持」警告在确认常驻后仍常驻显示 | `entry.warnings` 固化在解析阶段，确认 `useAsConstant` 后不消失，文案仍写“需显式确认” |
| W5 | 中 | 阶段推荐逻辑没用「常驻属性」，且把禁用条目也算进未映射 | 禁用规则也出现“建议原因/采用建议”并计入「阶段建议：N 条」，批量确认会改写禁用条目的 stage；关键词 `no `、`character` 误判风险 |
| W6 | 低 | 世界书页推荐/批量确认等硬编码中文 | 英文环境仍显示中文；两套 UI 的“常驻开关”文案不同 |
| W7 | 低 | 世界书没有“删除/移除”能力 | 只有挂载/取消挂载；重复导入产生多份同名文档无法清理 |
| W8 | 低 | 解析器对带 `name` 的世界书也给“顶层字段”警告；指纹含 BOM | 正常导出文件出现误导警告；同文件带/不带 BOM 会被视为两个世界书 |

已核对无问题（现有测试覆盖且通过）：导入不会自动挂载；挂载不会启用源禁用条目；指纹随绑定/开关/阶段变化；变量替换为字面、不递归（嵌套变量按未解析提示，属既定设计）；条件触发规则必须显式确认常驻才解除阻断。

---

## W1（高）智绘中心→世界书仍是旧 UI，NAI-03 / NAI-11 的成果没落到主入口

- 当前表现：阅读页→「打开智绘中心」→「世界书」标签：
  - 规则卡只有「标题 / 正文 4 行截断（不过滤 `═══` 分隔线）/ 启用开关 / 映射阶段 / 作为常驻条目 / 变量绑定 / 未支持字段」，**没有**「建议原因」「采用建议」「阶段建议：N 条未映射规则可供确认」「检查并批量应用建议」「确认批量映射」弹窗；
  - 文档卡显示 `document.name` + `document.sourceName` 两行，**没有**单行省略、规则数/挂载状态副标题、已挂载/未挂载徽标；
  - 折叠正文里 `═══ / ——— / ---` 分隔线照常显示；常驻开关文案仅「作为常驻条目」，没有条件触发说明；而旧宿主 `WorldbookScreen` 里同一开关写的是「条件触发尚未支持；明确同意作为常驻规则」。
- 期望表现：NAI-03 与 NAI-11 是“验收通过”的功能，应在新主入口（智绘中心）同样生效；两套入口的卡片结构、徽标、折叠过滤、推荐/批量确认、常量开关文案一致。
- 复现：智绘中心→世界书→选一份含未映射规则的文档：看不到任何推荐；展开段落带 `═══` 的规则：分隔线仍在；看文档卡：文件名两行、无徽标。
- 代码定位与原因：
  - `feature/illustrationv2/center/IllustrationCenterWorldbookSection.kt` 自己复制了第二套 `WorldbookDocumentCard` / `WorldbookEntryCard` / `WorldbookPreview`（约 L160-300），**未复用** `feature/worldbook/WorldbookScreen.kt`；
  - NAI-03（`recommendStage`、批量弹窗）与 NAI-11（`worldbookCollapsedSummary`、`worldbook_badge_*`/`worldbook_card_subtitle`、单行省略）只实现在 `WorldbookScreen.kt`（L66-97、L140-149、L198-260、L333-345）；
  - 两套 UI 并存导致行为分叉（同 B10/B11 的根因）。
- 修改方案（推荐方案 A）：
  1. 把世界书展示组件抽成共享文件（如 `feature/worldbook/WorldbookComponents.kt`）：`WorldbookDocumentCard`、`WorldbookEntryCard`、`WorldbookPreview`、`StageRecommendation`、`recommendStage`、折叠摘要工具，全部 `internal`；
  2. `WorldbookScreen` 与 `IllustrationCenterWorldbookSection` 均只调用共享组件（各自保留 actions 注入）；
  3. 删掉中心 section 里的重复卡片实现；
  4. 推荐/批量确认逻辑对两入口一起生效；文案统一走资源（配合 W6）。
  - 备选方案 B：中心直接嵌入 `WorldbookScreen`（整页复用），改动更小但需处理标题/边距。
- 验证步骤：
  - 单测：`WorldbookScreenTest` 原 11 项全过；新增共享组件测试（中心同款渲染）：未映射规则出现“建议原因/采用建议”；「阶段建议：N」+ 批量弹窗 + 取消/确认；长文件名单行、`worldbook-badge-*`、`worldbook-card-subtitle-*`；折叠文本不含 `═══` 且可展开；英文 locale 无中文（配合 W6）。
  - 真机：智绘中心→世界书逐项对照旧入口；选中 disabled 规则不应出现采用建议（配合 W5）。

## W2（高）正向/负向提示词阶段：规则原文直接拼进生图提示词，中文/超长无预警，直到分析才报错

- 当前表现（真机 14:52 已复现）：把 6 条中文长规则（画风/尾端11锁/自洽3按钮/非人怪物/多人防串脸/纯百合）映射为「正向提示」后，整章配图→「重新分析」→ 报「提示词超出模型预算，请缩短后重新审核。」；把含中文的规则映射到正向/负向时，生效预览与映射操作均无任何提示。若仅中文未超长，则报「当前生图模型要求英文提示词；文本中仍有中文…」。
- 期望表现：
  1. 用户能明确知道「正向提示/负向提示」阶段的规则会**原样拼进最终生图提示词**（不经 LLM 翻译），与「规划指导/角色指导」给模型看的语义不同；
  2. 规则文本含中文（Han）/全角标点或超长时，在映射阶段或生效预览立即给出 Warning（甚至阻断），不要等“重新分析”才失败；
  3. 报错文案能指出是哪条规则导致的（当前只报“提示词超出模型预算”，不知道源头）。
- 复现：
  - 导入 `FilmMaster_Clean_ZhiHuiJi_Anima-V37_Final.json` → 任一长中文规则映射「正向提示」→ 审核页重新分析 → 报预算/英文错误；
  - 或本地：`WorldbookEffectiveEngine.preview` 对该文档不返回任何 warning/blocker。
- 代码定位与原因：
  - `ai/illustrationv2/NovelAiSessionPlanner.kt` L307-308：`freezePrompt` 中 `positive = listOf(assembled.prompt, stage(RuleStage.POSITIVE)).joinToString(", ")`、`negative` 同理——`stage()` 返回规则 `renderedText` 的原始拼接，没有长度/语言校验；
  - 校验只在 L446-454 `validateFrozenFields` 里用 `requireEnglishTags` + `length <= limit` 抛错；
  - `ai/worldbook/WorldbookEffectiveEngine.kt` `preview` 未检查 POSITIVE/NEGATIVE 规则文本。
- 修改方案：
  1. `WorldbookEffectiveEngine.preview` 对 stage ∈ {POSITIVE, NEGATIVE} 的启用规则追加 warnings：
     - 含 Han 字符 → “规则「X」会原样拼进正向/负向提示词且含中文，审核时将失败；建议改为「规划指导」或改写为英文 tag”；
     - 去除首尾空白后的字符长度 > 300（阈值可配）→ “规则「X」文本过长（N 字符），拼进提示词可能超出模型预算”。
  2. 文案里对 POSITIVE/NEGATIVE 阶段加辅助说明（如映射下拉项副标题或选中确认弹窗：“该阶段规则会原样进入生图提示词”）。
  3. `validateFrozenFields` 超预算/英文错误信息保留现有文案，但 `freezePrompt` 可在抛错前附上“可能来自规则：<title>”（把 stage(POSITIVE)/stage(NEGATIVE) 的来源 title 放进异常消息，或至少写入 session error）。
- 验证步骤：
  - 单测（新增于 `WorldbookEffectiveEngineTest`）：中文规则映射 POSITIVE → `preview.warnings` 含中文告警且 `canGenerate` 行为按产品决定（先 Warning 即可）；英文短 tag 无告警；长规则 → 长度告警；
  - 真机：不切回规划指导，直接看映射后生效预览是否出现告警；再切规划指导告警消失并成功分析。

## W3（中）空字符串绑定被当作已解析

- 当前表现：规则正文 `{{角色}}`，在绑定输入框输入后全删（或保存空值）→ `variableBindings["角色"] = ""`；生效预览：`unresolved` 不含「角色」、`blockers` 无「请绑定变量」、渲染文本里 `{{角色}}` 被替换成空串。点「清除绑定」才会重新提示未绑定——同一状态两个入口结果不一致。
- 期望表现：空白绑定等同未绑定：`{{角色}}` 原样保留、列入 unresolved 与 blockers。
- 复现：挂载世界书（含变量规则）→ 映射阶段 → 在变量框输入再清空 → 查看生效预览 / 整章配图按钮恢复可用（本应仍阻断）。
- 代码定位与原因：
  - `ai/worldbook/WorldbookEffectiveEngine.kt` L24：`values[key]?.also { unresolved.addAll(variables(it)) } ?: run { unresolved += key; match.value }` —— "" 非 null，走了解析成功分支；
  - `core/worldbook/WorldbookRepository.kt` L57-61：`bindVariable` 仅在 `value == null` 时移除，空串被存进去。
- 修改方案：
  - Engine：`val value = values[key]?.takeIf { it.isNotBlank() }` 再走替换/未解析分支；
  - Repository：`if (value == null || value.isBlank()) bindings.remove(variable) else bindings[variable] = value`（与 Trim 一致即可）；
  - UI 无需改（依然每次输入调用 bindVariable）。
- 验证步骤：
  - `WorldbookEffectiveEngineTest` 新增：`bindings = mapOf("角色" to " ")` → unresolved 含“角色”、renderedText 保留 `{{角色}}`、`canGenerate=false`；
  - `WorldbookRepositoryTest` 新增：绑定 "" 后 entry.variableBindings 不含该键；
  - 真机：清空变量框 → 生效预览恢复「请绑定变量：角色」。

## W4（中）「条件触发未支持」警告在确认常驻后仍显示

- 当前表现：导入 `constant:false` 规则后，`entry.warnings` 固定含「非 constant 条目的关键词/条件触发尚未支持；启用后需显式确认常驻使用」；用户打开「作为常驻条目」解除阻断后，生效预览 warnings 仍显示该句（且文案仍是“需显式确认”）。
- 期望表现：确认常驻后该警告消失（或改为“已按常驻规则处理，关键词/条件触发不模拟”）；两套 UI 文案统一。
- 复现：导入非 constant 规则 → 映射阶段 → 打开常驻开关 → 查看生效预览 warning 列表。
- 代码定位与原因：`ai/worldbook/WorldbookParser.kt` L63-70 `compatibilityWarnings` 把该警告固化到 `WorldbookEntry.warnings`；`ai/worldbook/WorldbookEffectiveEngine.kt` L29-33 `addAll(entry.warnings)` 无条件带入。
- 修改方案：
  - 把“条件触发未支持”从 parser 的静态 warnings 移除，改为 `preview` 动态判断：`if (entry.enabled && !entry.useAsConstant && (rawFields["constant"] as? JsonPrimitive)?.booleanOrNull != true) add("规则「X」的关键词/条件触发尚未支持；请关闭或设为常驻")`；
  - parser 仍保留其余静态提示（空正文、其他未支持字段保留）。
- 验证步骤：
  - 单测：`WorldbookEffectiveEngineTest`：未确认时 warnings 含“条件触发未支持”；确认后不含且 `canGenerate=true`；
  - `WorldbookParserTest`：解析后 `entry.warnings` 不再含条件触发句；
  - 真机：开常驻后刷新生效预览，该警告消失。

## W5（中）阶段推荐：没用常驻属性；禁用条目也被推荐、计入数量、批量改写

- 当前表现：
  1. `recommendStage` 只看 `title + content` 关键词，没有使用 `constant` / `useAsConstant` 等常驻属性（NAI-03 要求“根据标题、常驻属性和规则文本”）；
  2. 推荐集合只筛 `stage == UNSUPPORTED`，**未排除 `enabled == false`**：被源文件 `disable:true` 的规则也会展示“建议原因/采用建议”，并计入「阶段建议：N 条未映射规则可供确认」，与真正阻断的未映射条数不一致；「确认批量映射」会把禁用条目的 stage 一并改写；
  3. 关键词过宽：`"no "`、`"character"`、`"scene"` 等子串会误判（如含 `negative space` 的正向画风规则被判「负向提示」；含 `character` 的规划规则被判「角色指导」）；匹配顺序“负向→角色→规划→正向”下，带 `避免` 的规划规则也会被判负向。
- 期望表现：推荐只针对“启用 + 未映射”的规则；理由引用常驻属性（例如“常驻规则，适合作为角色指导”）；禁用条目不参与展示、计数与批量写入；关键词按词边界/规则语义匹配，避免常见词误伤。
- 复现：构造条目 A（启用、未映射正向画风含 `negative space`）与 B（`disable:true`、未映射）→ 世界书页显示「阶段建议：2 条」（应 1）；B 卡片出现“采用建议”；A 建议为「负向提示」（应正向/不确定）。
- 代码定位与原因：`feature/worldbook/WorldbookScreen.kt` L66-71（recommendations 过滤）、L73-95（批量确认直接遍历 recommendations）、L333-345（recommendStage 实现）。
- 修改方案：
  - `recommendations = entries.filter { it.enabled && it.stage == UNSUPPORTED }.mapNotNull { ... }`；
  - `recommendStage(entry)` 增加常驻属性：`isConstant = (rawFields["constant"] …) == true || entry.useAsConstant`，作为理由与优先级因素（如常驻+画风关键词→正向，常驻+人物设定→角色指导）；
  - 关键词改为正则词边界（`\bnegative\b` 等），先检查强特征（`negative prompt/负面提示/avoid/禁止`），并把 `no ` 换成 `\bno\s+\w` 或移出关键词表；补充回归用例（negative space、character sheet?）。
- 验证步骤：
  - 单测（`WorldbookScreenTest` 或抽出的纯函数测试）：A/B 场景断言数量=1、B 无按钮；`negative space` 不判负向；常驻属性进入 reason；
  - 真机：导入含 disabled 条目的文件，看「阶段建议」数量 = 阻断提示数量；确认批量映射后 disabled 条目 stage 不变。

## W6（低）世界书页硬编码中文、两套文案不一致

- 当前表现：英文环境下 `WorldbookScreen` 仍显示「阶段建议：N 条未映射规则可供确认」「检查并批量应用建议」「确认批量映射」「将为以下 N 条未映射规则应用建议阶段：」「确认应用」「取消」「建议原因：…」「采用建议：…」；两套 UI 的常驻开关标签不同（`worldbook_constant_confirmation` 长句 vs `iv2_center_worldbook_constant` 短语）。
- 期望表现：全部走 `values/worldbook_strings.xml` + `values-en/worldbook_strings.xml`；相同含义复用一个 key。
- 复现：Compose test 加 `qualifiers = "en-rUS"` 打开世界书页；或系统切英文。
- 代码定位：`feature/worldbook/WorldbookScreen.kt` L73-95、L142-148、L198-207、L235-245。
- 修改方案：新增 key（worldbook_stage_suggestion_summary / worldbook_stage_batch_action / worldbook_batch_title / worldbook_batch_body / worldbook_batch_confirm / worldbook_stage_reason / worldbook_stage_adopt / worldbook_constant_accept），zh/en 同步；配合 W1 共享组件后自然统一；将「取消」改用 `android.R.string.cancel` 或现有 `iv2_host_cancel`。
- 验证步骤：新增英文 locale 测试断言无中文且按钮文案正确；`WorldbookScreenTest` 原有用例更新为资源字符串。

## W7（低）没有任何“移除世界书”的入口

- 当前表现：只有挂载/取消挂载；重复导入（文件名变/内容改/带 BOM）会生成新 document（id = 全文 SHA-256 前 24 位）保留旧份，`worldbooks.json` 只增不减，用户无法清理。
- 期望表现：未挂载的世界书可「移除」（二次确认）；或同 `sourceName` 导入时提示“覆盖/保留两份”。
- 重现：对同一世界书连续导入两次（第二次加一个空格）→ 世界书列表出现两条记录，无删除按钮。
- 代码定位：`core/worldbook/WorldbookRepository.kt` 无 removeDocument；`WorldbookScreenTest`/UI 无删除动作。
- 修改方案：Repository 增加 `removeDocument(documentId)`（要求未被任何书挂载，否则拒绝并提示；写 version+1，保留 backup 逻辑）；UI 文档卡增加「移除」+确认弹窗（resources 中英）。
- 验证步骤：Repository 单测（挂载中拒绝、取消挂载后可删、mountedByBook 不含已删 id、重启后仍生效）；UI 测试确认弹窗取消不删、确认后列表刷新。

## W8（低）解析器警告与指纹细节

- 当前表现：1) 根对象含 `name`/`title`（解析器 L48 本身会读取作为文档名）或其他常见字段时，L44 一律加警告「附件顶层字段原样保留，不作为可执行配置」——带名字的正常世界书也出现该警告；2) `val fingerprint = sha256(text)` 用的是**未去 BOM** 原文（L10 解析才 removePrefix("\uFEFF")）→ 同一文件带/不带 BOM 指纹不同、会导入成两份（并触发 W7 无法删除）。
- 期望表现：警告只针对真正未知的顶层字段（排除 name/title 等已识别字段）；指纹基于去 BOM 后的规范化文本。
- 复现：导入 `{"name":"测试","entries":{...}}` → preview warnings 出现“附件顶层字段…”；同一文件复制一份在开头加 `\uFEFF` 再导入 → 列表出现两条。
- 代码定位：`ai/worldbook/WorldbookParser.kt` L44-45。
- 修改方案：`val clean = text.removePrefix("\uFEFF")` 后统一解析与 sha256；顶层未知字段警告排除 `setOf("entries","name","title")`。
- 验证步骤：`WorldbookParserTest` 增加两条用例（带 name 不警告；带/不带 BOM 的同一内容 id 相同）。

---

## 建议实施顺序

1. **W1 + W6**（合并两套 UI、抽共享组件、文案入资源）——一次改动消灭分叉与 i18n 问题；之后 W5 的推荐修复只需改一处。
2. **W2 + W3 + W4**（生效引擎与提示词注入预警、空白绑定、动态条件警告）——都在 `WorldbookEffectiveEngine` / parser / repository，改动小、单测好写。
3. **W5**（推荐逻辑：启用过滤 + 常驻属性 + 关键词词边界）。
4. **W7 + W8**（移除文档、BOM/name 细节）。

## 附：验证命令（与本仓库约定一致）

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2';$env:ANDROID_HOME='D:\Android\Sdk';$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME;$env:GRADLE_USER_HOME='C:\gradle-home';
& pwsh.exe -NoProfile -File .\scripts\test.ps1 -ClassPattern 'com.mozhi.reader.ai.worldbook.WorldbookEffectiveEngineTest','com.mozhi.reader.ai.worldbook.WorldbookParserTest','com.mozhi.reader.core.worldbook.WorldbookRepositoryTest','com.mozhi.reader.feature.worldbook.WorldbookScreenTest','com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterWarningsTest' --offline --no-configuration-cache --max-workers=2 --console=plain
```
（Gradle 需串行，共用 `Local\MoReadNaiValidation` 互斥锁；世界书相关现有 4 个测试类基线已确认通过。）
