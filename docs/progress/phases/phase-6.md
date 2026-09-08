# Phase 6：应用中心、包管理与桌面集成

> **状态（2026-08-22）**：代码已落地（6A–6F）。离线 guest-base overlay、四视图应用中心、
> PackageService、Android IME、文本剪贴板、Pulse→AudioTrack、host `media-bridge`。
> Debug overlay 与性能基线部署/安装/计算/I/O/图形 smoke 已通过；HEVC/AAC 1080p60
> 产品播放器的画面/reference、Surface 重建、Linux checker 共存与 60 秒性能 Gate
> 已通过，IME/通用音频/佩戴长稳等未证明项见
> `docs/research/device-validation-phase6.md`（未证明项）。详细实现见
> `docs/research/phase6-desktop-integration.md`。

## 目标

在稳定 Linux/空间窗口底座上完成面向普通用户的 MVP：主窗口作为应用中心，能够发现、安装/卸载、启动和关闭应用，管理运行实例；同时完成默认 Wayland 终端、专业用户手动添加、中文输入、剪贴板和基础音频。

## 前置条件

- Phase 5 的 app/launch/process/window 模型和正常关闭接口稳定，业务层不直接操纵 Wayland object。
- Phase 4 的 GPU capability/fallback 可供目录显示兼容状态。
- Phase 2 已固定 pacman/libalpm ABI、包数据库/锁路径、镜像与 rootfs 恢复边界。
- 精选目录只承诺已经进入真实应用矩阵的 GUI 应用；扫描到 `.desktop` 不等于兼容验证通过。
- 详细决策见 `docs/research/application-management-and-terminal.md`。

## 任务

### 1. 应用中心信息架构

- 主窗口提供“已安装、发现、运行中、更新与管理”视图；设置、诊断、恢复运行时和高级包管理作为明确入口。
- 已安装视图显示内置终端、解析有效的 XDG Desktop Entry、用户手动添加项；可按已验证/未验证/需 XWayland/不支持过滤。
- 发现视图默认只展示随 APK 版本化的精选 GUI 目录，按办公、开发、图像、媒体等分类；包版本、下载量和依赖计划由当前 ALPM 数据给出。
- 运行中按 `launchId` 分组，显示应用实例、窗口数、前台/后台、退出状态；提供聚焦、新开、正常关闭、超时后强制停止。
- 更新与管理显示 sync generation、待升级包、事务历史、存储空间、镜像/签名状态和恢复入口；完整仓库搜索放入高级模式，并区分 GUI 应用、CLI、库、字体、驱动等。
- 所有网络、包数据库、图标解码和 rootfs 扫描在后台有界执行；Compose 只消费快照/增量，不在重组中做 guest I/O。

### 2. 目录与兼容数据模型

- `AppEntry` 至少包含稳定 desktop/app ID、来源（built-in/curated/discovered/user）、名称、图标引用、Exec argv template、working dir、环境 allowlist、backend policy、multi-instance/background policy、package/desktop 来源、validation status、schema version。
- `PackageRecord` 与 `AppEntry` 分离：一个包可提供零个、一个或多个 GUI 应用；删除卡片、卸载包和删除 home 配置是独立动作。
- backend policy：`native-wayland`、`xwayland-required`、`auto`、`unsupported`；validation：`verified`、`unverified`、`incompatible`。XWayland 未完成时相关条目明确不可启动/提示，不静默重试 X11。
- `LaunchInstance` 记录 `launchId/appId/processGroupId/windowIds/state/startedAt/exit/backgroundAllowed`；不能用 pid 或 Wayland object ID 充当稳定业务 ID。
- 精选 catalog manifest 随 APK 签名/版本化，包含 Arch ARM package、desktop IDs、启动覆盖、验证版本、GPU/BufferBridge 要求和已知问题；首版不依赖云账户或远程目录。
- 用户配置存入 app 私有版本化数据库/JSON，原子写入、迁移、备份；不把整个 `.desktop` 原文当执行配置。

### 3. 已安装应用发现

- 按 XDG data directories 扫描系统级和用户级 `applications/*.desktop`，合并 desktop file ID 覆盖关系。
- 实现 Desktop Entry 1.5 必要子集：localized `Name/Comment`、`Icon`、`Exec` field codes、`TryExec`、`Terminal`、`Path`、`Hidden`、`NoDisplay`、`OnlyShowIn/NotShowIn`、`Categories`、`Actions` 的可解释处理。
- `Exec` 转成 argv，不使用 `sh -c`；环境赋值、重定向、管道不能被意外解释。`Terminal=true` 按 foot 的命令参数接口以受控 argv 包装。
- 通过 ALPM 文件清单关联 desktop entry 与包；用户级/未知来源单独标识。图标解析限制 MIME、尺寸、文件大小和允许路径，失败使用默认图标。
- `DBusActivatable=true` 在没有完整 activation 支持时使用规范提供的兼容 `Exec` 或标记不支持，不能假装启动成功。
- 包事务或文件 generation 变化后增量重建目录；应用启动前再做只读验证：可执行文件、架构/loader、backend 和项目 runtime compatibility。

### 4. guest libalpm PackageService

- PackageService 在 PRoot/Arch glibc 域运行，锁定与 rootfs 相同的 pacman/libalpm ABI；Android 不直接链接 glibc libalpm。
- 支持结构化 `Search/ListInstalled/GetDetails/PlanInstall/PlanRemove/PlanSysupgrade/Commit/Cancel/GetRecoveryState`，通过版本化 Unix socket/FD IPC 输出，不解析 pacman stdout。
- 使用 ALPM event/progress/download/question callbacks 映射统一事件；每个事务具有 ID、数据库 generation、plan hash、状态、时间和诊断错误码。
- 事务状态为 `Idle → Resolving → AwaitingConfirmation → Downloading → Verifying → Committing → PostProcessing → Completed/Failed/RecoveryRequired`；同一 rootfs 只允许一个写事务。
- plan 展示新增/升级/降级/删除、依赖原因、替换/冲突、下载量、安装空间、签名和项目 runtime 影响；确认时校验 generation/plan hash 未变。
- 与专业用户终端中的 pacman 共享 ALPM lock：外部 lock 存在则等候/提示，不破坏锁；外部事务结束后重新加载数据库和目录。
- IPC 校验 peer UID、版本、消息/FD 上限；PackageService 只接受枚举操作和结构化包名，不暴露任意 shell 命令。

### 5. 安装、卸载、更新与恢复 UX

- 普通安装流程：选择应用→解析完整事务→展示更新/依赖/空间→用户确认→下载/验签/提交→重建目录→可启动；失败提供诊断 ID 和下一步。
- 遵守 Arch 不支持 partial upgrade：刷新 sync database 后必须完成完整 sysupgrade 链；不能执行 `-Sy package` 等价流程。
- 如果刷新后升级/安装失败，进入显眼 `RecoveryRequired`，阻止新的写事务；引导重试完成升级或恢复经过验证的 base，不继续叠加不一致状态。
- 不后台静默 `Syu`。更新前显示 release notes/项目已知兼容风险入口、下载/峰值空间和需要重启 Linux session 的影响。
- 卸载先解析 reverse dependencies 和受影响 AppEntry；运行中的相关实例默认阻止卸载并引导正常关闭。默认保留 home 配置，清配置为单独危险操作。
- 项目私有 Mesa/PRoot/Smithay runtime 使用版本化前缀/manifest 与通用 ALPM 层隔离；不得靠长期 IgnorePkg 掩盖 partial upgrade 风险。
- AUR、任意 PKGBUILD 和第三方仓库不进普通用户首发范围；高级终端操作导致数据库变化时应用中心只负责检测、刷新和提示未验证状态。

### 6. 默认终端

- **提前落地标记（2026-08-16 环境粘合轮）**：终端非 root 身份（spatialdesktop 1000:1000）与 root 密码/su 机制已在 Phase 2 环境粘合轮落地（协议 v6 launch 级双身份 + `/usr/local/bin/su`→guest-init + 默认 root 密码 `root` + pam sha512 策略，详见 phase-2 执行记录与 device-validation-phase2）。Phase 6 剩余 = 应用中心 UI 上的 root 密码说明入口与 PackageService 对 root launch 的消费。

- 每次点击终端默认新 `launchId` 和独立 foot 进程/空间窗口；不在 MVP 默认 foot server，避免一个 server 崩溃关闭所有终端。
- shell exit、终端内部关闭、主窗口正常关闭和 PICO 关闭进入同一生命周期；错误/退出码可在运行记录查看。
- Phase 9 对独立进程与 foot server/client 做内存、启动、重负载和故障域 A/B，再决定后续版本默认值。

### 7. 启动与关闭体验

- 点击应用立即创建可取消的 launch 状态；首个 toplevel 超时给出“仍在后台/启动失败/查看日志”，不能只显示转圈。
- PICO 窗口关闭按钮只关闭对应窗口并走正常 xdg close；应用有机会弹未保存确认。容器已先关闭的异步情况仍要通知 client 并最终回收。
- “停止实例”先关闭该 `launchId` 的全部窗口，grace timeout 后 TERM 受监管 process group，最后才 KILL；所有阶段可诊断且幂等。
- 关闭一个窗口不影响同 launch 的其它窗口。最后窗口消失后，默认 GUI policy 在短 grace 后停止无窗口进程；只有 catalog 明确 `backgroundAllowed` 的应用可以继续，并持续显示在运行中。
- “关闭所有实例”需要显示实例数/未保存风险；“卸载”需要另外的包事务确认，两者不得共用模糊按钮。

### 8. 专业用户手动添加

- 候选来源限定为用户明确选择的 `.desktop`、发现列表或结构化高级命令；确认名称、图标、argv、working dir、backend 和多实例策略。
- 验证失败允许保存为禁用/未验证条目，但不能谎报可用。高级 shell 模式若以后开放，需独立风险提示、明确 shell 路径，不混入标准 Exec 解析。
- 用户可编辑显示信息/启动覆盖、从主界面隐藏或删除自定义条目；这些操作默认不卸载包和不删除 home 数据。

### 9. Android IME ↔ Wayland text-input

- 选定 Wayland text-input 版本和输入法上下文策略；将 surrounding text、cursor/selection、content type、commit/preedit/delete 映射到 Android InputConnection。
- Compose/PICO 应用中心与 Linux Surface 的 IME target 切换明确，焦点丢失时结束 composition。
- 物理键盘仍走 Wayland keyboard/xkb；IME 只处理文本编辑，不把快捷键转换为字符串。
- 验证中文拼音候选、英文、数字、符号、退格、方向、选择、复制粘贴和密码字段（不记录内容）。
- 对未实现 text-input 的客户端提供有限 fallback 并清晰记录兼容性。

### 10. 剪贴板

- 实现 Wayland data-device 与 Android ClipboardManager 的文本双向桥；用 origin token 防止循环回写。
- 按需流式读取，设置 MIME allowlist、最大字节、超时和取消；日志只记录 MIME/大小/结果。
- PICO/Android 生命周期与隐私提示遵循 Android 16 行为；后台不主动窥探剪贴板。
- 图片、文件 URI/拖放作为后续扩展，首发只承诺文本。

### 11. 音频

- 调研并选择最小音频桥：优先单一 Android AudioTrack/AAudio sink，由 guest PulseAudio/PipeWire 客户端通过受控 socket 输出；避免完整桌面服务堆叠。
- 普通用户终端与 GUI 应用统一经 launcher 尝试确保共享音频服务；禁止浏览器/单个应用特判，服务不可用时记录降级并继续启动应用。
- 将音频 session 与 launch/window 生命周期关联，支持音量、暂停、应用退出回收和 Android audio focus。
- 测试延迟、XR 系统音频共存、睡眠恢复和多个应用混音；日志不捕获音频内容。

### 12. 日志与性能

- 为目录扫描、ALPM lock/resolve/download/verify/commit、应用启动、首窗口、close/TERM/KILL 输出统一 session/transaction/app/launch/window/process ID。
- 日志只记录包名/版本、计划摘要、字节和错误码；不记录用户 shell 输入、IME/剪贴板正文或 home 文件内容。
- 目录/仓库结果按 generation 缓存，图标异步缩略并设内存/磁盘上限；写事务期间 UI 保持可操作，但禁止第二写事务。

### 13. 视频硬解与浏览器 GPU 稳定化

- 先修正 L1 复用 `wl_buffer` 不刷新、跨 client 裸 `protocol_id` 碰撞，并重跑
  1080p 持续上传 benchmark；旧 P95 6ms 不能继续作为依据。
- mpv 显式 `gpu-next` + Turnip Vulkan；真实复杂视频证明 native Wayland
  dma-buf/L1 内容不可信，因此以仅对 MPV 生效的托管包装器设
  `MESA_VK_WSI_DEBUG=sw`，让 Mesa 以 `wl_shm` 提交最终帧。禁止回退 DRM/SDL，
  也禁止把该变量全局注入 Chromium。记录 decode ms、upload ms、drop frame；
  该正确性路径若不达 1080p60，由 host MediaCodec 解决性能，不再把固色
  G3 probe 当作 L1 复杂内容正确的证明。
- Chromium 走已真机通过的 fd-less Zink/Kopper→Turnip→L1，保留
  `MESA_LOADER_DRIVER_OVERRIDE=zink`；不默认 `--in-process-gpu`，不用
  `--disable-dev-shm-usage` 绕过已绑定的共享内存。
- QTI MediaCodec host Gate：AVC/HEVC 1080p 测试流直接输出到 PICO Surface，
  记录 decoder 名、首帧、掉帧、Surface 重建和与 Linux 窗口共存。通过后才落
  `media-bridge`（host Android libmpv/MediaCodec + 结构化 guest 控制）；禁止把
  `/dev/video*`、VAAPI 假适配或未压缩 RGBA IPC 当产品硬解。
  2026-08-24 AVC 1920×1080@60 Debug Gate 已连续四轮达到 1800/1800 帧、
  60.000 fps、零丢帧。随后正式 `:media-bridge` 以 Android framework
  `MediaPlayer` 落地第一版产品链：app-private Linux home 只读 FD、版本 1
  play/pause/seek/volume/close、Android audio focus、独立 PICO 视频容器及应用中心
  扫描入口。固定 HEVC 1920×1080@60/AAC 的两次初始 60 秒 Debug Gate 均由
  `c2.qti.hevc.decoder` 输出，3551～3552 帧、零丢帧、Surface P05 59.67 fps、
  中位 60.00 fps、AudioTrack underrun 0；扩展 Gate 又证明实际 Surface 动态画面与
  reference 一致、generation 1→2/destroy 0→1 后继续出图/续播、Linux checker
  readback 共存，修复后两次终态 3810～4279 帧、零丢帧。字幕、不支持格式回退、
  佩戴条件下长稳、
  Release 和头显目视仍待补齐。
  视频窗口允许非等比自由缩放，但显示层必须按媒体比例 fit-center；decoder Surface
  buffer 固定为媒体源实际尺寸，只在媒体元数据变化时更新，连续窗口 resize 不得逐尺寸
  触发 BufferQueue 重配。
  为让公开 Android 图形裁切真正作用到 decoder 画面，媒体显示层使用
  `TextureView` 承载仍直连 QTI decoder 的 Surface；内容容器与 TextureView 必须消费
  共同小圆角字段，底部控件与视频画面按同一 round-rect path 对称裁切。

### 13.1 2026-09-05 追加：Host libmpv 与通用呈现分开验收

- Debug Host 升级 libmpv、版本 2 控制、字幕/速度/画质能力，软件与 MediaCodec
  解码共用一个 Host 输出契约；Release 暂留 framework。既有 HEVC 60 秒成绩
  仅属于旧引擎，新引擎不能继承。详见 `host-libmpv-architecture.md`。
- §13 的 mpv sw-WSI 包装器描述是历史阶段，2026-09-03 已删除：当前默认
  `/usr/bin/mpv` 为 Vulkan/Wayland → LINEAR dma-buf → L1，不经过 Zink。
- 新目标：2560×1440@60 与窗口放大场景。先核验通用 callback 是否叠加渲染/定时器
  等待，再按证据处理 L1 拷贝；必须保留修前/修后同夹具原始记录。
- 已修正：客户端晚于 tick 到达时，允许消费当前尚未使用的 callback 额度，
  不因 timer 曾见空队列而强等下一周期，保留每窗口节流/Hidden hold。Debug full
  smoke 通过；2100 短测改善，但默认 1440p60 长测及严重温控下性能仍未达标。
  上传前发回调的追加实验未证明收益，已撤回；不以取消客户端同步作为产品修复。
- 不承诺其他播放器自动使用 Host libmpv。通用改善来自 Wayland/BufferBridge；
  真正跨播放器硬解需要另行评审标准解码 API 与共享帧接口，不能通过默认替换播放器
  或未压缩 RGBA IPC 冒充完成。
- 2026-09-06：将 viewport 可见、PICO focus、Android window focus 分开记录；
  不采集眼动或抢焦点。办公 pre-commit acquire blocker 无收益已撤回。两轮用户佩戴
  时间线与同进程三次 OSC 显隐仅支持继续分离冷/热和输入负载，不能宣称注视或控制栏
  必然导致卡顿。保留失败样本，下一步先验证预热/缓存，再选择通用呈现改造。

### 13.2 2026-09-06：独立 Mesa 升级

- 用户要求按方案更新 GPU 驱动，本轮先将 Guest Turnip/KGSL + Zink 升级至
  Mesa 26.2.2，保留现有两个平台补丁和 L1 路径，不混入同步/线程/缓冲桥接重构。
- 必须重编资产、更新 manifest hash 和 GPU provision 修订，并通过 Linux Debug
  总 Gate、本轮精确驱动版本、L1 像素及 G5 回归。证据见 Phase 4 分册 §O。
- 自主 ADB 六轮/18 样本已补齐 1080p Vulkan/Zink 动画和 MPV 短测及双向原位供给；
  未证明稳定性能提升，两版均有 fence hold 与 MPV 关闭升级。证据见 Phase 4 §P。
  后续关联 fence-ready/Host 消费时间线并抓 MPV 关闭栈，不将升级当作性能修复。
- 办公共存 1440p60、长稳、Release 仍独立列项，不能从新版本加载成功或本次短测
  推导完成；本项不关闭 Phase 6。

### 13.3 2026-09-07：两种丢帧修复候选未获收益

- Phase 4 §W 记录本轮实际实现与 Debug A/B：原版、删除中间 FBO 的单遍合成
  各完成四规格三轮；Host 调用成本下降约 8～15%，但高帧率面板丢帧未改善，撤回。
- 第二候选只将 commit 绘制移到同次事件分发结束、协议 flush 之后；高帧率各一次
  补测仍未改善，完整 smoke 首次方向 hash 异常也未闭合，因此撤回，不交付为修复。
- Mesa、MPV 参数、L1 fence 与回调节流未改变。包与失败证据保留于项目忽略目录。
  不以降低内部调用成本、单次重测正常或 WSL 也掉帧替代用户要求的 output 指标。
- 下一步先对齐 Guest submit/fence-ready/WSI roundtrip/Host 消费的逐帧时间线，
  再选择补丁；本轮不能宣称掉帧修复或核心优化完成。共存、热稳与 Release 仍未证明。

### 13.4 2026-09-07：KGSL 非阻塞等待修复与剩余瓶颈

- GPU 等待链后续（Phase 4 §Y）：timer 查询累计约 19.7 ms/帧；实现 KGSL
  非阻塞 timestamp 补丁，重编与 19 项宿主边界检查通过。Phase 4 §Z 实测原版
  零超时 ioctl 平均阻塞 4.784 ms，修复版改为真实 retired timestamp 非阻塞查询。
- 完整 Debug smoke 152.3 秒通过；三轮交替矩阵受串流 Surface 数量变化影响，
  另做前后均为 6 的四规格补测，output 均下降。保留 0003，但补测 60 fps 仍明显
  丢帧；单次配对也不证明长期稳定收益，不关闭性能 Gate。
- 下一步关联 Guest submit/fence-ready/Host L1 wait/upload/swap。修复后 Host
  等待有所增加可能反映瓶颈转移，不能仅凭不同时段调用均值判定新的驱动回归。

### 14. 可移植性能基线

- Linux 运行时页提供“部署性能基线”，把 APK 内版本化资产原子更新到 guest home；
  不覆盖用户 `results/work/.cache`，不从 UI 执行 pacman。
- 套件按计算、内存、I/O、图形、系统两层目录组织，支持单目标、整类、全套以及
  smoke/quick/standard/soak profile，生成原始日志、TSV、CSV 和 Markdown。
- 依赖使用 `su -c './install.sh'` 显式安装，内部只能执行完整
  `pacman -Syu --needed`；固定 Zstd/STREAM 源码 URL 与 SHA-256。
- 同 APK rootfs+guest-base 的本地 AArch64 QEMU/PRoot 只做脚本 smoke；GPU 与所有
  可比较分数必须在真机采集。设计与证据见
  `docs/research/performance-baseline-suite.md`。

## 验证

- 全新状态主窗口呈现四类视图，终端可直接打开；不要求用户先用命令行。
- 安装一个精选 GTK 和一个精选 Qt Wayland 应用：完整 plan、下载/验签/commit、desktop 发现、启动、重启持久化均正确。
- 安装一个无 `.desktop` 的 CLI 包：只出现在高级包管理，不伪装成应用卡片。
- 一个包提供多个 desktop entries、用户级覆盖、Hidden/NoDisplay/TryExec/Terminal/DBusActivatable 边界均符合规则。
- 模拟外部 pacman lock、plan generation 变化、签名失败、镜像失败、空间不足、刷新后升级失败；不会并发写库或产生无提示 partial upgrade，恢复状态可操作。
- 连续启动多个 foot 产生独立空间窗口；杀死一个 foot 不影响其它终端。`Terminal=true` 条目通过 argv 包装启动且无 shell injection。
- Linux GUI 以首个真实 toplevel buffer 创建空间窗口；可缩放主窗在任意长宽比下收到
  新 configure 并重排内容，图片保持来源比例而不是拉伸贴图。应用声明的 min/max 生效，
  固定对话框既不响应越界 resize，也不因 PICO 640×360 下限裁掉 window geometry；
  geometry 外的透明 CSD 阴影不形成窗口黑边，PICO floor 的额外区域保持透明。
- 已映射客户端自行改变 `xdg_surface` window geometry 或默认 surface geometry 时，匹配的
  PICO 容器和 Android Surface 必须自动跟随；宿主 resize configure 的回包不得形成反馈
  循环。验证同时使用通用确定性探针和至少一个真实 GUI 应用，不接受应用名特判。
- 主控 launcher 保持系统默认外观；Linux/媒体子窗口可在内容 Surface 外使用统一透明
  frame 避开 PICO 固定圆角裁剪。frame 必须按 Spatial density 从 dp 换算、计入 PICO
  container 尺寸和边界但不得计入 guest configure；配置为 0 时恢复旧 edge-to-edge 行为。
  媒体 Gate 必须反向验证外层四角与内容四角 alpha，不能只检查 bundle 字段
  存在或上层两角。
- 同一 Wayland client 创建启动窗、主窗和对话框时，任一 Guest 窗口自行退出后的迟到
  container close 不会断开仍存活的 sibling toplevel。
- 明确设置 xdg parent 的保存确认等 transient toplevel 不创建第二个 PICO 容器，而在父
  Surface 中居中、位于父内容之上且可拖动；modal 子窗口存活时父内容不接收误点击。
  child 大于 root Surface 时临时扩展同一 PICO 容器，不裁剪、不压缩、不改变普通
  xdg min/max；最后一个溢出 child 关闭后恢复 root 原尺寸和边界。
  未设置 parent 的终端及其启动程序保持两个独立空间窗口，不以进程关系自动嵌套。
- 应用中心关闭单窗口、停止一个 launch、关闭全部实例、PICO 按钮关闭和应用自行退出均符合模型，无孤儿窗口/process group。
- Android/PICO Back 按独立兼容能力注册表、catalog 或 desktop/user override 的显式
  能力路由：`history-alt-left` 注入 Alt+Left，`history-browser-back` 注入标准 Linux
  Browser Back，未声明应用执行 `pico-system` 窗口回退；一次输入不能同时走两条路径，
  也不能在当前 Activity 销毁后继续穿透到其它 Linux 空间窗口。声明 guest 能力时鼠标 Back 以 BTN_SIDE
  直通，未声明时走 PICO 回退；Forward 以 BTN_EXTRA 直通，未知按钮不得伪造左键。
  禁止在 Host 按 appId 特判，也禁止用超时、标题或像素变化猜测 Wayland 客户端是否已处理。
- 构造恶意 Exec/超长字段/坏图标/路径穿越/伪包名，解析器和 IPC 不执行注入、不越界、不崩溃。
- 中文/英文 IME、物理快捷键、文本剪贴板、基础音频与其它 PICO 窗口共存，日志无正文。
- 外接触摸板两指滚动保留连续像素/Finger 语义，contact 不得伪造左键拖选；
  Shift/Ctrl+方向键由有文本选区模型的 GUI 客户端执行字符/单词级扩选，窗口
  失焦不会留下粘连修饰键。foot 普通模式不承诺键盘选区（仅 search 模式有）。
- 包下载、目录扫描、rootfs 恢复和日志导出期间主窗口保持响应。
- 性能基线按钮幂等部署，安装/运行命令可见；模拟器 smoke 生成汇总且明确跳过无
  Wayland/GPU 目标，真机图形结果记录 renderer/backend/1920×1080。项目内持久入口
  `scripts/benchmark-emulator-linux.sh` 的 manifest 模式必须严格校验 rootfs/guest-base
  SHA；`scripts/local-emulator-linux.sh import-apk` 必须逐字节提取所选 APK，并分别记录
  matchesApk 与 matchesManifest；日常 `gui` 只启动已导入的持久文件系统。若只使用
  rolling 仓库重建 overlay，不能扩大为冻结 manifest exact 镜像证据。本地 GUI 只证明
  V1 客户端链路，不替代真机图形结果。
- mpv 1080p 连续帧不冻结/色条；若软解不达标，MediaCodec Gate 在同一 PICO
  Surface 上证明硬解，而不是只枚举 codec 名称。Chromium `chrome://gpu`
  renderer 为项目 Zink/Turnip，持续滚动/点击不在首轮 swapchain 后冻结。
  当前固定 AVC 流已证明 mpv L0 正确性回退只有 45.59 host fps、19.30% VO drop，
  decode-only 仍有 8.48× 实时余量；AVC 最小 MediaCodec Gate 与正式 HEVC 产品
  播放器 Gate 均已通过。产品 Gate 已覆盖音频、基本控制、真实帧/reference、Surface
  重建和 Linux checker 共存，但没有字幕、佩戴条件下长稳、Release 或头显最终画面，
  不能扩大为所有媒体格式/完整播放器验收。
  连续缩放回归还必须断言窗口尺寸实际变化、decoder Surface 不随 resize 次数
  重建、Surface generation/destroy 不变，并在极端比例终点重新通过
  TextureView 实际帧/reference 与窗口四角 alpha 断言。
- Debug ADB 媒体自动化的 open/control/capture/recreate/resize/close 必须走显式
  `RuntimeProbeService`；manifest broadcast 被系统接收或 `startservice` 返回文本均不算成功。
  打开入口至少断言本轮匹配 `mediaId` 的 `PLAYING`，控制 Gate 再按动作断言状态、实际帧、
  Surface generation/destroy、尺寸或关闭后置条件。

## 退出条件

- 普通用户能在不打开终端的情况下完成发现→安装→打开→运行管理→正常关闭→卸载闭环。
- PackageService/libalpm 事务、Arch 完整升级约束、恢复状态和安全 IPC 通过故障注入。
- foot 默认终端、手动添加、IME、剪贴板、音频有明确支持范围与诊断。
- Wayland-only 精选应用矩阵达到 roadmap MVP；未验证/XWayland 应用不会被误报为兼容。

## 暂不做

- 不承诺自动发现的所有应用都可运行，不根据“有 `.desktop`”自动加入精选目录。
- **商店不做 AUR helper / 任意 PKGBUILD / 第三方仓库**；终端预装 yay + `git`/`base-devel` 供高级用户。应用中心只检测 lock/generation 变化并刷新未验证状态。
- 不实现文件拖放、系统托盘、全局快捷键或完整 portal。
- 不因单个 X11-only 应用提前把 XWayland 隐式塞入本阶段。
- 不默认启用 foot server/client，先保留独立进程故障隔离。
- **禁止设备侧为开终端跑 `pacman -Syu`**（离线 overlay）。

## 风险

- Arch rolling transaction 可能把“安装小应用”扩展为较大系统升级：UI 必须先展示真实 plan，项目 runtime 隔离并可恢复，不能隐藏代价。
- libalpm ABI/语义随 rootfs rolling 更新：PackageService 与 pacman 版本成套锁定、启动时核验，升级纳入 Phase 8 回归。
- `.desktop` 标准和应用启动环境复杂：实现明确子集、提供未验证状态，不把 shell 兼容当便利。
- 关闭窗口与结束进程不等价：统一 launch/process/window 模型和 grace/TERM/KILL 策略，避免数据丢失与后台孤儿。
- IME 和音频是体验高风险：用真实中文应用/终端与 XR 音频逐项验证，不能只过自有测试框。
