# Debug 专项与证据范围

[工程约定](../README.md) · [模块职责](../../../scripts/AGENTS.md)

## 独立初始化与凭据

下列入口用于已授权的专项。运行前确认[真机验证次数与窗口预算](../../../scripts/AGENTS.md#device-test-and-window-budget)，只选与问题有关的检查。

独立初始化 Debug 可用-PinitializationGate=true、-PinitializationGateId=initialization.<用途>及可选-PinitializationGateLabel 指定并存身份与名称；仍使用--apk 和--no-launch 仅安装。已有失败实例保留，不为再次手测删除 pending、改写版本或清数据；新增实例在安装前确认包名不存在。

`initialization_gate.py`只接受 `-PinitializationGate=true`生成的独立 Debug APK，从 ABSENT 经正式 RootfsInstallWorkflow 完成冷初始化；拒绝正常包、Release 和已存在的验证安装。cleanup 仅卸载有本轮创建记录的 `.initialization`包，不能清正常应用数据。验证沿用单会话/单合成器的每个运行时实例和既有 IPC，不另造 Guest 安装命令；素材通过标准上传入口的受限 `--package`传入。

凭据专项使用 `keyring_device_gate.py --id initialization.<名称>`，只接受本轮初始化 Gate 创建记录对应的独立 Debug 安装；在真实共享总线通过标准 libsecret 存取固定非真实凭据，验证锁定旧保险箱不切默认、正常解锁后迁移及会话重启，保留源保险箱，不读取或清理用户凭据。`initialization_gate.py --id`与 Gradle 的 `-PinitializationGateId`必须匹配，默认标识保持原值；已有验证安装不覆盖或删除。

验证只创建自有数据，不新增图形窗口；最终原应用入口另做一次必要复验。

## 应用供给与安装

[`provision-test-apps-linux.sh device`](../../../scripts/provision-test-apps-linux.sh) 只用于已授权的 Debug 真机测试。脚本先启动本地应用中心服务，再运行 `appcenter_device_gate.py --mode install`，通过应用内的 StoreController 安装默认候选。实际来源取决于该 APK 的 `appcenter.debug_packages`，不能凭服务已启动认定设备用了本地合集。

`test-provision-test-apps-linux.sh`：验证 device 到 service/install Gate 的路由、前置失败立即停止、参数拒绝；测试使用进程桩，不访问 ADB、模拟器或网络。

`appcenter_device_gate.py` 仅 Debug 真机（拒绝 emulator-*），通过 DUMP 保护的 Provider 驱动实际 StoreController；覆盖供给目录、列表、离线卸载、缓存重装、另一候选保留和内置终端，保留选定候选给用户手测。`--mode open` 只请求现有统一启动；Command/TimedOut 不等同实际窗口或像素通过。

service.py 启动时调用 AppCenterServer/scripts/device.py 恢复来源反向端口并从头显验证实际可达性，USB 守护在断连后自动修复；这不启动应用或执行安装事务，也不能替代产品安装 Gate。不复制设备序列号到源码。

appcenter_device_gate.py 的 --app 来自与 APK 相同的版本选择列表（--selection）；宿主文件锁在 ADB/服务操作前拒绝并发 Gate；cycle 对实际 StoreController 执行安装→离线卸载→缓存重装，安装和卸载均单次请求直接执行并等待终态；并保持其它候选索引；检查固定共享入口包真实版本，离线/卸载/重装各步不出现当前策略声明的辅助入口。

LibreOffice 三入口共包，删除/恢复按整套索引判断；open-twice 核验重复 BUSY 与占用释放，命令 TimedOut 不代表出图。

## 应用列表与图标

appcenter_device_gate.py 的 audit 按当前客户端清单核对全部=官方可下载入口及显式注册的内置和本地入口、其他=未收录且未注册的本地入口，要求来源与分类一致且两者互斥；内置终端保留开发。未知本地入口无需 APK 图标，使用实际 desktop 图标或通用图形，不能因缺图标删除用户入口。

appcenter_device_gate.py 的 audit/cycle 核验完整已安装列表、供给审查清单、每张实际图标绘制和 512px 源；用户未知入口仍可被发现，不以 NOTE 白名单过滤运行时列表。

## 文件与包事务

`test-file-access-linux.sh`：只验证已安装 Debug APK 的产品 UID 本机文件能力，不安装 APK/rootfs。通过统一 GuestAppLauncher 在 Documents/Download/Pictures 的唯一合成目录核验双向读写、编辑、复制/移动/删除、绝对存储别名、受限目录和会话重启。临时改变所有文件 app-op 后重新进入前台，finally 恢复原授权并删除自身夹具；撤销验证针对其它来源的既有文件，不把 Android 允许创建自身文件视为越权。

运行前保存并关闭用户应用；只输出操作结果，不输出文件正文。

`test-package-transactions-linux.sh`：Debug PackageService 故障 Gate；以固定 `git` remove plan 验证 stale 7003、AwaitingConfirmation 安全取消、取消终态按 tx 重连，以及外部 pacman lock 7002。脚本只创建自己确认不存在的 `db.lck` 并在 `finally` 删除，不提交事务、不删除既有锁；报告不记录设备序列号。

runtime/guest/package-service 任一前置失败时按 `readyStage` 单列并停止，禁止把未运行的事务断言逐项写成业务失败。

## 窗口命名与显示

window_names_gate.py 仅用于明确的窗口命名专项，不纳入常规回归；检查当前 Provider 的稳定身份，不解析标题正文日志，只清理本轮明确选择的窗口/文件，不停止用户会话。Task label 证据不代替 PICO 导航栏头显目视。

window_names_gate.py --display-only 只创建两个自有 foot 窗口，调用产品显示入口检查 Android 焦点、原 tag/generation/peer 复用、无新增窗口与失效/已关闭窗口拒绝；仅清理本轮窗口。不执行名称夹具/目录刷新，不把 Android 焦点写为头显系统最小化或空间位置验收。

## 管理页与截图

Debug management_resize 只选择已绑定管理主面板，经:spatial-window-host 的 PICO 适配器请求物理像素尺寸；回执只证明调用完成，必须读取 management_windows 并查看 management_capture 核对实际边界、列数及布局，不操作 Linux 或媒体窗口。

管理窗口 Debug 截图及滚动检查使用 DeviceDebugProvider 的 management_capture、management_tap 和 management_swipe，通过 scripts/adb-linux.sh 调用；只取当前绑定的管理 Activity，不选择 Linux 窗口。先以 PixelCopy 截图确认坐标，再注入一次对应点击或滑动，结果位于 app cache/device-debug；拉回本轮证据后精确清理 JSON/PNG，不作为头显最终合成或实体手感证据。

截图专项 Debug 入口位于 DeviceDebugProvider 与 DebugScreenshot：screenshot-snap-fixture 验证固定嵌套矩形，window-screenshot-input 的 select-fixture 把同一原窗截图和连续拖拽作为一次手势，screenshot-action 按实际按钮坐标分发，screenshot-state 只返回尺寸/阶段/控件位置，screenshot-pin-capture 用 PixelCopy 取自有贴图窗口；screenshot-tooltip-capture 取当前 Editor 的原生提示根，screenshot-action 的 hover-/leave-注入鼠标悬停、hint-调用实际按钮长按以集中核对定位与层级，不能把长按结果写为实体鼠标验证；text-point-fixture 要求已选择文字工具后注入图像落点，text-reopen-fixture 点当前文字中心，finish-text-fixture 发送 Enter，rotate-text-fixture 按实际手柄坐标执行原子旋转。

文字夹具固定为 SpatialStudio，不接受任意正文；screenshot-state 的 save 只含保存阶段/原生根尺寸/层级与控件坐标，save-dialog-*按保存窗真实坐标操作，save-path-fixture 与 save-name-fixture 只创建本轮唯一目录和固定 PNG 名，不接受用户路径正文；PNG 仅进入本轮私有 cache 和 tmp，完成后精确清理，不代表实体键鼠或头显最终合成。

## 侧栏与防误触

侧栏保留单个 Adaptive Augment 及真实小/大窗口尺寸，原生悬停只做箭头/按钮视觉反馈。Debug hand_protection_click 的 button=handle 按当前 24×40dp 根中心投递真实 Android 触摸；mouse=true 选择鼠标源，否则使用触摸源，direct 仅验证功能业务回调，不得视为真实命中。

hand_protection_state 记录 arrowClickable、clickExpanded 及 autoCollapseAt 单调时钟截止值；side_panel_transition 仍用于鼠标展开/收回及帧门控，夹具要求启用锁按钮，缺少该入口时使用现有功能按钮的最小专项，不改用户全局设置。

点击展开须跨 Exit 保持，实际取证 5 秒到期及功能按钮触发后 1 秒截止、重复点击不延长及真实恢复 24×40dp，不能通过隐藏 View 或单测冒记计时通过；鼠标悬停路径独立取证且无自动收起计时；原生注视/圆环和最终空间碰撞交头显确认，不由注入或 View 截图冒记通过。仅复用一个自有空播放器，不加载媒体或记录目光/输入正文，完成后按稳定 WindowId 关闭并精确清理捕获缓存。
