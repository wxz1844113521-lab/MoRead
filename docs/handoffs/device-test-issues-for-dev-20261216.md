# 真机测试问题汇总 · 2026-12-16（→ 开发 Agent）

- 测试包：`com.mozhi.reader.novelai` 1.29.0 / vc126（performance 版）
- 代码状态：worktree `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7` + 88 处未提交改动（未提交状态，勿 reset/clean）
- APK：2026-12-16 11:02:30 构建，SHA-256 `F2F61BC1557316480EC3C34D06451638CA34044993816FEB5539BC5028623253`
- 设备：小米 25102RKBEC / Android 17（SDK 37）
- 详细逐条记录（含时间线、截图名）：`docs/handoffs/device-test-20261216-feedback.md`
- 用户 ST LLM 预设的材料：`docs/handoffs/st-llm-preset-import-request.md`

## 0. 给开发 Agent 的一句话

主流程走到「审核」就过不去了：三个文本模型各卡在不同环节（选景解析失败 / 分镜 center 格式 / 分镜提示词中文被英文守卫拦截）。
**用户判断：是规划提示词约束不够——他最开始给的那份 ST 聊天补全预设（`st_chatu8_test_context_NAI V4.5 大乘适配版…json`，见 `st-llm-preset-import-request.md`）本来就是用来解决这个问题的；或者 app 缺了「翻译」环节（中文规划结果 → 英文提示词）。请优先评估这两条路。**

## 1. 已配置好的前提（非问题，供复现）

- 书：《仙子破道曲》第 1 章，已读前 4328 个字符（65%）；世界书 `FilmMaster_Clean_ZhiHuiJi_Anima-V37_Final.json` 已导入并挂载。
- 世界书 11 条已全部映射阶段：画风（正向提示）、尾端11锁（正向提示）、组装公式（规划指导）、身高体型肤色罩杯 DNA（角色指导）、自洽3按钮/非人怪物/多人防串脸/纯百合（正向提示 + 作为常驻条目）、BMI（规划指导 + 常驻）、机位总控（规划指导）、MOSS（规划指导 + 常驻）。
- 生图方案「NovelAI 2」：`https://image.novelai.net`，`nai-diffusion-4-5-full`，默认尺寸 832×1216（约 1.01MP），步数 23，Key 已保存。
- 文本模型（生图提示词角色）依次换过：`gemini-3.6-flash-high-原生1M支持工具`（测试 2，odyfree.spinsnow.fun/bg/v1）→ `tinfoil/gemma4-31b` → `deepseek-v4.1-flash`。
- 用户授权可真实付费；NovelAI 分辨率不超过 1024×1024。**截至本汇总，尚未产生任何真正的 NovelAI 付费生图调用**（流程没走到生成）。
- 复现、改世界书开关可用 `dist/verification/tools/ui.py`、`wbmap.py`、`wboff.py`（见 §5）。

## 2. 阻塞问题（按流程顺序，3 个模型 3 种卡法）

### A3 选景：gemini 返回了合法 JSON，app 仍解析失败，且报错无法定位
- 位置：智绘 → 创作 → 本章智能配图（2 镜）→ 开始分析 →「模型未返回可识别的段落编号，请重试或手动选段。」
- 代码：`core/illustrationv2/host/ChapterScenePicker.kt` L36-42（`extractJsonPayload` + `hostJson.decodeFromString<SceneChoice>`），`extractJsonPayload` 在 `ai/illustrationv2/NovelAiSessionPlanner.kt` L26-41。
- 用户后台记录（11:33:53 / 11:34:37 两次请求）显示模型回复是合法 JSON：`{"paragraphs":[7, 60, 82]}` 和带代码围栏的 ```` ```json {"paragraphs": [7, 60]}``` ````，按现有 `extractJsonPayload` 应可解析，但 app 两次都报 decode 失败；换 `tinfoil/gemma4-31b` 后同一操作成功选出 2 镜。
- 可能原因（未证实）：真实响应比后台「回复摘要」多出前后缀/思考内容（含 `{`），`extractJsonPayload` 取「首个 `{` 到最后一个 `}`」拿到非法片段；或 stream/非 stream 文本拼装不同。
- 建议：① 解析失败时把原始响应（截断）打进日志/错误提示以便定位；② 宽容解析（多段 JSON、围栏、`reasoning_content` 兜底）；③ `SceneChoice` 允许 `paragraphs` 为缺省空数组。

### A4 分镜分析：gemma 返回 `"center":[0.5,0.5]`，与 `SlotCenter` 对象不匹配；原始英文异常直接刷到屏幕
- 位置：审核页 → 镜头 1「重新分析」（两镜一起分析中 → 约 20 秒回「未开始」）。顶部红条原文：
  `Unexpected JSON token at offset 563: Expected start of the object '{', but had '[' instead at path: $.shot.characterSlots[0].center`，并附 JSON 片段 `"center": [ 0.5, 0.5 ...`。重试一次 offset 576，同样错误。
- 代码：`NovelAiSessionPlanner.kt` L105-122 的 system 提示词 L113 只写了 `center (x,y)`（歧义）；`SlotCenter` 是 `@Serializable data class SlotCenter(val x: Float = 0.5f, val y: Float = 0.5f)`（`ai/media/ImagePromptQuality.kt` L7），解码在 L134 `sessionJson.decodeFromString<SessionPlanResponse>`。
- 建议：① 提示词写出 `"center":{"x":0.5,"y":0.5}` 完整示例；② 宽容：`[x,y]` 数组 → 对象、缺省 0.5；③ 解析异常中文化，不把英文异常/输入片段甩给用户；④ 审核页「重新分析」对「未开始」镜头文案应为「分析生成提示词」。

### A5 分镜分析：DeepSeek 结构通过但文本含中文，被英文守卫拦截；提示里的“手动编辑”没有入口
- 模型：`deepseek-v4.1-flash`。A4 的 center 错消失（结构校验通过）。
- 现象：约 20 秒后提示「当前生图模型要求英文提示词；文本中仍有中文，已停止请求且未自动删除。请重新整理为英文提示词，或手动编辑后再生成。」镜头仍是「未开始」，点「查看详情」无反应，没有可编辑的提示词 → 提示说的「手动编辑」走不通（死路）。
- 代码：守卫文案在 `ai/client/ImageClientSupport.kt` L131、`core/library/ImageConsistencyRepository.kt` L425。
- 已排除世界书：把 4 条规划指导规则（组装公式 / 机位总控 / BMI / MOSS）关闭 → 更新会话快照（有二次确认）→ 重跑仍报中文；随后已恢复 4 条启用。
- 建议：① 规划提示词把「所有字段必须是英文 Danbooru tags，禁止任何中文字符」写死并给完整 JSON 示例；② 校验失败时保留解析结果，让镜头可进「手动编辑提示词」；③ 提示文案与实际可用入口一致。

### 用户判断（请重点评估）
- **规划提示词本身约束不够**：三次失败全在「文本模型 → 结构化/英文提示词」这一步。用户认为最初给的那份 ST 聊天补全预设就是来解决这个的：酒馆里靠它（配合同一份世界书）让模型稳定输出「每图英文 tag + 结构」。
  - 预设事实见 `docs/handoffs/st-llm-preset-import-request.md`：`{预设名:{entries:[46 条]}}`，42 启用 / 4 关闭，user 39 / system 4 / assistant 3，合计 30,298 字符，含 `{@getvar/setvar::…@}`、`{{roll 1d4}}` 等酒馆宏；核心条目：`绘图任务｜NAI V4.5`、`插入机制｜大乘动态选镜…`、`条目十｜智绘姬输出结构与逐图核验`、`条目十一｜镜头连续与道具承接`、`最后检查｜输出绘图数据` 等。
  - 现状 app 的规划提示词在 `NovelAiSessionPlanner.kt` L105-116（很短，只写了一句 `Use English Danbooru tags`）与 `ChapterScenePicker.kt` L72-76；没有可导入的预设机制。
- **或者缺少翻译环节**：中文规划结果到英文提示词之间没有（或没有配置）翻译/重整步骤；用户建议要么补约束、要么补翻译。

## 3. 非阻塞缺陷 / 体验（详见 feedback 文档）

- **A2 角色「立即检查并分析」点了完全没反应**（`ReaderCharacterLibraryViewModel.kt` L105-124：异常被吞、无可分析章节时 `analysisNote=null`、默认自动分析关闭）。建议给结果原因。
- **B9 条件触发世界书条目要两件事才能解锁分析**：6 条「绿灯按需」需先开卡片底部「作为常驻条目」开关 + 映射阶段，否则「开始分析」是灰的；按钮禁用无“去处理”入口，开关位置隐蔽。
- **B1 世界书 11 条全靠逐条手工映射**（弹层 5 项：规划指导/正向提示/负向提示/角色指导/未支持）；建议推荐阶段/批量。
- **B6 创作页被 11 条未映射规则警告刷屏**（一个 TextView 上千字），把「尚未配置可用方案」都淹没；建议折叠计数 + 跳转。
- **B7 切「智能辅助」后第 2、3 章立刻排入队列并一直「排队中」**（当时生图方案还没可用；无可用方案/模型时建议直接提示，别静默排队）。
- **B8 「打开任务详情」实际跳到智绘中心创作页**，文案与落点不一致。
- **B2 世界书卡片文件名重复两行**，标题折行后第二行只剩 `son`。
- **B3 折叠规则正文末尾多一条长横线**（`═══`/`———` 被渲染成 hr）。
- **B4 未挂载时没有「未挂载」徽标**（挂载后「已挂载」徽标正常）。
- **A1 记录（已解决）**：智绘设置区默认方案是「OpenAI Images 方案 1」，用户按 NovelAI 填完 URL/模型/尺寸后创作页只提示「尚未配置可用方案，分析与生成不可用」，没有说“当前方案不是 NovelAI 原生方案，请新建 NovelAI 方案”。建议把阻断原因说清（`NovelAiIllustrationRuntime.kt` L91-94 只收 `provider == NOVELAI && isNovelAiDialectModel(model)`）。

## 4. 已通过的项

- 世界书：挂载/取消挂载、已挂载徽标、映射阶段立即生效、生效预览正常无闪退（ICU 正则崩溃未复现）、未映射/条件触发警告明确。
- 阅读页底部「生图」→「正文配图」面板：选择正文段落 / 整章配图 / 打开智绘中心 / 插图显示在正文开关 / 自动化设置（工作模式 手动创作·智能辅助·沉浸阅读；密度 AI自适应·极简·标准·丰富·绘本·自定义，自定义显示「每章目标插图数 4 张 ±」；每日图片上限 5 张/天 ±；提前准备章节 1 章 ±；仅 Wi‑Fi、低电量开关）。
- 整章配图弹窗：正确显示「本章尚未读完。只分析已读的前 4328 个字符，避免剧透」、2/5/10 镜、费用提示、可取消。
- 配置变化后：审核页出现「配置已变化：更新会话快照」，点开有二次确认（“保留版本历史并清除原审核；需要重新分析、审核后才能生成。”），确认后回到未开始。
- 换 gemma 后选景成功 → 分镜编辑（上移 / 合并到上一镜 / 删除 / 确认分镜并生成提示词）→ 进入审核。
- 首次安装冷启动正常，中英文卡片文案显示正常。

## 5. 证据与工具索引

- 截图（`dist/verification/device-20261216-*.png`）：`launch`、`wb-stage-dialog`、`wb-cond-rule`/`wb-cond-rule-on`、`wb-rule1`、`quick-panel-top`、`quick-panel-density`、`settings`、`reader-page`、`reader-ch1`、`role-after-check`、`chapter-dialog-after-start`、`chapter-analysis-error`、`chapter-parse-error`、`storyboard-2shots`、`review-after-confirm`、`review-after-analyze`、`review-retry`、`review-deepseek`、`review-deepseek-norules`。
- adb 工具：`dist/verification/tools/ui.py`（dump/taptext/tap/shot/swipe）、`wbmap.py <阶段>`（把首个未映射规则映射到指定阶段）、`wboff.py "<标题片段>"`（切换该规则的启用/常驻开关）。
- 设备序列号 `6e2aaa98`，屏幕 1200×2608。

## 6. 建议处理顺序

1. A4 + A5（分镜分析）：提示词给完整 JSON 示例与英文约束；宽容解析；失败保留结果可手动编辑；异常中文化。（解锁审核→生成→采用→导出）
2. A3（选景解析）：加原始响应日志，验证宽容解析。
3. 据用户判断：评估接入 ST LLM 预设（`st-llm-preset-import-request.md`）或补「中文→英文 tag」翻译/重整步骤。
4. B9 / B1 / B6（世界书上手成本）、A2（无反馈）、B7。
5. 其余体验项。
