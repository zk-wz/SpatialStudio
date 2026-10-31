# :rootfs-manager 模块约定
## 责任
rootfs 校验（manifest）、原子安装/重装/取消、post-extract 供给（mirrorlist/locale/hosts/resolv.conf/版本文件/guest-init/passwd+group 持久 HOME 条目）+ **guest-base overlay**（foot/yay/fonts/git/base-devel/pulse，宿主侧解开，无会话无网络；按 overlay 内精确清单移除被升级包的旧 ALPM 本地数据库目录）、启动恢复、单 `RootfsSnapshot` StateFlow。布局唯一来源：`RootfsPaths`（<version>/rootfs + staging + backup-<version> + runtime + home）。`ensureIdentityDefaults(rootfsDir)`：/etc/shadow 默认 root 密码（仅替换出厂 `$y$`/锁定行，用户 `$6$`/`$5$`/`$1$` 不动）、/etc/pam.d/system-auth 密码行加 `sha512`、`/usr/local/bin/su` → `/sbin/guest-init` 符号链接；写入Chromium Wayland/ANGLE Vulkan显示配置（直接使用Turnip/KGSL，避免无DRM环境的GBM空显示初始化失败），不关闭沙箱、不忽略GPU黑名单、`foot.ini`（1280×800初始尺寸、scrollback；新安装及会话启动同步APK默认值，保留用户自有配置及HOME覆盖）、mpv `gpu-next` + Turnip Vulkan 配置（`hwdec=no` 记录 guest 无 VAAPI/v4l2/MediaCodec）；会话启动删除仍带 SpatialStudio-managed 标记的 `/usr/local/bin/mpv` 软件 WSI 包装器，用户自有文件不动；linux-dmabuf LINEAR 客户共用 host L1；把 spatialdesktop 加入 video/render 组（有 SpatialStudio-managed 标记才覆盖项目托管文件，用户自有文件不动）。Chromium flags 只以 rootfs `/etc` 为权威；启动时删除旧的 managed HOME 副本但保留用户自有配置，避免 launcher 重复读取同一 GL selector。与 provision 共用同一哈希常量 `DEFAULT_ROOT_PASSWD_HASH`。
## 安装与恢复（不可回退）
- `ensureIdentityDefaults`在安装与每次会话启动时将`alarm`和`spatialdesktop`的passwd HOME统一为`/home/spatialdesktop`，使UID1000查询、登录shell及PRoot绑定一致；仅改HOME字段并原子发布，保持其它账户字段和文件权限，拒绝链接或畸形目标条目。此步骤失败须中止安装/会话，不按其它可选默认值仅警告；旧`home/alarm`及持久HOME内文件不自动删除或搬移。
- install 单飞（独占凭证 + Mutex）；使用权被占用、并发安装或残留 INSTALLING → 4012 拒绝，不排队为迟到重装。
- 切换 = staging→target **backup-swap**（旧版本先移 backup，失败回滚）；READY 落盘后才删 backup。
- extractor `problems` 非空 = 安装失败；hardlink 降级为良性 `degradedCopies` 计数。
- 恢复：INSTALLING → 清 staging；`prevRootfsVersion` 目录在 → READY；`backup-<v>` 存在且 target 缺失 → 移回恢复 READY；target 已在 → 清 backup。
## 不得承担
不启动长期运行进程；不做 guest 内执行（包预装走 APK guest-base overlay，属 Phase 6）；不接触 android.* API（全注入 lambda，纯 JVM 单测）。
## 约定
错误码段 4001-4005/4012；`rootfs-state.json` tmp + ATOMIC_MOVE；真实提取器在 :app（NativeBridge JNI）。
产品 guest-base overlay 不得携带 `var/lib/pacman/sync` 数据库；overlay 提取成功后、`provision()` 与 READY 启动恢复均 `wipeStaleSyncDatabases`（只删该目录内 `.db`/`.db.sig`/`.db.part`/`.db.sig.part` 普通文件，保留 local db）。已有 foot 但缺少 `usr/share/swcatalog/xml/extra.xml.gz` 时启动恢复仍解开新 overlay，不要求重装整个 rootfs。
**镜像列表单一事实**：post-extract 写入的 mirrorlist（大陆三源优先 + 台湾回退）必须与 :runtime-supervisor `GuestProvisioner.ensureMirrorlist()`
保持一致；改镜像两处同改。
## 测试
JVM 单测（FakeExtractor）：install 各失败路径、4012 单飞、backup-swap 回滚、prev/backup 恢复、snapshot 更新、manifest 正反例。

共享字体包含Noto Color Emoji、Noto Sans CJK SC及Noto Sans Symbols 2，通过APK固定资源供给，由SharedFontProvisioner在新rootfs安装及每次会话启动前校验并原子写入`usr/local/share/fonts/spatialstudio/`，已有环境不重装也可补齐；各字体随包保留独立许可，拒绝链接重定向和摘要不匹配，不改包管理器拥有的字体、用户字体及标准回退规则。下载发生在构建阶段，设备初始化离线完成；供给失败不得报告安装或会话成功。

`ensureFontEnvironment`在新安装READY前及已有环境会话启动前供给共享字体，并由`FontconfigDefaults`一次性补齐离线底座漏跑的标准规则hook结果：从已安装的`usr/share/fontconfig/conf.default`读取上游清单，只创建缺少的guest绝对链接，保留所有已有配置；源及目录重定向、缺失规则拒绝成功。完成后原子记录`etc/fonts/.spatialstudio-defaults-v1`，以后不重新启用用户主动删除的规则；后续字体包更新由正常包hook处理。兼容旧冻结底座，不改写其内容或hash，不增加应用字体特例；修改调用方须持有本树使用权或安装独占权。

- RootfsManager 是本进程 rootfs 使用权的唯一拥有者：tryAcquireUse 返回可幂等关闭的
  使用凭证；会话/Host 供给保持凭证至使用结束。安装与 startup recovery 必须先独占，
  失败不得先修改 snapshot/文件。共享凭证不表示只读；多个正常消费者仍按原模块锁协调。
- ensureIdentityDefaults 为低层幂等供给函数，调用方必须已持有本树使用权或安装独占权。
  凭证不替代文件权限、跨进程锁、包事务写锁，也不证明停止/根文件系统重装的全部 UX Gate。

- GIMP没有个人sessionrc的新配置首次单窗口默认尺寸在系统sessionrc中设置为1720×976；仅采用摘要匹配的GIMP3.2.6原厂配置，原子发布，个人sessionrc及定制系统配置不改。卸载重装应用保留HOME，不能据此认定个人配置已重置；用户要求修正已有尺寸时只调整该设置并实际复验。ensureApplicationDefaults在会话启动和安装后的GUI准备中持有本树使用权执行，首次配置归本模块，不向窗口模型添加应用名称或尺寸补偿。

- ApplicationDataCleaner执行已核实HOME相对范围的删除，使用SecureDirectoryStream及NOFOLLOW_LINKS，先检查所有根和祖先，拒绝重定向根，目录内链接仅移除链接；不支持安全目录操作时失败，禁止回退为跟随路径递归删除。ApplicationDataProcesses检查当前真实Host UID下的目标程序与PRoot解释器进程；本模块不决定应用能力、不确认用户操作，不清共享设置库或作品。

GIMP3.2.6系统gimprc的原厂摘要匹配时，客户端RootfsManager采用上游`(dock-window-hint keep-above)`默认选项，使对话框工厂在显示前声明已知父窗口；GTK的无父对话框焦点补偿不再承担正常新建流程。只原子调整系统默认，个人gimprc优先，定制系统配置保留；浮动工具窗口同属此上游策略。保持应用二进制及保护，共享平台继续处理真实协议与迟到关系，不按应用名称猜测父窗口。

`HostApplications`在安装READY前及已有会话启动前供给APK拥有的Host应用desktop、同源MIME缓存及真实`spatial-host-open`→guest-init入口；元数据位于独立XDG数据目录，不写用户mimeapps.list或pacman管理的应用目录。创建路径拒绝重定向和未知同名程序，已有同内容不重写；具体启动协议和文件授权由runtime-supervisor/app/media-bridge承担，不在此执行Guest shell。

`InitialApplications`只校验和暂存APK固定的初始应用仓库，核对大小/SHA并拒绝重定向；不解包应用载荷、不伪造ALPM数据库。完成标记由真实事务和desktop检查成功后写入，以初始选择修订为单位，用户后续卸载不触发自动重装；Guest执行归runtime-supervisor。

`DesktopIntegration`消费APK固定的desktop环境和默认处理器声明，按ALPM真实包身份/精确版本，在现有XDG管理目录生成标准desktop覆盖及目标环境启动器并合并MIME缓存；保留原desktop文件及全部Action/文件占位符。环境赋值只在启动器内以独立argv传递，desktop不内联带引号的env参数，避免xdg-utils generic解析与GIO行为分歧；不按来源应用加例外或扩大保护降级范围。系统`/etc/xdg/mimeapps.list`只补未声明项；唯一升级迁移为带自身托管标记且精确Thunar目录默认改为内置文件管理器，拒绝畸形输入，用户HOME配置保持优先；不把MIME声明当作实际全格式解码证明。移除应用/声明时仅删除自身覆盖和启动器。

`TerminalDefaults`在安装及会话/应用准备时注册内置foot的Xfce helper，并只补缺少的首选终端项；exo4.20无设置组件时只读HOME配置，故系统缺省为foot时也补HOME缺项。用户及系统显式选择、其它首选应用和自定义helper保留；拒绝配置/目录链接重定向，不引入完整桌面组件或另开PRoot会话。
