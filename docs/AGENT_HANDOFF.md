# MoRead AI 交接文档

## 当前状态（2026-12-15 · 整章配图快捷流验证中）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `f5ba94c`；原版工作树未改。正文无选段整章配图、已读范围选景（最多 2/5/10 镜）、可编辑分镜/提示词准备、按真实缺失数确认的一键补画已实现。
- APK：`dist/verification/nai-chapter-flow-20261215/MoRead-NAI-Chapter-Flow-1.29.0.apk`，SHA-256 `DEA31A27C1C1BA61E500BFB9D369FD721ECE73FC616ABD9CEAE1B1C638F8420E`。未安装、发布或调用真实收费服务。
- `ChapterIllustrationViewModelTest` 夹具改用 Mock 世界书仓库移除无关磁盘 IO；整类通过。扩展单进程回归 **33 套 132 项通过、0 失败/错误/跳过**，包含真实 NovelAI 客户端经本地合成 HTTP 响应、Room 会话和正式图库采用的链路测试。4 fork 并发时曾偶发 10 秒等待超时，单进程下通过，仍需在后续全量运行留意。
- 测试修复已提交 `478202e`（前一功能检查点 `7c932f8`）；本轮未改生产代码，APK 哈希不变。下一步是用户真机验证整章已读边界、费用确认和补画恢复；长章节仍为单次模型请求，有上下文限制；仅 NovelAI，不适配 ComfyUI。
- 本地检查点提交后未推送；不得清理或重置。历史全量回归另有 5 项旧失败、19 项跳过。

## 当前状态（2026-12-15 · 智绘三路整合与实验 APK 已交付）

- 本工作树为 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `f5ba94cf1930be57cd8f69f937891039b8b7061c`。A/B/C 已交付文件按各自明确路径复制到总控；所有整合保持未提交。原版主目录和三路来源工作树未改。
- 世界书导入/挂载/阶段与变量预览、真实角色/外貌/本场服装、原文离散选段、NovelAI 原生方案与生成会话已接到纸墨宿主页。新增独立纯角色/服装档案页，不引入旧生图面板。正式采用沿用已有图库与正文引用；全应用真实生图经过同一串行门。
- 分镜先显式付费文本分析，再审核冻结的发送字段，再串行生成候选和显式采用；多镜头和重画历史分开保存。配置变化使审核失效。未知生成结果不能自动重发；采用中断使用正式图库与正文引用核对，匹配为空保留记录。
- 目标模式已激活，本对话夜间接手自动化已删除以避免重复。后续只按 [冻结契约](plans/nai-parallel/CONTRACT.md) 完成真实验证与独立实验包，不适配 ComfyUI，不调用收费服务，不安装设备，不提交/推送/发布。
- 验证发现并修复：已审核/暂停镜头恢复条件、待采用点击忙碌竞态、待采用错误入口、角色编辑历史保护、窄屏滚动定位、角色档案直接入口和参数/配置失效展示。最终新功能定向回归 **30 套 121 项全部通过，0 失败/错误/跳过**；实际两份私人世界书附件兼容测试已执行，未复制附件内容进仓库。
- 新增真实链路集成测试通过：真实 `AiClientFactory → NovelAiImageClient → AiMediaGenerationService → Room IllustrationRepository → Gateway/SessionService`，本地 HTTP 拦截返回合成 ZIP，核对冻结字段/参数/人物坐标实际发出、候选不进正文、显式采用后替换、两次重画请求与历史切回无第三次请求、两个正式版本及配方文件仍在。文本规划使用本地测试替身，未调用真实服务。
- 最终完整回归 **613 套 3377 项：3352 通过、6 失败、19 跳过、0 错误**；`:app:assemblePerformance` 成功，整条命令因测试失败退出 1。五项旧断言与既有默认负向/规划/高级规则/设置提示行为不一致，相关旧生产和测试文件未改；另一个旧 `WorkbenchGenerationIntegrationTest` 出现 `SQLiteCantOpenDatabaseException` code 14，定向仍复现，原因未确认。不能称完整回归已通过。完整失败名称和原始证据见 [验收记录](releases/nai-experiment-20261215.md)。
- APK：`dist/verification/nai-experiment/20261215/MoRead-NovelAI-Preview-1.29.0-20261215.apk`，30,806,967 字节；SHA-256 `22D2FD994213A5A9BCCAC8AA4A6DD1B7B1B116E2A7EEB9CDF2BDC53BF319A8AA`。实际包名 `com.mozhi.reader.novelai`，1.29.0/vc126，中英文名称“墨知·智绘实验版”/“MoRead NAI Preview”；两个 Provider 均以实验包名开头，v2 Android Debug 签名验证通过。最后追加的链路测试和文档没有改生产代码，APK 无需重建。
- 实际 Compose/Robolectric 界面截图、全量与定向 JUnit、日志/退出码、包名/Provider/签名/哈希证据保存在 `dist/verification/nai-experiment/20261215/`；截图使用合成数据，不是真实手机或供应商成图。治理检查仅报既有 `ImageStudioVisualTest.kt` 564 行超过基线 524，本任务未改此文件；差异空白检查通过。
- 未做实体安装/长期后台/真实付费文本与生图；独立包首次是空书库和独立凭据，不能把静态包隔离检查当作实体共存验收。世界书需要手动阶段映射，不执行 Tavern JS。自动整章拆镜、跨章 DNA、EPUB、封面和参考图/Vibe 属于冻结后置范围。
- 本轮达到本地实验包可交付状态，全部实现与文档仍未提交，未推送、发布或安装。下一步请按验收记录完成短书两镜头试用，优先依据真实反馈修复安装/交互阻塞、旧工作台 SQLite 问题和恢复体验；没有新证据时不继续堆功能。后文为旧主分支历史，不能替代本次验证结果。
- 续轮恢复验收：真实 NovelAI 链路用例改为磁盘 Room 数据库，关闭并重开数据库、重建会话仓库后，正式图片、两个历史版本、配方和阅读授权位置仍在；恢复没有新增请求。另模拟持久化的 REQUESTING 状态，重建服务后变为 UNKNOWN/INTERRUPTED，禁止直接生成和重画，保留原已采用正文图，总计仍只有两次本地模拟请求。最新集中新功能回归仍为 30 套 121 项全过，证据在 `recovery-feature-validation.log`、`recovery-feature-junit/`、`recovery-feature-summary.txt`。这证明新路径的磁盘重开流程，但不证明旧工作台 SQLite 失败已经解决，也不等于真实 Android 杀进程验收；本轮仅测试/文档变化，APK 哈希不变。

---

> 用途：把本仓库当前状态完整移交给下一个 AI agent 继续开发。
> 最新核验时间：2026-12-14（生图与正文插图痛点修复及提示词链路升级完成；587套3257项全量测试、Performance构建和治理检查通过；未安装设备、未调用真实收费/NSFW模型）。
> 交接对象：具备 Android / Kotlin / Jetpack Compose 能力的编码 agent。
> 仓库根目录：`D:\1_ze zhuan yong\日用软件开发\MoRead`（路径含中文，构建/跑单测须挂载 `subst M: "D:\1_ze zhuan yong\日用软件开发\MoRead"` 或走 `scripts/gradle.ps1`）

> 治理更新（2026-12-07）：当前状态以紧接下方的最新快照及后续[治理整改记录](GOVERNANCE_REPORT-2026-12-07.md)为准；历史快照及旧交接正文中的版本、设备状态、失败清单与待办只适用于当时。旧 1.24.1 迭代计划已[归档](archive/NEXT_ITERATION_PLAN-1.24.1.md)。当前测试入口、分层与 CI 覆盖说明统一维护在[代码地图](CODE_MAP.md#8-构建与回归验证)。

---

## 最新交接快照（2026-12-14 · 1.29.0-vc126 生图与正文插图痛点修复）

- 仓库 `develop`，本轮验证时 HEAD `b41ca40`；功能主线包含 `244b164`，后续有治理拆分 `96bc91e`、场景恢复/文案修复 `c3b794e` 与交接提交 `b41ca40`。未创建分支、未推送；工作树保留提示词失败状态、正文轻量面板、插图替换/资产清理、界面回归、治理拆分和文档同步的未提交更新。
- 已完成提示词链路首要修复：新增独立 `ModelRole.IMAGE_PROMPT` 并按 `IMAGE_PROMPT → CHEAP → CHAT` 回退；任务详情展示原文、规划、正向、负向和人物提示词的长度/上限；规划失败进入恢复卡片且不进入付费生图，批量任务标记 `failed`；主/负/人物提示词按后端分别校验，不再静默裁剪。
- 既有体验改动继续保留：抠图保脸（v3 缓存及肤色保护）、中文草稿/英文发送、方案与预设独立入口、生成面板分区、调整页恢复、AI 改写防误触、正文插图重新编辑/替换/仅解除当前引用/删除资产、生成期间收起并继续阅读、阅读页恢复同一任务。进程被系统结束只提示中断，不自动重发请求。雨夜背景、舞台名牌/小像和演出设置按用户要求保持原样。
- 最终全量 `:app:testDebugUnitTest :app:assemblePerformance -PmoreadTestForks=4 --max-workers=4 --continue --console=plain` 成功（4m49s）：587套3257项，3239通过、18跳过、0失败/错误；治理检查1580个源码文件，`git -c core.safecrlf=false diff --check` 通过。单 JVM 长套件曾触发 Robolectric 原生位图回收崩溃，最终门禁使用 4 fork；后续不要以单 JVM 长套件作为唯一证据。
- 截图收尾发现规划失败时生图按钮仍可点，已改为界面直接禁用；再次全量回归和Performance构建通过，随后新增原生截图的定向回归1项通过。当前恢复截图中的按钮为禁用状态。
- 当前 Performance APK：`dist/verification/1.29.0/image-pipeline-final-20261214/image-pipeline-performance-20261214.apk`，30,559,923字节，SHA-256 `8A3B2165B66386203E5D7E4A10513F2351A0039A58845FF2779D88DC5F111688`；包名 `com.mozhi.reader`，1.29.0/vc126，APK Signature Scheme v2 使用 Android Debug 证书。已上传 `performance-latest`；重新下载远端资产后核对大小与 SHA-256 均与本地一致：[Release](https://github.com/wxz1844113521-lab/MoRead/releases/tag/performance-latest) · [APK下载](https://github.com/wxz1844113521-lab/MoRead/releases/download/performance-latest/MoRead-performance.apk)。
- [验收报告](releases/v1.29.0-image-generation-painpoints.md)；最终日志、587份JUnit、摘要、APK、签名信息和实际 Compose 截图位于 `dist/verification/1.29.0/image-pipeline-final-20261214/`。[改进计划](plans/v1.30-image-pipeline-upgrade.md)已同步完成项与后续边界。
- 未做实体手机安装/触控验收，未调用真实收费或无审查生图模型，未验证长期系统后台与进程死亡恢复；不能据此宣称真实成图比例、人物协调性或供应商长期可用性已通过。
- **后续默认构建并上传 `performance` 变体 APK**（Gradle `:app:assemblePerformance`，Release tag `performance-latest`），除非用户当轮另行指定。

## 历史交接快照（2026-12-13 · 1.29.0-vc126 演出角色资料入口）

- 仓库 `develop`，Room 43→44；本轮功能代码已提交为 `3486ee1`，尚未推送，未创建分支。
- 演出角色名牌轻点推进、长按进入舞台底部角色弹层；资料/外貌/声音复用人物档案、按章外貌和有声书音色，并通过稳定 identity 绑定。未知/歧义称呼不猜。雨夜背景、说话人名称/小像和演出设置按用户要求保留原样。
- 全量验证成功：580套3228项，3210通过、18跳过、0失败/错误；Debug/Release构建成功。治理1567文件、diff检查通过。无设备安装/触控测试，无真实服务调用。
- 最新默认交付APK为 `performance` 变体：`dist/verification/1.29.0/stage-character-performance-20261213.apk`，30,515,571字节，SHA-256 `A22B4F4EB861025EE2C2CC270BC6EE76F10D163659F874ACBD8D720C6C7BC558`，包名`com.mozhi.reader`，1.29.0/vc126，APK v2 Debug证书签名通过。GitHub Performance测试版：<https://github.com/wxz1844113521-lab/MoRead/releases/tag/performance-latest>；下载：<https://github.com/wxz1844113521-lab/MoRead/releases/download/performance-latest/MoRead-performance.apk>。远端资产大小及SHA-256与本地一致。此前Debug包仍保留在 `debug-latest`。
- [本轮验收报告](releases/v1.29.0-stage-mode-polish.md)包含实际Compose截图和验证边界。
- **后续默认构建并上传 `performance` 变体 APK**（Gradle 任务 `:app:assemblePerformance`；发布脚本默认 tag `performance-latest`、资产名 `MoRead-performance.apk`），除非用户当轮另行指定。

## 历史交接快照（2026-12-10 · 1.29.0-vc126 工作台流程连续性）

- 章节整理结果可在章节详情直接审核采用；角色资料默认保留，描述/外观独立确认，锁定外观不覆盖，接受的新外观按章节存版本。章节图片按正文位置/CG槽位替换引用并保留历史，跨章共用关系不受影响。
- 整理任务在活动队列自动入队，暂停队列不被隐式恢复；章节、任务和角色页均标注当前范围。每章预览按钮无障碍名称包含章节名。
- 生图方案与书库数据结构不变；无真实生图请求。60项工作台/路由回归、HardcodedTextRatchet2项、LocalizationParity2项通过；治理1473源码文件及diff空白检查通过。Debug APK v2签名有效。当前无设备连接。
- **当前最新包**：`dist/verification/1.29.0/workbench-flow-final-debug-20261210.apk`，64,265,079字节，SHA-256 `C850576EAD9E3A04C6AEDEFD02BC60BF087E770FEA6F68AFD7F7139EAC47F3EA`。
- [工作台流程连续性验收](releases/v1.29.0-workbench-flow-continuity.md)。上一模型拉取APK已作为历史验证阶段保留，不是当前交付包。

## 历史交接快照（2026-12-10 · 1.29.0-vc126 生图模型目录拉取修订）

- 生图设置的方案列表与主页书架动画已按前序需求完成；本轮在模型输入框旁新增“拉取模型”，使用当前方案 Base URL/API Key 请求目录，不发送生成请求。OpenAI兼容/Grok复用标准目录解析，Gemini使用原生目录请求，SD WebUI列出checkpoint；NovelAI/ComfyUI显示目录限制并保留手填。
- 模型弹窗支持搜索、选择和重试；选择复用现有草稿保存。首次拉取与重试均先保存草稿。等待写入前绑定请求意图，排空后校验方案/服务商；关闭、切换或改 Key 会使旧意图失效。底层取消会调用`Call.cancel()`并关闭响应；目录错误支持中英文。
- 10套33项新增功能定向回归通过，0失败、0错误、0跳过；完整543套3057项通过，0失败/错误、18个可选材料跳过。治理、差异空白检查及独立只读审查PASS。`:app:assembleRelease :app:assembleDebug`均成功，Debug APK v2签名有效。当前未连接设备；没有调用真实生图服务。
- **当前最新包**：`dist/verification/1.29.0/image-model-fetch-final-debug-20261210.apk`，68,637,026字节，SHA-256 `A638899D5C4A88C0B03970FAA9031CAEC05E3E722252FA21C7521C1CEA53F34A`，版本1.29.0/vc126/Room43。
- [模型拉取验收说明](releases/v1.29.0-image-model-fetch.md)。工作区保留此前Task A、多渠道分流、VN演出、右滑上一页、书架临时分组栏、生图方案列表及其他未提交功能；没有提交、推送、清理或重置。

---

## 历史交接快照（2026-12-10 · 1.29.0-vc126 标题槽位胶囊与临时分组栏）

- 生图方案列表与主页书架动画已按[验收说明](releases/v1.29.0-image-list-and-shelf-transitions.md)完成：方案列表为紧凑弹窗；分组栏占原标题槽位并做胶囊伸缩，书架按方向过渡，首尾/搜索/多选规则保留。
- 当时最终7套26项定向回归通过，治理检查、差异空白检查及APK v2签名校验成功。对应书架包已被上方模型拉取包替代；当时未连接设备。

---

## 历史交接快照（2026-12-10 · 1.29.0-vc126 生图方案列表与免勾选提交）

- 已按用户确认改为紧凑纵向方案列表：名称、服务商/模型、当前状态，点击行切换，右侧“⋮”重命名/删除；菜单不激活方案，未保存编辑处理保留。
- 工作台移除风险复选框，点击“开始生成”授权当次手动批次；后台费用策略、内容限制、多渠道路由和其他入口独立确认保留。此前Task A、VN及右滑上一页等修改继续保留，没有提交、推送、清理或重置。
- 5套38项定向测试全部通过，独立只读审查PASS，Debug构建27秒成功，APK v2 Android Debug签名有效。当前版本仍为1.29.0/vc126/Room43。
- **当时交付包（已替代）**：`dist/verification/1.29.0/image-list-no-risk-checkbox-debug-20261210.apk`，67,134,362字节，SHA-256 `8B7A89D6095C76171041160C615F231E39464DBB48A3F8D34162302BDEFEACCB`。本轮未安装设备、未调用真实生成服务。旧模拟器验收不能转用于本包。
- [本轮验收与证据](releases/v1.29.0-image-list-verification.md) · [当前发布说明](releases/v1.29.0.md)。本轮日志、JUnit、计数、签名和UI测试夹具见`dist/verification/1.29.0/image-list-*20261210*`；夹具不是真实设备或生图证据。历史供应商状态仍为两个HTTP200、签到公益站HTTP403，三个强制SFW。
- 本轮已完成，按用户后续反馈继续；不要重做历史快照待办。

---

## 历史交接快照（2026-12-08 · 1.29.0-vc126 VN 演出、去背景与章节整理）

- 当前版本仍为1.29.0/vc126/Room43，保留此前 Task A 阅读功能、单章管理、多渠道分流与工作区其他未提交修改。本轮没有提交、推送、清理或重置用户文件。
- 只参照 Cica 的小说 VN：本地2.9.1提交`f0ccb2dbf47627c79a0a24895911279f7339fef3`的演出、样式、去背景及测试。远端fetch失败，不声称已同步远端最新版本；未引入酒馆聊天、战斗或掷骰，已有AGPL声明保留。
- 去白幕按独立边缘区域识别，保护白发、浅色衣物、细小附件与白袜，半透明边缘减少白边；原图保留，不确定时回退。缓存算法v2使旧PNG/skip重新计算；立绘按alpha范围与头部留白构图，修正采样默认0的解码异常路径。
- VN满幅舞台与叠加工具栏、半透明对话层、稳定双人/宽屏三人站位、说话人突出及轻微呼吸；全屏工具栏3.2秒隐藏，48dp入口/上滑/返回键呼出，退出恢复系统栏。支持隐藏对话框赏图，首次点击恢复同一句；弹层与后台暂停自动播放。预览支持七项展示偏好，不写进度、不发送生成请求。窄屏底栏五操作，详情移至上方。
- 两个章节整理按钮现在明确排队和反馈；复用/升级待处理及运行中任务，不重复分析、不覆盖升级意图。已采用章节可起草缺失画面，采用和草案遵守当前已读范围。草案不会直接收费生图，结果继续显式采用。
- 最终22套137项受影响回归全过，0失败/0错误/0跳过；含多渠道并发与路由边界14项。修前8项有5项真实失败，已转绿。核心和UI独立只读审查PASS；最终测试54s、Debug构建33s。历史路由阶段199项与本轮重叠，不能简单相加。
- **当时交付包（已替代）**：用户更正后演出模式为右滑返回上一页。`dist/verification/1.29.0/vn-swipe-right-previous-debug-20261208.apk`，68,602,257字节，SHA-256 `E11FBF719505758CFF248A2D2ECFAFB3DA851A9787C5ECC79EEDBEB11F1EC237`，Android Debug APK v2签名有效；对应8项手势和4项资源/i18n检查通过，Debug构建成功。此方向补丁尚未安装到设备。此前`vn-polish-final-debug-20261208.apk` 68,602,245字节、SHA-256 `5CB52229B1E4A1F29F53E2BEE128CBBE1B147CA341496D1DF8BC31CC75233E4F`的模拟器交互和设备证据只适用于补丁前VN基础包。
- API35 x86_64模拟器覆盖安装、冷启动、全屏/自动隐藏/返回键呼出、赏图恢复同句、设置及退出通过；设备APK大小/哈希一致，当前进程无崩溃。2本书/10章及正文进度保留，VN预览不写进度，完整性和外键检查通过。飞行模式恢复原值0。仅模拟器连接，没有实体手机验收。
- 设备预览来自未整理章节，没有正式场景/立绘资产；有图多人演出截图是明确标注的合成Canvas夹具，不作为真实生图或抠图质量证明。当前真实服务可用性沿用生图阶段记录：虾蹬与AI生图HTTP200、签到公益站HTTP403；三个均强制SFW，本轮VN没有追加真实生成。
- [当前发布说明](releases/v1.29.0.md) · [VN修复及方向补丁验收](releases/v1.29.0-vn-polish-verification.md) · [截图来源](../dist/screenshots/1.29.0-vn/README.md) · [此前路由验证](releases/v1.29.0-image-routing-verification.md)。137项VN主回归证据以`vn-final-*20261208.*`和`vn-final-junit/`为准；方向补丁为独立12项测试和`vn-swipe-right-previous-*20261208.*`签名/校验和证据；历史`vn-timing-*`为中间诊断，不能作为最终结果。
- 本轮开发、打包和本地验收已完成；后续按用户实际反馈继续，不重做本页历史待办。实体手机触控与视觉、供应商人物成图、长期后台不在已证实范围。

---

## 历史交接快照（2026-12-08 · 1.29.0-vc126 单章管理与多渠道生图验证）

- 当前1.29.0/vc126/Room43：可点进单章管理、确认整理/重新整理、查看并编辑已采用结果；图片短名称与提示词独立，支持改名；全屏深色看图；启动维护空闲执行、旧书按需准备和异步繁简转换已实现。
- task-a阅读功能和1.29.0现有改动保留在当前工作区；本轮没有清理或覆盖其他未提交改动。
- 工作室复用旧配方时刷新当前并发开关；自动请求允许跨模型，按背景、立绘等用途池独立轮转。手动费用确认与后台自动执行分离；已排程自动请求在发网前仍检查分流撤销。NSFW 另走白名单，用户提供的三个已知服务强制仅SFW，白名单不能覆盖该限制，等价host写法也有回归。
- 队列在首次发网前保存原渠道和配置指纹；重试固定原渠道，配置变化或旧未命名绑定无法恢复时明确失败。关闭分流后可通过未改变的原配置重试。虾蹬尺寸协议在最终字段合并后转换，完整生成URL和空model正常处理。
- 最终16套路由及受影响入口测试共199项通过，0失败、0错误、0跳过；`:app:assembleDebug`成功（同轮1m3s）。修前边界回归30项有6项断言失败，修后闭合；独立只读审查PASS。三路应用内并发经真实工作台→快照→HTTP→PNG集成路径验证，外网由本地拦截器隔离。详细结果见[多渠道生图修复与验证](releases/v1.29.0-image-routing-verification.md)。
- 生图阶段修复包 `dist/verification/1.29.0/image-routing-final-debug-20261208.apk`，67,118,599字节，SHA-256 `30ABF11072B9548D87DC4514B5FC87050A0D6EDF9D578A90AF74CAE499BB4E6C`，Android Debug APK v2签名通过。API35 x86_64模拟器覆盖安装及冷启动成功，设备拉回APK核对哈希一致，当时进程未见崩溃。此包已由上方VN最终包替代；该阶段证据以`routing-final-*20261208.*`为准。
- 三个真实服务已用安全风景测试并记录无密钥配置目录：最新同批请求虾蹬HTTP200、JPEG1344×768（11.8s）；AI生图HTTP200、PNG1024×1024（14.9s），该站未遵循请求的横图尺寸；签到公益站初轮曾成功、最新轮及权限复查均HTTP403，当前不能认定可用。没有发送NSFW内容；返回图仅内存解码核验，不保留图片文件。当前ADB只识别模拟器，实体手机安装与交互验收仍待连接真机后完成。
- [发布](releases/v1.29.0.md) · [多渠道生图修复与验证](releases/v1.29.0-image-routing-verification.md) · [迁移](releases/v1.29.0-migration.md) · [已有截图](../dist/screenshots/1.29.0/README.md)。

---

## 历史交接快照（2026-12-07 17:07 · 1.28.0-vc125 独立页面与角色立绘库）

### 已实现并核验

- 当前应用`1.28.0 / versionCode125 / Room42`。本轮不改表结构，覆盖1.27.0使用原库。治理收尾已恢复 Git：本地分支为`codex/recovery-1.28.0`，以核实过的公开`origin/main` 1.6.0提交`c95ee3d`为基线，1.28.0全部现有文件及差异保留为未提交修改。缺失的1.6→1.28中间提交尚未找回，不能把基线误称为1.28发布历史。`../_research/MoRead`保留为独立旧浅克隆；当前没有推送、合并或清理该副本。
- 工作台首页为项目概览，章节、角色、画面、任务进入独立导航页，隐藏底部主导航。根页面共享ViewModel，返回保留书和章节范围。
- 角色卡改为当前立绘、确认状态、库数量和音色，隐藏外貌提示词；每角色独立立绘库汇总当前/候选/历史基础立绘/换装，支持双列完整图、大图比较、切换当前、编辑再生成和安全删除。
- 角色库按稳定characterKey匹配，切换仅允许本角色正式图，事务更新当前引用和舞台索引并协调实际章节使用；旧图/配方保留，历史清理后仍在库中。
- 任务独立页用运行中、待确认、失败、完成四格筛选；等待/暂停状态独立提示，历史按需分页，未知结果逐项确认。
- 长角色表单使用受屏幕约束的Dialog、可滚动资料区和固定操作区；角色页接入试听播放器，未确认角色从库中生成仍进入确认流程。
- 定向5套46项全过；最终全量**513套2884项，2866通过、0失败/0错误、18可选本地材料跳过**，Debug构建成功。最终日志`dist/verification/1.28.0/gradle-final.log`。
- API35离线模拟器覆盖1.27.0升级，旧书与两套阅读进度保留，Room42完整性/外键校验通过。四页进入/返回、隐藏主导航、角色库实际换图和强停重启恢复通过；旧图继续保留，普通/VN进度不变。
- 模拟器专门加入一个合成验收角色及两张透明色块立绘，仅用于本地QA。ADB同时识别实体手机，本轮未安装或改动该手机；未调用真实收费整理、生图或TTS。

### 交付

- `dist/mozhi-1.28.0-vc125-debug.apk`，63,741,663字节；SHA-256 `2F879089638A1D442BF8EA291FC09590A3890238895F5EEB0A29007C8F71D787`。APK v2 Android Debug签名有效，模拟器安装哈希与产物一致。
- 发布：`docs/releases/v1.28.0.md`；验收：`docs/releases/v1.28.0-test-report.md`；结构：`docs/WORKBENCH_PAGES_AND_PORTRAIT_LIBRARY.md`。
- 截图：`dist/screenshots/1.28.0/README.md`，区分模拟器和Robolectric原生固定数据。色块是合成测试图，不能称为真实供应商成图。
- 完整HTML报告、计数、跳过原因、Gradle日志、包信息、签名、Room42与设备证据在`dist/verification/1.28.0/`。

### 下一步

本轮开发及本地验收已完成，下一轮从用户对独立页面和角色库的实际反馈继续；不要重做旧快照任务。真实手机视觉/触控/大库体验和真实供应商费用/成图/网络恢复/长期后台尚未实测，按用户后续授权范围验证。

---

## 历史交接快照（2026-12-07 14:34 · 1.27.0-vc124 工作台完善）

### 已完成且已核验

- 当前应用 `1.27.0 / versionCode124 / Room42`，交付包为 `dist/mozhi-1.27.0-vc124-debug.apk`。覆盖1.26.0/Room41保留数据迁移；源项目没有Git仓库，继续使用现有目录，勿初始化或清理用户资料。
- 六项修正已实现：普通/剧场共享与VN独立进度；外貌状态明确且锁定仍可生图；完整看图/透明底/大图缩放比较；提示词和具体模型统一生成面板；章节/角色/未关联画面与版本使用关系；当前/待审核/处理/分页历史与安全清理。
- `GenerationDraft → GenerationRequestSnapshot` 分离。任务使用提交时具体渠道/模型/参数，重试保持原快照；渠道、配置、参考图变化时处理为暂停/阻塞，禁止静默跨模型降级。AI提示词建议需用户采用，取消面板不提交。
- 初次资产画幅按立绘竖版、背景/CG横版建议（含Gemini/Grok比例）；显式本书/类型偏好和历史配方优先保留。旧图缺失参数显示未记录。
- 图像配方独立记录已知采样、比例与参考图版本，即使关闭PNG元数据或清理任务历史仍保留。正式采用事务更新使用关系，旧图保留，多章共图不会复制文件。
- 顶部统计只覆盖仍需处理的批次，保留这些批次内完成槽位；完全终结批次进入历史。历史DAO按30条分页；暂停不撤销已发送请求，未知结果不批量重试。
- 最终全量：**513套、2874项，2856通过、0失败/0错误、18可选材料跳过**，Debug构建成功。旧基线8项失败（6项迁移链、2项旧界面断言）已修复。一个异步测试清理竞态也已修复：`BookDetailLoadingTest`在resetMain前等待viewModel Job取消完成。
- 真实客户端负载经进程内OkHttp假服务验证：编辑提示词/具体SDcheckpoint/有效尺寸/采样/seed与请求一致，候选→采用→正式PNG和配方→Room→正文显示，清理历史重开仍在。未调用真实收费整理、生图或TTS。
- API35模拟器从1.26.0实际覆盖升级；Room42完整性/外键校验正常，四页签/只读预览/VN首次选择和取消/强停重启恢复通过。普通样书章索引2偏移1462、水位2/1679不随VN改变；VN独立保存2/1473/beat85。
- 真实手机本轮未连接，仅ADB识别emulator-5554。模拟器QA关闭Wi-Fi和移动数据。复杂有图/有角色/生成面板截图来自明确标记的Robolectric固定数据。

### 交付与证据

- 发布说明：`docs/releases/v1.27.0.md`。
- 测试与迁移：`docs/releases/v1.27.0-test-report.md`、`docs/releases/v1.27.0-migration.md`。
- 流程截图：`dist/screenshots/1.27.0/README.md`，区分 `emulator/` 与 `fixtures/`。
- 可独立查阅的完整JUnit HTML、计数、跳过原因、最终Gradle日志、签名、包信息、Room42及设备证据：`dist/verification/1.27.0/`。
- 精确大小和APK SHA-256见发布说明、`dist/mozhi-1.27.0-vc124-debug.apk.sha256`及`dist/SHA256SUMS.txt`；Debug证书（CN=Android Debug），不要混淆证书哈希和APK哈希。

### 下一步

1. 本轮实现与本地验收已完成，不要重新执行旧1.25/1.26快照的“下一步”作为当前任务。
2. 手机重新连接时，按用户授权范围覆盖安装1.27.0，验证其真实历史数据、触屏缩放/候选、三种阅读进度及完整制作链路。
3. 真实供应商构图、费用、限流/网络恢复和长期后台仍未实测；实际请求前确认用户希望使用的服务和费用边界。本轮本地假服务通过不能推断真实免费或构图质量。
4. 大型角色合并、全书音频制作、自动跨模型择优和渠道测速不属于本轮已完成范围。用户另有反馈时再按实际问题迭代。

### 主要源码

- `core/library/ReadingProgressRepository.kt`；Reader/Stage/NovelVn ViewModel及导航。
- `ai/novel/NovelWorkbenchRepository.kt`、`WorkbenchGeneration.kt`、`HistoricalImageParameters.kt`。
- `feature/workbench/NovelWorkbenchScreen.kt`、`NovelWorkbenchViewModel.kt`、`WorkbenchGenerationPanel.kt`、`WorkbenchImageViewer.kt`。
- `core/database/DatabaseMigrations.kt`、`WorkbenchRefinementDao`/entities、`NovelWorkbenchDao`及Room42 schema。
- `ai/media/ImageRecipe.kt`、`AiMediaGenerationService.kt`、`ImageGenerationChannelResolver.kt`。

---

## -1. 历史交接快照（2026-12-07 03:05 · 1.25.0-vc122 多渠道并发生图）

### 当前结论
1. **多渠道并发生图已经实现**：工作台和插图批量队列均支持从多套已保存方案中筛选兼容渠道，以 2 路或 3 路并发执行多图任务；单图任务仍使用当前方案。渠道匹配覆盖模型族、人物数、参考图数、人物参考数、seed 能力和 Key 可用性，队列中的每一行按自己的 `ImageRecipe` 匹配。
2. **失败隔离与重试已经实现**：单个槽位失败不会中断其他槽位；工作台保留成功候选并允许只重试失败槽位，队列允许只重试失败行。重试绑定原渠道和原 seed；原渠道被删除或不再兼容时明确失败，不静默换渠道，也不覆盖已成功记录。
3. **无兼容渠道保护已经补齐**：启用分发但没有兼容渠道时，工作台直接显示明确错误，队列当前行标记为 `failed`；两条路径都不会回退到默认渠道或发送生图请求。
4. **本轮定向门禁通过**：13 套共 87 项，`0` 失败、`0` 错误、`0` 跳过。套件为 `IllustrationQueueTest` 15、`ImageGenerationChannelResolverTest` 5、`HardcodedTextRatchetTest` 2、`LocalizationResourceParityTest` 2、`IllustrationEmbeddingEndToEndTest` 2、`ImageApiSettingsStoreTest` 12、`PortraitCutoutTest` 8、`SpriteCutoutCacheTest` 4、`ShelfGroupNavigationTest` 3、`TabletBookshelfVisualTest` 10、`ImageStudioGenerationStateTest` 12、`EmbeddedArtLayoutTest` 8、`NovelOverlayRenderingTest` 4。
5. **完整回归结果**：共 `2828` 项，`2802` 通过、`8` 失败、`18` 跳过。8 项失败均为既有基线：6 项旧 Room 迁移测试、2 项旧 `ImageStudioVisualTest` 视觉断言；未发现由多渠道改动引入的新失败指纹。
6. **构建产物已校验**：`dist/mozhi-1.25.0-vc122-debug.apk`，`66,013,505` 字节，SHA-256 `809CE2F2F47875793CBC1DFFA2C54DD8810E22DAA5494249E1ADD4013670B446`；`versionName=1.25.0`、`versionCode=122`、Room schema `40`、`targetSdk=37`，APK v2 签名有效且证书为 `CN=Android Debug`。
7. **模拟器安装与冷启动已验证，真实手机仍未识别**：同一 APK 已在 `KeyNest_API35` 模拟器覆盖安装成功，读取到 `versionName=1.25.0`、`versionCode=122`、`minSdk=26`、`targetSdk=37`；`MainActivity` 冷启动后保持前台，进程正常，`AndroidRuntime:E` 和 crash buffer 均为空。首屏截图存于 `dist/screenshots/launch-1.25.0-emulator.png`。最终验收时 `adb devices -l` 仍只识别 `emulator-5554`，没有真实手机，因此真机观感、USB 推送安装和手机端网络/扣费体验仍未验证。
8. **书架横滑切组已在模拟器实际操作**：创建 `TestGroupA`、`TestGroupB` 后，网格按「全部 → 未分组 → TestGroupA → TestGroupB」向左逐组切换，向右可逆序返回；到达首尾后继续滑动仍停在边界。列表模式也完成实际切换。搜索输入 `test` 后横滑不会切组；进入「选择书籍」多选后横滑同样不会切组。证据为 `dist/screenshots/bookshelf-list-swipe-1.25.0-emulator.png` 和 `dist/screenshots/bookshelf-grid-swipe-1.25.0-emulator.png`，哈希已登记到 `dist/SHA256SUMS.txt`。

### 下一步任务
1. 模拟器安装、冷启动、前台进程、版本和崩溃检查已通过；真实手机重新被 ADB 识别后，仍需执行 `adb install -r dist/mozhi-1.25.0-vc122-debug.apk`，再启动 `com.mozhi.reader/.MainActivity` 并检查 `AndroidRuntime:E`。
2. 让用户在设置页勾选至少两套兼容方案，开启 2/3 路并发生成，确认多图任务确实缩短总耗时，并观察供应商限流、失败隔离和费用确认。
3. 真机复测正文选区生图 → 保留 → 正文插图 → 离开章节再进入，以及 AI 标签避让、人物立绘透明边缘、书架列表/网格横滑切组；书架逻辑虽已在模拟器完成列表、网格、首尾边界、搜索和多选保护验收，仍需确认真实触屏手感。
4. 真实渠道并发、供应商限流、真实成图、实际扣费和真机观感仍未验证；不要根据本地假服务或单元测试推断这些结果。

### 核心源码
- `app/src/main/java/com/mozhi/reader/ai/media/IllustrationQueue.kt`
- `app/src/main/java/com/mozhi/reader/ai/media/ImageGenerationChannelResolver.kt`
- `app/src/main/java/com/mozhi/reader/feature/illustration/ImageStudioViewModel.kt`
- `app/src/main/java/com/mozhi/reader/feature/illustration/ImageGenerationState.kt`
- `app/src/main/java/com/mozhi/reader/core/media/ImageApiSettingsStore.kt`

---

## -1a. 历史交接快照（2026-12-06 21:57 · 1.24.1-vc121 + 绘画/语音 UI 重排）

### 本轮新增完成并核实（21:38 → 21:57）
1. **全局「绘画助手工坊」四页签整合（`feature/illustration/DrawingWorkshopScreen.kt`）**：
   - 将原分散在 `书籍插图` 10 个横滑页签里的全局能力抽离重排为 4 个等宽无裁切主页签：**`素材管理`**（内含二级分段：`素材条目` / `宏规则` / `提示词通道`）、**`词库与模板`**（内含二级分段：`词库分片` / `自定义词条` / `画风模板`）、**`预设包`**、**`接口与存储`**（直接嵌入统一的多方案 `ImageGenSettingsContent` 与 `StorageQualitySection`，保留底栏保存与 IME 行为）；Tabs 1–3 底部常驻当前 API 状态条，点击可直达第 4 页签。
   - 紧凑重绘 `MaterialCard`（`StudioAssetsPage.kt`）：缩略图、分类/作用域标签、收藏/编辑/删除图标按钮和底部「复制提示词」/「应用到提示词」收拢进紧凑行，大幅提升单屏展示密度；在 `ImageStudioViewModel.enter(bookId = 0L, ...)` 中支持无书籍上下文的全局工坊模式，新建全局素材写入 `bookId = null` 全书共享。
2. **「AI 与伴读」入口精简 & 路由收口（`SettingsScreen.kt`、`MoReadApp.kt`、`TabletSettingsNavigation.kt`）**：
   - 移除 `AiAndCompanionSettingsScreen` 下多余的「音色库」行（`语音朗读` 顶栏已有「音色库」与「缓存」快捷入口）。
   - 将原「语音与图像 → 生图 API」替换为「绘画与生图 → **绘画助手工坊**」（跳转 `drawing-workshop?tab=materials`）；原 `image-gen-settings` 及阅读页 / 视觉小说等「配置生图 API」深链均直达统一工坊的 Tab 4（`DrawingWorkshopTab.API`）。
3. **「书籍插图」四页签瘦身（`StudioWorkbenchPage.kt`、`ImageStudio.kt`）**：
   - 顶部页签条收敛为与单本书强相关的 4 个等宽页签（`作品` / `人物` / `画风` / `队列`），不再横向溢出裁切；顶栏保留调色盘（直达工坊素材）和调节滑块（直达工坊 API）快捷键。
4. **「语音朗读」设置页卡片化美化（`TtsSettingsScreen.kt`、`TtsTuningSections.kt`）**：
   - 顶栏「音色库 / 缓存」胶囊化并增加分割线；正文按 `MoReadSection` 分组卡片重构为「引擎模式」「系统引擎与音色 / AI 语音连接」「语速与声音风格」「朗读」「合成」「缓存」「试听与重置」，统一圆角输入框与滑块间距。

### 本轮核验产物与测试
- **定向单元 / UI 测试 7 套共 27 项全部通过（0 失败、0 错误、0 跳过）**：
  - `ImageApiSettingsStoreTest`（5/5）、`PromptChannelsAndMacroFlowTest`（5/5）、`DrawingWorkshopScreenTest`（1/1）、`StyleEditorViewModelTest`（7/7）、`ImageGenSettingsImeTest`（1/1）、`TabletSettingsVisualTest`（3/3）、`TtsSettingsSwitchTest`（5/5）。
  - 注：首次全套试跑时 `HardcodedTextRatchetTest`（针对未更新基线的历史 `1.24.1` 文件）及 `ImageStudioVisualTest` 中 2 项既有历史断言（`workbench-detail` 点击响应与 `lexicon-open-custom` 存在性）未改基线测试文件。
- **APK 产物**：`dist/mozhi-1.24.1-vc121-debug.apk`（`64,785,321` 字节，SHA-256 `93BB540727F45997A332DF1E402A9E417477472D773C044789CED45AF8147BEA`）。
- **真机验证（`6e2aaa98`）**：`adb install -r` 成功，冷启动 `com.mozhi.reader/.MainActivity` PID `11081` 正常，`AndroidRuntime:E` 无崩溃日志。

---

## -1b. 历史交接快照（2026-12-06 21:01 · 1.24.1-vc121）

### 下一步任务
**等用户真机验收后续修复反馈**。已安装到 `6e2aaa98`（`25102RKBEC`），本轮 APK 与启动检查完成。请让用户在应用内逐项确认：
1. 打开一本书，在正文长按选区 →「生图」→ 生成完成后点「保留」，确认工作台返回阅读页，并在选区附近看到插图；翻页或离开章节后再返回，确认图片仍显示。
2. 查看小说模式的说话人/表情与地点/时间标签，确认有足够留白时出现、没有留白时不会盖住正文；用户可独立切换叠加层确认开关行为。
3. 书架从「全部」向左滑进入「未分组」，继续向左逐组前进、向右返回；分别在列表与网格确认，切换搜索或多选时手势不误触。
4. 若结果仍有问题，记录具体书籍/章节、屏幕位置、当前分组或复现动作后继续定位；不需要重做已通过的构建和测试。

### 本轮已完成并核实
- **生图 API 设置页键盘布局**：键盘 inset 只应用一次，表单可滚到各参数，保存栏保持在键盘上方；Compose / Robolectric 回归已验证 360dp IME 与 24dp 导航栏的 336dp 净缩减。
- **正文标签覆盖文字**：`PageBitmapRenderer` 原来把 AI 讲述者和地点/时间标签绘进文字行。标签现在只占正文行外留白；页首无空间就隐藏，地点锚点按行中点还原到行顶。原有 `novelOverlay` 开关正确工作，本轮未改其逻辑。
- **选区生图后保留不入正文**：Studio 的未确认结果放在 `/annotations/`，此目录按约定不可见；按「保留」后现在将图片与配方侧车文件提升到书籍正式插图目录，再写 Room 记录并退出 Studio。失败时源预览保留以便重试。过去版本已保存、有章节和正文锚点的图片可在原路径继续显示。
- **书架横向切组**：列表与网格均支持左右滑动，顺序与选择器一致：全部 → 未分组 → 顶层分组及其子分组。搜索与多选时停用手势。
- 生图 API 多方案独立启用状态、每方案独立 API Key、自动唯一方案名和显式保存功能一并保留。

### 验证与产物
- 定向测试 **12 套、79 项通过；0 失败、0 错误、0 跳过**。详细列表见 `docs/releases/v1.24.1-test-report.md`。
- `:app:assembleDebug` 构建成功；`adb install -r` 覆盖安装成功；包版本 `1.24.1` / `121`；冷启动成功，前台 `com.mozhi.reader/.MainActivity`，未见新崩溃。
- APK：`dist/mozhi-1.24.1-vc121-debug.apk`，`62,905,075` 字节，SHA-256 `B27E83BCA067D3CDCAECDD3942EE45992594ECD223A453E4D427C76D67E79854`；Debug 签名。
- 启动截图：`dist/screenshots/launch-1.24.1.png`。
- Room `VERSION = 40` 保持不变；未调用真实生图 API，所以线上提供商成图尚未实测。用户验收重点是新图片真实选区插入流程。
- 发布说明：`docs/releases/v1.24.1.md`；测试报告：`docs/releases/v1.24.1-test-report.md`；测试概览和发布计划已更新。

### 项目约束
- 仓库没有 `.git`；出包仅使用 Android Debug 签名。
- Windows 中文路径下通过 `scripts/gradle.ps1` 跑 Gradle，设置 `JAVA_HOME` / Android SDK / `GRADLE_USER_HOME`，并带 `-PmoreadTestForks=1 --no-configuration-cache`。
- 不要把历史快照中的“方案重构待做”或 1.24.0 出包清单当作当前状态；它们已完成。本节为最新状态。

---

## 0. 历史交接背景（1.23.0 基线供参考）

1. **仓库里同时存在「两个版本」，必须先分清**，否则会做出错误的发布产物（详见第 1 节，这是本次交接最重要的一件事）。
2. `dist/` 里的 **1.23.0 已发布产物是干净、可复现的**；但 **源码树里还有一批 1.23.0 发布之后写入的未发布新功能**（「读小说模式」，移植自 CicaTavern，AGPL-3.0）。
3. 主源码可编译（`:app:assembleDebug` BUILD SUCCESSFUL），**但单元测试当前编译失败**，唯一阻塞点是 `TabletReaderVisualTest.kt:144` 少传 9 个参数。
4. 新功能**没有自己的版本号**（仍写着 `1.23.0` / `versionCode 119`），**也没有任何文档**。出包前必须先定版本号 + 写文档。
5. 产物**只能是 debug 签名**（无 `keystore.properties`、无 `MOREAD_RELEASE_*` 环境变量）。
6. **F 阶段（听书页「制作有声书」入口、制作页绑定进度、点句优先播成品、断点续做）已由用户明确排除，不在计划内**，不要再实现。

---

## 1. 最重要的警告：源码树存在「双状态」

这是接手时**第一件**要确认的事。做错判断会导致：把未发布的实验功能打进「已发布」的包里、或者用 1.23.0 的名字发一个内容完全不同的包。

### 状态 A —— `dist/` 里的 1.23.0：**已发布、干净、可复现**

| 项 | 值 |
|---|---|
| 产物 | `dist/mozhi-1.23.0-vc119-debug.apk` |
| 大小 | `62,316,395` 字节 |
| SHA-256 | `73c6ffff2f0da93817d07aeaab140b3a5c078ea9752864c84d611c81cfacf726`（已核实） |
| 构建时间 | 2026-12-06 07:33 |
| 内容 | **不含**状态 B 的「读小说模式」功能 |

**如何验证「不含」**：对 APK 内 dex 做字符串扫描，`NovelStageRepository` / `chapter_stage_marks` 均**不存在**。

配套文件（均已核实存在）：
- `docs/releases/v1.23.0.md`
- `docs/releases/v1.23.0-test-report.md`
- `dist/RELEASE_NOTES.md`（1.23.0 段已前插）
- `dist/TEST_REPORT.md`（1.23.0 段已前插）
- `dist/SHA256SUMS.txt`（1.23.0 的 7 条已追加，逐文件校验通过）
- `dist/screenshots/` 下 6 张 `*-1.23.0.png`：`launch-` / `version-` / `reader-interaction-` / `selection-toolbar-` / `roles-voices-` / `roles-ai-empty-`

### 状态 B —— 源码树里 1.23.0 **发布之后**（07:35 之后）写入的未发布改动

内容是「**读小说模式**」——一套章节整理 + 舞台叠加 + 补图/CG 的新功能，从 CicaTavern 移植。

**已核实的证据**：
- `app/build/outputs/apk/debug/app-debug.apk` = `65,504,640` 字节，构建于 14:18，**包含**新功能（dex 扫描确认含 `NovelStageRepository` / `chapter_stage_marks`）。
- 该 APK 与 `dist/mozhi-1.23.0-vc119-debug.apk` **内容不同**。
- `app/build.gradle.kts:47-48` 版本号**仍是** `versionCode = 119` / `versionName = "1.23.0"` —— 即新功能与已发布的 1.23.0 **共用同一个版本号**。
- `docs/MOREAD_PLAN.md` 只到**第 35 节**（1.23.0，948 行），**没有**描述这个新功能的章节；`docs/BUILD_NOTES.md` 也没有对应条目。
- `docs/releases/` 下**没有** `v1.24.0.md`（最新为 `v1.23.0.md`）。

**结论**：`dist/` 的 1.23.0 是可信发布物；源码树里的新功能是「已写完但未发版」的半成品状态。出包前必须走第 8 节的完整发版流程（定版本 → 写文档 → 重跑测试 → 出包 → 算哈希 → 追加 SHA256SUMS）。

---

## 2. 产品目标与路线决策（不要推翻）

- **产品目标（用户原话）**：以**小说阅读**为中心，**AI 作为阅读增强功能**。
- **路线决策（用户已确认）**：**扩充 MoRead**，而不是精简 CicaTavern。
- **改造接受度**：可以适度重构，只要最终体验更好。
- **用户偏好**：少提问、让他自己测、直接做完交付；最终用中文回复。
- **明确排除**：F 阶段不在计划内（见第 0 节第 6 条）。

### 已完成的功能演进（1.7.0 → 1.23.0）

`dist/` 下共 **28 个 APK**，versionCode `91 → 119`（**101 跳过**）：

```
1.7.0(91) 1.8.0(92) 1.8.1(93) 1.8.2(94) 1.9.0(95) 1.9.1(96)
1.9.2(97) 1.9.3(98) 1.10.0(99) 1.11.0(100) 1.12.1(102) 1.13.0(103)
1.14.0(104) 1.15.0(105) 1.16.0(106) 1.17.0(107) 1.18.0(108)
1.18.1(109) 1.18.2(110) 1.19.0(111) 1.19.1(112) 1.20.0(113)
1.21.0(114) 1.21.1(115) 1.22.0(116) 1.22.1(117) 1.22.2(118)
1.23.0(119)
```

### 1.23.0 已交付的 5 项（**全部已实测**，非推断）

1. 关闭「点读朗读」总开关后，正文点击**完全恢复**翻页 / 工具栏。
2. 单角色「**让 AI 帮我选音色**」。
3. 有可靠锚点的**新插图自动排入正文**。
4. 选区工具栏**所有操作可选**，且可「恢复默认布局」。
5. **减少关闭点读后的无效后台工作**。

实测记录（设备 `emulator-5554`，1080×2400）：
- 总开关关闭 + 对白过滤开启时，点含对白正文只呼出工具栏，**无朗读浮条**。
- 右边缘点击使进度从 56% → 68%。
- 角色编辑框显示「让 AI 帮我选音色」；当前无可用云端音色时给出明确错误，**不卡死、不覆盖**。
- 工具栏可把「复制」移出首排、把「解析」加入首排；「恢复默认布局」恢复划线 / 复制 / 词典 / 翻译 / 提问。
- 定向单测 4 套 13 项通过：`TapReadingSettingsTest`(5) / `SelectionToolbarItemsTest`(4) / `IllustrationEmbeddingPolicyTest`(2) / `IllustrationRepositoryTest`(2)。

---

## 3. 环境与工具链

### 3.1 ⚠️ 中文路径陷阱（必须用 `scripts/gradle.ps1`）

工作目录含中文（`D:\1_ze zhuan yong\日用软件开发\MoRead`），Gradle 在该路径下 classpath 会有编码问题。
`scripts/gradle.ps1` 会临时 `subst` 一个盘符（如 `M:`）来规避这个问题。

```powershell
# ✅ 正确
.\scripts\gradle.ps1 :app:assembleDebug --no-configuration-cache

# ❌ 错误：直接 gradlew.bat 在中文路径下会炸
.\gradlew.bat :app:assembleDebug
```

### 3.2 必需环境变量（每次新 shell 都要设）

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
Set-Location 'D:\1_ze zhuan yong\日用软件开发\MoRead'
```

### 3.3 工具链版本

| 组件 | 版本 |
|---|---|
| AGP | 9.3.0 |
| Kotlin | 2.4.10 |
| Gradle | 9.6.1 |
| Hilt | 2.60.1 |
| Room | 2.8.4 |
| Compose BOM | 2026.06.01 |
| compileSdk / targetSdk | 37 |
| minSdk | 26 |

### 3.4 adb / 模拟器

- adb：`D:\Android\Sdk\platform-tools\adb.exe`
- 设备：`emulator-5554`，屏幕 **1080×2400**
- AVD 名：`KeyNest_API35`
- **当前状态：模拟器未运行**（`adb devices` 返回空列表）。需要实测时先启动 AVD。
- 截图流程：先 `adb exec-out screencap -p > C:\tmp\moread_shots\xxx.png` 拉到 `C:\tmp\moread_shots\`，**再**复制到含中文的 `dist/` 路径（直接往中文路径写会出问题）。

### 3.5 辅助脚本

| 脚本 | 用途 |
|---|---|
| `scripts/gradle.ps1` | Gradle 包装（subst 盘符）—— **所有构建都走它** |
| `scripts/build-debug.ps1` | debug 构建快捷入口 |
| `scripts/test.ps1` | JVM 单测快捷入口；筛选与全量用法见 [代码地图](CODE_MAP.md#8-构建与回归验证) |
| `scripts/retrieval-eval.ps1` | 检索评测 |
| `tools/generate_sample_epub.py` / `tools/generate_stress_txt.py` | 测试样本生成 |

---

## 4. 标准发版流程（每次出包照抄这套）

这是仓库既定节拍，**不要自创**：

1. 改 `app/build.gradle.kts` 的 `versionCode` / `versionName`。
2. 写 `docs/releases/vX.Y.Z.md`（功能说明）+ `docs/releases/vX.Y.Z-test-report.md`（测试报告）。
3. `docs/MOREAD_PLAN.md` **追加一节**（编号连续，当前最新是第 35 节 / 1.23.0），并勾选完成项。
4. `dist/RELEASE_NOTES.md` 与 `dist/TEST_REPORT.md` **前插**新版本段（这两个文件很大，别重写）。
5. `docs/BUILD_NOTES.md` 补对应条目（构建环境、安装、截图、单测命令）。
6. 跑定向单测 → `assembleDebug` → `adb install -r` → 实机验证 → 截图。
7. 把 APK 复制到 `dist/` 并改名 `mozhi-X.Y.Z-vcNNN-debug.apk`。
8. 截图复制到 `dist/screenshots/`（命名 `xxx-1.23.0.png`）。
9. `Get-FileHash -Algorithm SHA256` → 追加到 `dist/SHA256SUMS.txt`（格式：`HASH  filename`，**两个空格**）。
10. 勾选 `docs/MOREAD_PLAN.md` 里的发布项。

### 4.1 签名现状（重要）

`app/build.gradle.kts:17-98` 有 release 签名配置，但依赖：
- `rootProject.file("keystore.properties")` —— **该文件不存在**（已核实 `Test-Path` = False）
- `MOREAD_RELEASE_*` 环境变量 —— **不存在**（已核实 env 中无 `MOREAD*`）

→ **fallback 到 debug 签名**。所有产物文件名都带 `-debug` 后缀，这是刻意的。
**在任何文档、发布说明、最终回复里都必须写明「debug 签名，不是正式 release 包」，不得冒充正式发布。**

### 4.2 版本号建议

新功能（状态 B）建议 **1.24.0 / versionCode 120**。理由：它与已发布的 1.23.0 内容完全不同，共用版本号会导致「同版本号不同内容」，用户覆盖安装时无法区分。

---

## 5. 未发布功能：「读小说模式」详述

来源：CicaTavern（AGPL-3.0）的章节整理 / 叠加标记 / 按场景人物补图 / CG 选取流程。

### 5.1 新增文件清单

**`app/src/main/java/com/mozhi/reader/core/novel/`**（7 个文件，领域模型 + 编解码）：

| 文件 | 大小 | 作用 |
|---|---|---|
| `NovelCastMarks.kt` | 1,748 | 角色名册标记（合并/规范化） |
| `NovelChapterText.kt` | 5,747 | 章节文本 → 段落结构 |
| `NovelMarkPrompt.kt` | 6,077 | 整理提示词模板 |
| `NovelMarks.kt` | 7,399 | 标记数据模型 |
| `NovelMarksCodec.kt` | 2,580 | 标记序列化 |
| `NovelMarksJson.kt` | 3,279 | JSON 编解码 |
| `NovelStagePresentation.kt` | 4,281 | 舞台呈现（给阅读层消费的只读投影） |

**`app/src/main/java/com/mozhi/reader/ai/novel/`**（2 个文件，编排层）：

| 文件 | 大小 | 作用 |
|---|---|---|
| `NovelMarkDirector.kt` | 14,679 | 导演：调 AI 做章节整理 |
| `NovelStageRepository.kt` | 30,374 | 主类：整理调度、补图、CG 选取 |

**数据库实体**：`app/src/main/java/com/mozhi/reader/core/database/entity/NovelStageEntities.kt`
- `@Entity(tableName = "chapter_stage_marks")` → `ChapterStageMarkEntity`（第 12-19 行）
- `@Entity(tableName = "stage_art_assets")` → `StageArtAssetEntity`（第 36-43 行）

### 5.2 Room schema 39 → 40（**破坏性兼容点**）

- `app/src/main/java/com/mozhi/reader/core/database/MoReadDatabase.kt:117` → `const val VERSION = 40`
- `app/src/main/java/com/mozhi/reader/core/database/DatabaseMigrations.kt:11` → `val Migration39To40 = object : Migration(39, 40) {`
- `app/schemas/com.mozhi.reader.core.database.MoReadDatabase/` 下应有 `40.json`，**出包前请确认该 schema JSON 已生成并入库**。

⚠️ 覆盖安装时 39→40 迁移必须在真机上验证过一次（见第 8 节 P2 任务）。

### 5.3 新增设置项（`core/datastore/StageSettings.kt`）

`data class StageSettings` 定义在 `StageSettings.kt:29`，新增字段位于第 93-103 行：

| 字段 | 类型 | 默认值 | 行号 |
|---|---|---|---|
| `novelOverlay` | Boolean | `true` | 93 |
| `novelMarking` | Boolean | `false` | 95 |
| `novelAhead` | Int | `1` | 97 |
| `novelParallel` | Int | `2` | 99 |
| `novelCg` | Boolean | `true` | 101 |
| `novelPregenerateArt` | Boolean | `false` | 103 |

归一化：`StageSettings.kt:124-125`（`novelAhead` clamp 到 `0..MAX_NOVEL_AHEAD=3`；`novelParallel` clamp 到 `1..MAX_NOVEL_PARALLEL=4`）；常量在 133 / 135 行。

### 5.4 接线点（按模块）

| 文件 | 接线内容 |
|---|---|
| `feature/reader/ReaderViewModel.kt` | `novelStagePresentation`(128) / `novelStageStatus`(139) / `setNovelOverlay()`(947) / `retryNovelStage()`(976) / `refreshNovelArt()`(996)；全文 `novel*` 命中 45 处，是主接线中心 |
| `feature/reader/ReaderScreen.kt` | `novel*` 15 处；`ReaderTypographySheet(...)` 调用在 `ReaderScreen.kt:1529`（**已更新**） |
| `feature/reader/ReaderTypographySheet.kt` | 定义在 `57` 行，新增 9 个参数在 `63-71` 行 |
| `feature/reader/ReaderTypographyBehaviorPages.kt` | 「读小说模式」分区，`novel*` 22 处；分区标题在 `242` 行，`NovelStageStatusCard` 在 `243-247` 行 |
| `feature/reader/ReaderPane.kt` | `novelQuotes` / `novelPlaces`（`novel*` 4 处） |
| `feature/reader/ReaderPaneHolder.kt` | `novel*` 8 处 |
| `feature/reader/ReaderScrollPane.kt` | `novel*` 5 处 |
| `feature/reader/ScrollPaneHolder.kt` | `novel*` 6 处 |
| `feature/reader/ReaderUiState.kt` | `novel*` 2 处 |
| `feature/reader/ReaderTypographyActions.kt` | `novel*` 3 处 |
| `feature/listen/` `StageViewModel` | 舞台状态 |
| `core/library/AudiobookRepository.kt` | `mergeMissingRoles(bookId, candidates)`（`155` 行）——章节整理出的角色名册并入有声书角色名册 |

### 5.5 许可合规状态 ✅ 已完成

- `THIRD_PARTY_NOTICES.md:11` 已声明 CicaTavern（AGPL-3.0）：版本 **2.9.1**，提交 **`f0ccb2dbf47627c79a0a24895911279f7339fef3`**，并说明移植范围（章节整理逻辑 / 整理提示词 / 叠加标记 / 角色名册合并 / 按场景人物补图与 CG 选取流程）。
- `licenses/cicatavern-AGPL-3.0.txt` 已就位。
- **接手后不要删改这两处**，除非同步更新声明内容。

### 5.6 该功能的单元测试（已存在）

`app/src/test/` 下共 **495** 个 Kotlin 测试文件，与新功能直接相关：

| 测试文件 | `Novel` 命中数 |
|---|---|
| `NovelStagePresentationTest.kt` | 20 |
| `NovelStageCompilerTest.kt` | 15 |
| `NovelChapterTextTest.kt` | 15 |
| `NovelStageRepositoryTest.kt` | 11 |
| `NovelMarksCodecTest.kt` | 10 |
| `NovelCastMarksTest.kt` | 5 |
| `NovelStageDaoTest.kt` | 2 |
| `StageSettingsTest.kt` | 16 |
| `AudiobookCastingPersistenceTest.kt` | 6 |

**这些测试现在跑不起来**，因为整个 `:app:compileDebugUnitTestKotlin` 编译失败（见第 6 节）。修好那一处即可全部恢复。

---

## 6. 当前唯一的阻塞点

### 6.1 现象

`:app:assembleDebug` → **BUILD SUCCESSFUL**（主源码没问题）。
`:app:compileDebugUnitTestKotlin` → **FAILED**。

实测输出（本轮复现）：

```
e: .../TabletReaderVisualTest.kt:144:115 Argument type mismatch: actual type is '() -> Unit', but 'StageSettings' was expected.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelStageStatus'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelStageConfig'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelMarking'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelArt'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenImageStudio'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenAiServices'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenImageGenSettings'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenTypographyCard'.
```

### 6.2 根因

`ReaderTypographySheet` 在 `ReaderTypographySheet.kt:57-72` 新增了 9 个参数：

```kotlin
stageSettings: StageSettings,
novelStageStatus: com.mozhi.reader.ai.novel.NovelStageStatus?,
novelStageConfig: ReaderViewModel.NovelStageConfigState?,
novelMarking: Boolean,
novelArt: Boolean,
onOpenImageStudio: () -> Unit,
onOpenAiServices: () -> Unit,
onOpenImageGenSettings: () -> Unit,
onOpenTypographyCard: () -> Unit
```

该 composable 全仓库**只有 3 处调用**：

| 位置 | 状态 |
|---|---|
| `feature/reader/ReaderScreen.kt:1529` | ✅ 已更新 |
| `feature/reader/ReaderTypographySheet.kt:57` | 定义处 |
| `app/src/test/.../TabletReaderVisualTest.kt:143-144` | ❌ **未更新 ← 唯一要改的地方** |

### 6.3 修法（很小）

在 `TabletReaderVisualTest.kt:143-144` 的调用点补齐 9 个参数即可，建议传：
`stageSettings = StageSettings()`、`novelStageStatus = null`、`novelStageConfig = null`、`novelMarking = false`、`novelArt = false`，四个 `onOpen*` 传 `{}`。

改完立刻能跑（过滤器名按实际包路径用 `rg` 核对后再用）：

```powershell
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests 'com.mozhi.reader.core.novel.*' `
  --tests 'com.mozhi.reader.ai.novel.*' `
  --tests 'com.mozhi.reader.feature.reader.NovelStageCompilerTest' `
  --tests 'com.mozhi.reader.core.datastore.StageSettingsTest' `
  --tests 'com.mozhi.reader.core.database.NovelStageDaoTest' `
  --tests 'com.mozhi.reader.feature.reader.ReaderViewModelPersistenceTest' `
  --tests 'com.mozhi.reader.feature.listen.AudiobookCastingPersistenceTest' `
  --no-configuration-cache
```

---

## 7. 已知失败 / 不稳定测试（**与本轮无关，不要去修**）

- **7 项稳定失败单测**：
  - 5 项旧的 Room schema 迁移测试
  - 2 项 `ImageStudioVisualTest`
- 这 7 项在状态 B 之前就存在，**不在本次任务范围**。修不修由接手 agent 与用户确认；不要因为它们阻塞而擅自大改数据库迁移逻辑。

---

## 8. 下一步任务清单（按优先级）

### P0 —— 让仓库恢复「全绿」

- [ ] **修 `TabletReaderVisualTest.kt:143-144`**，补齐 `ReaderTypographySheet` 的 9 个新参数（第 6.3 节给了改法）。
- [ ] 重跑 `:app:compileDebugUnitTestKotlin`，确认 BUILD SUCCESSFUL。

### P1 —— 给新功能一个正式身份

- [ ] **定版本号**：建议 `versionCode = 120` / `versionName = "1.24.0"`（改 `app/build.gradle.kts:47-48`）。理由见第 4.2 节。
- [ ] 写 `docs/releases/v1.24.0.md` + `docs/releases/v1.24.0-test-report.md`。
- [ ] `docs/MOREAD_PLAN.md` **追加第 36 节**（当前到第 35 节 / 948 行），描述「读小说模式」。
- [ ] `docs/BUILD_NOTES.md` 补条目。
- [ ] `dist/RELEASE_NOTES.md` / `dist/TEST_REPORT.md` **前插** 1.24.0 段。

### P2 —— 跑测试 + 端到端验证新功能

- [ ] 定向跑第 6.3 节列出的测试套件（新功能相关 + StageSettings + 持久化）。
- [ ] 启动模拟器（AVD `KeyNest_API35`），装 `app-debug.apk`。
- [ ] **覆盖安装验证 39 → 40 迁移**：先用带 1.23.0 的包装一次，再覆盖装新包，确认不崩、数据不丢、两张新表建好。
- [ ] **端到端跑通「读小说模式」**：阅读页 → 底栏「排版」→「更多设置」→「阅读交互」→ 打开小说整理开关 → 走完整理 / 叠加层 / CG 出图。
- [ ] 检查 `app/schemas/.../40.json` 是否已生成。

### P3 —— 出包

- [ ] `:app:assembleDebug` → 复制 APK 到 `dist/mozhi-1.24.0-vc120-debug.apk`。
- [ ] 截图 → `dist/screenshots/`（命名 `xxx-1.24.0.png`）。
- [ ] `Get-FileHash -Algorithm SHA256` → 追加到 `dist/SHA256SUMS.txt`（`HASH` + 两个空格 + `filename`）。
- [ ] 勾选 MOREAD_PLAN 发布项。

---

## 9. 验证边界 —— **以下内容不得写成「已验证」**

交接时最容易出的错：把「没测过」写成「已验证」。以下均为**未验证 / 未实测**：

| 项 | 状态 |
|---|---|
| 云端 TTS（Fish Audio）最终播放成功 | ❌ 未验证（设备网络不通） |
| 单角色「让 AI 帮我选音色」**成功**分配 | ❌ 未验证（设备无可用云端音色；只验证了报错路径） |
| 新插图在正文 / 沉浸演出的端到端 UI | ❌ 未验证（只做了仓储级测试） |
| 帧率 / CPU 量化改善 | ❌ 未测量 |
| 官方 NovelAI 端点、Gemini / Grok / SD-WebUI / ComfyUI | ❌ 未验证 |
| 「读小说模式」全部 UI 路径 | ❌ 未实测（功能刚移植，无文档无版本号） |
| 39 → 40 数据库迁移 | ❌ 未实测 |
| 既有 7 项稳定失败单测 | 已知失败，与本轮无关 |

**写作规范**：只有本文件里明确标注「已核实 / 已实测」的项，才可以写进发布说明和最终回复。

### 9.1 一个历史教训（点读浮条淡出）

之前用短句 TTS 测「浮条淡出到 alpha 0.32」，结果句子 3 秒内就播完了、浮条直接清空，**那张截图证明不了淡出效果**。所以「浮条淡出」这项**不能**写成已验证；要验证得换长句或系统 TTS 慢速模式。

---
## 10. 关键代码索引

### 10.1 点读 / 语音

| 位置 | 内容 |
|---|---|
| `core/datastore/StageSettings.kt` | 读小说模式 6 个新开关（93-103 行） |
| `feature/reader/ReaderPane.kt:490-513` | 点句命中判定 + 左右边缘翻页 |
| `feature/reader/ReaderTapDirection.kt:34` | `SENTENCE_TAP_EDGE = 0.12f`（边缘翻页触发宽度） |
| `feature/reader/ReaderTransientOverlays.kt:48` | 点句朗读浮条（换音色 / 停止） |
| `core/speech/TapSentenceVoiceResolver.kt:24` | 音色解析 + 旁白归一化 |
| `core/library/AudiobookRepository.kt:203` | `rememberTapVoice(...)`（记住本书音色选择） |
| `feature/listen/AudiobookRoleScreen.kt:456` | 「让 AI 帮我选音色」入口 |
| `feature/listen/AudiobookRoleViewModel.kt:146` | `assignVoice(...)` |
| `core/library/AudiobookRepository.kt:155` | `mergeMissingRoles(...)`（小说名册并入有声书名册） |

### 10.2 选区工具栏

| 位置 | 内容 |
|---|---|
| `feature/reader/SelectionToolbarItems.kt` | 工具栏项 id 与 `split`（首排/次排）定义 |
| `feature/reader/ReaderTypographyBehaviorPages.kt:74-96` | 工具栏配置 UI |

### 10.3 插图 / 生图

| 位置 | 内容 |
|---|---|
| `core/library/IllustrationRepository.kt:52-57, 85` | 有可靠锚点的新插图自动排入正文；`setArtEmbedded(bookId, true)` |
| `app/src/test/.../core/library/IllustrationRepositoryTest.kt` | 验证「真正调用 setArtEmbedded」且纯书籍图不触发 |

### 10.4 「读小说模式」（状态 B）

| 位置 | 内容 |
|---|---|
| `ai/novel/NovelStageRepository.kt` | 主类：整理调度 / 补图 / CG 选取 |
| `ai/novel/NovelMarkDirector.kt` | 导演：调 AI 做章节整理 |
| `core/novel/NovelStagePresentation.kt` | 舞台呈现投影 |
| `core/novel/NovelChapterText.kt` | 章节 → 段落 |
| `core/novel/NovelMarksCodec.kt` / `NovelMarksJson.kt` | 标记编解码 |
| `core/novel/NovelCastMarks.kt` | 角色名册规范化 |
| `core/database/MoReadDatabase.kt:117` | `VERSION = 40` |
| `core/database/DatabaseMigrations.kt:11` | `Migration39To40` |
| `core/database/entity/NovelStageEntities.kt:12, 36` | 两张新表 |
| `feature/reader/ReaderViewModel.kt:128,139,947,976,996` | 状态暴露与三个动作 |
| `feature/reader/ReaderTypographyBehaviorPages.kt:242` | 「读小说模式」分区 UI |
| `feature/reader/ReaderTypographySheet.kt:57-72` | 9 个新参数（阻塞点源头） |

### 10.5 文档索引

| 文件 | 说明 |
|---|---|
| `docs/MOREAD_PLAN.md` | 主计划（948 行，最新第 35 节 / 1.23.0） |
| `docs/BUILD_NOTES.md` | 构建环境、安装、截图、单测命令 |
| `docs/CODE_MAP.md` | 代码地图 |
| `docs/TABLET_UI.md` | 平板 UI |
| `docs/LOCALIZATION.md` | 本地化 |
| `docs/READER_STYLE_CSS.md` | 阅读样式 |
| `docs/RETRIEVAL_EVALUATION.md` | 检索评测 |
| `README.md` / `README.zh-CN.md` | 双语 README |
| `THIRD_PARTY_NOTICES.md` | 第三方许可（**第 11 行是 CicaTavern 声明**） |

---

## 11. 安全、许可与签名约束

### 11.1 API Key —— 只能用占位符

用户提供的两个 key **只以占位符形式出现在对话里**，代码/配置/文档里一律用占位符：

| 服务 | Base URL | 模型 | 占位符 |
|---|---|---|---|
| Fish Audio（TTS） | `https://api.fish.audio/v1` | `s3-pro-free` | `[REDACTED: use locally configured credential]` |
| 生图中转 | `https://api.cunzaijiang.cn` | `nai-diffusion-4-5-full` | `[REDACTED: use locally configured credential]` |

**绝对禁止**：打印明文 key、把明文 key 写进源码/文档/`local.properties`、把明文 key 写进任何输出。用户发来 key 时，回应里也不复述明文。

### 11.2 许可

- 本项目自身：`LICENSE`（35,139 字节）。
- 移植代码：**AGPL-3.0**（CicaTavern）→ 必须保留 `THIRD_PARTY_NOTICES.md` 的声明和 `licenses/cicatavern-AGPL-3.0.txt`。
- 新增任何第三方素材/代码时，同步更新 `THIRD_PARTY_NOTICES.md`。

### 11.3 签名

见第 4.1 节：**当前只能出 debug 签名包**，必须在所有对外产物说明中写明。

### 11.4 版本控制

⚠️ **仓库没有 `.git`**（已核实 `Test-Path .git` = **False**）。

→ **不要 `git commit`、不要建分支、不要指望 `git diff`**。改动直接落在文件系统上。

（注：外层 `D:\1_ze zhuan yong\日用软件开发` 目录看起来像一个含 `app/`、`dist/` 的 Gradle 工程，但**真正的项目在 `MoRead/` 子目录**，务必不要在错误目录操作。）

---

## 12. 与用户 / 环境协作的约定

- **PowerShell 必须显式指定**：`shell=powershell`。不指定会误入 WSL，路径全部失效。
- **`rg` 多模式要用多个 `-e`**：单次 `-e` 里写 `a|b` 会被 shell 误解析成管道。
- **没有 `head`**：用 `Select-Object -First N`。
- **`update_plan` 工具不可用**。
- **不要主动开子代理**。
- **不要修无关的既有告警**（例如那 7 项稳定失败单测）。
- **PowerShell 写文件到中文路径**：`dist/` 这类含中文的路径，直接写可能出问题；先写/拉到 `C:\tmp\moread_shots\` 再复制。
- **不做破坏性删除**；删改前先确认绝对路径在目标目录内。

### 12.1 用户的沟通偏好

- 偏好**直接做完交付**，不喜欢反复确认；能自己判断的就自己判断。
- 经常会在深夜测试后给一句话反馈（如「我测试了，应该行了」「不用了，直接交付」）。
- 最终回复用**中文**，结论先行，不要长篇复述过程。
- 用户会自己实测功能，所以**必须区分「我测了」和「我推测」**，他会据此判断。

---

## 13. 交接检查清单（接手 agent 自检）

开工前请逐条确认：

- [x] `dist/mozhi-1.24.0-vc120-debug.apk` 已包含三模式架构、ST-DrawAssistant 修复、跨章立绘去重与换装确认、正文插图默认嵌入及 UI 重组。
- [x] 17 套定向单元测试（80 项）已在 `M:` 映射环境下全部通过，`:app:assembleDebug` 成功并在 `6e2aaa98` 安装启动成功。
- [ ] 当前仓库**无 `.git`**；如需回溯修改请谨慎直接改动源码，且尽量保持 Room `VERSION = 40` 不破坏用户数据。
- [ ] 待用户在真机 `6e2aaa98` 上完成三模式 UI 与实测生图反馈后，视需要补充 `docs/releases/v1.24.0.md` 与 `dist/SHA256SUMS.txt`。
- [ ] 产物**只能 debug 签名**，不能冒充正式 release。
- [ ] **F 阶段已排除**，不要去实现「听书页制作有声书入口」等。
- [ ] API Key **绝不打印或落盘明文**。
- [ ] 构建与单测**必须通过 `M:` `subst` 盘符或 `scripts/gradle.ps1`**（中文路径下 `@argfile` 会导致测试进程 `ClassNotFoundException`）。
- [ ] `THIRD_PARTY_NOTICES.md:11` 的 AGPL 声明不能删。

---

## 附：一句话状态总结

> **1.24.0-vc120 三模式拆分、生图独立开关、跨章立绘去重+换装用户确认、正文插图默认嵌入与 UI 重组已全部实现，17 套核心单测（80 项）全部通过，Debug APK 已构建并安装到真机 `6e2aaa98`；当前最需要的是真机实测 UI 与实际生图链路，以及视需要补齐 1.24.0 发布记录。**
