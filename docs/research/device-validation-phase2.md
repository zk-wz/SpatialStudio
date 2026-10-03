# Phase 2：PRoot、rootfs 与会话验证

> 基线环境：PICO Swan B3110、PICO OS 6.1.0；实际版本锁在 `versions/manifest.json`。

## 已验证与约束

PRoot v5.1.107.90-sd1/commit 894e5789，项目补丁包含 Bionic process_vm shim。
NDK 29 构建 PRoot/loader，真实应用域启用 process_vm/seccomp_filter。
拓扑为单 PRoot tracer → guest-init → 多 guest 应用进程，不为每次 launch 建新会话。

用户指定官方 rootfs 固定 URL/hash，解压到 staging 后原子换入。
首装、重装与安装中断恢复达到 READY；权限受限目录删除由受控 chmod/递归清理处理。
基线安装约 7.5 秒，会话启动 5 次 P50/P95 203/204ms，持久会话 true 30 次
P50/P95 12.6/13.8ms。这些是该版本采样，不是当前性能或长稳 Gate。

控制 socket 必须由 guest bind filesystem `/run/spatialdesktop/control.sock`；
Android supervisor 是客户端。PRoot glue 使用 app 私有 `PROOT_TMP_DIR`。
Guest Bash 使用 Arch glibc，PATH 不含 Termux。当前协议见
[控制协议](../../protocol/control-schema/v1.md)，供给保护见 [Phase 6.2](device-validation-phase6.2.md)。

正常停止和强停后的基础重建已验证；Android cached 状态可能终止 guest 子进程。
启动资格不能仅凭持久化 RUNNING，必须核实进程/握手/文件状态。
终端通过 APK 离线 overlay 提供；启动时不下载 foot。

## 未证明

当前 ARM 供给异常树、未知 writer、完整包事务中断与 home 保留恢复矩阵仍开放。
基础强停验证不保证正在写入的事务完整性，最新 APK 的 Release 尚未验收。

## 复验与 Release

Debug 真机入口：

```bash
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
```

Release 未对当前 APK 验收，由用户准备正式 `SpatialStudio/keystore/keystore.properties` 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。
