# 需求交接：ST LLM 预设导入支持（评估用）

- 日期：2026-12-16
- 来源：用户在真机测试前提供的 LLM 预设；用户原话：「这是一个 LLM 预设，其他的像 LLM 模型，novelai 模型我都配置好了，书也导入了」。
- 本文件只做事实记录与待评估项，不改任何代码；预设正文不复制进仓库。

## 1. 来源文件

- 用户本机路径：`C:\Users\ze233\Downloads\st_chatu8_test_context_NAI V4.5 大乘适配版（动态张数·轻量锚点·彩蛋完整移植）.json`
- 大小：98,938 字节；UTF-8 无 BOM；SHA-256 `3cd4935dfc0ae89d71f48fb0ceca50ab213de6571cbcbfbf5d44ca86f845b9ef`
- 预设名（顶层唯一键）：`NAI V4.5 大乘适配版（动态张数·轻量锚点）`
- 性质：SillyTavern「聊天补全预设」（chat completion preset）。配合世界书 `FilmMaster_Clean_ZhiHuiJi_Anima-V37_Final.json` 给「智绘姬」用：模型读本轮正文与角色/服装档案，按动态张数表选景，输出每图独立的英文 NAI V4.5 提示词（XML 结构）。

## 2. 格式事实

- 顶层结构：`{ "<预设名>": { "entries": [ ...46 条... ] } }`（entries 是数组，不是酒馆世界书的数字键对象）。
- 条目字段（并集，无其他字段）：`id`、`name`、`role`、`content`、`enabled`、`triggerMode`、`triggerWords`、`andTriggerWords`。
  - `role` 分布：user 39 / system 4 / assistant 3；顺序有意义（条目 0–45）。
  - `triggerMode` 全部为 `always`；`triggerWords` / `andTriggerWords` 全部为空。
  - `enabled`：42 条开、4 条关（`【开关】女性向视觉偏好`、`【开关·彩蛋A】内置80题简表（默认关）`、`【开关·彩蛋B】世界书抽选（默认关）`、`【开关】条目七A｜仅三人大图（默认关）`）。
- 体量：content 合计 30,298 字符（启用条目 25,121 字符）；单条最长 6,352 字符（`条目七｜V4.5 构图词库、可见范围和常规尺寸`）。
- system 4 条：`插入机制｜大乘动态选镜、固定张数、原句挂载`、`创作表达｜事实先于镜头，镜头先于装饰`、`【开关】套皮角色库｜唯一匹配才替换`、`最新原文｜实际输入`。
- assistant 3 条：`任务确认`、`输出格式确认`、`最后检查｜输出绘图数据`（few-shot 式的确认/输出示例）。
- 条目里混有章节分隔条（`----task----`、`--------文生图`、`-----context-----` 等），都是 role=user 的小文本。
- 酒馆运行时宏（宿主不提供，原样照搬跑不起来）：
  - `{@getvar::生图数量@}`、`{@getvar::彩蛋开关@}`、`{@setvar::彩蛋开关::A@}`、`{@setvar::彩蛋开关::B@}`、`{@setvar::彩蛋开关::关@}`、`{@setvar::生图数量::自动@}`（共 6 处）
  - `{{roll 1d4}}`（骰子）
  - 其余 `{{...}}` 多为正文/规则里的占位或 tag 示例（如 `{{正文}}`、`{{用户需求}}`、`{{角色启用列表}}`、`{{通用服装启用列表}}`、`{{通用角色启用列表}}`、`{{上下文}}`、`{{世界书触发}}`、`{{双花括号}}`、`{{cum}}`、`{{nipples}}` 等），不是全部都是变量。
- 语义要点（供评估参考）：
  - 《插入机制》规定动态张数：按本轮正文字数分档（1–1000 字约 3–5 张 … 超过 10000 字递增），自动模式只计本轮正文；彩蛋 A/B 为可选开关，单独计张。
  - 要求模型直接产出带 XML 结构的「每图提示词 + 角色/服装调用 + UC」，采用 V4.5 原生权重、SFW/R/X 分级等规则。
  - 这意味着它是一套「选景 + 出提示词」一体化的 chat 提示词，而不是单次 JSON 选段。

## 3. 当前测试包（HEAD `c5089f7` + 88 处未提交改动，APK 2026-12-16 11:02）的差距

1. 世界书导入 `ai/worldbook/WorldbookParser.kt`：只读顶层 `entries`（对象或数组，按世界书字段 `content/disable/comment/name/constant` 解析）。本文件是 `{预设名:{entries:[...]}}` 嵌套且字段是 `role/enabled/triggerMode`，会被拒绝（「entries 必须是数字键对象或数组」），不能当世界书导入。
2. 全局预设 `core/datastore/GlobalPromptPresetStore.kt` + `feature/settings/GlobalPresetSettingsScreen.kt`：单条 prompt，硬上限 `MAX_PROMPT_CHARS = 12_000`，只支持 4 个注入位置；面向聊天/标注，不是智绘规划提示词，也装不下 3 万字。
3. 智绘规划/选景/拆镜提示词为代码内置，无用户预设入口：
   - 选景：`core/illustrationv2/host/ChapterScenePicker.kt`（SYSTEM 要求只返回 JSON `{"paragraphs":[...]}` 的段落编号）
   - 拆镜/规划：`ai/illustrationv2/NovelAiSessionGateway.kt`（L99 附近）、`NovelAiSessionPlanner.kt`（L111 附近）
4. 智绘中心设置分区 `feature/illustrationv2/center/IllustrationCenterSettingsSection.kt`：只有 NovelAI API 参数 + 分析设置；世界书分区只有「导入世界书」。

## 4. 请开发 Agent 评估

1. 是否支持导入这类 SillyTavern 聊天补全预设（`{预设名:{entries:[...]}}`）。若支持，至少要回答：
   - 解析与校验：接受嵌套单键 + 顶层 `entries` 两种形状；未知字段保留/告警，不静默丢弃；结构错误给出明确错误。
   - 语义映射：按 entries 顺序还原 role 消息（system/user/assistant）还是合并成单条 system；是否尊重源 `enabled`（4 条默认关）；`triggerMode/triggerWords` 本文件全为 always/空，可先不支持条件触发但要告警。
   - 宏：`{@getvar::…}`/`{@setvar::…}`/`{{roll 1d4}}` 无宿主实现，明确处置（拒绝导入并说明 / 原样保留并标警告 / 要求用户替换），不得假装可运行。
   - 与现有智绘流程的衔接：app 现流程是「选景(JSON 段落号) → 可编辑分镜 → 审核冻结 → 生成」，预设是「一次输出 XML 多图提示词」，要在哪一阶段生效（选景/拆镜/提示词准备）、输出怎么解析、选段覆盖/审核指纹等不变量是否仍成立。
   - 体量与费用：30k 字符/条目的上下文与调用成本、长章节场景；不得静默截断。
   - UI：导入入口、预览、启用/挂载范围（全局/单书）、变更后的审核失效联动（对齐现有世界书指纹规则）。
2. 若评估认为不划算或不适合，请写明结论与替代建议。

## 5. 待用户确认的未决问题

- 目标形态：用这份酒馆预设替代 app 内置的选景/拆镜提示词，还是只作为提示词参考/叠加？
- 是否需要像酒馆那样在 app 里逐条开关预设条目；`{@getvar::…}` 类变量由谁提供（张数、彩蛋开关）。

## 6. 可复跑的复核方式（只读）

用 Python 读取用户本机文件：顶层键 → `entries` 列表；统计条目数、enabled、role、content 长度、`{@…@}` 与 `{{…}}` 出现位置。文件不在仓库内，换机器需向用户重新索取。
