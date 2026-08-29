# 真机脚本 WSL/Linux 收敛审计

日期：2026-08-28

## 结论

原有 PowerShell 脚本没有使用注册表、COM、Windows 服务 API、`cmd.exe` 或其它不可移植
能力；它们只是历史上围绕 Windows ADB 编写。当前命令面已统一为 WSL Bash/Python 和
项目内 Linux adb。WSL2 NAT 是默认网络基线：Windows adb server 持有 PICO USB，Linux
client 通过默认路由解析出的 Windows host 地址访问 smart socket；Windows adb 不是
命令操作环境。

本次没有逐文件机械翻译 4619 行重复代码，而是按“未来是否仍能阻止产品回归”重新分层。
保留的断言进入当前综合 Gate 或专用媒体 Gate；只用于已经关闭的路线选择、一次性性能
基线和被后续 Gate 覆盖的重复脚本直接删除。

## 功能区分

|原脚本|处理|理由 / 当前承载位置|
|---|---|---|
|`install.ps1`|转换|安装、签名冲突和 Release keystore 仍长期需要；现为 `install-linux.sh` + `install_device.py`。|
|`smoke.ps1`|整合后删除|APK/ABI、启动、rootfs/session 的仍需断言进入 `smoke-device-linux.sh`；旧 placeholder/重复恢复段不再单列。|
|`smoke-phase2-env.ps1`|提取后删除|身份、bind、su、hardlink 已由产品单测、Phase 6 rootfs/overlay 与既有真机事实冻结；不再每轮重复破坏性环境矩阵。|
|`smoke-phase2-recovery.ps1`|提取后删除|签名重置后的 rootfs READY + foot/yay 恢复进入共享设备层和当前 smoke。早期中断注入只保留历史证据。|
|`bench-phase2.ps1`|删除|只产生 Phase 2 session/command 历史基线，当前性能决策不再引用。|
|`smoke-phase3.ps1`|整合后删除|Wayland socket、session、映射/readback、关闭已被当前 G3/G5 Gate 覆盖。|
|`bench-phase3.ps1`|删除|L0 路线对照已完成，且旧读回开销污染使其不适合作为现行性能 Gate。|
|`smoke-phase4.ps1`|整合后删除|Vulkan/Turnip、EGL/Zink、L1 与确定性 hash 进入综合 smoke。|
|`bench-phase4.ps1`|删除|G4/L2 已在目标固件闭死；旧 L0/L1 基线不再用于产品判定。|
|`smoke-phase5-close.ps1`|整合后删除|正常关闭、stubborn escalation、无孤儿和循环保留在综合 smoke；一次性的超长 100/200 轮矩阵不再作为日常入口。|
|`smoke-phase5.ps1`|整合后删除|方向、多顶层、popup、subsurface、窗口上限/关闭循环的高价值断言进入综合 smoke。|
|`bench-phase5.ps1`|删除|报告已确认 window ID 历史污染，且不存在可引用的干净多窗基线。|
|`smoke-phase6.ps1`|整合后删除|offline guest-base、rootfs READY、foot/yay、无设备侧 Syu 进入综合 smoke。|
|`bench-video-playback.ps1`|删除|guest mpv L0 只用于决定停止优化软件提交链；产品路径已切到 host MediaPlayer。|
|`bench-mediacodec.ps1`|删除|最小 QTI Surface 路线探针已被正式 MediaPlayer 产品 Gate 完整覆盖；终检同时删除对应 debug Activity、容器注册和事件。|
|`bench-media-player.ps1`|转换|当前产品播放器回归仍需要；现为 `test-media-player-linux.sh` + `media_player_gate.py`。|
|`bench-background-video.ps1`|转换|当前 Phase 6 后台解码基线仍在发展；现为 `test-background-video-linux.sh` + `background_video_gate.py`。|

## 当前入口

```bash
./scripts/install-linux.sh --configuration Debug --allow-data-reset
./scripts/smoke-device-linux.sh --allow-data-reset
./scripts/test-media-player-linux.sh --skip-build
./scripts/test-background-video-linux.sh --skip-build
```

所有 Bash/Python 设备入口统一经过 `scripts/adb-linux.sh`。本机差异集中在被 Git 忽略的
`spatialstudio.local.toml`：`adb.mode=local` 直接使用 Linux server，`windows` 则由包装器
负责 WSL NAT host 解析、按配置启动 Windows USB daemon 和 `-H/-P`。端口、host、Windows
程序路径、默认设备序列号和等待时间不再由各入口参数或散落环境变量覆盖。
`scripts/lib/device_common.py` 负责设备发现、签名冲突、rootfs 恢复、轮转 JSONL、固定 hash
下载和报告；设备测试不得重新复制这些逻辑。
综合 smoke 默认不创建测试窗口；只有修改 compositor/window/GPU 时才显式追加
`--full --quick --loop-count 3`。

## 终检附加清理

- 删除 G4/L2 路线闭死后不再参与产品判断的 host Vulkan JNI/C 探针、广播入口和事件；
- 删除已被正式 `MediaPlayerActivity` 产品 Gate 覆盖的最小 MediaCodec debug Activity、
  容器注册、广播入口、事件和对应测试；
- 删除 Android 模板生成的 `2 + 2` 与包名示例测试；
- 删除 `tmp/` 中已固化结论的 smoke/后台视频报告和 SDK 解包目录，仅保留当前未完成的
  AArch64 性能基线运行域；
- 清除 SDK、Cargo、Meson、Arch 构建域及临时 rootfs 中上游包夹带的 PowerShell 文件。

仍保留的 `guest-vk-probe`、`guest-egl-probe` 和 `guest-window-probe` 是当前未完成
compositor/window 改动的显式回归保护，不是默认测试或已关闭路线的历史样品；默认 smoke
不会运行它们。

## 验收边界

- 仓库源码、工具链缓存和当前临时运行域中均不存在 PowerShell 脚本；正式入口不存在
  Windows PowerShell 或 Windows 路径转换调用。
- 所有用户命令在 WSL Bash 中执行。
- Windows USB daemon 必须以 `-a` 提供 NAT 可达 smart socket；普通 loopback-only
  `start-server` 对 WSL NAT 不可见。配置端口的 Windows 防火墙规则必须同时限制程序和
  WSL NAT 子网。
- 历史研究分册中的旧脚本名称可以作为当时证据保留，但不得再作为当前执行命令。
