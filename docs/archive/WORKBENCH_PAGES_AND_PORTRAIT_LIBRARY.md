# 工作台独立页面与角色立绘库 · 实现说明

状态：已在1.28.0/vc125实现并完成本地验收，Room保持42。此文记录本轮最终结构，旧1.27.0“四页签”方案为历史基线。

## 页面结构

```text
工作台首页（选书、项目概况、只读预览）
├─ 章节：范围、整理、准备画面、逐章预览
├─ 角色：当前立绘、资料状态、音色、立绘库
│  └─ 角色立绘库：当前、待确认候选、历史立绘与换装、大图、切换
├─ 画面：章节画面、角色资产、未关联
└─ 任务：运行中、待确认、失败、完成
```

子页面通过NavHost独立注册，使用工作台根页面持有的同一个ViewModel，保留所选书和章节范围。底部主导航只留在首页，返回入口放在子页面顶部。

## 角色库与当前版本

- 以`characterKey`绑定，显示名变化不改变归属；不会依人物列表顺序匹配。
- 当前默认立绘优先读取有效`SPRITE:<characterKey>`使用关系，兼容已有舞台资产。
- 已保存图由现有使用关系（包含历史版本）、舞台基础立绘/换装和已采用任务证据汇总；候选从REVIEW任务读取，未采用前不进入正式资产。
- 切换只允许本书、本角色的正式库内图片，事务退休旧默认引用、添加新引用、更新舞台索引并重新计算实际使用章；旧图片、配方和历史引用保留。
- 清理任务历史不清除库中的历史图片。重新生成通过现有草稿和请求快照提交；删除使用现有影响范围确认流程。

## 任务分区

| 入口 | 包含状态 |
| --- | --- |
| 运行中 | RUNNING、PENDING、PAUSED |
| 待确认 | REVIEW |
| 失败/需要处理 | FAILED、UNKNOWN、BLOCKED |
| 完成/历史 | DONE、DISMISSED，数据库分页读取 |

等待数、队列暂停状态单独提示。重试失败按钮只重试FAILED；UNKNOWN必须逐项确认。暂停停止领取后续任务，已发送请求继续接收。历史清理沿用既有数据保留规则。

## 主要代码边界

- `ui/MoReadApp.kt`：独立页面导航与共享ViewModel作用域。
- `feature/workbench/NovelWorkbenchScreen.kt`：项目概览和四个入口，共用图片、任务、确认组件。
- `feature/workbench/WorkbenchSubpages.kt`：章节、角色、角色库、画面、任务页面。
- `ai/novel/NovelWorkbenchModels.kt`：角色库的稳定标识汇总模型。
- `ai/novel/NovelWorkbenchRepository.kt`：当前立绘切换校验、事务更新与暂停状态读取。
- `feature/workbench/NovelWorkbenchViewModel.kt`：页面状态和用户操作。

[发布说明](releases/v1.28.0.md) · [验收证据](releases/v1.28.0-test-report.md) · [截图](../dist/screenshots/1.28.0/README.md)
