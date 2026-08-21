# Phase 8：打包、更新、恢复、安全与许可证

## 目标

把前述功能收敛成可交付的单 APK 和可恢复运行时：确定性打包 rootfs/PRoot/Mesa/Wayland 组件，完成升级、诊断、安全、供应链和第三方许可证闭环。

## 前置条件

- Wayland MVP 功能范围冻结；XWayland 是否进入该发布版本已有明确决策。
- Phase 2 已有 rootfs 原子安装基础，Phase 4 已固定 Mesa 构建，Phase 6 已有用户数据模型。
- 所有组件已有来源、版本/hash 和初步 license 记录。

## 任务

### 1. 单 APK 内容与体积

- 盘点 APK：Android/PICO code/resources、Rust/native libraries、PRoot/loader、压缩 rootfs、Mesa/ICD、**字体/终端/yay 已由 Phase 6 guest-base overlay 打入 APK**、可选 XWayland、licenses/SBOM。
- 测 APK 下载大小、安装展开空间、首次 rootfs+overlay 展开峰值和升级峰值。
- **yay GPL-3.0 source offer** 与 SBOM 在本阶段验收；功能预装不在本阶段重做。
- 测 APK 下载大小、安装展开空间、首次 rootfs 展开峰值（压缩包 + staging + final + rollback）和升级峰值。
- 对大资产使用适合随机/顺序读取和校验的分片/压缩；不通过关闭校验节省时间。
- ABI 只打 arm64-v8a；移除 debug/测试资产、设备内编译工具和无关 locale，同时保留必要诊断符号的独立归档。
- 验证 PICO 商店/侧载限制；若单 APK 不可接受，形成明确产品变更提案，不私自改为隐藏下载。

### 2. 版本与升级模型

- 版本维度分离：Android app、PICO SDK、rootfs base、项目包层、Mesa、PRoot、Smithay、配置 schema。
- app 启动读取 manifest，决定无需操作/轻量迁移/新 rootfs staging/不兼容恢复；全过程可取消/重试。
- base rootfs 可替换，home/用户添加应用配置独立迁移；升级前检查空间和旧版本回滚能力。
- pacman 用户升级明确标注滚动风险；项目关键包锁定/自建仓库/恢复运行时策略实际测试。
- 不在后台无提示执行大规模 `pacman -Syu`。
- PackageService、pacman 与 libalpm 作为成套 ABI 固定；应用中心刷新 sync database 后必须完成完整 sysupgrade 链，失败进入 RecoveryRequired，禁止继续写事务。
- 项目 Mesa/PRoot/Smithay 优先放入版本化私有 runtime 前缀，避免以长期 IgnorePkg 制造 partial upgrade；恢复 base 后重建已安装/精选目录但保留用户 home 和偏好。

### 3. 恢复与故障注入

- 提供“重启 Linux 会话”“清理缓存”“恢复基础运行时”“导出诊断”“重置全部数据（危险确认）”分级操作。
- 恢复 base 不删除 home；重置全部数据明确列出影响并使用 Android 标准可恢复/确认方式。
- 注入 APK 升级中断、rootfs 解压中断、manifest/hash 错误、低存储、只读/损坏文件、Mesa loader 失败、PRoot crash、GPU device lost。
- 旧/新 rootfs 切换原子，失败自动回旧版本或停在可解释状态。

### 4. 安全审查

- Android manifest 权限、exported component、FileProvider/URI、debuggable/backup/cleartext、network security 逐项审查。
- IPC peer UID、socket 路径、FD 类型/数量、消息长度和版本校验；模糊测试控制协议与 Wayland 资源限制。
- `.desktop Exec`、图标/文件解析、环境变量、共享文件 bind、防路径穿越/符号链接逃逸专项测试。
- 模糊测试 PackageService IPC、包名/事务 question、plan hash/generation、并发 ALPM lock、恶意仓库元数据；UI 不能向服务传任意 shell。
- 不默认启动 SSH/VNC/X11 TCP；调试入口只在 debug/显式开发开关存在，release 关闭。
- 统一秘密扫描：仓库、APK、诊断包无密码、token、私钥、个人路径和 probe 凭据。

### 5. 日志、崩溃与诊断交付

- 冻结事件 schema/错误码，旧日志可读；日志容量、速率、脱敏和生命周期压力测试。
- native tombstone/崩溃地址通过 build ID 匹配独立符号；Mesa/PRoot/Smithay 版本随每个故障记录。
- 诊断包生成 manifest 和 hash，用户预览包含项；可选择排除 home 路径/应用列表等隐私字段。
- 添加 capability report：设备/PICO、KGSL/dma heap、PRoot mode、Wayland globals、Vulkan/Zink、BufferBridge level、XWayland status。

### 6. 供应链与许可证

- 生成 SBOM，覆盖 Gradle/Maven、Cargo、NDK native、PRoot、Mesa、rootfs 包和字体。
- 精选应用 catalog manifest 版本化、签名并记录来源/兼容版本；**商店不进入 AUR/任意 PKGBUILD/第三方仓库**（终端 yay 的许可证与 source offer 在本阶段验收）。
- PRoot GPL-2.0 分发提供许可证、对应源码/commit、项目补丁、构建脚本或合规书面获取方式。
- 审查 Mesa、Smithay、Wayland、Arch packages、PICO SDK 条款和图标/字体许可；生成 Third-Party Notices。
- CI 校验依赖 lock、hash、禁止仓库、许可证 allow/deny 和已知漏洞；升级需评审及真机回归。
- 参考项目只使用公开架构知识；任何源码复制先做来源和许可证记录。

### 7. Release 构建

- 正式签名与开发签名分离；凭据不入仓库/日志。
- release 启用 R8/native strip/优化，保留 mapping 和 native symbols；验证 JNI/PICO keep rules。
- 生成可复现性报告：相同 source/version manifest 的关键资产 hash 可重建；时间戳等不可复现项明确。
- 安装前后运行 G0～G5（以及本版本若包含的 G6）smoke。

## 验证

- 全新安装、覆盖升级、升级中断、回滚、恢复 base、保留 home 全部通过。
- 应用安装/卸载/sysupgrade 的成功、中断、签名失败、镜像失败、刷新后提交失败和外部 pacman lock 全部通过；不留下可继续误操作的 partial-upgrade 状态。
- release APK 在无 Termux、无 Editor/Emulator、无开发缓存情况下完成首次启动。
- 安全测试无 shell injection、路径穿越、错误 exported component 或未授权 IPC。
- APK/安装/峰值空间在预算内；低空间提示准确且不破坏旧版本。
- SBOM/Notices/对应源码说明与 APK 版本一一对应。
- 诊断包可定位一次故障，且自动扫描不含测试密码、按键/剪贴板正文。

## 退出条件

- 可签名发布的单 APK 与恢复/升级闭环完成。
- 安全、许可证、供应链和诊断无未处理阻断项。
- 所有组件版本可追溯、可重建，用户数据和 base runtime 分离验证通过。

## 暂不做

- 不构建云更新/账户系统；更新来源和产品分发按后续需求决定。
- 不在 release 留 SSH/ADB 自动授权或 probe Activity。
- 不用“工程机随便用”降低最终产品安全基线。

## 风险

- 单 APK/双 rootfs staging 空间过高：真机测峰值并优化资产；必要范围变更需用户决策。
- 滚动 Arch 供应链变化：项目 manifest 和恢复层必须能冻结已验证组合。
- GPL/source offer 遗漏：许可证 Gate 与 release artifact 同一流水线生成，不能手工事后补。
