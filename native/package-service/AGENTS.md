# native/package-service 模块约定

## 责任
guest 内 libalpm 守护进程：Unix socket JSON（`protocol/package-schema/v2.md`）。
动态链接 rootfs `libalpm`（与 pacman 同一 ABI），不解析 pacman stdout。

## 不得承担
- 不链接 Bionic / 不在 Android 侧直接调 glibc libalpm
- 不接受任意 shell；只接受枚举 op + 结构化包名
- 不把 AUR/第三方仓暴露给应用商店（商店只走精选 catalog）

## 依赖方向
构建同 gpu-probes：WSL aarch64-linux-gnu-gcc + Arch ARM sysroot。
产物经 `scripts/guest-base/build-package-service-in-wsl.sh` 进 `guest-bin-asset/guest-bin/`。

## 约定
- 监听 `/run/spatialdesktop/package.sock`；peer UID == getuid()；协议 `v` 必须为 2
- 写事务单飞；ALPM lock 被外部 pacman 占用 → 7002，不删锁
- `plan_install` 与 `plan_sysupgrade` 刷新 sync db 后必须带完整 `alpm_sync_sysupgrade(0)` 进 plan（禁止只 -Sy 再装包）
- 刷新前删除 `/var/lib/pacman/sync/*.db`、`*.db.sig`、`*.db.part`、`*.db.sig.part`，规避 mtime 导致的假“已是最新”；不删 local、不删 pkg cache
- 签名 Required；禁止 partial upgrade
- NEEDED 白名单：libalpm + 其传递依赖（libarchive/libcurl/openssl/glibc）
- tx 使用内核随机源的 128-bit 不透明身份；不得用秒级时间/PID 回退。随机源失败时释放
  ALPM 事务并拒绝 plan，不能发出旧 tx。主机身份边界测试经 `test-package-identity-linux.sh`。
