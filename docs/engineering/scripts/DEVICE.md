# 设备部署与只读检查

[工程约定](../README.md) · [模块职责](../../../scripts/AGENTS.md)

## 连接和安装

[设备连接](../../guides/CONFIGURATION.md#adb-连接)留在宿主。Windows 直接使用 `python sbk adb`，Linux 的 `scripts/adb-linux.sh` 使用 `adb` 或 `ADB_PATH`，仅从 WSL 访问 Windows USB 时用 `wsl-adb`。Linux 脚本不调用 PowerShell 或 `cmd.exe`，不另起跨主机 ADB 服务。

这些入口的 Python 实现共享 `lib/device_common.py`，禁止再复制设备发现、ADB server 端口选择、签名冲突、rootfs 恢复、日志轮转和下载校验代码。

`install-linux.sh --configuration Debug|Release [--allow-data-reset] [--no-launch]`：Debug 优先使用 `tmp/sbk/app-debug.apk`，先确认是本次导出的产物。默认保留 `--no-launch`，安装后停止旧进程，不启动或测试。仅显式 `--prepare-debug-cache` 使用已有成品准备无代码资源包，缺材料不自动下载。安装不授予权限、不迁移数据、不改环境版本；旧公共缓存按需只读导入。

指定独立验证包使用 `--apk <项目内Debug.apk> --no-launch`，该入口不允许清数据或自动启动，安装身份来自明确指定的 APK；`seed-debug-environment.py`显式严格补齐缓存，文件缺失/损坏或封装/签名/摘要失败非零退出。资源 APK 经统一 ADB 安装，客户端通过公开资源 API 在自身进程读取，不启动其他组件或修改系统开关，不写其他应用私有目录或用户 HOME；只封装固定公开归档，缓存组件不随验证包卸载或清理数据而删除。

用户交接默认不附带 `--allow-data-reset`，签名冲突时保留数据并停止；明确允许清除且有可用备份与恢复方案时才使用。Release 不包含 Debug 本地应用中心配置，重装 rootfs 不恢复此前下载的应用；正式来源未接通时不能把 Release 静态 smoke 交接为应用功能验收。只有明确的签名冲突且显式允许时才卸载重装；其它失败必须保留数据。Release 强制 `keystore/keystore.properties`。

签名冲突卸载会删除 app data、rootfs 和 Linux home，须有当前会话明确的数据清除授权；恢复后的 rootfs READY 及 foot/yay overlay 检查交用户手动执行，或在当前会话明确授权 Agent 测试后执行。

## 只读范围

当前 APK 构建、安装、应用供给接入、smoke、benchmark 和其他设备实验使用 Debug，默认走公开供给，仅显式标记的测试合集使用本地 testing。只有用户当轮明确要求 Android Release 专项才进入对应分支；任务完成不自动附 Release 换装命令。目录 releaseId 和 Guest 优化构建不是 Android Release，脚本 Release 分支只验证静态项。

`smoke-device-linux.sh --configuration Debug`：只读已安装 APK 摘要、ABI、持久化 rootfs 状态及 foot/yay/AppStream 文件；不安装、不启动应用或会话、不创建/关闭窗口、不注入输入、不运行供给事务。缺少环境或版本不匹配时报告失败，保留当前状态。`--full`只增加 GPU marker/资产检查，不能证明实际渲染；兼容旧 `--skip-install`、`--quick`和 `--loop-count`参数，均不能恢复批量开窗。

常规回归只读运行，报告写入项目内 `tmp/`；禁止批量创建图片、色块、方向、父子、多窗口、popup/subsurface 或关闭循环探针。不得换脚本名称或参数绕过；动态验证只针对当前改动和具体故障，使用所需最少窗口，优先复用已有自有窗口。

下列入口用于已授权的专项。运行前确认[真机验证次数与窗口预算](../../../scripts/AGENTS.md#device-test-and-window-budget)，只选与问题有关的检查。

## 日志与设备证据

PICO OS logcat 只可靠保留 INFO+；DEBUG 事件必须读取 app-private JSONL。

JSONL 是轮转文件；段内断言使用唯一 run/request ID 或末行 sentinel，禁止用固定字节 offset 匹配旧事件。

G3-A Vulkan/Turnip 与 G3-B EGL/Zink 走 L1；L2 dma-buf 在当前固件关闭。

默认 Linux buffer 为 1920×1080。内容圆角会把 framebuffer 四角打成透明， G3 固色断言中心像素 RGB(16,32,48)，不再使用旧全帧 hash `3300064823994729253`。2026-10-15 共享 GPU 圆角改为连续覆盖率后，1920×1080、16px 半径方向探针参考为 `15729397130852663693`；实际四象限、四角 11 档 alpha、预乘颜色及重复呈现均已核验。

不得把旧整像素裁切的 hash 用于新圆角，也不得仅因 hash 变化更新参考；须先验证实际像素。旧失败及本次专项范围见[真机记录](../../evidence/README.md)，不推导完整 smoke 通过。

popup 合成保持 top-first；多顶层共享同一 client 故障域，关闭状态机必须覆盖正常关闭和 stubborn client 的 `client_disconnect → term_sent`。

正式 HEVC 播放器使用 QTI Codec2 + Android audio；guest mpv L0 只作兼容/诊断路径，已删除的一次性 MPV/MediaCodec 路线选择脚本不得恢复为产品 Gate。

## 测试集与临时媒体

自动媒体 Gate 的输入固定 URL 和 SHA-256，下载只进入 `downloads/video/`；设备临时媒体和 probe cache 必须在 `finally` 中清理。

手工应用测试数据的小文件直接在 Git 追踪的 `test-cases/` 维护，大文件只在同目录 `.remote-files` 记录文件名、HTTPS URL、大小和 SHA-256。本地生成目录为 gitignored `SpatialStudioTestCases/`；初始化会删除旧目录，日常新增或修改后按需上传。

模拟器测试集使用持久 home 内副本；缺少目录或命令引用的测试文件时，必须在启动 guest 前失败并提示上传命令与对应路径。

`init-test-cases.sh`：删除旧 `SpatialStudioTestCases/`，复制 Git 追踪的 `test-cases/`，并逐条下载 `.remote-files` 中固定 URL/大小/SHA-256 的大文件。

[`push-test-case-linux.sh device [all|diff|相对路径]`](../../../scripts/push-test-case-linux.sh) 将素材送到指定 Debug 应用内 UID 1000 对应的 `$HOME/SpatialStudioTestCases/`。`--package` 选择脚本支持的目标，`--dry-run` 只列计划。默认 `diff` 只补缺少的相对路径，保留同名文件和目标独有文件；指定路径只替换那一项。**`all` 会删除整个旧测试集再复制。** 使用统一 ADB 层，不跟随源或目标的父目录符号链接。

## 显式启动与媒体验证

普通应用动态验证必须消费实际持久偏好/启动快照；明确的独立诊断用例才可通过 Debug Service 的 diagnostic=true 使用诊断 launcher，不能按应用名识别或改变产品窗口约束。常规 smoke 不调用此入口。

`launch-guest-app-linux.sh`：Debug 真机应用启动只走显式 `RuntimeProbeService` 的结构化 argv，并以新 `container_opened` 作为成功后置条件；不得把 `am broadcast` 的返回值或 `startservice` 文本当成应用出窗成功。

`open-media-player-linux.sh`：Debug 真机媒体打开只走显式 `RuntimeProbeService`，先验证 app-private 文件存在，再以匹配 `mediaId` 的新 `PLAYING` 事件作为成功后置条件；不得恢复 `DevProbeReceiver` 广播入口。

`test-media-player-linux.sh [--skip-build] [--validate-only] [--source-profile hevc|avc]`：正式播放器产品 Gate，覆盖控制、音频、实际 TextureView 帧/reference、透明外缘/四角、动态画面、Surface 重建、Linux checker 共存、稳态帧率/丢帧与清理。Gate 不得为测试媒体主动启动 launcher/资源库；Linux 共存准备、抓帧与收尾均走显式 Debug Service。

`test-background-video-linux.sh [--skip-build] [--validate-only]`：后台无窗口 Codec2 基线，覆盖单路、多路、seek 和 1080p/2K/4K 场景；该 Gate 不证明 PICO 窗口出图。
