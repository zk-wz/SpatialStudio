# 应用目录窗口缩放属性实施 Plan

按[应用目录窗口缩放设计](../design/APP-WINDOW-RESIZE.md)实施。先沿应用配方与 APK 生成的客户端目录传递窗口属性，按真实 Wayland 应用 ID 解析。保持融合版配方的原发布版本与启动参数，不重新制包。

复用[窗口等比放大与渲染分辨率](../design/SPATIAL-SHELL.md#window-aspect-and-render-resolution)契约。Linux 先接收首个自然尺寸和后续客体尺寸事件，再将显示尺寸与渲染尺寸分开。Shared 使用原生窗等比限制与 SurfaceHolder 固定尺寸，Full 改变已提交 Surface 的呈现边界，维持原输入逆变换及实际帧认证。保留现有兼容、父子和应用目录校验。

依据为项目 BOM 6.1.9 的 PICO 窗口等比限制、Android SurfaceHolder 固定像素合同、Wayland xdg-shell 及 Wine 11.21 驱动进程名。目标设备以已有融合版正常出窗证据为基线，本轮按项目约定静态检查、Debug 构建和仅安装，交用户分别验收。

2026-11-18 交付：融合版配置已写入 APK 的客户端目录，启动指令原样保留。Shared 将屏幕宽高变化与固定 Surface 像素分离，Full 通过原已提交 Surface 更新空间大小，普通应用沿原尺寸协商。Debug、模块边界和受影响规格源码编译通过，已保留数据仅安装。游戏未启动，实际交互和像素待用户手测，见[交付记录](../research/wine-capability-delivery.md#融合版等比缩放及固定渲染分辨率)。

2026-11-18 用户操作后的真机复验通过 Shared 外框缩放这一项。外框 1049×623 至 2282×1354，实际游戏 dma-buf 始终 960×540，Host Surface 保持 968×575。Full 和缩放后点击落点仍待验证。[实测记录](../research/wine-capability-delivery.md#shared-space-单次外框缩放实测)。

## 默认以 1080p 启动

2026-11-18 用户观察到游戏内切换 1080p 后重开恢复小分辨率。按[启动默认值设计](../design/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)，在共享启动入口使用的融合版应用配方中把 Unity 启动宽高改为 1920×1080，沿用窗口模式。核对客户端生成的 APK 目录及原发布包版本。Debug 仅安装后，由用户从 SpatialStudio 重新打开并核对实际游戏帧。记录依据见[启动分辨率默认值](../research/wine-capability-delivery.md#融合版-1080p-启动默认值)。

## 切换空间时承接已启动的首窗

2026-11-18 用户在 Full 遇到融合版只出现 Fatal Error。现场同时有两个使用 1920×1080 的进程，首个游戏窗口的请求在模式切换期间得到 `workspace switch in progress`，此后没有对应宿主 Surface，日志仍显示首个进程运行。第二进程仅提交错误窗。按[正式设计](../design/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)修复合成器宿主对切换窗口事件的交接，仍用原请求及代际，保持 1080p。验收目标为目标空间承接同一个游戏首窗，其实际游戏帧可见，验证边界及故障证据见[真机记录](../research/wine-capability-delivery.md#full-切换期间融合版首窗丢失)。

## Shared 固定 Surface 的可见正文

2026-11-18 用户报告 Shared 启动融合版后图像居左上，右下出现大片透明区域。按[窗口尺寸设计](../design/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)，Shared 使用既有真实帧回调取得 Surface 中的可见正文，沿实际布局投影到窗口。指针、输入法及截图处理对应画面区域，保留 Android 固定尺寸 Surface 与原 GPU 提交路径。查验 1080p 首窗、等比拖大和实际点击，见[现场证据](../research/wine-capability-delivery.md#shared-融合版画面缩在左上角)。

最终 Debug 构建、模块边界和规格源码编译通过，已保留数据仅安装。用户实际复验待完成。
