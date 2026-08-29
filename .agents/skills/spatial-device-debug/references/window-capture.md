# 窗口截图子模块

## 证据链

`device_debug.py` 使用 Debug-only `DeviceDebugProvider` 同步提交请求。Provider 在主线程读取当前进程仍存活的 Linux `SurfaceView`，再由 `DebugLinuxWindowCapture` 调用 PixelCopy，将 PNG 写入 app cache。脚本通过 `run-as` 拉回结果、校验 PNG 头和尺寸并清理设备副本。

这条链路避免两类不稳定输入：后台启动 Service/前台 Service 会受 Android 后台启动限制；轮转 JSONL 可能缺少更早的 close 事件，因此不能可靠重建当前窗口集合。

## 命令

指定设备或非默认 ADB server 时，把公共参数放在子命令前：

```bash
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py \
  --serial PB331XPGL6150039G --adb-server-port 5037 windows
```

截图时必须基于脚本刚获取的窗口快照。未传 `--window-id` 时，脚本只在恰好存在一个有效 Surface 时继续；存在多个目标会列出候选并退出：

```bash
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py capture \
  --window-id win-00000000-0000-0000-0000-000000000000
```

`click` 使用同一个 Debug-only Provider 直接调用 compositor input sink，不经过 PICO 空间射线命中。它只用于截图已确认坐标的单次点击，且必须显式指定当前有效 `windowId`：

```bash
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py click \
  --window-id win-00000000-0000-0000-0000-000000000000 --x 647 --y 409
```

坐标域是 PixelCopy PNG 对应的 Linux Surface，不含透明 PICO 外框。Provider 会再次校验目标仍存活、Surface 有效且坐标未越界；目标变化时应重新截图，不得自动换窗或猜坐标。

每次截图目录包含：

- `windows.json`：截图前的实时目标及应用 PID；
- `capture-result.json`：Provider 返回的请求结果；
- `frame.png`：校验后的 Surface 像素；
- `report.json`：设备、窗口、PNG 尺寸与 SHA-256 摘要。

## 并发与失败处理

- `target_unavailable`：窗口已关闭、Surface 已销毁或 ID 已变化。重新运行 `windows`，由使用者重新选择；不要自动换目标。
- `process_changed`：列举与截图之间应用进程改变。丢弃本次结果，重新建立窗口快照。
- 多个窗口：依据 title/appId 和当前任务显式选择；标题相同也必须使用精确 `windowId`。
- `Unknown URI` 或 provider 不存在：设备上不是包含该入口的 Debug APK；先构建，再按项目 Debug 安装规则安装。
- `Permission Denial`：必须从项目 ADB wrapper 以 adb shell 调用，不能把 Provider 权限放宽。
- PixelCopy 或 PNG 校验失败：保留本地 JSON 结果，结合 `collect` 的 `events.jsonl` 检查 `window_capture_result`；不能把失败文件当截图证据。
- `target_or_coordinate_unavailable`：点击前目标已关闭或坐标越界；重新列窗和截图，不要改用全局 `adb input tap`，后者可能命中另一空间窗口。

## 分析清单

查看 `frame.png` 时至少检查：

1. 内容是否属于目标应用和预期页面；
2. 四边是否完整，有无错误裁切、留黑或宽高比拉伸；
3. 文本和控件是否清晰，有无缩放采样或色彩异常；
4. 是否出现全黑、透明、旧帧、撕裂或局部未刷新；
5. PNG 尺寸是否与 `report.json` 中的 Surface 尺寸一致。

PixelCopy 看不到 PICO 系统边框、其它空间窗口、遮挡关系和头显光学效果。这些项目必须另作 PICO 状态证据或用户目视验证。
