# 实机与实验记录

[文档地图](../README.md) · [当前进展](../progress/progress.md) · [软件审核](../work/apps/README.md) · [技术研究](../research/README.md)

按现象查找。每组目录可以直接跳到某次实验；原记录保留当时的固件、版本、方法、失败和未覆盖项。历史命令与诊断配置用于解释结果，不是当前的安装教程。文中的「本轮」「当前」均指该条记录所在的版本。

## 运行、安装与恢复

| 想核对什么 | 原始记录 |
| --- | --- |
| 普通应用权限、PRoot、Wayland 首帧、GPU 和多窗口的最初边界 | [早期设备基线](baseline/README.md) |
| SRT 能运行什么，首次安装后账户、文件所有权和提权是否正确 | [运行时与身份](runtime/README.md) · [sudo](runtime/sudo.md) |
| 设备枚举为什么慢，系统调用或路径转换的对照条件是什么 | [路径查询与运行时对照](tracing/README.md) |
| 旧版如何升级、缓存如何迁移、下载为什么失败、Wine 如何单独安装 | [运行环境与升级恢复](baseline/upgrade/README.md) |
| 安装中断、软件目录、OTA、缓存、本地服务或发布验包 | [安装与供给](distribution/README.md) · [服务端验证](../../AppCenterServer/docs/validation/README.md) |

## 窗口、输入与场景

| 现象 | 原始记录 |
| --- | --- |
| 首页、设置、托盘、最小化、缩放、保存或关闭异常 | [共享空间与系统协作](home/README.md) |
| 沉浸空间进场、环境、透视、便签、桌子和声环 | [场景与小组件](environment/README.md) |
| 多窗口布局、窗口归属、导航、聚焦、模式切换 | [桌面与外壳](desktop/README.md) · [穹幕和多轨](layout/README.md) |
| 遮挡、透明边缘、卡顿、显存和首帧等待 | [场景绘制](scene/README.md) · [缓冲导入](baseline/gpu.md) |
| 标题滚轮调距、射线、指针跟随或拖动跳位 | [指针与拖动](pointer/README.md) |
| 中文候选、虚拟键盘、物理键盘、手势识别或误触 | [输入与手势](input/README.md) |
| 文件传递、保存、选区截图、贴图、跨窗焦点 | [文件与截图](tools/README.md) · [翻译](translation/README.md) |

## 应用兼容

- [办公、文献、图片和建模](office/README.md)：[WPS 输入与弹窗](office/wps.md)、LibreOffice、Zotero、GIMP、Blender。
- [浏览器与视频](browsers/README.md)：Firefox、Chromium 的启动、进程隔离、渲染及解码。
- [终端和开发工具](development/README.md)：Tabby、VS Code、远程扩展和开发助手。
- [通信与远程连接](communication/README.md)：微信启动与花屏、QQ、Discord、Moonlight、Remmina。
- [音视频](media/README.md)：播放器、音频、解码和缓冲传递。
- [游戏与 Wine](games/README.md)：帧率、图形、字体、输入与兼容层。
- [早期交互与版本对照](observations/README.md)：没有单独实验报告的界面反馈、交付条件与机器观察。

## 验收边界

以下编号是旧实验的检索键，不是后续开发顺序。早期记录多用 PICO OS 6.2.0，后续还覆盖 6.3.0 和 6.4.0。固件版本、SDK 依赖版本、工作台版本和运行环境版本不能互相替代。

| 编号 | 已有证据 | 不能从中推出什么 |
| --- | --- | --- |
| G0 | [PRoot 与 Arch glibc 的独立基线](baseline/proot.md) | 不代表 SRT 全部异常与恢复路径通过；看[独立运行时](runtime/README.md)。 |
| G1 | [设备权限与独立容器](baseline/permissions.md)及独立 Surface 基线 | 不是最新正式包的佩戴体验。 |
| G2 | [Wayland 共享内存正确出图](baseline/wayland.md) | 软件路径不证明 GPU 能力。 |
| G3-A / G3-B | [Turnip 与 Zink 的 L1 正确性](baseline/gpu.md) | 连续性能、热、正式签名版和头显观感需独立证据。 |
| G4 | [反向分配与着色器对照](baseline/gpu.md#同一图像的跨驱动交接)证明受控生产者可共享图像，普通客户端仍用 L1 | 目标固件不能直接把既有交换链的线性 dma-buf 导入为图像，通用零拷贝未通过。 |
| G5 | [Debug 多窗口、关闭和模态范围](baseline/windows.md) | 保存、同进程多窗口、系统关闭与重新承载、长稳及正式包仍按场景验收。 |
| G6 | [按需 Xwayland](../work/xwayland.md)已有具体应用的适配记录 | 尚无通用兼容验收，单款软件的结果不外推到整个 X11 生态。 |

发布还需独立核实[来源、签名与恢复](../work/release.md)、[应用审核](../work/apps/README.md)和[性能与共存](../work/performance.md)。后续实验直接放入相关主题，在同一条目里区分观察和推断。
