# SpatialDesktop 进度台账

> 更新时间：2026-10-03

> 本轮 Mesa 26.2.2 驱动更新及 Debug G3/G5 回归已完成；通用呈现重构另行推进。交接见
> [视频与通用呈现性能 handoff](../handoff/phase6-video-performance-20260906.md)。
> Phase 6 整体及办公共存 1440p60 性能 Gate **未完成**；驱动升级不等于性能 Gate 通过。
> 自主 ADB 新旧版六轮/18 样本已完成：身份和双向原位供给已证，动画无稳定提升，
> 视频收益不一致；两版 fence hold 与 MPV 强制退出仍在。详见 Phase 4 §P，
> 此次定位为维护性升级，不称为 Adreno 840 性能优化完成。
> 同日丢帧修复试验：单遍合成与分发后绘制均未证明面板收益，已撤回；四规格 A/B
> 与失败回归见 Phase 4 §W。下一步需逐帧对齐等待链，不能继续以减少合成遍数替代归因。
> 后续 §X：Guest draw 平均约 26～28 ms，多数为该线程非 CPU 时间；取消 MPV
> 额外等待仍约 48% 丢帧。§Y 已细分到 timer 查询：约 19.7 ms/帧，发现 KGSL
> 零超时语义疑点。0003 候选已重编、19 项边界检查通过。连接恢复后已证原版
> 零超时 ioctl 阻塞；修复版完整 Debug smoke 152.3 秒通过。四规格三轮 A/B 与
> 同可见 Surface 数量补测已完成，支持保留 0003；补测 1440p60 output 丢帧
> 48.60%→39.65%，仍未达标。混合负载结果另列，不能宣称核心优化完成。
> 下一步对齐 Guest submit/fence-ready 与 Host L1 wait/upload/swap，定位剩余等待。

- 当前阶段：**Phase 6.1 应用商店实施中**（S6：三款代表应用商店全旅程与最终 Debug 真机完整 smoke 已证；头显/Release/事务故障注入未证）。事务终态保留与 client 断线按 tx 恢复已完成主机实现和测试；PICO OS 6.1 x86_64 Emulator 默认 smoke 通过，但其 Houdini 不能运行 ptrace PRoot，不能执行 PackageService Gate。历史 APK 的 PICO OS 6.2.0 Swan G3/G5 全矩阵已完成；当前会话 v7/包 v5 APK 真机完整 smoke 未跑。Phase 6 通用呈现性能 Gate **仍未完成**。
- Phase 6 仍开放：**Phase 6 通用呈现性能复核与 Host 视频剩余 Gate**。用户明确优先所有
  Linux 应用共享的优化，目标提高到 2560×1440@60 与放大窗口。当前通用 callback
  修正使同一 2100×1000@60 夹具的 Host 提交由 45.90 提升到 54.24 次/秒；L1
  stride 直传再减少约 1 ms 上传，但默认 Guest 播放仍未达零丢帧。临时取消 mpv
  额外 Wayland 等待可达 59.82 次/秒，说明不能把 45 fps 当成 L1 固有吞吐上限；
  该开关未写入产品。Host libmpv 已作为独立 Debug 媒体能力实现，不是透明接管
  其它播放器的系统解码层。`:media-bridge` 的 Debug 已升级版本 2 控制接口，
  AVC 1080p60 短时、软件解码、外置字幕与重建通过；Release 暂留 Android
  `MediaPlayer`，不打包 libmpv。旧 framework 的 HEVC 60 秒成绩不继承为新引擎
  Gate。当前所有优化和剩余问题见 Phase 6 验证分册。
  第二轮修正迟到 commit 白等下一 tick，三轮短测约 57～59 次/秒；随后默认
  1440p60 长样本仍只有 50.63 次/秒，现场有严重温控状态 3，不能宣称稳定达标。
- Phase 5 完成（G5 Debug smoke 闭合）。证据见
  `docs/research/device-validation-phase5.md`。
- Phase 4 已完成：G3-A/G3-B 在 L1 通过，G4=L2 闭死。

## 下一步

- **设置独立子集**：偏好/导航、共享更新与媒体入口、Application 工具任务已落地；
  维护侧已补 rootfs 使用权、安装确认、商店事务/供给互斥、rev-7 步骤失败即停、
  只读检查与跨步骤启动保护。历史证据见 Phase 6.2 §A～K。
  §L～N 补正常关窗、停止确认与原生角色观察；§O 已用停止许可覆盖检查→Shutdown
  →恢复/清理，期间暂停协议分派，失败恢复、成功丢弃旧请求，同 Handler 排序。
  最终 app 74/compositor-host 6/supervisor 54 项、模拟器实际协议矩阵与已装 smoke
  18.9 秒通过，rootfs/home 保留。生产未映射角色拒绝与空 STOPPED 会话清理已证。
  §P 修复恢复失败遗失取消：原 token 保留、计时限频重试；生产源码主机/Android
  各 7 项故障测试、真实确认 UI 取消/切页/确认与已装 smoke 19.0 秒通过。
  §Q 已修复供给写失败删除回执登记，使迟到合法 Exit 可以解除保护；不重发命令、
  不回填成功；supervisor 56/app 74 项、模拟器 26 断言与 smoke 16.1 秒通过。
  §R 审计复现 guest-init EOF 杀直接子进程及 Host 失败强杀；§S 已同步实现 v7
  保护/子树回执、Host 保留与 guest 排空。主机/模拟器 root 各 15 组实际进程、
  最终 APK Host 25 断言及已装 smoke 13.7 秒通过；API 20/supervisor 57/app 74、
  Rust 93 项通过（1 忽略）。GPG 常驻 agent 已由结构化命令模式管理，rev-8 配方
  保留原命令失败状态；宿主 PRoot 三组实验证实 0/1 退出码与子树回收。
  先前零状态是嵌套 PRoot 的实验偏差，已更正。最终增量安装未清 rootfs/home。
  §T 已在异常监管者的全会话后代回收后自然结束会话，不补成功、不杀普通应用；
  主机、宿主 PRoot、模拟器 root 各 18 组、Rust 94 项及已装 smoke 13.8 秒通过。
  普通后台进程长期存活时仍保留未知保护。下一步 Host 取消/实际 socket 写失败
  集成矩阵；ARM subreaper/供给与真实 JNI 故障仍未证明。
  真实 ARM 保存/退出、启动与 WindowId 关联、rev-8 GPU、头显、Release 及完整维护
  Gate 仍开放；S6/W0/W6 不据此完成。用户已切换后续测试至真机并禁止操作模拟器；
  §U 最新 Debug 已安装至 PICO OS 6.2.0 Swan，签名冲突卸载清除原设置/rootfs/home，
  APK 自带 rootfs/overlay 已恢复 READY，未恢复原 home 或 guest 软件，未跑自动 smoke。
  当前等待用户手动测试反馈和下一步要求，不自主继续测试。

- **Phase 6.1 S6 续**：PackageClient/PackageService 的断线恢复与 Debug 故障入口已实现；下一步仍需在可运行 arm64 PRoot 的环境执行 7002/7003/取消/重连 Gate，并专项验证真实长事务切页与 Activity 重建。用户现指定只用真机，最新 APK 安装后等待手动反馈，上述测试仍未执行；头显目视和 Release smoke 仍由用户完成。证据见 `docs/research/device-validation-phase6.1.md`。
0. **通用呈现优先**：callback/stride/suspended 已通过完整 Debug G3/G5 smoke；进一步定位
   提交队列、frame permission 与实际消费时序。EGL 时间戳探针能取得 queue/render/latch，
   但本次 PICO Surface 的 display-present 值为 INVALID，不能据扩展名宣称已获得
   `wp_presentation` 的真实显示反馈。继续验证通用协议/合成成本，Host-owned buffer
   PoC 独立排期；本轮按用户要求独立升级 Mesa，不以升级或 mpv 参数替代系统缺口修复。
   用户已确认办公串流共存正是目标工作负载，后半低帧率不能作为需排除的干扰。
   已补办公共存基线、L1 微秒计时和原始空间/Android 焦点日志；pre-commit GPU blocker
   消除 hold 但未改善吞吐，已撤回。用户第二轮不重启主软件的 1440p60 体验较流畅，
   仍有 VO drop 与 fence hold；只改变视线没有对应焦点/帧率骤变。自动三轮 OSC 显隐
   未复现严重卡顿，不能直接归咎控制栏。下一步分离 Host/Guest 冷启动、shader cache
   预热与鼠标/OSC 负载，再决定最新 buffer 就绪重绘或减少通用合成遍数。
   最新完整 Debug smoke 108 秒通过；所有数据及未证明项见 Phase 6 分册末节。
1. **补齐播放器剩余体验 Gate**：佩戴头显（或遮挡接近传感器）运行长时间热稳态，
   再补字幕/不支持格式的可解释回退，以及头显目视清晰度与声画同步。60 秒自动 Gate
   已覆盖视频 Surface 像素/reference、重建、Linux checker 共存、帧率与音频；5 分钟
   无人佩戴样本被 PICO `no_eye_and_psensor_far` 有序休眠中断，因此长稳仍未证明。
2. **冻结 guest→host 媒体请求边界**：版本 2 类型接口覆盖基础控制及速度/画质/音轨/字幕，
   应用中心从 Linux home 扫描后启动；后续若允许 guest
   主动请求，必须使用受控 FD/版本化 IPC，不传未压缩 RGBA，也不暴露任意 shell。
3. **Release 由用户测**（agent 不代跑）：见
   `docs/research/device-validation-phase6.md`。Debug↔Release 换装需卸载重装。
4. **性能基线真机采集**：项目内 AArch64 QEMU/PRoot 持久入口已构建，固定 rootfs
   `20260815` SHA、STREAM AArch64 构建、13 目标路由与报告 smoke 通过；新增 XLaunch/
   WSLg GUI、客体 foot 和 `test-cases/` 直连入口，可逐字节使用所选 APK 的两项资产。
   当前 Debug APK 自身携带 rolling guest-base `4282…0d48`，所以“匹配所选 APK”为 true，
   “匹配冻结 manifest `fbc4…b8494a`”仍为 false。下一步仍需从归档 APK 恢复冻结 overlay
   闭合 manifest exact Gate，再由用户在目视确认图形窗口后跑 `standard` 三样本。QEMU
   数字和本地 Pixman GUI 均不可比较。
5. **LibreOffice 最终目视与长稳态复测**：新发现的“启动后死窗口”不是输入或 GTK 回归，
   而是 Guest 已关闭启动小窗后，迟到 container callback 重开 Host 票据并断开整个共享
   Wayland client；终态 close 现被幂等忽略，修复后启动画面自关超过旧 4 秒期限仍不再杀死
   主 Calc。geometry 裁边后的主窗 PixelCopy 已无 GTK CSD 黑圈。下一步由用户在头显确认
   实体点击，再在窗口保持 PICO 可见/聚焦时补最终 APK 的 1000×1500 reflow 与较长办公 soak。

## 近期决策

- **商店事务与协议边界（2026-10-03）**：随机 tx 与 helper 源码缓存修复、同 tx 断线
  恢复、取消/确认/迟到回调所有权、只读终态核实和提交后列表重试已落地。响应校验
  v/requestId/tx、65534-byte+LF、快照必需字段及 parser 前 32 层结构；JSON 异常摘要
  不转存输入。v5 列表、计划和详情完整分页后才发布；确认页提供包名/版本清单。
  真实 libalpm 的 2000 包列表/搜索、2000 项升级、各 1000 项安装/卸载计划，以及
  1000 条转义 desktop 路径完整性通过；reply 超限不发送正文，元数据不可读、
  framing 损坏或 getter 缓存计数不符返回错误；合法空包保留。
  commit 单连接 64 MiB/100000 事件预算与超限按原 tx 恢复已实现；
  响应/分页/恢复共享单调预算已实现，慢速输入和后续连接不能续期；
  Android 连接先创建 FD 再设置剩余内核超时，5 项真实 socket 实验通过；
  外部 local/sync 变化后缓存重载、短读锁与旧计划失效已实现，35 条真实 libalpm
  集成响应通过；拿锁后复查提交，空计划按 no-op 完成。
  服务端普通连接共享 5 秒输入预算/最多 32 帧，control 每批共享 200 ms；非法帧
  拒绝尾部执行。22 项 socket 主机/Android 原生测试与 10 项生产连接集成通过；
  package-manager 62 项、app 21 项通过。
  请求 schema 全量解析后再拿锁/清 tx：拒绝嵌套/重复/非法转义和目标截断；
  65 项边界 + 4000 项独立语料在主机/Android 原生通过，16 项坏请求状态保留通过。
  当前 APK 默认安装因空间不足失败；本应用文件局部备份/恢复后独立安装成功，
  最终已装 APK smoke 14.7 秒通过（未重复安装），rootfs/home 保留、资产 hash 已核对。
  实际事务、清单交互/头显仍未证，见分册 §M～AF。
- **Emulator 停止线（2026-10-02）**：x86_64 AVD 默认 smoke/目录渲染已证，但 arm64
  ptrace PRoot 无法运行，故障 Gate 停在 runtime_session。真实事务/长事务页面生命周期、
  数据库修复、服务重启持久化及头显/Release 未证。内核 socket 超时已证，files
  framing 与外部改库后的缓存/计划失效已获主机证据；整次调用硬截止、其它元数据
  语义损坏与 ARM 下的扫描/读锁成本仍待补。服务 v5 请求 schema 的字段/转义
  审核已完成主机与原生实验。15 案真实 libalpm 诊断已证 local desc 损坏/非法或
  重复包目录仍可得到成功列表；已实现受锁的 desc framing/身份与目录-cache 对应检查，
  覆盖启动损坏及外部重载，23 项结构/34 项 RPC 与宿主 writer 通过；初始化前版本文件
  检查防止自动补写。S6→6.2 交接发现的入口 OR 首项匹配已修复：点击刷新目录后精确解析已安装 desktop，
  发现卡片也绑定实际入口；目录 48 项/app 21 项与最终已装 APK smoke 15.1 秒通过。
  窗口来源/状态投影已补，媒体来源拒绝后的幽灵记录已修复；窗口 47 项/app 24 项、
  最终已装 smoke 15.3 秒及实际拒绝清理回归通过，合法媒体 UI 点击因 accessibility
  null root 未证。共享导航也已落地：设置返回原详情/页签、Saver v1 与外层可复用 navigator；app
  30 项、最终 smoke 14.7 秒和 6 个键盘界面断言通过。启动结果现按调用保留，准备失败有
  独立提示，超时不称成功；runtime-supervisor 13 项/app 37 项、最终 smoke 14.8 秒与
  5 项实际失败提示 UI 断言通过。进程登记现拒绝未知/冲突确认、幂等重复与终态，
  runtime-supervisor 20 项/app 37 项、真实 guest-init 主机 5 类序列及最终 smoke 15.2 秒
  通过。下一步明确连接身份与 launch 生命周期共同证据，再做迟到窗口关联；
  launchId→WindowId、坐标命中及真实 Activity 恢复未证，接口尚未冻结（§AG～AL）。
  旧 helper 检查不能证明源码重编的事实更正保留在分册 §L/§N。

- **PICO OS 6.2.0 最终 Debug 全矩阵通过（2026-10-02）**：最终 APK 在 Swan 增量安装，
  未清数据；首次 GPU 供给的完整签名 rolling upgrade 用时 325.9 秒，暴露 smoke 只等待
  180 秒后就与事务并发启动探针的假失败。Gate 现按产品 pacman + Mesa 解包预算等待最多
  1800 秒的明确完成事件。供给完成后的全量复测 135.6 秒通过：Turnip/Zink L1、Mesa
  26.2.2 身份、确定性像素、方向/resize、多顶层/parent/popup/subsurface、关闭升级和
  3 次开闭循环全绿。干净 rootfs 修复后重放、头显目视、Release 与事务故障注入仍未证。

- **guest-base 缓存绑定配方与 rootfs（2026-10-02）**：旧缓存只按文件存在复用，导致
  配方已加入 `archlinux-appstream-data`、APK 却仍打入无 AppStream 的旧 overlay。现由
  manifest 固定配方 SHA、rootfs 资产 SHA 和 overlay SHA，构建 Gate 校验必需包，默认
  Debug smoke 校验 `extra.xml.gz`。PICO OS 6.1 Emulator 已完成最终 APK 安装、rootfs
  恢复和应用中心卡片渲染；目标真机 `--full` 已由上项补齐，模拟器本身仍不提供头显或
  Release 证据。

- **Mesa 26.2.2 已部署（2026-09-06）**：保留 0001/0002 平台补丁，资产
  `03b54793…91fd3e`、供给修订 `gpu-rev-5-mesa-26.2.2`。Linux Debug 511 task
  总 Gate 与真机 140.3 秒完整 smoke 通过；本轮 Turnip/Zink 精确版本、L1 像素和
  设备库 hash 均匹配。未清除设备数据。性能 A/B、1440p60、旧前缀迁移及 Release
  未证明，详见 `device-validation-phase4.md` §O。新 Host libmpv 的首次构建缺工具
  问题通过项目 Arch 域补齐，未修改系统或安装模拟器。

- **测试软件部署补齐 pacman 陈旧数据库恢复（2026-09-06）**：全新 Debug rootfs 首次
  安装可选软件时，旧 sync db 引用了镜像已清理的包并使五源全部 404。显式测试配方 v6
  现按 Phase 3 已验证边界重写 mirrorlist、每轮只删除 sync db、使用
  `--disable-download-timeout`，最多三次完整签名 `-Syu`；不做 partial upgrade。B3110
  安装后置条件、幂等 `already-ready` 与默认 smoke 已通过；滚动后的应用版本尚未重新做
  窗口/输入/头显兼容 Gate。

- **GPU 补丁后续流程写入约定（2026-09-04）**：原先只写了补丁目录和禁止 sed。
  新增 Mesa 补丁的编号、vanilla tarball、reshape 边界、重编、
  `GPU_PROVISION_REV` 与真机回归现以 `upstream/AGENTS.md` 为准；根
  `AGENTS.md` §7 与 `scripts/AGENTS.md` 指向该流程。

- **Mesa 0001/0002 补丁路径真机闭合（2026-09-04）**：按锁定 tarball +
  `apply-patch.sh` 重编 Mesa 26.1.6，artifact sha256 `9bbc6e40…45c5`，
  `GPU_PROVISION_REV = gpu-rev-4-patch-files`。B3110 Debug
  `smoke-device-linux.sh --full --quick` 全绿：G3-A Turnip L1、G3-B Zink L1、
  中心像素 RGB(16,32,48)。内容圆角把 framebuffer 四角打成透明，旧全帧 hash
  `3300064823994729253` 不再适用；方向探针改冻 `13130542287972177165`。
  Release 未跑。

- **Mesa GPU 补丁收口为 0001/0002（2026-09-04）**：原先只有
  `0002-wayland-fdless-zink-kopper.patch`；`system_has_kms_drm=true` 写在
  `build-in-wsl.sh` 的 sed 里，并和 0002 的内容 grep、ICD/EGL JSON、RUNPATH
  缠在一起。现拆成 `0001-keep-kms-drm-for-kgsl-wayland-wsi.patch` + 规范化
  0002（标准 `-p1` 路径、去掉源码里的项目路径注释），由
  `scripts/lib/apply-patch.sh` 对锁定 tarball 统一应用。Smithay/PRoot 去掉
  重复的 `apply_patch_once`。安装后 reshape 仍不是源码补丁。
  `VK_KHR_display` 候选 0003 仍未入库。

- **L1 fence 超时 hold 上一张成功画面，不复用 wl_buffer slot（2026-09-03）**：
  `wait_fence` 5 ms 未就绪时，旧逻辑返回该 `wl_buffer` 对象上次上传的 GLES
  纹理。WSI 循环 3–4 个 allocation，所以那是几帧前的像素，观感是退帧。
  现按 surface 记住上一张成功上传；超时 hold 它。B3110 上 2100×1000@30
  Focused 约 7% 的 L1 帧曾走这条超时路径。PICO 高负载下另有系统侧退帧，
  这条修不了。不要把超时改成 100 ms 阻塞合成器线程。

- **看见即 16 ms，linux-dmabuf LINEAR 走 L1（2026-09-03）**：XR 里 Sighted/Visible
  窗口不再用 32 ms frame callback。`default_visible_pace_ms` 与
  `CompositorStartConfig.visiblePaceMs` 默认改为 16；`recomputeVisibility` 的
  2/1/0 映射不变（Sighted 仍是 Visible，不伪装 Focused）。B3110 上 2100×1000@30
  testsrc2 的 L1 画面二维（`unique_rows=5 unique_columns=5`），因此删除 managed
  `/usr/local/bin/mpv` 的 `MESA_VK_WSI_DEBUG=sw` 包装器；catalog 仍走 `/usr/bin/mpv`。
  新 Debug 复测：Sighted 30 drop ≈0.29%、Focused 30 drop 0、decode-only 8.52×；
  Focused 60 `max_frame_drop_count=156` / OSD 158 ≈ **22%**，无 desync OSD 但未达
  像素速率，停改 compositor。不按 `app_id` 分支，不接 guest 硬解，1080p60 零丢帧
  仍只承诺 host `:media-bridge`。数字见
  `docs/research/device-validation-phase6.md` 2026-09-03 节。

- **Linux 应用返回采用显式能力契约（2026-08-29）**：Wayland 键盘/指针事件没有
  handled/unhandled 回执，不能可靠实现“先投递、无响应再关闭”。返回能力现与精选目录
  解耦：独立 `input-capabilities.json`、catalog 和 desktop/user override 共同声明窗口打开时
  冻结的 `pico-system`（默认）、`history-alt-left` 或 `history-browser-back`；Host 只执行
  通用语义，不含应用名分支。Chromium 使用标准 Linux Browser Back，Thunar 使用
  Alt+Left。Swan 同一实体输入的 KeyEvent/平台回调及跨 Activity 迟到投递由进程级事务
  统一去重，默认回退关闭当前窗口后不会继续穿透后方窗口。声明能力时
  鼠标 Back 直通 BTN_SIDE，未声明时走 PICO 回退；Forward 直通 BTN_EXTRA，未知按钮不再
  误作左键；仍不以标题、画面或超时猜测处理结果。B3110 最终 Debug 包已证明 Chromium
  同一窗口从 IANA 页面回到 Example Domain；此前实体手柄已证明 Thunar 多次完成 guest
  历史回退并保持同一容器，默认 GIMP 回退则只关闭当前窗口且 12 秒后后方 Chromium 仍存活。

- **应用接入与最终部署统一审核（2026-08-29）**：新增仓库级
  `$spatial-app-deployment`，所有测试配方/目录新增应用、wrapper/启动特判、Host 专用
  Activity 和“未验证→精选/可发布”升级都必须先声明接入等级，再审核来源、结构化启动、
  统一窗口/输入/生命周期、安全和真机证据。共同窗口字段必须完成“定义→传输→每个消费者→
  resize/recreate→实际 Surface”的反向审核；配套静态 tripwire 曾准确发现
  `MediaPlayerActivity` 只消费透明 frame、未消费内容小圆角。该缺口现已修复并经真机
  四角 Gate 闭环。

- **媒体窗口统一透明外缘与小圆角（2026-08-29）**：`MediaPlayerActivity`
  现消费共同内容圆角字段，并将视频显示从不受公开 View outline 可靠裁切的
  `SurfaceView` 改为仍直连 QTI 硬解 Surface 的 `TextureView`。内容容器以显式 round-rect
  path 同时裁切画面和底部控件，解决媒体四角为直角及上圆下方。B3110 Debug
  固定 AVC Gate 已证明外层和内容四角 alpha 全为 0、实际视频帧/reference 一致、
  Surface 重建后续播、Linux checker 共存、QTI AVC 硬解及 1135 帧零丢帧。

- **GTK 滚轮事件必须独立 Wayland frame（2026-08-29）**：PICO/Android 已把实体
  `ACTION_SCROLL` 送到 Chromium、LibreOffice 与 GIMP；差异来自 GTK 3 在同一
  `wl_pointer.frame` 含 motion 时只 flush motion，旧实现因此饿死 axis，而 Chromium
  恰好容忍。Activity 现先提交事件坐标的 motion + frame，再提交 axis + frame；native
  焦点补偿也统一使用 Android eventTime。B3110 Debug 的 GTK 最小探针 0→6、Calc
  1～25 行→44～68 行、GIMP 画布位移均通过；清理临时注入接口后的最终 Debug 包和默认
  smoke 已通过，Release 与最终实体滚轮手感仍由用户复核。

- **媒体 Debug 控制统一改为显式 Service（2026-08-29）**：旧 NOTE 的
  `OPEN_MEDIA_PLAYER` 两次在 PICO OS 6.1 manifest broadcast 队列中保持 deferred，文件和
  receiver 均正常但从未进入 `onReceive`。媒体 open/control/capture/recreate/resize/close
  现全部迁到 `RuntimeProbeService`，旧 receiver 的媒体 action/分支已删除；新 NOTE 入口只在
  匹配 `mediaId` 的 `PLAYING` 后成功。B3110 固定 AVC 已通过控制、实际帧/reference、Surface
  重建、resize 与 close，旧 pending 记录没有增加；本轮 HEVC Gate 因源站 TLS EOF 未复跑，
  不改写既有 60 秒性能结论。

- **客户端自主 geometry 通用同步（2026-08-29）**：已映射 `xdg_toplevel` 在非 Host resize
  期间自行改变可见 geometry 时，现经 Rust→JNI→Kotlin 主线程自动调整对应 PICO 容器；
  Host target/settle 回包被抑制，连续请求按 windowId 合并，不含 GIMP/GTK/app-id 特判。
  B3110 Debug 的确定性 1600×900→1920×1080 探针和真实 GIMP
  1684×1566→1736×1655 均恰好一次请求，Surface/PixelCopy 四边完整。完整 smoke 的异步
  启动已迁到显式 Service；旧 readback/close/input broadcast 仍会被固件延迟，整体报告
  未全绿，不能误记为产品 resize 失败或新 Gate 全通过。

- **明确 xdg parent 的 transient 子窗口改为父容器内合成（2026-08-29）**：根
  `xdg_toplevel` 继续独占 PICO Planar WindowContainer；仅 `set_parent` 通过现有环检测的
  child 与 popup/subsurface 一起进入根 Surface 的 top-first render/input tree。子窗口按
  immediate parent 居中并限制在根画布内，合法 `xdg_toplevel.move` 可拖动；新增
  `xdg-dialog-v1` modal hint，modal 命中范围外不再穿透父窗口。PID/进程树/appId/标题/时序
  均不参与识别，因此终端启动的独立程序不会误嵌套。Linux 全量 Debug 构建 502 tasks 与
  window-model 51 tests 已通过。B3110 Debug 进一步证明 738×434 Recovery child 不产生第二
  PICO container，而是把 644×360 root 临时扩展为 738×434；二级 591×114 确认框按
  immediate parent 居中、`No/Yes` 可点，child 全部关闭后 root 自动恢复 644×360。
  PixelCopy 已证明完整画面无裁剪/非等比压缩；modal 背后父控件误点阻断与实体拖动手感
  仍待头显复核。

- **LibreOffice popup 合成与输入统一坐标（2026-08-29）**：Impress 菜单不是独立 PICO
  WindowContainer，而是父 Linux 容器内的 `xdg_popup`。renderer、pointer hit-test 与
  outside-press 现统一使用 Smithay 规范的
  `toplevel_geometry.loc + popup_offset - popup.geometry.loc`；B3110 Debug PixelCopy 已
  证明 File 菜单贴合菜单栏，`Open…` 高亮并真实创建文件选择窗口，菜单外点击也只关闭
  popup。Release 与实体光标全菜单长稳仍待用户复测。

- **Thunar 基础文件管理（2026-08-29）**：可选软件配方 v3 已在 B3110 Debug 完成
  `thunar 4.20.9-1` 完整签名安装。首次直接启动暴露零字节 machine-id 与 Glycin/bwrap
  两个确定性阻断；现以应用私有 session D-Bus 和仅允许官方 Glycin loader 的受控 wrapper
  修复。真机 PixelCopy 已显示五个测试目录，目标窗口输入真实创建目录；本地 AArch64
  headless Weston 也取得 `xdg_toplevel`。当前只承诺 Linux home/rootfs 基础操作，不承诺
  gvfs 回收站、远程文件系统、挂载或缩略图。

- **Mousepad 轻量文本编辑（2026-08-29）**：可选软件配方 v4 新增 `mousepad 0.7.0-1`；
  直接启动复现无 session D-Bus 与 Glycin/bwrap SIGABRT，现通过应用私有 wrapper 复用
  allowlist loader shim。B3110 Debug 已以实际 Surface PixelCopy 证明 UTF-8 中英文窗口，
  并通过目标窗口输入、保存及持久文件 SHA-256 变化完成编辑闭环；可选拼写插件、Release
  与头显目视仍未证明。

- **GIMP 3 图像编辑（2026-08-29）**：可选软件配方 v5 在 B3110 Debug 安装
  `gimp 3.2.4-2` 及 40 包依赖。直接启动的 D-Bus/Glycin 阻断以同边界 wrapper 修复；
  真机已完成 PNG 导入、实际画笔 stroke、XCF 保存和关闭后重开，原始 PNG 哈希不变。
  可选格式/脚本/远程 URI、Release、头显目视与大图长稳仍未证明。

- **后台无窗口 Codec2 基线收口（2026-08-29）**：Debug-only
  `BackgroundVideoBenchmarkService` 仅用 Android `MediaPlayer` + PRIVATE `ImageReader`
  建立不创建 PICO 窗口的单/多路基线；重复 start、无效配置和 setup 失败的资源
  回收已收口。Debug 真机单路 1080p60 补测为 59.599 fps、零丢帧；该结果不证明
  PICO Shared Space 出图，Release 仍由用户运行静态 smoke。

- **普通 Linux 应用统一依赖共享音频（2026-08-29）**：终端与目录应用不再由 UI、Debug
  Service 或具体应用分别启动 PulseAudio；`GuestAppLauncher` 的共同入口单飞确保服务，
  失败时记录音频降级但继续启动应用，PackageService 与诊断 probe 分离。真机已用任意 argv 的 MPV 首应用
  和 Chromium 分别证明 PCM→Pulse→FIFO→Android AudioTrack，规则不含浏览器特判；头显
  扬声器实听、长时声画同步与其它 PICO 系统音共存仍未证明。

- **子窗口使用可关闭的透明外缘规避固定圆角裁剪（2026-08-29）**：PICO OS 6 / Spatial
  SDK 6.0 的 WindowContainer 圆角为固定系统设计，DSL/manifest 均无半径入口。launcher
  保持现状；Linux 与媒体子窗口默认把 12dp 透明 frame 计入 PICO container 尺寸，内部
  Surface/Wayland configure 保持应用内容尺寸；Linux 可见 geometry 的四角另用 8dp
  小圆角对称裁切，禁止以 `32dp - frame` 推成接近系统外框的大圆角。构建属性
  `spatialChildWindowTransparentEdgeDp=0` 可完整恢复旧 edge-to-edge 风格。本地主机已通过
  默认/禁用配置编译和尺寸纯逻辑测试；Debug 真机进一步证明 1806×1018 内容对应
  1854×1066 container，1000×1500 resize 对应 1048×1548 且 Surface 保持内容尺寸。
  四角 alpha 对称性已由 Surface PixelCopy 证明；最终 8dp 小圆角的 Shared Space 主观
  观感因避免再次冷启动资源库而留给用户复核。

- **Linux 容器只承载 xdg window geometry，终态 close 不重开票据（2026-08-29）**：GTK
  buffer 在 `(26,23)` geometry 外的透明 CSD 阴影不再计入 PICO WindowContainer；render
  tree 负偏移裁边，输入正偏移还原 surface 坐标，PICO 最小尺寸补区保持透明。Calc 死窗
  现场同时证明 Guest 启动画面关闭完成后，迟到 Host callback 曾在 4 秒后错误断开所有
  LibreOffice sibling toplevel 共用的 client；model/ticket 都不存在的关闭现只作终态确认。
  修复版主 Calc 首图无黑圈且跨过旧断连期限仍存活；最终实体 click 与聚焦态非等比 reflow
  仍需补证，不以 ADB hash 或暂停后的最后一帧冒充成功。

- **同 APK 本地 GUI 客体（2026-08-28）**：`local-emulator-linux.sh import-apk` 显式从
  项目 Debug APK 提取 AArch64 rootfs、guest-base 和 guest-init，并替换持久
  rootfs/home；日常 `gui` 只启动已有文件系统，不读取或校验 APK，客体修改持续保留到
  下一次显式导入。`gui-shell`/`gui-exec` 可从新的 WSL 终端附着运行中的 Wayland socket，
  让长命令使用 WSL 复制粘贴而把应用窗口继续输出到 XLaunch。host-only
  Weston 用 X11 backend + Pixman 把 Wayland 桌面承载到 XLaunch，`gui-smoke` 用 headless
  backend 验证 AArch64 foot。`test-cases/` 直接 bind 为 guest
  `/home/spatialdesktop/SpatialStudioTestCases`，无需 ADB/push。该入口只证明 V1 userland、
  命令与 GUI 客户端链路，明确不证明 PICO/GPU/性能；真机后装包和已修改 home 不属于
  APK，也不会在未读取设备时自动镜像。

- **视频窗口缩放保持媒体比例且稳定 decoder Surface（2026-08-28）**：播放器不再把
  固定 1920×1080 Surface `MATCH_PARENT` 拉满任意比例窗口；显示层按媒体元数据
  fit-center，decoder buffer 固定为源实际尺寸且不随窗口中间尺寸重配。修复前设备日志在
  约 18 秒拖拽中记录 123 次 `surfaceChanged`；修复后 32 次连续 resize 的计数保持为初始化
  的 1 次，generation/destroy 均不变。1920×1080 源→3400×829 窗时显示区域为 1474×829，
  720×1280 竖屏源在 1920×1080/900×1500 窗中分别为 608×1080/844×1500；最终 PixelCopy
  与 reference 均通过。自动证据不包含 PICO Shared Space 最终整窗截图，头显长按缩放手感
  仍由用户目视确认。

- **自由窗口尺寸与渲染正确性闭环（2026-08-28）**：空间 Linux 窗口改为以首个真实
  `xdg_toplevel` buffer 创建 PICO 容器，并把后续 Surface 尺寸回送 configure；真实横图、
  竖图、全景图和 LibreOffice Calc/Format Cells/Save As 已在 Debug 真机覆盖自然初始尺寸、
  900×1500/2200×700 等任意比例、应用 min/max 与固定窗。修复了 L1 y-inverted 导致整窗
  纵向色带、Mesa resize padded stride 导致 client 断连，以及固定 GTK CSD 视觉包络被
  xdg geometry 裁切；最终图片 L1 与 wl_shm PNG byte-for-byte 一致，Calc 改尺寸后按桌面
  语义增加/减少可见行列而非拉伸整张贴图。Release、MPV 默认 L1 视频与头显主观拖拽仍未证。

- **真机命令面收敛为 WSL/Linux（2026-08-28）**：删除全部 PowerShell 设备脚本和
  171 MiB 项目内 PowerShell 运行时；历史 Phase 2～5 一次性 benchmark/路线探针不再
  保留，仍有回归价值的安装、rootfs、G3/G5、正式播放器和后台视频能力整合为
  Bash/Python + Linux adb。综合 smoke 默认只验证 APK/rootfs，不创建测试窗口；只有
  compositor/window/GPU 改动才显式 `--full`。迁移真机轮已证明 ADB、安装、rootfs、
  Vulkan、窗口/popup/subsurface/关闭链可执行；EGL 固定颜色参数修复后的完整矩阵按用户
  要求未重复运行，不能记为新一轮全绿。

- **同 rootfs AArch64 基线容器（2026-08-28）**：新增项目内 PRoot + 固定 QEMU
  10.2.1 入口，默认逐项校验 APK rootfs/guest-base SHA，支持 build/smoke/单目标/shell。
  官方 rootfs `20260815` 已逐字节复现并通过 aarch64 doctor；今天 rolling 仓库重建的
  guest-base 为 `4282…0d48`，不等于 manifest 的 `fbc4…b8494a`，严格模式已证明拒绝，
  显式诊断模式把 `guestBaseMatchesApk=false` 写入 state。smoke 实际验证离线源码与
  STREAM AArch64 构建，再遍历 13 目标并生成 FAILED=0 汇总；修复了 GNU tar 只读目录
  提取顺序和无可读 sysfs 时 system-info 假失败。模拟器不证明 PICO/KGSL/性能数值。

- **正式 HEVC 播放器 Gate 收敛（2026-08-24）**：在 Debug AVC 最小 Gate 后新增
  独立 `:media-bridge`、产品 `MediaPlayerActivity` 和应用中心 Linux home 视频入口。
  固定 hash 的 HEVC 1920×1080@60/AAC 流经 `c2.qti.hevc.decoder` 与
  `c2.android.aac.decoder` 直接输出 PICO Surface/Android audio。控制会话与无 seek
  的 60 秒性能会话隔离，避免把 seek flush 误算稳态 drop；最终连续两轮分别为
  3552/3551 帧、均零丢帧，P05 59.67 fps、中位 60.00 fps、underrun 0。过程中保留了
  样本实际 600.05 秒导致超时、暂停日志误匹配、硬链接被 SELinux 拒绝和 `stop()`
  使 vendor 终态指标偶发缺字段等失败证据；最终释放前读取 live metrics、以
  `dumpsys media.metrics` 的新会话终态作 2% Gate。后续又以 PixelCopy+reference
  自动证明非黑帧/非条纹且动态变化，强制 Surface generation 1→2、destroy 0→1 后
  继续出图/续播，并保持 Linux checker readback hash 不变。修复后两次稳态终态
  3810～4279 帧、零丢帧，
  P05 59.67 fps、underrun 0。一次 5 分钟无人佩戴样本在约 75 秒后命中 PICO
  `fallback_sleep source=no_eye_and_psensor_far`，不是播放器或热失稳；不能用 shell
  修改受保护的 factory-test 属性，故佩戴条件下长稳、字幕、Release 与头显最终画面
  仍未证明。

- **视频 1080p60 路线收敛（2026-08-24）**：固定 hash 的 30 秒 AVC 测试流在
  guest mpv L0 路径最终为 19.30% VO drop、45.59 host fps，而 decode-only 达
  509 fps；两种 host pacing 候选均无收益并已撤回，停止继续微调软件提交链。
  同一输入直接由 `c2.qti.avc.decoder` 输出到 PICO Surface，连续四次均渲染
  1800/1800 帧、60.000 fps、零丢帧，首帧 239～290 ms。该轮只证明最小硬解
  Surface；正式 `media-bridge`、音频/控制、HEVC 1080p、Surface 重建和 Linux checker
  共存已由上一项后续补证，字幕、佩戴长稳、Release 和头显目视仍未证明。

- **Calc 填充柄最终根因闭环（2026-08-24）**：最后一次失败现场再次证明实体 release、
  grab、focus 全部闭合，但 release 后 Calc 不再 commit；严格静止坐标对照也纠正了此前
  “readback hash 改变即 client 恢复”的错误推断，因为周期 UI/强制 readback 本身会改变
  hash。代码审计发现 `pending_callbacks: HashMap<WindowId, PendingCallbacks>` 的两个写入点
  都以新批次覆盖旧批次。填充柄的主 surface/helper surface 会在 16ms 内密集提交，被丢弃
  的 `wl_callback.done` 令 GTK 永久等待；普通单 surface 拖动不易命中。修复集中为一个
  callback 入队方法，两处调用从 replace 改为 append。诊断版真机实际记录多次
  `frame_callbacks_merged(added=1,total=2)`，release 后连续出帧，用户确认问题“完美解决”。
  临时合并日志与测试 helper 已从最终代码删除，只保留必要行为和模块不变量。

- **Calc 外层焦点中断 + guest-init 单核修复（2026-08-24）**：真实物理鼠标长拖拽在
  Activity、单 seat、Smithay 三层完整到达，grab `false→true→false`；直接 Wayland
  点击仍使同一 Calc readback 改变并立即出帧。LibreOffice/GTK 和项目输入链没有卡死，
  后续实体点击是在 PICO Connect 保持系统焦点时未再命中 SpatialStudio WindowContainer。
  同现场另发现 guest-init 对成功 exec pipe 的 HUP-only 事件处理缺失，造成长驻程序期间
  单核约 90% 忙循环；已修复、全量 Linux Debug 451 tasks 通过并覆盖安装。真机 `sleep 30`
  Gate 中 guest-init 连续采样 0 tick/0.0% CPU，rootfs/home/LibreOffice 文件均保留。该
  性能缺陷会放大发热和系统压力，但不是当前焦点故障的充分根因。详见
  `docs/research/device-validation-phase6.md`。

- **点击/拖动焦点对照（2026-08-24）**：新 Calc 在 `Focused` 时，Android 全局 tap 与
  实体普通点击都能完整进入 Activity/seat/Smithay 并驱动 readback 更新；真实拖动的
  motion/release/grab 仍完整闭合，但拖动后容器只回到 `Visible`，系统焦点转至 PICO
  Connect。SDK tagged-container restore 在 focused 与 visible-but-unfocused 两种现场均
  返回 false，Android task 前置也不能恢复 Shared Space 命中；两条路径已停止。用户关闭
  PICO Connect 后，旧 Calc 虽重新取得 Android 焦点，点击/方向键仍不再出新内容；重启
  session 并使用全新 LO profile 后，Android mouse 的普通拖动和 `1、2→两格→填充柄`
  对照均能继续重绘、保持焦点。随后用户在 PICO Connect 关闭时用真实手柄再次复现，
  证明 Connect 不是必要条件；该次 release/grab 仍闭合，Calc 内部状态却不再响应直接
  点击。安装 DnD 诊断后的 Connect-on 新现场没有 `dnd_started/dnd_dropped`，末次拖动
  越过窗口左边界后 PICO 将容器降为 Hidden；直接 Wayland 点击使 hash 改变，说明这次
  是外层命中丢失。当前至少存在两种可见症状相同、恢复边界不同的状态，尚不能归并根因。

- **Smithay popup grab 缺口（2026-08-24）**：对照 Smithay 0.7 上游 anvil 后确认，旧
  `XdgShellHandler::grab` 只保存 `PopupGrab`，没有把 keyboard/pointer grab 安装到 seat，
  `PopupManager::cleanup()` 也从未周期调用；client 自销毁 popup 后 active stack 可残留。
  已补齐上游 grab 安装、冲突拒绝和 timer/destroy cleanup。Linux 全量 Debug 451 tasks
  通过并覆盖安装；真机 popup probe 已得到 `popup_grab_started`、outside dismiss 和最终
  pointer release。新 Calc 已启动，真实填充柄复测尚未完成，暂写“候选修复”而非已解决。

- **Calc click-to-focus 顺序缺口（2026-08-24）**：popup 修复版的真实填充柄现场没有
  `popup_grab_started`，禁用 GTK mouse grab 也仍复现，故 popup/GTK grab 候选已达到
  停止线。实体普通 press serial 408 先投递，PICO focus 回调约 10 ms 后才设置 Wayland
  keyboard focus；同一实例接受直接 Wayland 点击后 readback 改变，证明该现场不是 client
  内锁。现对无 pointer/keyboard 协议 grab 的 press 同步执行 click-to-focus，再投递
  `wl_pointer.button`；有 popup 等协议 grab 时不抢焦点。全量 Linux Debug 451 tasks 通过
  并覆盖安装，rootfs/home 保留；真机降焦后的定向 press 日志已证明 `seat_focus=true`
  位于 `pointer_button_detail` 之前且随后连续出帧。真实填充柄目视结果仍待用户确认，不能
  把这一定向 Gate 写成最终解决。

- **LibreOffice 预检（2026-08-23）**：Arch ARM `libreoffice-fresh 26.2.5-2` 的
  Writer/Impress/Calc 官方 QA 文件已在 Debug 真机完成中文编辑、ODF/OOXML
  保存重开、三独立 1920×1080 窗口、不同 readback 与滚动验证。三窗约 529 MiB RSS，
  2 分钟驻留无错误，只能判定“可进入体验测试”，不能判定长期稳定。Android SELinux
  阻止 `oosplash` 读 `/proc/version`，Glycin 2.1.5 的 bwrap namespace 也不兼容
  PRoot；设备私有包装器/shim 尚未产品化，禁止把降级图片隔离的测试方案直接固化。

- **可移植 Arch 性能基线（2026-08-22）**：APK 部署版本化脚本与固定 hash 源码，用户以
  `su` 显式执行完整 `pacman -Syu --needed`；计算/编译、内存、I/O、图形、
  持续负载可单项/分类/全套运行并生成 CSV/Markdown。同 rootfs 的 AArch64
  QEMU/PRoot 环境只用于功能 smoke，不采信性能数字。B3110 Debug 真机已完成按钮幂等
  部署、完整 Syu/依赖安装、uid 1000 非图形 smoke 及 Zink/Turnip 图形 smoke；
  glmark2/vkmark 固定 1920×1080 FIFO 三场景均为 20 分。正式 `standard`/`soak` 与
  头显目视仍未证明。Linux 全量 Debug 445 tasks 和升级后 Phase 6 smoke 均通过。

- **统一本机配置（2026-08-29）**：ADB 的 local/Windows 模式、Windows adb/X Server
  路径与启动策略、设备序列号、本地模拟器 APK 和设备等待时间集中到被 Git 忽略的
  `spatialstudio.local.toml`；Git 只分发参考 TOML。所有设备入口继续经过统一包装器，
  不再接受散落的端口/Windows 路径环境变量。
- **WSL NAT 主机构建与设备入口（2026-08-29）**：`bootstrap-linux.sh` 在项目内
  准备 Linux SDK/NDK、Rust/Zig/Meson 与 Arch PRoot 构建域；Gradle 资产生产和真机
  install/smoke/bench 已统一为 Bash/Python + Linux adb，不再依赖 PowerShell。设备入口
  全部经过 `adb-linux.sh`：Windows adb server 持有 USB 并以 NAT 可达方式监听，Linux
  client 从默认路由发现 Windows host 后使用 `-H/-P`，防火墙只放行 WSL NAT 子网。
  旧的 `127.0.0.1:5037` mirrored-networking 假设已删除。该条不新增产品 Gate 事实。
- **Ubuntu/Arch WSL 宿主 bootstrap 拆分（2026-09-02）**：Ubuntu 入口为
  `bootstrap-ubuntu-linux.sh`，Arch 入口为 `bootstrap-arch-linux.sh`；
  `build-linux.sh` 默认仍先跑 Ubuntu bootstrap，Arch 用 `build-arch-linux.sh`。
  项目内 `tools/arch-host` 构建域不变。该条不新增真机 Gate 事实。
- **可选测试软件供给（2026-08-28）**：新增显式一次性
  `provision-test-apps-linux.sh local|device`，完整签名 Syu 安装并后置核验 mpv、imv、
  LibreOffice、Chromium；本地 AArch64 四项 `xdg_toplevel` smoke 通过。B3110 Debug
  rootfs 已完成 v2 设备部署，Calc/Writer/Impress/Chromium/imv/mpv 六个固定样例均创建
  新 WindowContainer，重复部署返回 `already-ready`。该入口不启动 Activity、不发送
  资源库广播；Release 未验证。
- **离线 guest-base（Phase 6）**：foot/字体/git/base-devel/pulse/yay 打进 APK，
  `RootfsManager` 宿主侧 overlay。`ensureProvisioned()` 只认 `/usr/bin/foot`。
  开终端/商店/GPU pacman 前 root 跑 `pacman-key --init --populate`（不阻塞 Syu）。
  GPU provision 仍独立（可联网）。禁止设备 Syu 当产品镜像。
  终端 uid 1000：`pacman`/`yay` 需要 `su`（默认密码 `root`）。
- **yay 仅终端**：官方 aarch64 发布包 GPL-3.0；发现视图不出现 AUR 卡片。
- **IME = Android InputConnection** + Smithay 补丁 0002 compositor-as-IME；
  不引入 fcitx/PICO 专用输入 API。
- **视频硬解可改架构**：Swan 有 QTI Codec2 AVC/HEVC/VP9/AV1；guest mpv
  不能跨 glibc/Bionic 直接用 MediaCodec。优雅路径是 host libmpv/MediaCodec
  直接输出 PICO Surface，guest 只走结构化控制/媒体 FD。
- **L1 cache 语义修正**：cache 只复用 GLES texture allocation；复用的
  Wayland buffer 每次 present 必须等 fence + 按 damage 更新。旧 6ms P95
  没有持续上传，不能再引用。
- **dma-buf sync UAPI 单一实现**：L1/L2 共用 8 字节
  `dma_buf_export_sync_file` 与 `0xC0086202`，flags 固定 RW(3)；禁止复制 ioctl
  常量，避免结构尺寸再次漂移。
- **MPV 正确性回退限于单进程**：托管包装器设
  `MESA_VK_WSI_DEBUG=sw`，Turnip 仍渲染，Mesa 以 `wl_shm` present；不全局
  改环境，不回退 Chromium。Phase 4 固色 G3 不再作为复杂视频内容正确的证据。
- **每次点击终端新 launchId**（去掉 foot 单飞拒发）。
- **guest hardlink（2026-08-18）**：SELinux `file:{link}` 拒绝；PRoot 必须
  `--link2symlink` + `PROOT_L2S_DIR` + `-b <rootfs>:<rootfs>`。
  证据见 `device-validation-phase2.md` §15。

- **G5 popup 合成（2026-08-17）**：`draw_render_elements` top-first。
- Mesa 26.2.2 + 补丁 0001（KGSL+Wayland 保留 libdrm）/ 0002（fd-less Kopper）；当前路径 L1，Release 待用户验证。
