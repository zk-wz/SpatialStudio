# :spatial-window-host 模块约定

## 责任
PICO SDK 窗口层唯一适配器：容器模板注册、open/restore/close（`SpatialWindowHost`）、
`WindowContainerRegistry`、density 解析、`LinuxContainerActivity`（SurfaceView + 近透明 `LinuxImeView`：标准 `InputConnection` /
系统 IME；`LinuxSurfaceSink` 转发 surface/pointer/key/focus/IME/clipboard）。

## 约定
- **无静态单例**：`SpatialWindowHost.instance` 已移除；Activity/receiver 经
  `SpatialWindowHostProvider`（由 :app 的 SpatialApplication 实现）取实例。
- `DevProbeReceiver` 位于 **debug 源集**（release 物理不存在）。
  `MediaCodecProbeActivity` 同样仅在 debug 源集，并只负责 QTI decoder→PICO
  Surface 可行性/性能 Gate。正式 `MediaPlayerActivity` 注册独立 `media-player`
  容器，持有 Surface/控制 UI/容器生命周期；解码、音频焦点、状态机与指标属于
  `:media-bridge`，不得退回 Wayland RGBA。Debug 产品 Gate 可在暂停态用 PixelCopy
  读取实际视频 Surface、与同时间点 reference frame 比较，并故障注入一次
  destroy/create；像素只准暂存 app cache 和本轮 `tmp/` 报告，不得进入 JSONL，脚本
  结束必须清理设备缓存。首个 Surface 可能晚于 Activity ticker 启动，ticker 在
  controller 尚未创建时仍须继续调度。
  `RESTORE_WINDOW` 只调用 PICO SDK 的 tagged-container restore，用于区分系统容器
  最小化/失焦与 guest/Wayland 无响应；不得循环调用或作为强抢其它应用焦点的策略。
  `INPUT_INJECT`：kind 0 motion / 1 press / 2 release；press 不带坐标，dismiss
  用 last_pointer，smoke 必须 motion 先行；每次注入后 receiver 显式发
  `onPointerFrame`，native state 不再重复补 frame。
- PICO 数字 containerId 不得持久化；业务 ID 只用 `WindowId`。
- internal API 调用需文件级 `@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")`。
- 包 `com.zkwz.spatialstudio.windowhost`；错误码段 1001-1005。
- **onDestroy 顺序事实（真机）**：`super.onDestroy()` 内部先触发 SurfaceView.surfaceDestroyed；
  容器关闭通知（`registry.onContainerClosed` → sink.onWindowContainerClosed）必须先于
  super 调用，否则合成器收到 SurfaceGone 早于 CloseWindow、状态机无法收敛。
- `LinuxSurfaceSink` 是 compositor-host 实现的接口；本模块不实现它。
- `LinuxImeView` 全窗透明 `InputConnection`（不要 1×1）；点击窗口 `offerIme()` + text-input enable。
  硬件键消费掉，避免 IME 与 Wayland 双写。scanCode=0 时用 `LinuxKeycodes` 映射（KEYCODE_A≠KEY_LEFTCTRL）。
  滚动：Android 14+ 触摸板 `AXIS_GESTURE_SCROLL_*_DISTANCE` 保留像素、反转
  finger travel 为 Wayland 内容滚动方向（含 historical samples）；设备若只有
  `AXIS_GESTURE_*_OFFSET` 比例轴（Swan `station_touchpad`），按 guest buffer 尺寸缩放；传统
  `AXIS_V/HSCROLL` 才换算为 wheel + v120。触摸板 contact 不得伪造 BTN_LEFT，
  touch/generic 两条路径共用按键去重状态，避免滚动变拖选和重复 press。
  已转发的 touch/generic event 必须消费，额外触点不得伪造鼠标点击。
  物理键组合原样交给客户端；Android/PICO 任一失焦都释放所有已转发按键，避免
  Shift/Ctrl 与 pointer grab 粘连。pointer button 的最终所有权/去重属于
  compositor-host 的单一 Wayland seat；本模块不得因当前 Activity 未见 press 而
  丢弃 release（press/release 可能跨 PICO WindowContainer 到达）。

## 测试
JVM 单测只覆盖纯逻辑（spec→px、registry、tag、bundle 键）；容器/Activity 行为靠
`scripts/smoke-phase3.ps1`/`scripts/smoke.ps1` 真机断言（density=2.0、960×540dp→1920×1080px 事实基线）。
媒体画面纯逻辑单测覆盖黑帧、二维内容、条纹误判和动态 hash；实际 Surface 像素、
reference 一致性、destroy/create 后续播仍由 `scripts/test-media-player-linux.sh` 真机断言。
