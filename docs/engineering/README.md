# 工程约定

这里按修改对象整理模块边界、实现约束和验收证据。先看负责该行为的模块，再按任务选读；涉及多个模块时，沿同一窗口、会话或事务的所有权查找。路径和命令以仓库根为基准。

[四层架构与代码入口](../design/ARCHITECTURE.md) · [会话、应用与窗口合同](CONTRACTS.md)

## 跨模块入口

| 问题 | 沿哪条路径查 |
|---|---|
| 点击卡片后没有窗口 | [目录与启动](app/STORE.md) → [进程回执](runtime/SESSION.md) → [公共服务](runtime/LAUNCH.md) → [首帧](wayland/WINDOWS.md) → [宿主容器](window/CONTAINERS.md) |
| 调整窗口后点击位置不准 | [宿主输入](window/INPUT.md) → [窗口尺寸与坐标](wayland/WINDOWS.md) → [Wayland 事件](wayland/RENDER-INPUT.md)；Full 还需看[命中几何](immersive/OCCLUSION.md) |
| 关闭窗口或停止会话 | [用户确认](app/LIFECYCLE.md) → [关闭与许可](wayland/WINDOWS.md) → [维护互斥](runtime/SESSION.md) |
| 安装、更新或恢复失败 | [制品检查](../guides/ARTIFACT-VALIDATION.md) → [下载与缓存](app/LIFECYCLE.md) → [补丁执行](runtime/PROVISION.md)或[包事务](app/STORE.md) |

验证项说明所需证据，不表示已通过或已获执行许可。测试须遵守[根协作约定](../../AGENTS.md)与[真机验证次数和窗口预算](../../scripts/AGENTS.md#device-test-and-window-budget)。设备、版本、失败与未证明项查[真机验证索引](../evidence/README.md)。

## 应用外壳

[模块职责与限制](../../SpatialStudio/app/AGENTS.md)

| 任务 | 约定 |
|---|---|
| AppGraph、Shared 首页、空间切换、设置、输入与字体 | [应用装配与管理界面](app/SHELL.md) |
| 应用身份、图标、OTA、启动反馈、安装卸载与错误恢复 | [目录、启动与包事务](app/STORE.md) |
| 下载队列、资源缓存、窗口身份、正常关闭、停止许可与调试范围 | [初始化、窗口与退出](app/LIFECYCLE.md) |

## 运行时监督器

[模块职责与限制](../../SpatialStudio/runtime-supervisor/AGENTS.md)

| 任务 | 约定 |
|---|---|
| SRT 启停、身份、IPC、命令登记、使用权与失联保护 | [会话、进程与维护互斥](runtime/SESSION.md) |
| 启动器、D-Bus、PipeWire、凭据、输入法和文件关联 | [应用启动与公共服务](runtime/LAUNCH.md) |
| PackageService、Guest 文件、GPU 标记、初始化及独立版本链 | [离线供给与补丁执行](runtime/PROVISION.md) |

## 空间窗口宿主

[模块职责与限制](../../SpatialStudio/spatial-window-host/AGENTS.md)

| 任务 | 约定 |
|---|---|
| 注册表、首窗和透明边缘、重建、显示、迁移与关闭 | [空间容器与窗口身份](window/CONTAINERS.md) |
| Shared 键鼠事件、触控板、拖放、IME、焦点和侧栏 | [按键、滚动与输入法](window/INPUT.md) |
| 解码 Surface、画面证据、子窗几何、列表、路径与文件关联 | [播放器与文件选择](window/MEDIA-FILES.md) |
| 截图编辑、保存、贴图、翻译缩放、分离、快捷键与 OCR | [窗口截图与翻译](window/CAPTURE-TRANSLATION.md) |
| 便签、日历、时钟、音响、锁定、工具、接触面与缩放 | [小组件与空间物体](window/OBJECTS.md) |

## 沉浸工作区

[模块职责与限制](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md)

| 任务 | 约定 |
|---|---|
| 入场就绪、线程、Portal、眼高、环境过渡和局部透视 | [Stage、环境与恢复](immersive/STAGE.md) |
| Host 栅格与颜色、尺寸交接、冻结图、资源复用和绘制顺序 | [栅格、首帧与驻留](immersive/RENDERING.md) |
| 交互面、优先级、投影裁剪、遮挡计算和 GPU 遮罩 | [命中、遮挡与羽化](immersive/OCCLUSION.md) |
| 捕获、鼠标、注视、手势模型、底栏、抓点、距离与惯性 | [指针、手势与拖动](immersive/INPUT.md) |
| 模态选中、键盘焦点、翻译、截图和贴图放置 | [业务附件、输入与截图](immersive/ATTACHMENTS.md) |
| 共享拓扑、捕获与预览、模式和总览、无限多轨、阅读锚点 | [管理布局与换位](immersive/LAYOUT.md) |
| 网格与参考框、姿态、推让、菜单层序、课程与验证 | [弧形穹幕](immersive/CANOPY.md) |

## Wayland 合成器

[模块职责与限制](../../native/crates/wayland-core/AGENTS.md)

| 任务 | 约定 |
|---|---|
| 对象身份、尺寸、密度、父子关系、关闭票据和停止屏障 | [Wayland 窗口与关闭](wayland/WINDOWS.md) |
| 缓冲路径、帧节流、弹窗、焦点、滚动、输入法、拖放与剪贴板 | [Wayland 呈现与输入](wayland/RENDER-INPUT.md) |

## 构建与设备脚本

[模块职责与限制](../../scripts/AGENTS.md)

| 任务 | 约定 |
|---|---|
| SBK、配置、原生和 ARM 工具链、资源、Mesa、云构建 | [构建脚本与编译输入](scripts/BUILD.md) |
| Debug 综合检查、进程、libalpm、图形与文件关联 | [主机检查与证据范围](scripts/HOST-TESTS.md) |
| 安装、授权、只读 smoke、日志、窗口与媒体真机基线 | [设备部署与只读检查](scripts/DEVICE.md) |
| 初始化、凭据、包事务、目录核对、文件、截图、侧栏及窗口命名 | [Debug 专项与证据范围](scripts/PROBES.md) |
