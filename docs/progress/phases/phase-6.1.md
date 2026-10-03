# Phase 6.1：固定来源包管理与本地启动策略

> 更新：2026-10-04；TODO 格式版本：1
> 阶段状态：进行中

旧 S0～S6 不再用于推进；历史 S6 证据保留在 research，不把镜像来源验证自动继承给新来源。

## 目标与边界

完全替换旧 AppStream 商店/UI 计划。保留已写好的目录解析和 libalpm 事务代码作为实现基础；正式可安装列表仅来自项目签名发布目录。AppStream 可作描述数据，不决定安装范围，不设计 UI。

[维护格式](../todo-format.md)；[总路线图](../roadmap.md)。状态只在本文件维护。

## TODO List

- [ ] `P6.1-001` 接入有界签名目录与固定信任
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-001
  - 验收：校验签名、schema、序列/有效期、aarch64/any、runtime 和最低 APK；普通安装拒绝 testing 候选，拒绝未知字段与重放。
  - 进展：2026-10-03｜新规划条目，尚未实施。；2026-10-04｜RSA准确字节验签、固定runtime/资产/版本、序列/有效期及拒绝夹具通过；当前只做显式Debug testing，stable/轮换及完整schema仍开放。；2026-10-04｜schema v2签署artifact URL/size/hash，拒绝不安全URL及未知字段；stable/轮换仍开放。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-002` APK 本地 launchProfile 注册表
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-001
  - 验收：集中管理 app/desktop/包身份与版本范围、结构化 argv、wrapper/backend；未知 profile 拒绝，无远端命令注入。
  - 进展：2026-10-03｜已有 curated execOverride、wrapper 与统一 launcher；需明确迁移并增加 profile 对应检查。；2026-10-04｜首轮本地固定Mousepad身份/版本/profile接既有结构化argv，未知profile拒绝；完整多应用注册表迁移仍待实施。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)

- [ ] `P6.1-003` 统一封闭的项目分发来源
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-002、P6.1-001
  - 验收：PackageService、keyring/GPU 供给和启动准备只用同一已选发布源；缺包/404 不回退外部镜像。官方 rootfs 固定基线保留。
  - 进展：2026-10-03｜新规划条目，尚未实施。；2026-10-04｜PackageService和GPU受管pacman已统一固定file仓库，包/DB签名Required，无镜像回退；更广升级/恢复起点待测。；2026-10-04｜Host直链下载完整ZIP后绑定固定file源；旧native包服务驻留时拒绝换源，重启会话后迁移成功，未清数据。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-004` 完整 libalpm 计划绑定发布集合
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-003、P6.1-003
  - 验收：在实际 APK base/overlay 上求解全部系统升级+目标包/依赖；固定 release/runtime/目录 hash，旧计划与源漂移拒绝。
  - 进展：2026-10-03｜新规划条目，尚未实施。；2026-10-04｜实际干净APK基线69新增/69升级计划并成功提交，发布不可变；完整源切版/漂移矩阵未完成。；2026-10-04｜新release安装/重装计划与提交通过，运行中换源完整迁移矩阵仍未闭合。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-005` 保留结构化事务与有界 IPC 基线
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：现有随机 tx、v5 完整分页、planHash/generation、输入/响应预算、锁/元数据验证主机回归保持通过。
  - 进展：2026-10-03｜已迁移既有主机实现与回归完成范围；不包含 ARM 故障/重启持久化。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [ ] `P6.1-006` 事务中断、重连与 RecoveryRequired
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-004、P6.1-005
  - 验收：真实 ARM 包事务覆盖断线/取消/服务重启/低空间/签名失败/部分写入；未知结果只查原 tx，恢复前拒绝新写事务。
  - 进展：2026-10-03｜主机恢复与所有权保护已实现；7002/7003 与真实长事务故障 Gate 未跑。；2026-10-04｜真机7003过期计划、安全取消/原tx查询及7002外部锁通过；真实写入中失联/低空间/强停矩阵未完成。；2026-10-04｜新直链release再跑7003、安全取消/原tx终态、外部锁7002通过；真实写入中断仍开放。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-007` 下载、验签和离线复用
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A2-007、P6.1-004、P6.1-012
  - 验收：Host从签名HTTPS直链直接下载完整依赖ZIP并有界展开，libalpm只用固定file仓库；验证ZIP/成员hash和包/DB OpenPGP，支持中断重试、复核缓存与空间准入。
  - 进展：2026-10-03｜新规划条目，尚未实施。；2026-10-04｜Host先预取完整约483MiB签名集合、校验缓存与part续传，再供libalpm固定file仓库；真机缓存重装通过，精确下载/取消/空间准入仍开放。；2026-10-04｜独立HTTPS完整ZIP直连、Range主机续传、TLS拒绝、缓存修复及真机缓存重装通过；取消/低空间/设备断线仍开放。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-008` 安装、卸载与入口索引更新
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-002、P6.1-007
  - 验收：事务成功后完整重建 package→desktop→profile 映射；多入口不丢失，卸载按共享依赖影响求解，不手工删除库。
  - 进展：2026-10-03｜新规划条目，尚未实施。；2026-10-04｜实际安装/列举/离线卸载/重装通过，按pacman所有权重建入口；保护内置终端与运行中窗口，多应用共享依赖矩阵未完成。；2026-10-04｜新直链release实际StoreController安装/列举/离线卸载/重装再通过，不等同多应用审核。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [ ] `P6.1-009` 一款新来源全旅程与故障矩阵
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.3-002、P6.1-006、SRV-A2-005
  - 验收：Mousepad 从当前 WSL 本地服务按固定发布安装→打开→编辑保存→正常关闭→卸载；服务器切版/缺包/错误 runtime/profile 均可解释。
  - 进展：2026-10-03｜新规划条目，尚未实施。；2026-10-04｜新来源安装管理和Mousepad首屏已证；中文编辑保存、关闭与完整兼容/故障矩阵待用户验证。；2026-10-04｜本轮只回归安装管理链路；没有重测中文编辑保存/窗口最终像素。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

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
  - 进展：2026-10-03｜新增本地先行接线任务；尚未修改 APK，现有客户端仍连接外部 ARM 镜像。；2026-10-04｜validated本机TOML生成Debug公开信任/回环endpoint，真机USB reverse成功；Release无测试配置，LAN/TLS及远端迁移未证明。；2026-10-04｜两USB reverse端口及Debug回环域专用开发CA通过实际TLS下载；公网GitCode/LAN和Release未证。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-013` 首款候选安装管理功能切片
  - 状态：已完成
  - 优先级：P0
  - 依赖：P6.1-005
  - 验收：显式 Debug testing 在真机列举已安装应用、完整确认安装、停本地服务后卸载、恢复后重装；终端保持内置且不可下载安装/卸载，最终保留候选供用户手测。不包含完整来源/应用审核 Gate。
  - 进展：2026-10-04｜完成：Mousepad 0.7.0-1 真机实际 StoreController 循环通过，入口9→8→9；首次文件冲突/ELF重写/GPG阻塞已修复。完整P6.1-001～012继续各自验收。；2026-10-04｜直链release mousepad-links-20261004重验完整安装管理循环通过；保持本切片完成，完整来源/应用审核仍开放。
  - 证据：[首款本地来源真机联调](../../research/appcenter-first-device-validation-20261004.md)；[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

- [x] `P6.1-014` 签名HTTPS直链与完整ZIP下载功能切片
  - 状态：已完成
  - 优先级：P0
  - 依赖：P6.1-005、SRV-A2-006、SRV-A2-007
  - 验收：准确字节签名绑定HTTPS URL/size/hash；独立文件宿主直连，缓存/续传、有界ZIP成员校验、TLS/降级/危险成员拒绝；Debug真机完整安装管理及终端内置状态通过。不含GitCode实链/完整恢复/应用审核。
  - 进展：2026-10-04｜完成：主机安全夹具、真机首次HTTPS ZIP下载和重启后新release安装/离线卸载/缓存重装通过；未清应用/rootfs/home数据。
  - 证据：[直链重构验证](../../research/appcenter-direct-links-validation-20261004.md)

## 退出条件

P6.1-001～P6.1-014 全部完成，至少一款固定签名直链应用及真实事务故障矩阵闭合；现有页面只作为操作入口，页面风格不在验收内。新服务来源的 Release 在 Phase 8 由用户完成。
