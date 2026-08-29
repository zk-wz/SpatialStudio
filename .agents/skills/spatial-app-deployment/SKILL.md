---
name: spatial-app-deployment
description: 为 SpatialStudio 新增、安装、精选收录、产品化应用或修复共同部署契约时，统一审核软件来源、启动边界、空间窗口呈现、输入、生命周期、安全与真机证据。仅启动、使用或普通排查已经接入的应用、运行既有测试时不要使用。
---

# SpatialStudio 应用接入与部署

把“包能安装、进程能启动、窗口能出现”与“应用已达到产品可部署状态”严格分开。所有应用
共享一套宿主契约，但保留应用声明的自然尺寸、可缩放性、固定对话框和媒体比例等语义；
统一不等于把所有窗口强制成相同尺寸或行为。

## 何时使用

以下工作必须使用本 skill：

- 向测试软件配方、应用目录、APK 资产或 rootfs overlay 增加应用；
- 为应用增加 wrapper、环境变量、desktop entry、启动参数或兼容特判；
- 新增 Android Host Activity、专用 PICO WindowContainer、媒体/图像等独立 Surface 路径；
- 把“未验证”应用提升为“已验证/精选/可发布”，或审核现有应用是否达到该等级；
- 因某个应用暴露共性缺口，需要修改窗口、输入、渲染、生命周期或部署 Gate。

仅运行现有应用、抓取窗口、复现已知故障或执行既有 smoke 时，使用对应调试流程，不要把
本 skill 扩大成普通设备操作仪式。

## 必读资源与路由

- 每次接入、安装或审核都完整读取 [应用共同契约](references/application-contract.md)。
- 只有要声明“已验证/精选/可发布”，或用户要求最终审核时，再完整读取
  [验证与审核矩阵](references/validation-matrix.md)。候选包探索不需要提前跑完整发布矩阵。
- 新增或修改非 launcher PICO container/Activity 时运行
  `python3 .agents/skills/spatial-app-deployment/scripts/check-window-contract.py`。它只检查中央
  frame/圆角字段是否存在真实消费者，是静态漏接线 tripwire，不能代替实际 Surface 验证。
- 涉及 PICO WindowContainer、Surface、空间生命周期或 SDK 能力时同时使用
  `$pico-spatial-sdk`；需要采集 Debug 真机窗口/像素证据时使用 `$spatial-device-debug`。
  两者提供事实与取证方法，不能替代本 skill 的跨模块部署审核。

## 接入流程

### 1. 先声明接入等级

在改动前明确本轮目标，只能选择一个：

- **候选/测试供给**：可在显式测试入口安装，默认不进入产品 rootfs 或精选目录；
- **未验证发现项**：可被安全解析和启动，但 UI 明示未验证；
- **已验证/精选应用**：指定版本和代表性功能已通过共同契约与真机矩阵；
- **Host 产品能力**：随 APK 发布的 Android/PICO 专用路径，必须完成跨层消费审核；
- **Release 候选**：在上述状态之上完成正式签名、静态边界和用户目视交接。

不得因包存在、headless 创建了 `xdg_toplevel`、Debug 窗口出现或单次截图正常而越级。

### 2. 定义问题、证据和停止线

记录目标应用版本、来源、许可证、实际 backend、用户价值、接入方式和会改变路线的未知项。
只调研会影响是否接入或实现方式的问题。候选应用若需要关闭签名、绕过项目 GPU/窗口主线、
依赖系统特权、引入不可接受许可证，或只能以无法隔离的危险 wrapper 运行，应停止产品化并
保持“测试/不兼容”，不能用更多特判掩盖。

### 3. 保持模块边界

- 软件供给和事务属于 PackageService/受控测试配方；目录元数据属于 `app-catalog`；
  结构化启动属于 `runtime-supervisor`；PICO 容器与 Android Surface 属于
  `spatial-window-host`；Wayland 协议与渲染问题在对应 native 模块解决。
- wrapper 只能补足经过证明的运行环境差异，必须按可执行文件/能力精确作用；禁止把应用名
  特判塞进 compositor、renderer 或全局 guest 环境来冒充通用支持。
- Linux 应用优先复用统一 Wayland 窗口链。Host 专用路径只有在能提供真实用户价值且不能
  通过 guest 正确实现时采用，并承担与 Linux 路径等价的窗口、输入和生命周期契约。

### 4. 做跨层消费审核

对每个共享字段或行为列出：**定义者 → 传输载体 → 每个消费者 → resize/recreate 恢复点 →
可观察证据**。只检查“上游已经传参”不算完成。

至少审查：自然尺寸与约束、透明外缘、内容小圆角、内容坐标、是否允许 resize、媒体/图片
比例、父子/modal/popup、输入焦点、关闭、Surface generation。若存在独立 Android
`SurfaceView`/硬件层，不得假设父 View 的背景或裁剪会自动作用于实际 Surface；必须检查
最终消费者并以实际像素和头显观感验证。

发现某一应用暴露的是共享协议缺口时，先修共享契约并回归其它表示路径；只有上游行为确实
特有且作用域可控时才允许应用级兼容项。

### 5. 验证并给出状态

按目标等级执行最小充分矩阵。Debug 真机是 agent 的设备 Gate；Release 只在用户当轮明确
授权且正式 keystore 存在时由 agent 安装，否则提供用户命令和未证明项。验证报告必须同时
写失败现象、排查、修复、已验证、未证明和清理。

最终结论只能是“候选”“未验证”“已验证（列出范围）”“Release 候选”之一；禁止只写
“安装成功/兼容”。若任何必需消费者未实现、实际 Surface 未证明、临时 probe/wrapper 未
清理或产品路径依赖 Debug 接口，状态不得提升。

## 不可省略的共同 Gate

- 应用安装不关闭包签名，不执行 partial upgrade，不把测试配方静默打进产品镜像；
- 启动只用结构化 argv，不以未知 `.desktop Exec` 或 wrapper 内容进入 `sh -c`；
- 非 launcher 空间窗口复用中央透明 frame/内容小圆角策略，所有呈现路径都实际消费；
- resize 按应用语义重排或保持内容比例，禁止把旧帧/视频/图片非等比拉伸；固定窗口不得
  被伪装成自由缩放；
- popup 和明确 parent 的 transient 留在正确父容器层级，未声明 parent 的新进程不推断嵌套；
- click、drag、wheel、keyboard、IME/clipboard（适用时）与失焦释放经过实际 client 验证；
- 正常关闭给应用处理未保存内容，Surface/Activity/container/process 的乱序关闭幂等收敛；
- 日志、诊断和测试文件不泄露正文、凭据或完整私有路径；临时设备文件与兼容探针可清理；
- PixelCopy/Android Surface 证据不能冒充 PICO Shared Space 最终光学画面，头显目视项单列。

## 交付格式

结束时简明报告：接入等级、产品价值、包/依赖变化、实际 backend、共享契约审核结果、主机
与 Debug 真机证据、Release 状态、未证明项、清理结果和提交。若本轮只完成候选探索，明确
指出哪些 Gate 尚未开始，避免后续维护者把测试供给误认为产品支持。
