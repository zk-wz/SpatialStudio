# 离线供给与补丁执行

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/runtime-supervisor/AGENTS.md)

## 环境与离线来源

本模块只执行本地事务。网络、分卷及摘要分工见[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)；应用分发与受管离线安装不恢复目录、数据库或内部包验签。制作阶段的上游来源检查、Android APK 签名及用户自行管理的系统信任与此分开。

**离线包来源**：初始化不写远程镜像；包管理配置严格匹配唯一 file 仓库，读取 APK 准备的本地同步数据库，不发刷新或系统升级请求。

`GuestProvisioner` 离线检查 `/usr/bin/foot`，存在即为 Ready。终端不在设备跑 `pacman -Syu` 或 `pacman -S foot`。foot、yay、字体与 base-devel 由 guest-base 及环境补丁提供，产品 overlay 不携带 pacman 同步数据库。

只 stage guest-bin 和 package-service；foot、mpv 与 Chromium 配置的唯一来源是 `:rootfs-manager.ensureIdentityDefaults`。

前置保留静态 `/etc/mtab`。GPU 受管 pacman 使用 `appcenter-pacman.conf` 和固定 file 仓库，缺配置或缺包即失败，不回退镜像；只执行本地 `pacman -S --needed`，禁用 `-Sy/-Su/-Syu`、远程镜像、下载参数、自动取钥和 Dirmngr 访问。

所有 guest ELF 资产以同目录临时文件+fsync+原子 rename 交付，字节不变时不写；禁止截断运行中程序的 inode。兼容 shim 只替换有实际包所有权的系统路径；首次安装前只清理 APK 自身确切的旧 shim，不覆盖任意用户文件。

## 补丁与初始应用

初始准备、GPU 供给与本地脚本补丁共用 ensureProvisionSession，在 actor gate 内核对 RUNNING、真实 SRT 存活及控制输出后复用唯一会话；新启动沿用原退出/维护约束，不将重复 startSession 的拒绝误判为准备失败。补丁的维护准入、会话、事务开始、暂存、apply 和 verify 以固定阶段及原因类别记录，失败不提交版本或重放事务。

网络下载与分卷组装归 Host 下载层，本模块只接受与 APK 清单匹配且完整校验的本地成品。版本、依赖和受管范围检查后，在唯一 SRT 中按序执行；每包后置检查成功才原子提交日期环境版本，失败停止后续安装，不自动回滚。可与后续补丁下载并行，禁止并发 Guest 写入或由安装脚本联网补齐。

applyCapabilityPatch 复用既有维护准入、单 SRT 和真实 apply/verify 入口，补丁身份与日期目标版本分别传递；wine-前缀用于日志及暂存目录隔离，版本提交归调用方的独立 ledger。该入口不自行写版本、初始化用户 prefix、选择应用或联网安装。

基础 rootfs 永久固定，高级用户终端自行升级不授权产品重装或自动降级。公共版本文件或路径异常时拒绝更新；通用和 Wine 各自核对版本行与 Host 记录，单行异常仅停止对应链及其预取，另一链不能改写它，字体、GPU、IME 及其他启动供给不得绕过；下载缓存恢复不授权重放中断的安装事务。契约见[补丁制作与APK构建](../../guides/PATCH-AND-APK-BUILD.md)。

离线 pacman 事务调用--prepare-repository 前，必须从 APK 先原子部署 package-service，不得依赖初始化末尾的 GUI/tools 供给；全新环境此时尚未具备共享工具。缺少 APK 程序明确失败，不跳过仓库处理或依赖旧环境文件。

初始应用准备由 GuestProvisioner 持包写入租约复用固定 file 仓库及本地 pacman 事务；先用 pacman -T 核对最低版本，仅显式安装缺失目标以保留较新版本，GPU 离线供给成功后才完成。活跃 PackageService 拒绝初始数据库写入；超时命令沿用现有维护准入，不抢删锁、不回退公网源。

完整初始化包在同一包写入租约内按目标顺序执行安装、版本及 desktop 检查，然后立即执行对应标准 IgnorePkg 写入与独立验证；当前目标保护未成功不进入下一个目标。已有完整来源的迁移不调用初始安装或重铺覆盖层，只保护实际已安装包。保护脚本仅暂存其小型运行目录，不复制完整环境归档或组件负载到 runtime；失败保留真实已安装结果，不回滚或提前提交环境版本。

初始应用事务及 GPU 供给之后，必须完成 ensureProvisioned 公共启动准备再写初始完成标记；真实 desktop 和已安装记录不能替代受控启动器。已完成的环境再次准备也执行该幂等公共步骤，以补齐旧版遗漏，同时保持用户主动卸载选择。

## 仓库切换与保护

`ensurePackageService` 只启 package-service（root）；已准入的安装事务切换仓库时由 `GuestAppLauncher` 在同一服务互斥与包写入租约中等待旧包服务真实退出，设置新仓库并重新启动；保留活服务拒绝切源检查，同源复用，不影响其他 Guest 进程。

换到新 release 的 file 仓库需没有旧受管 PackageService 驻留；运行中换源拒绝，不能让 native 旧内存仓库与新配置混用。手动切版需重启应用/会话，不清 rootfs/home；旧包服务停止后删除 appcenter/repos 和 bundles 下非当前 release 的受管下载缓存，拒绝链接/危险目录。

项目 file 仓库配置在 options 中 Include 标准/etc/pacman.d/spatialstudio-ignore.conf，创建空文件时不覆盖已有内容。供给源切换只更新默认 pacman.conf 中项目 spatial 仓库的旧 Server 行，不整体覆盖用户配置；用户 IgnorePkg/IgnoreGroup/Include 保留。应用中心成功事务追加名单与 libalpm 忽略规则由 PackageService 负责，常规升级不越过受管应用，终端显式强制更新归用户管理。

例外是[直接相连的图像库](../../../AppCenterServer/apps/glycin/patches/README.md#配套维护-gdk-pixbuf2)：公共准备在默认 `pacman.conf` 的 `[options]` 中维护一行独立来源注释及紧随的 `IgnorePkg`，行尾注释会被解析为包名。只认 `glycin` 2.1.5-6、2.1.5-8 的本地包清单对 `usr/libexec/spatialstudio-image/glycin-host-proxy` 的归属。包服务按默认配置读取生效的规则；不把临时配套限制混入只追加不撤销的安装目标清单。下次准备发现旧包已移除或替换，只删仍完全匹配的一对原文。预防规则不证明当前版本相容，也不替用户运行包事务。

## GPU 供给

`ensureGpuProvisioned` 使用已下载且完整校验的补丁提供的本地数据库及仓库。通过 `pacman -T` 只查缺少的运行依赖，查询未知或失败则停止，依赖齐全跳过包命令。仅向本地 `-S` 交付缺失项，不刷新或升级系统。解包 `/opt/spatial-gpu` 并写 `gpu-provision-v1`。

GPU 准备与终端供给分开。判断 GPU 是否就绪时对照已激活负载的版本和修订标记，不以 `foot` 已存在、驱动目录非空或初始化包已下载代替 GPU 供给成功。

Mesa 或供给配方改变时同步维护负载声明、[供给器识别的版本和修订](../../../SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/GuestProvisioner.kt)及安装后的 `gpu-provision-v1` 标记。初始完整包使用 Mesa 26.3.0（rev-19），[261215](../../../environment-patches/261215/gpu-provision.json) 激活 26.3.2（rev-20），[261230 配方](../../../environment-patches/261230/gpu-provision.json)对应 26.3.3（rev-21）。按已提交的负载识别既有环境，不因源码升级而切换公开下载或提前覆盖驱动。驱动补丁制作见[上游约定](../../../upstream/AGENTS.md)。

MesaArchiveInstaller 按 mkdir → extract → cleanup 顺序，仅明确零退出且无 signal 才进入下一步；mkdir/extract 未确认成功就不发清理请求，任一步失败都不写 GPU marker，不推断失败命令无副作用。异常和取消不得转为成功。 marker 只在三步都成功后发布，GPU 外层保留 CancellationException 传播。当前完整初始化直接携带 26.3.0/rev19 负载。

GPU 身份由已激活的负载声明选择，旧初始化阶段不能写新标记，暂缓更新不能提前升级。增量脚本替换实际驱动及独立后置检查后才写新供给标记，通用版本仍由公共 ledger 提交；运行范围见[Mesa 升级记录](../../research/graphics/mesa-261115-upgrade.md)，旧版证据不转授。

## 进程保护与既有验证

[GuestAppLauncher](../../../SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/GuestAppLauncher.kt) 在唯一 SRT 会话中直接启动 `/usr/local/bin/package-service /run/spatialdesktop/package.sock`。按完整 argv 识别活跃进程；不要将其他维护命令当作包服务。包管理的仓库信任与普通桌面应用的[凭据服务](../../research/runtime/credential-keyring.md)各自独立。

以下为旧版 keyring、GPG 与 Mesa 行为的证据边界。当前受管安装跳过初始化、填充密钥环及导入仓库信任的步骤，不能按旧版记录增加签名要求。

旧版 `ensureKeyringReady()` 的 root 准备使用 `pacman-key --init/--populate`，识别 pubring 文件而不只看 gnupg 目录；秒级执行、不跑 `-Syu`，失败不把 foot 供给标为 Failed。原有终端、商店和 GPU 准备路径与用户凭据服务分开。

旧版 keyring 初始化/填充与 GPU pacman 通过 gpg-agent --homedir /etc/pacman.d/gnupg --daemon 携带结构化 argv；agent 原 PID exec 命令，保护监管者保留该命令的失败状态并等待 agent 收敛，不以后台 agent 的零退出覆盖命令结果。不嵌套额外 SRT。 GPU rev-9 的证据范围；正常 ARM GPG/GPU 准备已验证，原始 keyring 再升级和异常矩阵待验。

GPU rev-9 包含 Mesa surfaceless 的显式 Zink 无 fd Kopper 修复；原始 namespace、seccomp、共享内存及浏览器保护检查保持真实语义。真机范围见 [Chromium 根因验证](../../evidence/browsers/chromium.md#chromium-启动配置与-gpu-实现)。

rev-18 的首次初始化只向本地仓库查询并安装缺少的 GPU 依赖，保留 Mesa 资产；该版本的签名检查按当时配置解读，不替代后续驱动或正式安装验证。

## 旧仓库的证据边界

使用签名仓库的旧版本要求 `SigLevel = Required DatabaseOptional`，项目仓库公钥仅从 APK 随附材料取得，在受保护的 provision 写租约内导入并建立本地信任，缺公钥直接失败。核对旧版 GPG 或 GPU 故障要区分当时的检查与现行下载规则；不得据此为当前应用恢复签名门槛。
