# native/package-service 模块约定

## 责任
guest 内 libalpm 守护进程：Unix socket JSON（`protocol/package-schema/v1.md`）。
动态链接 rootfs `libalpm`（与 pacman 同一 ABI），不解析 pacman stdout。

## 不得承担
- 不链接 Bionic / 不在 Android 侧直接调 glibc libalpm
- 不接受任意 shell；只接受枚举 op + 结构化包名
- 不把 AUR/第三方仓暴露给应用商店（商店只走精选 catalog）

## 依赖方向
构建同 gpu-probes：WSL aarch64-linux-gnu-gcc + Arch ARM sysroot。
产物经 `scripts/build-package-service-linux.sh` 进 `guest-bin-asset/guest-bin/`。

## 约定
- 监听 `/run/spatialdesktop/package.sock`；peer UID == getuid()
- 写事务单飞；ALPM lock 被外部 pacman 占用 → 7002
- 刷新 sync db 后必须带完整 sysupgrade 进 plan
- NEEDED 白名单：libalpm + 其传递依赖（libarchive/libcurl/openssl/glibc）
