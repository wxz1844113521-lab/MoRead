# C：纸墨 UI 与独立安装隔离

先读 `CONTRACT.md`、本工作树 `AGENTS.md`、相关代码地图和本地化说明。方案已定稿，直接实现 C；不等待 A/B 类型，不重新设计整个应用。

## 第一段：先做安装安全底座

- 默认 applicationId `com.mozhi.reader.novelai`，namespace 不变；debug/performance/release 均与原版不同。中文“墨知·智绘实验版”，英文“MoRead NAI Preview”。检查任何旧 applicationId override 不会让实验构建回落原包名。
- 原版更新路径在 repository.check/download 的任何偏好/HTTP/缓存操作前阻断，UI 明示需手动安装实验版，不误报最新。核查 AppUpdateViewModel.init 自动检查及下载/安装可达性，不能只隐藏按钮。
- Provider 跟随 applicationId；核验 APK 包名/标签/provider/签名，不使用旧发布脚本/渠道，不安装手机。只报告构建验证，不声称设备共存通过。

## 第二段：页面交付

独占 feature/illustrationv2 包，定义自己的 UI DTO 与 callbacks，不依赖 A/B 类型、不造生产 fake gateway。复用 MoReadTheme/PAPER、MoReadBottomSheet、MoReadSecondaryPage、MoReadSection、MoReadField。

实现阅读配图短面板、分镜列表、单镜头详情/横向版本、人物外貌/服装/本场穿着选择、生成设置摘要及高级折叠。A 提供世界书完整页，这里只显示规则摘要、未解析告警和打开入口意图。所有动作由总控接真实状态。

阅读页和公共导航不改；提供可嵌入的 stateless 组件与 action/state 样例，不注册新入口。样本只放 Preview/测试，生产页面不能显示假成功。

沿用纸墨暖白/墨黑/朱砂；少量摘要默认可见，参数不要一页堆满。参考 CONTRACT 中四张现有概念图，不重新发明绿色主题。用实际 Compose 截图验收：阅读短面板、分镜页、单图/版本、角色服装、设置，至少包括窄屏、暗色、空/错误/未知结果、审核失效与按钮禁用状态。

## 范围与验证

允许改文件见 CONTRACT；应用名称/更新文案需中英文一致，其余用专用 illustration_v2_strings.xml。不改 ReaderScreen.kt、MoReadApp.kt、Room、公共 DI、依赖目录或 A/B 包，不创建第二套人物/世界书库。

参考 ImageStudioReaderPanelVisualTest、ImageStudioReplaceConfirmTest、NavigationStabilityTest 的截图/交互风格。定向 UI 与更新隔离测试用共享验证锁；构建仅本路底座必要的一次，不跑全量套。旧历史测试结果不能冒充本轮通过。

完成报告 `docs/handoffs/nai-c.md`：UI 入口/DTO/回调、实际截图路径、隔离验证结果、未接线范围、APK 实际属性及未设备验收说明。不提交、推送、发布、安装或调用收费服务。
