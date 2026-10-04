# Phase 6.1：固定来源包管理与本地启动策略

> 更新：2026-10-04；TODO 格式版本：1
> 阶段状态：进行中

目录、事务和应用审核分别验收，结果限定具体发布版本。

## 目标与边界

正式可安装列表仅来自项目签名发布目录，使用现有 libalpm 事务与本地启动策略。AppStream 只提供描述信息；目录不可用时已安装应用仍可列举。

[维护格式](../todo-format.md)；[总路线图](../roadmap.md)。状态只在本文件维护。

## TODO List

- [ ] `P6.1-001` 接入有界签名目录与固定信任
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-001
  - 验收：校验签名、schema、序列/有效期、aarch64/any、runtime 和最低 APK；普通安装拒绝 testing 候选，拒绝未知字段与重放。
  - 进展：2026-10-04｜schema v2签署artifact URL/size/hash，拒绝不安全URL及未知字段；stable/轮换仍开放。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-002` APK 本地 launchProfile 注册表
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-001
  - 验收：集中管理 app/desktop/包身份与版本范围、结构化 argv、wrapper/backend；未知 profile 拒绝，无远端命令注入。
  - 进展：2026-10-04｜APK candidate-apps.json 固定 NOTE 九入口的身份/精确版本/profile，与构建器共读；LibreOffice 三入口共包且本地 argv，通用版本范围/stable 仍开放。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-003` 统一封闭的项目分发来源
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-002、P6.1-001
  - 验收：PackageService、keyring/GPU 供给和启动准备只用同一已选发布源；缺包/404 不回退外部镜像。官方 rootfs 固定基线保留。
  - 进展：2026-10-04｜Host 校验直链 ZIP 并绑定固定 file 仓库；未配置项目目录时不启用外源安装，已安装应用与终端仍可列举。运行中包服务禁止直接换源。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-004` 完整 libalpm 计划绑定发布集合
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-003、P6.1-003
  - 验收：在实际 APK base/overlay 上求解全部系统升级+目标包/依赖；固定 release/runtime/目录 hash，旧计划与源漂移拒绝。
  - 进展：2026-10-04｜新release安装/重装计划与提交通过，运行中切版完整矩阵仍未闭合。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-005` 保留结构化事务与有界 IPC 基线
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：现有随机 tx、v5 完整分页、planHash/generation、输入/响应预算、锁/元数据验证主机回归保持通过。
  - 进展：2026-10-03｜事务保护主机实现及回归通过；ARM 故障和重启持久化待验。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [ ] `P6.1-006` 事务中断、重连与 RecoveryRequired
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-004、P6.1-005
  - 验收：真实 ARM 包事务覆盖断线/取消/服务重启/低空间/签名失败/部分写入；未知结果只查原 tx，恢复前拒绝新写事务。
  - 进展：2026-10-04｜新直链release再跑7003、安全取消/原tx终态、外部锁7002通过；真实写入中断仍开放。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-007` 下载、验签和离线复用
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A2-007、P6.1-004、P6.1-012
  - 验收：Host从签名HTTPS直链直接下载完整依赖ZIP并有界展开，libalpm只用固定file仓库；验证ZIP/成员hash和包/DB OpenPGP，支持中断重试、复核缓存与空间准入。
  - 进展：2026-10-04｜独立HTTPS完整ZIP直连、Range主机续传、TLS拒绝、缓存修复及真机缓存重装通过；取消/低空间/设备断线仍开放。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-008` 安装、卸载与入口索引更新
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-002、P6.1-007
  - 验收：事务成功后完整重建 package→desktop→profile 映射；多入口不丢失，卸载按共享依赖影响求解，不手工删除库。
  - 进展：2026-10-04｜当前note-apps-catalog发布七主包循环通过，LO三入口联动；完整30个desktopId审查、16项覆盖、真机11项实际图标通过，依赖保留；完整共享依赖功能审核仍开放。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-009` 一款新来源全旅程与故障矩阵
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.3-002、P6.1-006、SRV-A2-005
  - 验收：Mousepad 从当前 WSL 本地服务按固定发布安装→打开→编辑保存→正常关闭→卸载；服务器切版/缺包/错误 runtime/profile 均可解释。
  - 进展：2026-10-04｜本轮再验安装管理、空白窗口/正常关闭和启动防重；没有重测中文编辑保存或头显最终画面。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-010` 受控更新与终端外部改库边界
  - 状态：待办
  - 优先级：P1
  - 依赖：P6.1-004、P6.1-008
  - 验收：更新只到已审核集合，复核已安装组合；检测高级终端混入包/外源或外部数据库变化，阻止未经审核的商店混合升级。
  - 进展：2026-10-03｜新规划条目，尚未实施。
  - 证据：—

- [ ] `P6.1-011` 基础运行时和私有 GPU 的迁移策略
  - 状态：待办
  - 优先级：P1
  - 依赖：P6.1-003、P6.1-010、P6.2-006
  - 验收：匹配 pacman/libalpm ABI；项目私有 Mesa 与系统库分开管理，keyring/GPU 不重写来源，验证升级与修复。
  - 进展：2026-10-03｜新规划条目，尚未实施。
  - 证据：—

- [ ] `P6.1-012` 客户端本地分发 endpoint 与传输信任
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-001、SRV-A2-004
  - 验收：显式Debug配置连接设备可达的目录URL和独立HTTPS文件URL；Host校验证书/目录/ZIP，guest验证固定file仓库包/DB签名；Release不继承测试地址/开发CA，未来远端复用同一协议。
  - 进展：2026-10-04｜两USB reverse端口及Debug回环域专用开发CA通过实际TLS下载；公网GitCode/LAN和Release未证。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-013` 首款候选安装管理功能切片
  - 状态：已完成
  - 优先级：P0
  - 依赖：P6.1-005
  - 验收：显式 Debug testing 在真机列举已安装应用、完整确认安装、停本地服务后卸载、恢复后重装；终端保持内置且不可下载安装/卸载，最终保留候选供用户手测。不包含完整来源/应用审核 Gate。
  - 进展：2026-10-04｜固定 release 安装管理循环通过；当前 Debug 目录/候选回归、真机版本/来源核对及 16.2 秒基础 smoke 通过。完整应用审核待验。
  - 证据：[应用中心真机验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-014` 签名HTTPS直链与完整ZIP下载功能切片
  - 状态：已完成
  - 优先级：P0
  - 依赖：P6.1-005、SRV-A2-006、SRV-A2-007
  - 验收：准确字节签名绑定HTTPS URL/size/hash；独立文件宿主直连，缓存/续传、有界ZIP成员校验、TLS/降级/危险成员拒绝；Debug真机完整安装管理及终端内置状态通过。不含GitCode实链/完整恢复/应用审核。
  - 进展：2026-10-04｜完成：主机安全夹具、真机首次HTTPS ZIP下载和重启后新release安装/离线卸载/缓存重装通过；未清应用/rootfs/home数据。
  - 证据：[应用中心验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-015` 启动准备期间禁止同一入口重复打开
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-002
  - 验收：提交时同步占用 desktopId，发现/已安装/详情共享禁用状态；终态、失败或取消恢复，切页/收提示不解锁，不同入口独立；主机和 Debug 实际重复启动拒绝验证通过。
  - 进展：2026-10-04｜主机跨页/不同入口/失败/取消/租约回归通过；实际 StoreController 双提交 startingDuring=true、duplicateBusy=true、startingAfter=false，仅一个 Mousepad Surface；头显按钮观感另验。
  - 证据：[应用中心验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-016` NOTE 应用的 APK 内置图标
  - 状态：已完成
  - 优先级：P1
  - 依赖：—
  - 验收：公开固定来源 SVG 与作者/许可/hash随 APK 分发；十款512px PNG（含终端/Vim）及imv矢量离线消费、Fit保持比例，未知应用保留本地图标或通用图形；构建打包和相关 Debug smoke 通过。
  - 进展：2026-10-04｜十份PNG的APK字节/hash/512px核验及真机全部11项实际绘制通过，包含Vim官方图标；本地图标离线消费与17.6秒Debug smoke通过，头显光学清晰度未证明。
  - 证据：[图标来源](../../../SpatialStudio/app/src/main/assets/store-icons/NOTICES.md)；[应用中心验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-017` 预装供给完整区分应用和辅助入口
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6.1-013
  - 验收：逐项审查完整供给中的所有 desktop（含软链接），未分类可见入口阻断发布；签名共享入口包隐藏辅助、重复及未开放入口，所有保留卡片有清晰图标；离线/卸载/重装稳定，未知本地应用及图标/用户覆盖可发现；主机与完整 Debug 真机列表通过。
  - 进展：2026-10-04｜完成：完整供给30个ID审查及16个隐藏覆盖发布，已装真机22→11项且全部实际图标；七包循环/离线自装图标/用户覆盖/无效入口过滤/17.6秒Debug smoke通过，无清数据。
  - 证据：[应用中心验证](../../research/appcenter-direct-links-validation-20261004.md)

## 退出条件

P6.1-001～P6.1-017 全部完成，至少一款固定签名直链应用及真实事务故障矩阵闭合；现有页面只作为操作入口，页面风格不在验收内。新服务来源的 Release 在 Phase 8 由用户完成。
