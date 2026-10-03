# 首款本地应用中心候选：真机功能联调

> 日期：2026-10-04（设备日志为 UTC 2026-10-03）；范围：Debug 真机功能切片。
> 结论：Mousepad 仍是 testing 候选；安装管理闭环与首屏已证，完整应用审核未完成。

## 问题、停止线与实际版本

本轮回答：项目本地服务能否供给固定签名集合，当前客户端能否列举已安装应用、安装、
离线卸载并重新安装；终端是否仍由 APK 离线提供。达到这些自动验证及 Mousepad 首屏后，
交给用户验证输入、保存和头显操作，不扩张到第二款软件或生产发布。

仅操作本机配置选中的 PICO Swan 真机，固件显示版本 6.2.0、Android 16/API 36、arm64。
没有操作模拟器。包名 `com.zkwz.spatialstudio`，Debug 1.0/versionCode 1、targetSdk 36；
最终 APK SHA-256：`e816db7c00e476c05bfd17706bdc7e10e835170f4735d1a7543292aec51f5f8c`。
rootfs/overlay 目录版本 20260815，使用现有单 PRoot/Smithay 与统一 launcher，未改 PICO SDK、
Mesa 源码、窗口或输入协议。

|冻结对象|值|
|---|---|
|应用|Mousepad 0.7.0-1，GPL-2.0-or-later；GTK3 原生 Wayland，uid 1000|
|来源|Arch Linux ARM 已编译且签名的 aarch64/any 包；发布工具保留逐包原始 URL/hash/许可|
|release/channel|`mousepad-20261004` / `testing`，`candidate`|
|runtime/profile|`arch-arm-20260815-overlay-v1` / APK 固定 `mousepad-wayland-v1`|
|base SHA-256|`4bfe94c2c99229393edf831a6aa0e639c83aa6430ef76e880fd4910a659f319c`|
|overlay SHA-256|`9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`|
|目录 SHA-256|`e86e508c34e83da40db771391838bba35a924c9f6fa6b49f05ef8c5a182f1bd2`|
|签名|目录 RSA-3072/SHA-256；项目仓库 DB OpenPGP；官方包原始 OpenPGP 签名|
|项目 DB 公钥指纹|`612E723B4DC500D51F6C7F16DB52B5634A4758A7`|
|完整集合|141 包，包/签名/DB 506566493 字节，约 483 MiB；不是 Mousepad 本体大小|

从实际包 DB 提取基线，在独立 Arch 构建域通过真实 pacman/libalpm 求完整升级与依赖，
补充 GPU 供给目标。原始基线含254包；首次干净 APK 安装计划新增69、升级69，不是只
安装一个二进制。141包逐一验证官方签名，包元信息与实际 repo DB 的名称/版本/文件名/
架构/SHA/嵌入签名全部一致。不重新编译未修改的官方应用源码。

## 失败、定位与修复

1. 初次 Debug 换装出现签名冲突。根据根 AGENTS 的长期授权卸载重装，清除了原设置、
   rootfs 和 Linux home；APK 离线 rootfs/guest-base 恢复 READY。原个人 home 文件与
   额外软件没有恢复。之后安装使用同一 Debug 签名，未再次清数据。
2. 已运行会话的 `startSession()` 返回 false 被误判为失败；安装准备与 Debug 事务探针
   现在同时检查 RUNNING 状态。签名目录成功返回的 null error 也曾被误映射为未配置，
   已改为明确区分 repository 缺失和成功状态。
3. 首次提交返回 `ALPM_ERR_FILE_CONFLICTS`，冲突是 `/usr/bin/bwrap`。兼容供给此前在
   bubblewrap 尚未拥有该文件时写入系统路径。现在仅替换实际 pacman 所有权明确的文件；
   精确识别并移除旧未归属 APK shim，不删除未知用户文件；私有 shim 始终保留。重验
   后完整事务成功，不使用 overwrite 绕过冲突。
4. 重复供给后 PackageService SIG11，表现为连接重置/7001。定位到运行中 ELF 被原地
   truncate 重写。现在内容未变不写，变化时同目录临时文件 fsync/chmod/原子 rename，
   保留运行中进程的原 inode。主机映射文件测试及真机重复供给后的故障 Gate 均通过。
5. 首次完整升级停在 Reindexing，实际 keyring hook 派生 GPG daemon 继承输出管道，
   native 提交没有收到 EOF。通过受控 guest `gpgconf --kill gpg-agent` 排查后，原事务
   正常收敛为 Completed 并重建索引；没有重发提交或删除锁。包服务改为由明确受管的
   `gpg-agent --daemon package-service ...` 启动，整个 argv 用于角色匹配。
6. Mousepad 打开最初被 GPU 准备拒绝：已存在上述 agent，供给再启动 daemon 返回失败。
   现在只在 supervisor 跟踪到完整受管包服务 argv 时，通过
   `gpg-connect-agent --no-autostart --homedir ... NOP /bye` 验证连接，然后在原保护与
   写 lease 下复用它；其它情况保持受控命令模式，未知 agent 不按 socket 存在直接信任。
   真机分别验证了无包服务的单次命令模式，以及包服务已运行时重做 GPU 供给；后者实际
   输出 `OK`、只同步 `spatial`，完整 `-Syu --needed` 为无新增写入，marker 完整成功后重建。

GPG 参数语义依据 [GnuPG 官方命令说明](https://gnupg.org/documentation/manuals/gnupg24/gpg-connect-agent.1.html)
及 [agent 生命周期说明](https://www.gnupg.org/documentation/manuals/gnupg/Invoking-GPG_002dAGENT.html)。
PRoot 输出管道与实际事务收敛是本轮设备证据，不能用一般 GPG 文档替代。

## 已验证范围

- 当前 WSL 持续只读服务经真机 USB reverse 访问；目录、依赖集合均由实际 Android 客户端
  获取并验签/hash 校验。guest 仅注册同一 release 的 `file://` 仓库，包和 DB 均 Required；
  keyring/GPU 不改回外部镜像。目录命令字段、未知 profile/runtime、错误签名等主机拒绝。
- 真正的 StoreController 安装确认→Completed→重建已安装索引通过；离线停服务后卸载
  Completed，刷新保留其它已安装应用；恢复服务后验签目录、复用已校验缓存并重新安装。
  已安装可见入口由9变8再回9，最终 Mousepad 实际 local DB 版本 0.7.0-1。
- 全程终端 `terminalInstalled=true`、`terminalInstallable=false`；foot/foot-terminfo
  是 APK 内置基础资产且受保护，不提供远端安装或商店卸载终端。
- 真机 v5 事务 Gate：过期 generation/planHash 返回7003；确认前取消安全且原 tx 终态
  可查；外部 pacman lock 返回7002。修复后重复运行通过，不删除外部锁。
- 最终 Debug 基础 smoke：离线资产、arm64-only、targetSdk36、Debug receiver、rootfs
  READY 全通过。未传 `--full`，没有重新声称完整 G3/G5 或性能矩阵通过。
- 实际 Mousepad 启动经 StoreController 返回 `Command:TimedOut`（表示长运行命令，不是
  窗口证明）；另行枚举得到 `org.xfce.mousepad`、OPEN、有效640×517 Surface。PixelCopy
  截图可见完整标题/菜单/白色编辑区和内容小圆角，无全黑、明显拉伸或裁切。
  首屏 PNG SHA-256：`7d23f9a4bc2865f06f38f38486e85d424f1a6673c3f978ef88dade03ca023c46`。
  这只证明 Android 内容 Surface，不证明头显最终合成。重复供给生成的额外空白测试窗口
  走正常应用关闭清理，保留一个 Mousepad 窗口供用户操作。
- 主机服务10项真实HTTP/验签/hash/路径测试、配置9项、签名目录客户端/目录索引/runtime
  相关 Gradle 单测及模块边界通过。原生 identity、schema/socket/reference、完整分页/
  元数据/外部修改/锁策略回归通过；不把主机样本替代 ARM 中断矩阵。

产品改动提交：`8f12669`（本地分发）、`a8bee60`（签名来源/索引）、`77ff8de`
（客户端与 guest 联调）。本轮没有 push。

## 未证明、限制与下一步

- Mousepad 当前包仅 testing 候选；中文输入、UTF-8 打开编辑、另存保存重开、取消关闭、
  多窗口输入/resize/Surface 重建、共享 GPU/音频及头显体验等待用户测试。不能沿用旧
  镜像来源/同名应用的已验证标签。可选 gspell 与快捷键编辑插件因缺 `libgspell-1.so.3`、
  `libxfce4kbd-private-3.so.0` 未加载；未承诺拼写检查或快捷键编辑功能。
- 受控 agent 修复后，当前已升级组合的重复事务/GPU 供给通过；尚未从原始干净 keyring
  再执行一次同范围 keyring 全升级 hook。断线、低空间、部分写入、强停/重启持久化与
  ARM 子树异常矩阵仍开放，不标 P6.1-006/P6.2 整体完成。
- 安装确认前预取约483MiB完整集合；下载阶段的细粒度进度、取消/低空间准入及精确计划
  下载优化仍待完善。已装软件可以离线列举/卸载/已准备启动；没有离线可信目录恢复功能。
- 首轮本地 profile 仅固定 Mousepad 身份/版本，其它 profile 与多应用注册迁移尚未完成。
  testing 显式配置仅 Debug；Release 没有本地测试目录。stable 发布、TLS/LAN、公钥轮换、
  多 release 切版、配额/保留和应用审核记录准入仍按服务器 TODO 推进。
- 原用户数据已在签名换装时清除；此次安装/卸载循环未清个人文件。不声称已有 home
  迁移或签名换装保留数据能力。Phase6/6.1/6.2/6.3 与服务器完整阶段均保持未完成。

## 复现、手测与清理

公开构建/服务说明见 [本地 testing](../../AppCenterServer/docs/local-testing.md)。本机差异
只读被 Git 忽略的 TOML；私钥、大包、截图和日志不入 Git。Debug 构建和设备复验：

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
scripts/test-package-transactions-linux.sh
python3 scripts/appcenter_device_gate.py
python3 scripts/appcenter_device_gate.py --mode open
```

循环 gate 要求目标应用先关闭窗口；保留最终安装供用户手测。当前服务保持运行、USB
reverse 保持，用户可在应用中心打开 Mousepad，先测试中文编辑/保存重开，再关闭所有
Mousepad 窗口测试卸载和重新安装。内置终端应直接打开，无需先下载。

USB/ADB 断开后重跑 `device.py`。停止服务用 `service.py stop`；不要清理外部 pacman 锁，
不要在未知事务中删除 rootfs。临时故障探针源码没有新增；本轮额外空白窗口正常关闭，
测试请求结果仅在 app cache/项目 tmp，截图脚本已清设备截图副本。个人原始日志/截图
保留在忽略的 tmp 供复核，需要结束取证时可删除该轮专用目录；已发布集合留供手测。

Release 本轮未构建/安装/验收，仍由用户操作。正式 keystore 配置在
`SpatialStudio/keystore/keystore.properties`，按现有签名约定准备后：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

签名不同需卸载重装，`--allow-data-reset` 明确允许清应用/rootfs/home，之后再装离线环境。
Release smoke 不含 Debug probe，主要断言 dumpsys 无 probe receiver、非 DEBUGGABLE 与
安装静态项；不会测试编辑保存、键鼠/IME、窗口最终空间画面、音频实听或长稳。本轮
testing 来源不会进入 Release，以上命令不能验收该来源的安装；stable/正式信任发布前，
请保留当前 Debug 完成本轮手测，不据静态 Release smoke 宣称新来源发布已完成。
