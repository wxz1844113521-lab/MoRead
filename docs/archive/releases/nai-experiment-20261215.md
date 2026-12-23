# 智绘独立实验版验收记录（2026-12-15）

## 可以验收的效果

本轮把 A 世界书、B 生成会话、C 纸墨界面接入真实阅读流程。仅适配 NovelAI，不需要同时运行 SillyTavern 或酒馆助手。

1. 阅读正文中手选片段，按选择顺序进入智绘页；离散片段保留各自原文位置，不会自动扩展为整章授权。
2. 导入世界书后，显式挂载到本书，设置规则阶段与变量，再查看实际生效预览。源文件禁用的条目继续禁用，未知字段保留。未绑定变量、未支持规则会给出提示；不会凭标题猜用途，也不执行酒馆 JavaScript。
3. 在角色页管理本书人物、已确认外貌与本章服装，区分固定外貌和本场穿着。锁定外貌、章节证据和已读范围继续生效；新增人物能进入本次配图快照。
4. 先确认可能收费的文本分析，再查看并审核冻结的正向、负向、人物字段及尺寸、种子等参数，随后生成候选。审核本身不发送生图请求。配置、规则、角色或正文变化后，旧审核失效。
5. 可以选多个镜头，每个镜头有独立候选和重画版本。明确采用后才显示到正文；新版本替换当前引用，旧图和其他共享引用保留，可以切回历史版本。
6. 新会话与旧生图入口共用全应用串行门。暂停阻止后续请求；发送后结果未知时不自动重发。采用中断会核对真实图库与正文引用，只有确认匹配才能恢复；没有匹配时保留待处理记录。

本轮针对验证发现的问题，补了角色档案直接入口、配置变动后的禁用提示、冻结参数展示、窄屏滚动、待采用核对入口和忙碌状态竞态处理。界面是暖纸色/墨色/少量朱砂，暗色也保留层级。

## APK 与试用

- 文件：`dist/verification/nai-experiment/20261215/MoRead-NovelAI-Preview-1.29.0-20261215.apk`
- 版本：1.29.0 / versionCode 126，Performance 变体，Android Debug 证书签名，APK v2 签名验证通过。
- 大小：30,806,967 字节。
- SHA-256：`22D2FD994213A5A9BCCAC8AA4A6DD1B7B1B116E2A7EEB9CDF2BDC53BF319A8AA`。
- 实际包名：`com.mozhi.reader.novelai`；中文名称“墨知·智绘实验版”，英文“MoRead NAI Preview”。
- 实际 Provider：`com.mozhi.reader.novelai.fileprovider`、`com.mozhi.reader.novelai.androidx-startup`，均使用实验包名。
- 原版更新检查/下载/安装入口已阻断，实验版通过手动安装更新。

安装时核对显示的实验版名称。独立包首次使用是空书库，需要重新导入书籍、配置文本模型和 NovelAI 凭据；不会自动读取原版私有数据。本轮未安装手机，包名、名称、Provider 和签名已检查，实体共存与手机触控仍需用户验收。

建议先导入一本短 TXT 和一份世界书，挂载并配置规则阶段；管理一个角色的确认外貌/服装，再选两段已读正文。检查分析、审核、候选、采用、重画和历史切回。点击文本分析或生成前留意费用提示，真实服务费用与出图质量尚未验证。

## 实际验证

最新全量测试：613 套、3377 项，3352 通过、6 失败、19 跳过，0 错误。Performance APK 构建成功，但整体测试命令因失败项退出 1，不能称为全量通过。

其中五项旧测试与当前基线行为不一致，涉及旧提示词默认负向、旧规划指令、默认关闭的高级规则和已移除的设置提示。相关生产文件/旧测试未由本次改动；另一个旧工作台集成测试出现 `SQLiteCantOpenDatabaseException`（code 14），单独选择该类仍失败，原因未确认，不能保证与实验包环境完全无关。保留原始 JUnit 和日志，不用删测试或改旧断言掩盖这些问题。

失败项：

- `ImageRecipeTest.repeatedScenesKeepExactAppearanceAndStyleInBothDialects`
- `ImagePlannerInstructionTest.blankCustomDirectionKeepsBuiltInInstruction`
- `ImagePlannerInstructionTest.customDirectionIsAppendedWithoutDroppingJsonContractOrAppearanceRule`
- `ImageWorkflowRequestContractTest.selectedMomentsEnglishPlanningAndRemovedPhotoReachClientWithoutOldFacts`
- `ImageGenSettingsImeTest.serviceSettingsPointToCreativePresetsWithoutDuplicatePromptEditors`
- `WorkbenchGenerationIntegrationTest.editedParametersReachClientAndAcceptedInlineImageSurvivesHistoryCleanupAndReopen`

最终新功能定向回归 **30 套 121 项全部通过，0 失败/错误/跳过**。包括世界书、会话、宿主、阅读选段、角色保护、串行门、历史版本、实验版更新隔离、界面和中英文资源检查。

追加的真实链路用例通过实际 `AiClientFactory → NovelAiImageClient → AiMediaGenerationService → Room IllustrationRepository → Gateway/SessionService`，以本地 HTTP 拦截返回合成 ZIP，确认审核后的字段、Seed、尺寸、采样参数和人物坐标确实进入请求；候选不进正文，采用后进入原锚点，第二版替换后可切回历史，两个正式图片和配方文件存留，全程只有两次请求，历史切回没有第三次。该用例的文本分析是本地测试替身，没有真实收费请求。

续轮将该用例升级为磁盘 Room：关闭并重开数据库、重新读取会话 JSON、重建服务后，正文图、历史版本、配方和阅读授权位置全部保留，恢复不生成新请求。模拟保存 REQUESTING 状态后再次重建服务，恢复为 UNKNOWN/INTERRUPTED，直接生成和重画均被拒绝，原已采用正文图仍在，请求数仍为 2。集中回归再次 30 套 121 项全过，最新证据为 `recovery-feature-validation.log`、`recovery-feature-junit/` 和 `recovery-feature-summary.txt`。未修改生产代码，APK 与上述校验和一致；这不是实体手机杀进程或旧工作台失败已修复的证据。

## 目标完成核对

| 要求 | 当前证据 | 结论 |
| --- | --- | --- |
| A/B/C 真实接入总控 | 三份路交接、宿主 Runtime/ViewModel、121 项集中回归；不以路内测试替代整合测试 | 完成 |
| 世界书与角色公共适配 | Runtime 构建真实已读角色/锁定外貌/服装/规则快照，世界书本地附件、Host 映射、角色保护回归 | 完成 |
| 导航与正文入口 | MoReadApp 注册 readerIllustrationNavigation；ReaderScreen 传递选段与已有图片入口；ReaderIllustrationSelection 原文锚点回归 | 完成 |
| NovelAI 分析、冻结、生成、采用 | Planner 的阶段和输入测试；真实客户端 ZIP/Room/服务链路字段与正文引用回归 | 完成，真实收费质量未测 |
| 旧新队列互斥 | 媒体、封面与设置真实发图入口共用 ImageGenerationSerialGate；旧路由集成峰值 1、取消释放锁测试 | 完成 |
| 纸墨界面与错误/空/恢复交互 | Host 实际截图与按钮回归、C 状态/窄屏/暗色截图、世界书编辑截图 | 完成本地组件验收，手机触控未测 |
| 镜头、重画历史与恢复可靠性 | 有序离散选段、采用/版本切回、磁盘重开与 UNKNOWN 禁止重发、待采用真实引用核对回归 | 完成本地流程验收，系统杀进程未测 |
| 验证与独立实验 APK | 构建成功、包名/标签/Provider/v2签名/哈希；121 项集中回归通过；全量 6 失败原样记录 | 实验交付完成，不称全量绿色 |
| 无越界操作 | 本轮仅总控工作树，未提交/推送/发布/安装/调用真实付费服务；不添加 ComfyUI | 遵守 |

本地实验交付与有证据的核心优化达到本轮验收边界。剩余是报告中明确的旧回归风险及用户手机/真实服务验收，不能把禁止进行的收费或设备测试写成已经通过；也不以无限添加功能代替验收。

此前受影响定向回归 122 项中 121 通过，仅上述旧工作台 SQLite 用例失败。实际两份私人世界书附件的本地结构兼容测试已执行且通过，未将正文或凭据复制进仓库。最终新功能集中验证证据为 `feature-validation.log`、`feature-junit/` 和 `feature-summary.txt`；全量的六项失败保留在独立 `full-junit/`，未被定向成功覆盖。

治理检查仍有既有 `ImageStudioVisualTest.kt` 564 行超过 524 行基线的问题，本轮没有修改该文件。差异空白检查通过。所有 Gradle 验证均通过项目脚本，在共享命名锁中串行运行；没有调用真实收费文本或生图服务。

证据目录：`dist/verification/nai-experiment/20261215/`。包含全量/定向 JUnit、日志、退出码、包信息、签名、校验和和截图。截图来自实际 Compose 组件的 Robolectric 渲染，使用合成数据，既非概念生图，也非真实手机或供应商出图。

## 界面证据

正文选段进入实际宿主页：

![真实宿主页：离散原文、规则与角色摘要](../../dist/verification/nai-experiment/20261215/screenshots/host/host-discrete-reader.png)

世界书规则编辑：

![世界书规则编辑窄屏](../../dist/verification/nai-experiment/20261215/screenshots/worldbook/narrow-rule-editor.png)

镜头版本页（合成夹具）：

![镜头与重画版本](../../dist/verification/nai-experiment/20261215/screenshots/pages/shot-versions-light.png)

## 范围与剩余风险

- 未做真实文本分析/NovelAI 付费请求，因此不能承诺真人物一致性、出图质量、服务可用性或真实计费效果。
- 未做手机安装、长期后台或 Android 杀进程验收；不会承诺被系统结束后继续后台生图。
- 自动整章拆镜、跨章自动 DNA 提取、全书批处理、封面工具、EPUB、参考图/Vibe 和 ComfyUI 均不属于这次交付。
- 世界书需要显式映射阶段/变量；并非完整执行酒馆世界书脚本的替身。
- 所有改动保留在总控实验工作树，未提交、推送或发布；原版主目录和 A/B/C 来源工作树未修改。

下一步以用户在独立实验包中的短书流程反馈为依据修复问题；优先处理实际安装/交互阻塞与来源明确的恢复问题，再评价真实生图表现，避免继续添加未验收功能。
