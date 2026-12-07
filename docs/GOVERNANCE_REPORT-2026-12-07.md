# MoRead 治理整改记录（2026-12-07）

适用版本：1.28.0 / versionCode 125 / Room 42。本轮治理修改文档、测试入口、设备测试和 CI；未修改产品实现或数据库结构。历史发布记录中的结果仍是各自发布时的记录。

## 文档与测试入口

- 将失效的 1.24.1 下一轮计划移入 [archive](archive/NEXT_ITERATION_PLAN-1.24.1.md)，标明历史用途。
- [CODE_MAP](CODE_MAP.md#8-构建与回归验证) 更新 Room 版本、工作台导航、测试分层与 CI 覆盖；[AGENT_HANDOFF](AGENT_HANDOFF.md) 明确最新快照优先，旧快照待办不作为当前任务。
- `scripts/test.ps1` 支持一个或多个 `-ClassPattern`，将每个模式传为独立的 Gradle `--tests`；`-All` 与筛选互斥，保留其他 Gradle 参数及退出码。
- 局部 JVM 快测已实际执行：`ReaderTapZonesTest` 5 项与 `ReaderViewModelPersistenceTest` 17 项，共 22 项通过，约 22 秒。开发途中优先缩圈，全量测试与打包在收尾统一执行。

Windows 命令从仓库根目录运行，并准备 JDK 21、Android SDK 和本地 SDK 配置；含中文路径使用包装脚本：

```powershell
.\scripts\test.ps1 -ClassPattern '*ReaderTapZonesTest','*ReaderViewModelPersistenceTest' --console=plain
.\scripts\test.ps1 -All --console=plain
.\scripts\gradle.ps1 :app:connectedDebugAndroidTest --console=plain
```

设备定向筛选使用 instrumentation 参数，不使用 JVM 的 `--tests`：

```powershell
.\scripts\gradle.ps1 :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.mozhi.reader.feature.reader.ReaderInputDeviceTest' --console=plain
```

## 设备测试修复与 CI

首次完整设备回归暴露 10 项失败，已按根因修复测试：

| 根因 | 整改 |
| --- | --- |
| 三个历史迁移 fixture 遗漏历史 schema 必填列 | 补齐 INSERT 值；保留迁移后的业务断言 |
| ShelfCollectionDaoTest 从 v22 升级只注册一个迁移 | 注册完整 22→42 链；保留旧库起点和 DAO 断言 |
| 滚动恢复测试依赖一次手势的屏幕距离 | 在保留真实双向手势与边界测试后，把恢复 anchor 设在文档内部 |
| GPU 像素断言忽略采样误差与合法装订侧阴影 | 颜色容差 2；使用固定黑灰参考条，按 shader 合法亮度范围核验；保留方向、透明度与几何断言 |
| 词典弹窗没有真正退出，以及 API 35 触摸模式下导航键的首个 DOWN 被系统消费 | 词典关闭回调现在移除弹层并等待 View 脱离窗口。按键测试读取目标窗口触摸模式，在触摸模式时临时切到键盘模式后经 UiAutomation 注入真实 DOWN/UP，最后恢复原模式；保留注入结果、录制标签和绑定值断言，不增加固定 sleep |

单独通过后，词典与按键测试组合仍能复现 Page Down 丢失。实验发现输入注入时目标窗口仍处于触摸模式；调用 `Instrumentation.setInTouchMode(false)` 后，组合测试稳定通过。API 35 的 `ViewRootImpl.checkForLeavingTouchModeAndConsume` 会消费用于退出触摸模式、建立焦点的首个导航键 DOWN，正好解释录制器只观察到 UP。最终 `ReaderInputDeviceTest` 在键盘输入模式下验证真实窗口按键录制和绑定；本轮不据此宣称产品已覆盖触摸模式下首个导航键。临时产品日志已移除，产品文件未改动。

新增 `.github/workflows/android-device-tests.yml`，在 API 35 x86_64 无头模拟器运行完整 `connectedDebugAndroidTest`，失败时保留诊断。常规 Android CI 和发布流程复用该任务；发布签名构建必须等待同一 tag/ref 的设备测试成功。

验收结果：API 35 模拟器完整设备回归共 62 项，60 项通过、2 项按运行条件跳过、0 项失败；结果包含 `ReaderInputDeviceTest` 两项。三份 workflow 已通过 actionlint；独立只读审查核验迁移 fixture、迁移注册、脚本参数与发布门禁。本地验证不代表 GitHub Actions 已实际运行，当前尚未推送。

标准 Debug 设备套保留两个原有条件跳过：

- `realEpubFixturesImportWithReadableTextAndCompleteLayouts`：需向设备提供合法可访问的真实 EPUB 目录，并配置 instrumentation 参数 `importFixtures`。
- `hundredBookWorkManagerQueueCompletesInBackground`：需使用 `-PmoreadQaDebug=true` 的独立 `.qa` 包，避免在普通应用书库中运行百本后台导入。

本轮没有提供这些条件，不能将两项记为通过。既有 1.28.0 全量 JVM 记录为 2,884 项（2,866 通过、18 项可选本地材料跳过）；本轮未修改产品代码，未重复该全量 JVM 套。

## Git 与分支

当前目录已恢复为本地 Git 仓库，分支为 `codex/recovery-1.28.0`。可信基线来自核实过的公开 `origin/main`：1.6.0 提交 `c95ee3d9ef4455b4d22b7f3ec92e3d88bd3ca503`。初始化、获取基线后使用 mixed reset 保留所有现有文件，1.28.0 与基线的差异仍为未提交修改。

远端只发现 main 和截至 1.6.0 的历史 tag，尚未找回 1.6→1.28 中间提交；该恢复不能替代缺失的发布历史。Git 显示的数百项差异主要是既有版本演进，不能全部算作本轮治理改动。

| 位置 | 状态 | 建议 |
| --- | --- | --- |
| 当前 MoRead / `codex/recovery-1.28.0` | 包含现有 1.28.0 与本轮治理，尚未提交 | 先核对并保存本地恢复快照，再按业务模块整理后续提交；发布前通过 PR 审核 |
| `../_research/MoRead` / main | 独立、干净的 1.6.0 浅克隆，单工作树 | 保留为恢复来源；没有已证实需要清理的分支 |

本轮没有提交、推送、合并、删除分支或移除旧副本。

## 收尾记录

- 完整设备套：62 项，60 通过、2 跳过、0 失败；API 35 AVD `KeyNest_API35`。跳过项及所需条件见上文。
- JVM 定向快测：22/22 通过。既有 1.28.0 全量 JVM 记录：2,884 项，2,866 通过、18 项可选本地材料跳过；本轮未改产品代码，因此未重跑。
- 文档相对链接审计：71 份文档，0 个失效相对链接。
- actionlint：三个 Android workflow 通过。
- 本轮独立只读审查：PASS，无 Must Fix / Should Fix。
- 可复查的设备套 XML、HTML 报告和 logcat 留存在 `dist/verification/governance-2026-12-07/device-final/`。GitHub Actions 尚未运行；没有提交或推送。
