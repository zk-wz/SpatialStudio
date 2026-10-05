# :rootfs-manager 模块约定
## 责任
rootfs 校验（manifest）、原子安装/重装/取消、post-extract 供给（mirrorlist/locale/hosts/resolv.conf/版本文件/guest-init/passwd+group 持久 HOME 条目）+ **guest-base overlay**（foot/yay/fonts/git/base-devel/pulse，宿主侧解开，无会话无网络；按 overlay 内精确清单移除被升级包的旧 ALPM 本地数据库目录）、启动恢复、单 `RootfsSnapshot` StateFlow。布局唯一来源：`RootfsPaths`（<version>/rootfs + staging + backup-<version> + runtime + home）。`ensureIdentityDefaults(rootfsDir)`：/etc/shadow 默认 root 密码（仅替换出厂 `$y$`/锁定行，用户 `$6$`/`$5$`/`$1$` 不动）、/etc/pam.d/system-auth 密码行加 `sha512`、`/usr/local/bin/su` → `/sbin/guest-init` 符号链接；写入 Chromium ANGLE/OpenGLES flags、`foot.ini`（1280×800初始尺寸、scrollback；新安装及会话启动同步APK默认值，保留用户自有配置及HOME覆盖）、mpv `gpu-next` + Turnip Vulkan 配置（`hwdec=no` 记录 guest 无 VAAPI/v4l2/MediaCodec）；会话启动删除仍带 SpatialStudio-managed 标记的 `/usr/local/bin/mpv` 软件 WSI 包装器，用户自有文件不动；linux-dmabuf LINEAR 客户共用 host L1；把 spatialdesktop 加入 video/render 组（有 SpatialStudio-managed 标记才覆盖项目托管文件，用户自有文件不动）。Chromium flags 只以 rootfs `/etc` 为权威；启动时删除旧的 managed HOME 副本但保留用户自有配置，避免 launcher 重复读取同一 GL selector。与 provision 共用同一哈希常量 `DEFAULT_ROOT_PASSWD_HASH`。
## 安装与恢复（不可回退）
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

- RootfsManager 是本进程 rootfs 使用权的唯一拥有者：tryAcquireUse 返回可幂等关闭的
  使用凭证；会话/Host 供给保持凭证至使用结束。安装与 startup recovery 必须先独占，
  失败不得先修改 snapshot/文件。共享凭证不表示只读；多个正常消费者仍按原模块锁协调。
- ensureIdentityDefaults 为低层幂等供给函数，调用方必须已持有本树使用权或安装独占权。
  凭证不替代文件权限、跨进程锁、包事务写锁，也不证明停止/根文件系统重装的全部 UX Gate。
