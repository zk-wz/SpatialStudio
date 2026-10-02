# native/package-service 模块约定

## 责任
guest 内 libalpm 守护进程：Unix socket JSON（`protocol/package-schema/v5.md`）。
动态链接 rootfs `libalpm`（与 pacman 同一 ABI），不解析 pacman stdout。

## 不得承担
- 不链接 Bionic / 不在 Android 侧直接调 glibc libalpm
- 不接受任意 shell；只接受枚举 op + 结构化包名
- 不把 AUR/第三方仓暴露给应用商店（商店只走精选 catalog）

## 依赖方向
构建同 gpu-probes：WSL aarch64-linux-gnu-gcc + Arch ARM sysroot。
产物经 `scripts/guest-base/build-package-service-in-wsl.sh` 进 `guest-bin-asset/guest-bin/`。

## 约定
- 监听 `/run/spatialdesktop/package.sock`；peer UID == getuid()；协议 `v` 必须为 5
- 写事务单飞；ALPM lock 被外部 pacman 占用 → 7002，不删锁
- `plan_install` 与 `plan_sysupgrade` 刷新 sync db 后必须带完整 `alpm_sync_sysupgrade(0)` 进 plan（禁止只 -Sy 再装包）
- 刷新前删除 `/var/lib/pacman/sync/*.db`、`*.db.sig`、`*.db.part`、`*.db.sig.part`，规避 mtime 导致的假“已是最新”；不删 local、不删 pkg cache
- 签名 Required；禁止 partial upgrade
- NEEDED 白名单：libalpm + 其传递依赖（libarchive/libcurl/openssl/glibc）
- tx 使用内核随机源的 128-bit 不透明身份；不得用秒级时间/PID 回退。随机源失败时释放
  ALPM 事务并拒绝 plan，不能发出旧 tx。主机身份边界测试经 `test-package-identity-linux.sh`。

- list/search 每页最多 128 项；后续页校验 generation 与启动时随机 epoch，漂移返回 7003，
  不把固定缓冲截断包装成成功列表。UTF-8 字段截断必须保持完整 codepoint。
- `scripts/test-package-pages-linux.sh` 在项目 Arch 构建域用真实 libalpm 与合成数据库
  验证生产输出；该主机测试不替代 Android/PRoot 事务 Gate。

- 已准备 plan 的所有条目必须在 ALPM release 前复制；只在 AwaitingConfirmation 提供
  get_plan_page，身份与 generation 必须匹配。每页 128 项、总量 100000，不能忽略
  数组追加失败后返回可确认计划。取消/终态/新 plan 释放快照，不保留 ALPM 写锁。

- get_details 的 desktopFiles 按项数与转义后字节双重预算分页；保留完整合法 basename
  （255 bytes），不截断路径。仅直属 .desktop，游标按 qualifying 项计数。
- 通用 reply 在发送前检查 vsnprintf 所需长度，超限关闭连接且不发送任何部分正文；
  event 连接丢失不能因此取消事务。整数解析拒绝 null/字符串/小数/指数/溢出强制转换。

- local 包先检查 files 数据库文件可读且为普通文件，避免 getter 失败却返回空结构。
  不解析日志或数据库正文，不因检查失败改写/清理数据库；不可读返回 7007。
