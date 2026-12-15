# NAI B 路交接

## 当前状态

- 日期：2026-12-15（Asia/Shanghai）。
- 分支：`feature/nai-b-generation`；起点/HEAD：`f5ba94cf1930be57cd8f69f937891039b8b7061c`。
- 本轮仅新增 B 专属包、对应测试及本文；总控准备文档保持原样。未提交、推送、安装、打包发布或调用真实收费服务；未新增依赖。
- 已实现真实文本规划包装、逐阶段规则、冻结审核、手选有序多镜头、B 内串行生成、候选采用、新版本重画、暂停/取消/进程中断恢复与私有 JSON 状态存储。公共 DI/UI/导航/旧新队列互斥未接线。
- 定向测试已完成：4 套 19 项 XML 均为 0 失败/错误/跳过；Gradle daemon 明确记录 `BUILD SUCCESSFUL in 1m 12s`。外层命令管道随后未正常退出且没有输出，已停止外层等待，不影响已经结束的 Gradle build/JUnit 报告。

## 文件与入口

生产文件（相对仓库根）：

- `app/src/main/java/com/mozhi/reader/ai/illustrationv2/GenerationSession.kt`：中性输入、规则阶段、授权边界、角色快照、镜头、版本、资产、冻结配方和状态 DTO。
- `app/src/main/java/com/mozhi/reader/ai/illustrationv2/NovelAiSessionPlanner.kt`：真实 `IMAGE_PROMPT` 客户端规划、模型输出校验、逐阶段编排、RecipeAssembler、指纹与可修复输入问题。
- `app/src/main/java/com/mozhi/reader/ai/illustrationv2/NovelAiSessionGateway.kt`：真实现有工厂/媒体服务/插图仓库适配；非测试假网关。
- `app/src/main/java/com/mozhi/reader/ai/illustrationv2/SessionGateway.kt`：可替换边界、`SessionEnvironment` 与动作映射。
- `app/src/main/java/com/mozhi/reader/ai/illustrationv2/IllustrationSessionService.kt`：显式分析/审核/编辑、串行 runner、暂停、采用、重画和恢复。
- `app/src/main/java/com/mozhi/reader/core/illustrationv2/GenerationSessionStore.kt`：schemaVersion=1，进程内锁、临时文件 fsync/原子替换、上次快照与损坏隔离/告警。
- `app/src/main/java/com/mozhi/reader/core/illustrationv2/IllustrationSessionRepository.kt`：显式镜头分组、有序创建、原子更新、快照替换及历史保留。

测试文件：ai 包内 `SessionTestFixtures.kt`、`NaiSessionPlannerTest.kt`、`NaiSessionRunnerTest.kt`、`NaiSessionGatewayTest.kt`，core 包内 `NaiSessionStoreTest.kt`。所有文件仅使用临时目录或隔离替身，不读取用户书库/凭据，不进行真实模型/生图请求。

## 总控调用样例

以下代码放在总控所属装配位置，不要复制到三路共享文件；`input` 必须由当前真实正文、A 快照、角色库与方案映射构造。

```kotlin
val gateway = NovelAiSessionGateway(aiClientFactory, aiMediaGenerationService, illustrationRepository)
val fingerprint = gateway.configurationFingerprint(selectedSchemeId)
val store = GenerationSessionStore(File(context.filesDir, "nai-sessions/sessions-v1.json"))
val repository = IllustrationSessionRepository(store)
val service = IllustrationSessionService(repository, gateway, SessionEnvironment { saved ->
    SessionValidity(
        input = rebuildCurrentInput(saved),
        anchorValid = validateCurrentAnchors(saved)
    )
})
val session = repository.create(input.copy(configFingerprint = fingerprint), manuallyOrderedPassageGroups)
val shot = session.shots.first()
val review = service.analyze(session.id, shot.id)
service.approve(session.id, shot.id, review.frozenPrompt!!.fingerprint)
service.generateApproved(session.id, listOf(shot.id))
val finished = repository.get(session.id).shots.first()
val formal = service.adopt(session.id, shot.id, finished.activeVersionId!!)
```

`rebuildCurrentInput` / `validateCurrentAnchors` 是总控必须实现的映射示意，不是本路已有 API。不得直接返回持久化旧输入伪装实时检查。`configurationFingerprint` 只解析本地配置/已有凭据，不发网络。

启动后显式 `service.recover()`，向 UI 展示返回的持久化损坏告警；读取使用 `store.load()` / `repository.get()`。本路没有 Flow/UI State：总控在调用后刷新、运行时映射进度。`preview()` 只读存储，不调用模型或配置解析；`mayGenerate` 仅描述保存状态，真正操作仍强制实时检查。

## 输入、审核与规则语义

- `SelectedPassage` 的 UTF-16 `[startOffset,endOffset)` 必须对应完整原文；同章离散列表不补中间文字。`groups` 是用户选定顺序，一个组是一个镜头，不做整章拆镜；各选段不能重复分配。多选段输入必须提供每条选段稳定锚点，落图使用该镜头最早选段锚点。
- 授权使用 `authorizedChapterIndexes` + `authorizedEndOffsets`，角色快照也须携带来源章节/结束坐标；正文 hash、授权、角色、规则全文/顺序/源开关、方案及其指纹都参与会话输入指纹。
- A→B 映射应逐条保留 `RuleEntry`：id/title/sourceEnabled/stage/text/unresolvedVariables/required/unknownFields；保留规则集 id/version/fingerprint/warnings。禁用源条目不注入，未支持可选规则展示告警，必需未支持/未解析变量阻断。
- `PLANNING` 进入显式文本分析的 system 指导；`CHARACTER` 作为角色指导并进入独立角色字段；`POSITIVE` / `NEGATIVE` 在配方组装之后注入对应最终字段。不会把全部规则塞给旧 taskInstruction。
- 规划只发送镜头选中的离散正文和中性角色快照；不查询人物 DAO，不写锁定外貌。模型需把中文外貌/服装忠实翻译为英文 tags；程序校验角色 key 与必填译文，不保证翻译语义绝对正确，必须由审核页展示原始中性值与最终字段供用户确认。
- 冻结正向/负向/角色字段、尺寸、具体 seed、步数/采样器/scale、角色中心和完整 recipe。发送前检查媒体服务实际 Request audit 与冻结值；`imageGenerationForRequest` 关闭旧固定前后缀。首版拒绝参考图/Vibe 和非 NovelAI 原生协议；不适配 ComfyUI。
- 底层会清理的重复 tags、非规范空白/非英文符号直接阻断，避免审核内容与发送内容不同；需整理规则/英文 tags 后重新分析或在 REVIEW 用 `editPrompt()` 编辑，再重新审核。编辑本身不调用模型。

## 状态、资产和恢复

- `UNANALYZED → REVIEW → APPROVED → QUEUED → REQUESTING → CANDIDATE → ADOPTED`；另有 FAILED/PAUSED/UNKNOWN/ANCHOR_EXPIRED。`actions()` 给 C 映射意图；采用待核对时只给 `RECONCILE_ADOPTION`，不能当成生成未知重复重发。
- `generateApproved(sessionId, shotIds)` 只接受用户明确选择的已审核/暂停项，按保存镜头 order 串行，不受调用方 id 顺序改变；已有成功候选不会自动重发。
- 暂停只阻止后续。请求前持久化 REQUESTING；发送后异常/取消/进程重启为 UNKNOWN。剩余未开始项 PAUSED，可明确续画。只保证 B 内所有 service 实例串行，不保证旧队列或全应用互斥，不保证 Android 杀进程后后台继续。
- UNKNOWN 必须人工核对。生成未知可 `confirmUnknownNotCompleted(..., true)` 转 FAILED，再 `redraw()` 创建新版本、分析、重新审核、明确生成；不会复用旧请求自动收费。
- 候选不会自动入库；采用通过 `keepStudioCandidate(replace=...)`，只替换当前正文引用，复用原仓库保留历史/共享引用。返回正式 path/id 写回版本，不再持有被清理的候选源。
- 每个镜头 id 稳定，重画新增 `ShotVersion(parentVersionId=...)`；旧版本资产保留。旧输入快照候选不能直接采用。已有正式历史版本重新切回采用目前明确阻断，避免现有接口重复插入图库；最小扩展见下节。
- 采用前记录 `adoptionPendingVersionId`。采用中断不自动再入库；总控从正式图库找出相应资产，显式调用 `resolvePendingAdoption()`，由网关核对 recipe、正式资产和当前正文引用（含 legacy 首次采用引用）。无法确认时保持 UNKNOWN，不虚报失败后自动重试。
- JSON 损坏保留 `.corrupt-*`，有 `.bak` 则恢复；所有未完成版本转 UNKNOWN，告警写入修复文件以免下一次读取消失。未知 schema 不覆盖。历史文件丢失也要求人工核对。

## 未接线及最小公共补充

1. 总控提供 A/C 显式 DTO 映射、真实 SessionEnvironment、正文 hash/稳定锚点校验、授权与角色来源、私有 JSON 路径、DI/生命周期/UI/导航。开分析/生成前展示费用语义，开发期间勿调用真实收费服务。
2. **旧队列 + 新 service 的全局互斥必须由总控接入后才能双入口开放。** 当前 companion Mutex 仅覆盖 B。
3. 正式历史版本切回需要公共仓库提供“当前单个正文引用切换到已存在正式资产”的事务 API；不得用 keepStudioCandidate 重新入库或删除旧正式图。适配后可扩展 `SessionGateway.adopt` 的正式资产分支，本路没有越界改旧仓库/DAO。
4. 采用失败且确认为未入库时，本路暂时不提供清 pending 的快捷按钮，以免误重复入库；总控可补事务操作标识/可证明未提交的查询接口后提供安全释放。仅凭客户端异常不能认定数据库未提交。
5. 原服务 `validateRecipe` 仍校验公共人物知识库：总控须确保绑定的是现有已审核角色/外貌，不能把 B 翻译结果绕过审核写 DAO。
6. 完整回归/打包、设备安装共存验证留总控；本路未做 UI 或设备验收。

## 验证记录

- 所有 Gradle 尝试均使用 `Local\MoReadNaiValidation` 命名 Mutex；脚本通过子 pwsh 调用。未并行运行 Gradle。
- 初次系统默认 Java 11：`Gradle requires JVM 17 or later to run. Your build is currently configured to use JVM 11.`；使用已有 `C:\android-cli\_jdk\jdk-17.0.21+9` 和 `D:\Android\Sdk` 临时环境，不改系统配置。
- 默认 `GRADLE_USER_HOME=D:\C盘迁移\gradle` 的初轮生产/测试编译通过，但执行器报 `java.lang.ClassNotFoundException: worker.org.gradle.process.internal.worker.GradleWorkerMain`，最终 `:app:testDebugUnitTest` exit 1；该轮还发现脚本参数未按预期筛选，未据此宣称通过。
- 最终改用已有英文缓存 `-g C:\Users\ze233\.gradle`、offline、1 fork、2 workers，显式 `-GradleArgs` 传参：4 套 19 项（gateway 3、planner 6、runner 7、store 3），JUnit `failures=0 errors=0 skipped=0`；Gradle daemon 日志 `BUILD SUCCESSFUL in 1m 12s`，JUnit 报告时间 2026-12-15 01:48。外层 PowerShell 的日志重定向/输出包装在 Gradle 已成功退出后仍挂起；停止外层 wrapper 后共享锁释放。未让此结果替代总控完整回归。
- `git.exe -c core.safecrlf=false diff --check` exit 0；新增未跟踪 Kotlin 文件额外尾随空白扫描 PASS。
- `C:\Users\ze233\.local\bin\python3.12.exe scripts/check_governance.py`：失败于存量范围外文件 `app/src/test/java/com/mozhi/reader/feature/illustration/ImageStudioVisualTest.kt: 564 lines exceeds 524; split the file or reduce it`，未越界修改。B 新文件均低于 500 行。
