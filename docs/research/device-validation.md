# PICO 空间 Linux 应用真机验证记录（索引）

> 设备：PICO Swan / B3110。本文只做索引；各阶段的事实与复现方法在独立文档中。
> 推导和最终选型见 `docs/research/technical-route-analysis.md`。

> 2026-09-06 驱动更新：Guest Mesa 26.2.2 已重编并部署，Linux Debug 总 Gate 与
> 140.3 秒 G3/G5 完整 smoke 全绿，实际库 hash 与资产一致；无数据重置。
> 详见 [Phase 4 §O](device-validation-phase4.md#o-mesa-2622-升级2026-09-06)。
> 随后 agent 自主完成六轮交替安装、18 个 1080p 动画/视频样本，实际库身份及双向
> 原位供给已证；没有稳定的全面性能提升，两版均存在 fence hold 和 MPV 强制退出。
> 见 [Phase 4 §P](device-validation-phase4.md#p-mesa-新旧版自主-adb-对照2026-09-06)。
> 办公共存 1440p60、长稳及 Release 仍未证明，短测不能替代这些 Gate。
> 真实 2K60 网络全片与同源 H.264 分辨率/帧率对照已供给，见 Phase 4 §Q 和根
> `TEST-CASES-NOTE.md`；文件/帧数已证，当前串流现场未获得 Linux Surface，不能记为播放出图通过。
> 随后用户从终端播放触发双窗退出：已定位为 foot client 的 `commit rate exceeded`
> 协议断开，而非已证 GPU 崩溃；直接 Service 启动未覆盖此路径。证据及未证明根因见 Phase 4 §R。
> MPV 真实统计面板三次读取确认持续输出丢帧，Host 同时出现 fence timeout 保留旧画面；
> 面板 60 fps/60 Hz 不代表最终显示正常，也尚未归因为 Mesa bug，见 Phase 4 §S。
> 2026-09-07 补同源 MPV 本机/设备 Debug 多轮对照：设备默认 output 丢帧中位数
> 38.31%，关闭内部 Wayland 等待后仍有 26.09%；本机 WSLg 同样丢帧，不能作为
> 高通驱动独有故障证据，完整环境差异、失败轮与计数口径见 Phase 4 §T。
> 同日补四规格同源 H.264 矩阵（Phase 4 §U）：固定 Debug 合成器调度后，两种 60 fps
> 规格仍明显高于 WSL 丢帧；1440p30 波动大。额外性能瓶颈已证、Mesa 内部归因未证，
> 核心性能优化不能标为完成；异常样本与补测限制均保留。
> 丢帧归因补测见 Phase 4 §V：同一 H.264 1440p60 纯解码三轮约 1.64～1.75 倍实时；
> Host 单次 render 约 5 ms 与 73～82 ms 提交间隔有明显差距。等待/同步链优先排查，
> 尚未定位唯一根因，不能承诺仅改 Mesa 即解决；本轮未改产品或驱动。
> 随后的修复试验见 Phase 4 §W：单遍合成四规格三轮未改善高帧率丢帧；同批分发后
> 绘制候选也无收益且首次像素 hash 回归未闭合。两项均撤回，未交付成功的性能修复。
> 后续 §X 进一步缩小范围：H.264 1440p60 取消 MPV 额外等待只减少约 2.06 个百分点；
> Guest draw 平均 25.82～27.83 ms，独立 CPU 计时仅占该区间约 7%。优先细分
> acquire/上传缓冲/GPU 等待与调度，尚未定位具体 Mesa 函数或完成修复。
> §Y 继续定位到 `pl_timer_query`，KGSL 零超时等待存在语义疑点；0003 候选已重编，
> 19 项宿主边界检查通过。ADB 中途离线，尚无候选真机 A/B，不称为有效优化。
> §Z 连接恢复：原版零超时 ioctl 实测阻塞，候选已消除此类调用；完整 Debug
> smoke 152.3 秒通过；四规格三轮 A/B 与同可见 Surface 数量补测支持保留修复，
> 60 fps 仍有明显 output 丢帧，不关闭性能 Gate。混合负载和单次配对边界见 §Z。

2026-10-04 新来源联调：[首款本地应用中心真机验证](appcenter-first-device-validation-20261004.md)。
当前 WSL testing 服务、Mousepad 0.7.0-1 签名集合、真机安装/列举/离线卸载/重装、7002/7003
事务保护与首屏已证；终端保持 APK 内置。首次冲突与 GPG/运行中 ELF 故障及修复均保留；
输入保存、头显、完整中断矩阵和 Release 仍未证明。

2026-10-04随后改为[签名直链与本地HTTPS验证](appcenter-direct-links-validation-20261004.md)：
目录只发小元数据，真机直接从独立HTTPS文件宿主下载完整ZIP；新release安装管理、
7002/7003与基础Debug smoke通过。本轮没有清数据/操作模拟器；真实GitCode、应用
输入保存/头显及Release仍未证。旧本地Artifact凭据已删，远端SSH停服未成功确认。

## 文档结构

|文档|内容|
|---|---|
|`device-validation-early.md`|前期调研（2026-08-12~13）：设备基线 B0-B4、Release 边界探针、G0-G4 可行性 Gate、调研期结论 |
|`device-validation-phase1.md`|Phase 1（2026-08-14）：产品骨架 release/debug smoke、density=2.0、占位容器生命周期 |
| `device-validation-phase2.md`|Phase 2（2026-08-15 初轮 + 08-16 环境粘合轮 + **08-18 guest hardlink**；08-24 补充在 Phase 6 分册）：独立 PRoot/loader、rootfs 安装、会话/命令性能、恢复 smoke、持久 HOME、网络/pacman 探测；环境粘合轮（bind 补全、launch 级双身份、su/root 密码、makepkg 实测）；`--link2symlink` 补齐；guest-init exec pipe HUP 单核忙循环修复 |
|`device-validation-phase3.md`|Phase 3（2026-08-15）：wl_shm→PICO Surface 出图、readback hash、foot 终端、输入/关闭/100x、渲染踩坑、内地镜像与 pacman 陷阱 |
|`device-validation-phase4.md`|Phase 4（2026-08-15 初轮 + 08-16 解阻/收尾轮）：GPU 能力矩阵（G4=分支 C：宿主无 dma-buf 导入）、Turnip/Zink guest 栈验证、L1 打通与 G3-A 通过、smoke 稳定化（§H-L）、4.2 收尾轮 G3-B fd-less Kopper 通过与关闭状态机矩阵（§M-N）|
|`device-validation-phase5.md`|Phase 5（2026-08-16 实现 + 08-17 G5 smoke 闭合）：多 toplevel/父子/popup/subsurface/可见性/上限；popup 须 top-first 合成|
|`device-validation-phase6.1.md`|Phase 6.1（2026-09-12～10-03）：AppStream 商店主机落地；三款代表应用 Debug 商店全旅程已证；PICO OS 6.1 Emulator 只补命令链，arm64 ptrace PRoot 阻断见 §L；事务恢复/响应归属/互斥主机测试见 §M，随机 tx 与 helper 缓存重编见 §N，app 事务所有权/取消/收尾测试见 §O，未知终态只读核实见 §P，响应字节/快照字段边界见 §Q，JSON 深度/异常摘要见 §R，v3 完整包列表分页主机验证见 §S，v4 完整计划分页见 §T，v5 详情/formatter/整数边界见 §U，客户端事件预算与恢复见 §V，响应截止点和最终 APK 空间阻断见 §W，保留数据换装解阻见 §X，分页/恢复共享总预算见 §Y，Android 内核超时/连接预算 5 项实验见 §Z，files framing/缓存 count 校验见 §AA，外部数据库重载/锁/旧计划失效和空 no-op 见 §AB，服务请求 framing/共享输入预算及 Android 原生 22 项实验见 §AC，v5 请求 schema/4000 语料/坏输入事务保留与新安装空间恢复见 §AD，local desc/目录忽略的 15 案诊断与待修范围见 §AE，desc 完整性修复/34 项 RPC 与最终 APK 验证见 §AF，S6→6.2 接口缺口审核见 §AG，精确已安装启动入口修复与验证见 §AH，窗口明确来源/状态、媒体拒绝清理与 UI 验证限制见 §AI，共享导航/设置返回和键盘界面回归见 §AJ，类型化启动结果/独立失败提示及模拟器界面验证见 §AK，进程登记归属/重复终态与生产者主机序列见 §AL；PICO OS 6.2.0 Swan 最终 Debug G3/G5 完整 smoke 已通过|
|`device-validation-phase6.2.md`|Phase 6.2（2026-10-03）：§A～P 记录设置持久化/导航、维护准入与只读检查、供给失败路径（rev-7 ARM 未证）、点击排队及跨步骤启动保护、正常关闭请求与协议窗口存活、停止确认、原生未映射窗口观察、停止许可/恢复矩阵与恢复失败重试、实际确认 UI；W0、空间端点及环绕仍未证明；供给写失败后的迟到 Exit 恢复见 §Q；失联强杀审计与两端修复前置见 §R；v7 保护/子树回执、两端失联、rev-8 GPG 生命周期及最终模拟器验证见 §S；异常树全会话排空后的连接存续收敛及宿主 PRoot/clone 验证见 §T；最新 Debug 真机签名换装、数据清除与离线 rootfs 恢复交接见 §U，未运行自动 smoke|
|`device-validation-phase6.md`|Phase 6（2026-08-18 代码落地，08-22 性能基线、08-23~24 LibreOffice/视频真机预检，08-28~29 WSL 设备脚本、NOTE 测试集与自由窗口尺寸）：离线 guest-base、应用中心、PackageService、IME/剪贴板/音频；基线 smoke 与 LibreOffice 三窗/格式往返已证；Thunar 4.20.9、Mousepad 0.7.0 与 GIMP 3.2.4 已完成签名安装和 session D-Bus/Glycin 兼容修复，并分别通过真实目录/新建目录、UTF-8 打开/编辑/保存与 PNG 画笔/XCF 保存重开 PixelCopy 闭环；Calc frame callback 覆盖、guest-init 忙循环及 Guest 关窗后迟到 container callback 误断共享 Wayland client 均已修复；Linux 容器改为严格承载 xdg window geometry，GTK 透明 CSD 黑圈已从主窗 PixelCopy 消失；客户端映射后自主改变 geometry 时，现以通用 Rust→JNI→PICO 路径自动同步容器，确定性探针与真实 GIMP 均恰好一次 resize 且 PixelCopy 四边完整；Impress `xdg_popup` 的 renderer、pointer hit-test 与 outside-press 已统一 Smithay 坐标，File 菜单位置、`Open…` 实际命令与菜单外关闭均在 Debug 真机通过；明确 xdg parent 的 transient 现在只在 root Surface 内按层级合成，738×434 Recovery child 会临时扩展 644×360 root，二级 591×114 确认框居中且可点，关闭后 root 恢复原尺寸，全程没有第二个 PICO container 或裁剪/拉伸；真实横/竖/全景图片与 Calc/Format Cells/Save As 已证明自然初始尺寸、任意比例真实 reconfigure、固定窗约束及无非等比拉伸；低于 PICO 下限的固定保存对话框现按 xdg geometry 居中、拒绝越界 resize、保持输入逆变换，Linux 内容四角以独立小半径做四向 alpha 裁切而保留 Android 透明 frame；播放器显示层按媒体比例 fit-center、decoder buffer 与连续窗口 resize 解耦，16:9/9:16 极端尺寸、32 次连续 resize 零额外 `surfaceChanged` 及 PixelCopy/reference 已通过；媒体 Debug open/control/capture/recreate/resize/close 已从会被固件延期的 manifest receiver 全量迁到显式 Service，NOTE 的固定 AVC 真实进入 PLAYING，控制、实际帧/reference、Surface 重建、resize 与关闭矩阵通过；固定流证明 mpv L0 仅 45.59 fps/19.30% drop，QTI AVC 最小 Gate 连续四轮 1080p60/零丢帧；后台无窗口 Codec2 单路 1080p60 补测为 59.599 fps/零丢帧，只证明 PRIVATE ImageReader/BufferQueue 基线，不扩大为 PICO 出图；正式 media-bridge 的 HEVC/AAC 产品 Gate 已覆盖真实帧/reference、Surface 重建、Linux checker 共存与 3810～4279 帧/零丢帧稳态；通用音频已修复跨 session 残留 Pulse PID/socket，并把共享音频前置条件下沉到所有普通用户应用的统一 launcher；MPV 与 Chromium PCM→Pulse→FIFO→Android AudioTrack 自动 Gate 已通过，头显实听仍待用户确认；最终 8dp 小圆角、Calc 实体点击/聚焦态 resize、modal 背后点击阻断/实体子窗拖动、佩戴长稳、Release 与 PICO 最终整窗目视仍未证|
> 2026-08-29 主机配置补充：ADB local/Windows 模式、Windows adb/X Server 路径与启动
> 策略、默认设备和等待时间已集中到 Git 忽略的本机 TOML；Windows ADB 真机连接与默认
> Debug smoke 已通过，local USB 真机与 X Server 自动启动未在本轮执行。详见 Phase 6 分册。
> 2026-08-29 输入补充：Linux Back 能力已从精选目录解耦为独立兼容注册表，并支持
> Alt+Left、标准 Linux Browser Back 与默认 PICO 回退三种通用语义；Host 无应用名分支。
> 实体手柄已证明 Thunar 同窗历史回退，最终 Debug 包已证明 Chromium 同窗页面回退；
> 默认 GIMP 回退只关闭当前窗口，没有把同一输入穿透到后方 Chromium。实体鼠标侧键和
> Release 仍待用户验证。详见 Phase 6 分册。
> 2026-09-06 环境补充：Ubuntu 26.04 WSL2 的项目内 SDK/NDK/JDK/Rust 工具链、Windows
> ADB bridge、Debug 构建/换装/rootfs 恢复均通过；可选测试软件配方 v6 修复 pacman sync
> db mtime 陈旧陷阱后在 B3110 完成完整签名安装，重复入口返回 `already-ready`，默认 smoke
> 全绿。滚动后的 Chromium 152、LibreOffice 26.8 等版本只证明测试供给已安装，尚未重新
> 执行应用窗口/输入/头显 Gate；Release 未跑。详见 Phase 6 分册。

## 验证状态总表

2026-09-05 补充见 Phase 6 分册末节：Host libmpv 的 Debug AVC 短时/软件解码/
外置字幕/暂停 Surface 重建验证，与 Guest 通用 callback、L1 stride A/B 分开记录。
Guest 1440p60 默认路径仍未达标；时间戳扩展存在但 display-present INVALID，
不能虚报 presentation-time 协议或零拷贝。旧 1080p60 MediaPlayer Gate 不继承给新引擎。
同节第二轮记录迟到 commit 的 callback 额度修正、三轮短测及后续温控状态 3：
默认 1440p60 的 60 秒仍仅 50.63 次/秒提交，全部波动/失败数据保留，不记为性能 Gate 通过。

2026-09-06 补充见 Phase 6 分册末节：办公 acquire blocker 候选未改善吞吐已撤回；
新增原始空间/Android 焦点日志，两轮用户佩戴时间线和自动三次 OSC 显隐均保留。
不把 isSighted 当眼动，不将暖态顺畅解释为已证明冷启动根因；最新完整 Debug smoke
108 秒通过，1440p60 办公共存性能和 Release 仍未通过本轮验证。

|编号|项目|状态|结论落点|
|---|---|---|---|
|B0-B7|设备/系统/执行边界基线|通过|early §2-4|
|G0|独立 PRoot + guest glibc ELF|通过|early §7|
|G1|多 Spatial WindowContainer + 独立 Surface|通过|early §6|
|G2|Smithay + wl_shm 协议核心|通过；Phase 3 完成产品集成|early §8、phase3|
|G3|Turnip Wayland WSI + Zink|**通过（L1）**：G3-A Turnip 直通；G3-B Zink Kopper→Turnip WSI→L1（fd-less 补丁 0002）|phase4 §H-M|
|G4|dma-buf→Android/PICO|受阻（contingency C：宿主 EGL 无 image_dma_buf_import）|phase4 §B|
|G5|空间多窗口/父子/popup/生命周期|**通过（Debug）**：smoke-phase5 九段全绿；popup 须 top-first 合成|phase5|
|Phase 1|产品骨架|完成|phase1|
|Phase 2|PRoot/rootfs/会话监管|完成|phase2|
|Phase 3|Wayland CPU 基线 + PICO Surface|完成|phase3|
|Phase 4|GPU WSI / L1 / 关闭状态机|完成|phase4|
|Phase 5|空间多窗口 G5|完成（Debug smoke 九段）；Release/干净 4 窗 bench 未跑|phase5|
|Phase 6.1|AppStream 应用商店|主机 S0～S5 与 overlay/PackageService 落地，v5 列表/计划/详情分页主机验证通过；S6 Debug 三款代表应用商店全旅程及 PICO OS 6.2.0 完整 G3/G5 smoke 已证；头显、Release、事务故障注入与长事务切页专项未证|phase6.1|
|Phase 6.2|统一设置与环绕工作区|设置独立子集实施中，W0/环绕尚未证明；不关闭 Phase 6.1 剩余 Gate|phase6.2|
|Phase 6|应用中心 / 离线终端 / IME / 视频 Gate|代码落地；Debug overlay、性能基线 smoke、LibreOffice 三窗与格式往返通过；AVC 最小 Gate、后台无窗口 Codec2 1080p60 基线与正式 HEVC/AAC media-bridge 画面/reference、Surface 重建、Linux checker 共存 Gate 通过；Chromium 通用音频 PCM→Android AudioTrack 自动 Gate 通过，头显实听未证；IME、佩戴长稳、Release 及其它头显目视未证|phase6|
