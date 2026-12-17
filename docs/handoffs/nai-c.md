# NAI C 路交接

## 当前状态

- 日期：2026-12-15
- 分支/HEAD：`feature/nai-c-ui` / `f5ba94cf1930be57cd8f69f937891039b8b7061c`（本轮未提交）
- 目标：纸墨 Compose 配图页面与实验版安装、更新隔离底座。
- 已完成：独立 applicationId、双语应用标签；原版更新检查/下载/安装阻断；无状态页面、UI DTO 与回调；中文/英文专用字符串；状态、截图和更新隔离测试。
- 验证：共享 `Local\MoReadNaiValidation` 锁内定向测试 14 项通过；`assembleDebug` 成功；APK 包名、标签、Provider authority 与 Android Debug 签名已核验；`git -c core.safecrlf=false diff --check` 通过。
- 治理脚本未运行：当前 PowerShell 找不到 `py` 命令。
- 未提交内容：本任务文件和准备阶段已有的 `docs/plans/nai-parallel/`、`docs/plans/novelai-worldbook-rebuild.md`；保留原样。
- 限制：未安装，未做设备共存验收；未构建 performance/release；未接总控公共导航、正文、A/B 数据或真实生成服务。
- 下一步：总控将 A/B/角色库状态映射到 C DTO，并接入公共入口；集中集成回归后再按总控安排验收。

## UI 接口

入口组件：

- `IllustrationReaderSheet(state, actions, onDismiss)` / `IllustrationReaderPanel(state, actions)`：正文短面板；打开规则、角色、设置、分镜及显式分析意图。
- `IllustrationStoryboardPage(state, actions)`：有序镜头、缺项、状态、续画明确未开始项及暂停意图。
- `IllustrationShotPage(shot, actions)`：大图、同镜头版本、冻结的实际发送字段、审核失效、重画与采用意图。
- `IllustrationCharactersPage(state, actions)`：已有角色、锁定外貌、服装档案、本场穿着。
- `IllustrationSettingsPage(settings, rules, notices, actions)`：既有 NovelAI 方案摘要、高级参数折叠、规则告警及打开规则页意图。

类型全部位于 `com.mozhi.reader.feature.illustrationv2`，不依赖 A/B 包。总控按映射建立 state，向统一的 `IllustrationActions` 实现回调。例如：

```kotlin
val panelState = IllustrationReaderState(
    sourceExcerpts = authorizedExcerpts,
    castSummary = "沈棠 · 深灰外套",
    rules = IllustrationRulesSummary(title = worldbookTitle, warnings = unresolvedRules),
    settings = existingNaiSettings,
    analysisAllowed = canAnalyze
)
IllustrationReaderPanel(panelState, illustrationActions)
```

回调涵盖 `onAnalyze`、`onReview(shotId)`、`onGenerate(shotId)`、`onAdopt(shotId, versionId)`、`onResolveUnknown(shotId)`、角色/外貌/服装选择、暂停/续画和打开规则页意图。生产页面不持有生成网关，不伪造候选或成功结果。`IllustrationShotUi` 的 `canGenerate` 要求配方审核当前有效，未知结果不能自动重发；采用要求选中且存在的资产。

## 变更范围

- 隔离与更新：`app/build.gradle.kts`、`core/update/AppUpdateInstaller.kt`、`core/update/AppUpdateRepository.kt`、`core/update/UpdatePreferencesStore.kt`、`feature/settings/AppUpdateUi.kt`、中英文 `strings.xml`。
- 页面：`feature/illustrationv2/IllustrationUiState.kt`、`IllustrationUiComponents.kt`、`IllustrationReaderPanel.kt`、`IllustrationStoryboardPage.kt`、`IllustrationShotPage.kt`、`IllustrationCharactersPage.kt`、`IllustrationSettingsPage.kt`。
- 字符串：`app/src/main/res/values/illustration_v2_strings.xml` 与 `values-en/illustration_v2_strings.xml`。
- 测试：`NaiUpdateIsolationTest.kt`、`IllustrationV2StateTest.kt`、`IllustrationV2VisualTest.kt`、`IllustrationV2TestActions.kt`。

## 验证证据

命令均在共享验证锁内由子 `pwsh.exe` 执行，使用 JDK 21、Android SDK `D:\Android\Sdk`、Gradle 缓存别名 `C:\gradle-home` 和离线依赖：

- `:app:testDebugUnitTest --tests '*IllustrationV2*Test' --tests '*NaiUpdateIsolationTest' --offline --no-configuration-cache --max-workers=1 --console=plain -PmoreadTestForks=1`：BUILD SUCCESSFUL。`IllustrationV2StateTest` 4 项、`IllustrationV2VisualTest` 8 项、`NaiUpdateIsolationTest` 2 项，共 14 项通过，0 失败/错误/跳过。
- `:app:assembleDebug --offline --no-configuration-cache --console=plain -PmoreadTestForks=1`：BUILD SUCCESSFUL。
- `git -c core.safecrlf=false diff --check`：通过。
- `py -3 scripts/check_governance.py`：未运行；`py` 在当前环境不可用。
- 实际截图在 `app/build/outputs/nai-c-visual/`：`reading-panel-light.png`、`storyboard-light.png`、`storyboard-second-shot.png`、`shot-stale-review.png`、`shot-versions-light.png`、`shot-unknown-result.png`、`character-outfit-dark.png`、`settings-warning-light.png`、`storyboard-empty-error-narrow-dark.png`、`reading-empty-disabled-narrow.png`。截图测试覆盖浅色阅读/分镜/单镜头/设置、暗色角色页、窄屏空状态与错误、审核失效、禁用分析以及未知结果不可重发。
- APK：`app/build/outputs/apk/debug/app-debug.apk`，SHA-256 `B14A571E95B033AC79BCA2EB2E021EBBE29F6831F9D9A16AA97125A6D6AB58AC`。`aapt dump badging` 显示包名 `com.mozhi.reader.novelai`、中文标签“墨知·智绘实验版”、英文标签“MoRead NAI Preview”；FileProvider authority 为 `com.mozhi.reader.novelai.fileprovider`，Android Debug v2 签名校验通过。APK 构建核验不能替代实体安装与共存验证。

## 接线边界与风险

- 此路未改 `MoReadApp.kt`、`ReaderScreen.kt`、公共导航、DI，也没有注册页面入口；总控负责公共接线与状态映射。
- 人物、规则集、NovelAI 方案、分镜及资产都来自外部 state；页面自身不建立数据库，不读人物 DAO，不调用联网或收费生成 API。
- applicationId 的默认 debug、performance、release 构建均以 `com.mozhi.reader.novelai` 为基础，debug QA 可附加 `.qa`；Manifest Provider authority 使用 `${applicationId}`。
- 本轮只构建 debug。未验证 performance/release 产物；未签发布密钥、安装设备、发布或调用真实收费服务。
