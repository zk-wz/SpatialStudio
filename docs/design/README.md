# 产品设计与架构

[文档地图](../README.md) · [四层架构与源码](ARCHITECTURE.md) · [操作指南](../guides/README.md) · [实施计划](../plans/README.md)

第一次读，先看[把一扇编辑器窗口从系统桌面搬进沉浸空间](ARCHITECTURE.md)。这里描述目标体验、协作边界与验收条件，不把设计目标当作已交付功能。具体版本的运行结果见[实验记录](../evidence/README.md)。

## 按四层体系阅读

| 层次 | 设计对象 | 阅读入口 |
| --- | --- | --- |
| 应用 | 应用生态（Application Ecosystem） | [入口与应用属性](../../AppCenterServer/apps/APP-ATTRIBUTES.md) · [应用窗口缩放](desktop/APP-WINDOW-RESIZE.md) · [软件兼容范围](../work/apps/README.md) |
| 空间呈现 | 共享空间（Spatial Window） | [容器和窗口身份](../engineering/window/CONTAINERS.md) · [应用、窗口和设置](desktop/experience/README.md) |
| 空间呈现 | 沉浸空间（Spatial Shell） | [桌面架构](desktop/shell/README.md) · [弧形穹幕](desktop/FREE-CANOPY-WORKSPACE.md) · [无限多轨](desktop/MULTI-TRACK-WORKSPACE.md) · [桌面物品](desktop/objects/README.md) |
| 公共系统 | 空间图形系统（Spatial Graphics） | [合成与窗口关系](../engineering/wayland/WINDOWS.md) · [绘制与驻留](../engineering/immersive/RENDERING.md) · [图片复用](platform/IMAGE-DECODE-REUSE.md) |
| 公共系统 | 空间交互系统（Spatial Interaction） | [输入法、键盘与手势](input/README.md) · [遮挡和命中](../engineering/immersive/OCCLUSION.md) |
| 公共系统 | 基础服务（Spatial Services） | [安装要求](platform/APP-CENTER-INSTALL-REQUIREMENTS.md) · [目录更新](platform/APP-CENTER-OTA.md) · [文件与媒体](../engineering/window/MEDIA-FILES.md) · [公共服务](../engineering/runtime/LAUNCH.md) |
| 底座 | Linux 运行底座（Spatial Runtime） | [装载与执行](platform/runtime/README.md) · [用户与权限](platform/GUEST-IDENTITY.md) |
| 底座 | 空间能力底座（PICO Spatial SDK） | [窗口与场景的关系](ARCHITECTURE.md#第二层两种空间呈现) · [场景生命周期](../engineering/immersive/STAGE.md) |

## 读专题时

- [桌面与窗口](desktop/README.md)分开写用户操作、系统责任和实施映射。`Shared` / `Full` 指平台的空间状态；`Stage` 或 `WindowContainer` 是具体容器，不是另一组架构层。
- [输入与手势](input/README.md)区分编辑目标、输入设备、手势意图和桌面动作。输入与画面必须使用相同的几何状态。
- [运行环境与交付](platform/README.md)区分 APK、Linux 环境、应用合集和在线目录，不假设它们同步升级。

更新设计后，让相应的[实施计划](../plans/README.md)指到确切章节。历史方案只说明当时为何那样设计，未决问题和完成情况分别在[维护清单](../work/README.md)和[当前进展](../progress/progress.md)维护。
