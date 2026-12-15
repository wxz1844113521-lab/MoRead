# 智绘 A 路交接：世界书

## 当前状态

- 日期：2026-12-15
- 分支/HEAD：`feature/nai-a-worldbook` / `f5ba94cf1930be57cd8f69f937891039b8b7061c`
- 目标：交付冻结契约中的世界书忠实导入、私有存储、生效预览和独立规则页。
- 状态：A 路实现与定向测试完成；未提交、未推送、未安装、未发布，未调用真实收费服务。

## 已完成

- `app/src/main/java/com/mozhi/reader/ai/worldbook/WorldbookModels.kt`：保留源 JSON、源顺序、原始条目字段及源启用状态；定义中性阶段与 `EffectiveWorldbookSnapshot`。
- `app/src/main/java/com/mozhi/reader/ai/worldbook/WorldbookParser.kt`：解析数字键 `entries` 对象并兼容数组；启用状态只按 `disable` 解析；未知顶层字段、条目字段、未知键与原始内容均保留。脚本和附件字段只保留，不执行。
- `app/src/main/java/com/mozhi/reader/ai/worldbook/WorldbookEffectiveEngine.kt`：本地双花括号变量替换、未绑定阻断、显式阶段映射和条件条目常驻确认、兼容告警及内容/映射/绑定指纹；单花括号标签保持原样。
- `app/src/main/java/com/mozhi/reader/core/worldbook/WorldbookRepository.kt`：应用私有目录 `filesDir/nai-worldbooks` 中的版本化 JSON；按规范路径跨实例加锁、同步临时文件并原子替换、保留前一版备份，损坏时保留原文件并要求显式恢复。导入不会自动挂载；每本书只挂一份规则集。
- `app/src/main/java/com/mozhi/reader/feature/worldbook/WorldbookScreen.kt`：独立 Compose 页面，输入状态并通过回调表达导入/选择/挂载/开关/映射/绑定/预览/恢复意图；包含空、错误和阻断状态，完整原文、源字段及预览展示。不注册公共导航。
- `app/src/main/res/values/worldbook_strings.xml`、`app/src/main/res/values-en/worldbook_strings.xml`：专用中英文页面资源。
- 定向测试位于 `app/src/test/java/com/mozhi/reader/{ai,core,feature}/worldbook/` 对应目录；覆盖解析、生效语义、文件恢复/并发/原子替换和 Compose 截图。

## 总控接线 API

以 `WorldbookRepository.privateStorage(context)` 创建仓库。仓库同步文件操作应放在 IO dispatcher；总控提供当前 `bookId`、书籍/角色/锁定外貌/本场服装的中性绑定候选，不让 A 读取人物 DAO。

```kotlin
val repository = WorldbookRepository.privateStorage(context)
withContext(Dispatchers.IO) {
    val library = repository.list()
    repository.import(jsonText, displayFileName) // 导入不挂载
    repository.setMounted(bookId, documentId)     // null 表示取消挂载
    repository.setEntryEnabled(documentId, entryId, enabled)
    repository.setEntryStage(documentId, entryId, stage)
    repository.bindVariable(documentId, entryId, variable, value) // null 清除绑定
    val snapshot = repository.preview(bookId, documentId, neutralBindings)
}
```

将状态映射到 `WorldbookScreenState(bookId, library, selectedId, preview, error, bindingChoices)`；在 `WorldbookScreen(state, WorldbookScreenActions(...), onBack)` 中把上述动作接回总控的协程/状态更新。文件选择器由宿主提供 `importWorldbook` 回调。预览仅在全部必需变量绑定、每条启用规则显式映射到非 `UNSUPPORTED` 阶段、条件条目已明确确认为常驻后才允许 `snapshot.canGenerate` 为真。导入、预览本身不触网，也不生成图片。

主要对接类型：`WorldbookRepository`、`WorldbookLibrary`、`WorldbookDocument`、`WorldbookStage`、`EffectiveWorldbookSnapshot`、`WorldbookScreenState`、`WorldbookBindingChoice`、`WorldbookScreenActions`。

## 验证证据

- 已按契约持有命名互斥锁 `Local\MoReadNaiValidation`，在子 `pwsh.exe` 中运行：

  ```powershell
  .\scripts\test.ps1 -ClassPattern '*worldbook.*Test' --console=plain --offline -PmoreadTestForks=2 --max-workers=2
  ```

- 结果：`BUILD SUCCESSFUL in 1m 38s`。JUnit XML 汇总 22 项通过、0 failures、0 errors、0 skipped：引擎 6、真实材料结构检查 1、解析器 4、仓库 6、页面 5。
- 五张实际 Robolectric Compose 截图已生成：`app/build/outputs/worldbook-visual/narrow-rule-editor.png`、`narrow-dark-unresolved-preview.png`、`narrow-empty.png`、`narrow-error.png`、`english-short-window.png`。窄屏规则编辑及暗色未绑定预览已目视核对。
- `py -3 scripts/check_governance.py` 已运行但未通过：既有 `app/src/test/java/com/mozhi/reader/feature/illustration/ImageStudioVisualTest.kt` 为 564 行，超过 524 行上限；本路没有修改该文件。
- 最终定向 Gradle 命令成功；本轮更早一次尝试受 JVM 11 配置和 Gradle worker 缓存路径影响而失败，后续改用 JDK 21 与 ASCII 缓存路径后通过。未做整仓全量测试或打包。

## 未接线 / 限制 / 下一步

- 总控仍需将页面接入导航与书籍状态、文件选择、IO dispatcher 和中性人物/外貌/服装绑定值；公共 DI、导航、ReaderScreen 均未改。
- 规则阶段不根据附件标题推断；首次导入均为未映射状态，需要用户显式选择。酒馆关键词命中、位置、递归、概率、脚本等行为未模拟；未知字段可查看并原样保留。非 `constant` 条目需显式确认作为常驻规则。
- 初次写入前没有历史备份；从备份恢复时会把损坏文件另存保留。`WorldbookParser.encode` 返回原始源 JSON；用户覆盖配置保存在私有库中，原附件不会被改写。
- 两份本机真实附件只读取了结构并做本地材料测试；原文没有复制进仓库或日志。未进行实际安装验证。
- 后续由总控在接线后集中执行完整回归与打包，并检查具体提示阶段映射是否符合实际调用字段。
