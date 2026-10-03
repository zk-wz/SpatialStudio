# 设备执行与权限边界

> 证据环境：PICO Swan B3110，Android 16/API 36、PICO OS 6.1.0，release 应用域。
> 当前测试设备固件为 6.2.0；本页权限实验只证明所列固件的结果。

## 已验证

|编号|结果|
|---|---|
|B0|user/release-keys、SELinux Enforcing、4KiB page、arm64-only|
|B1|targetSdk 36、非 debuggable 进程运行于 untrusted_app|
|B2|release 应用可 open `/dev/kgsl-3d0`，DEVICE_GETPROPERTY ioctl 成功|
|B3|`/dev/dri/renderD128` open 返回 EACCES；Unix mode 不能替代 SELinux 实际权限|
|B4|标准 `/dev/dma_heap/system` 可 allocate/mmap；QCOM 私有 system/display heap 被拒绝|
|B5/B6|同 UID ptrace 与 seccomp selective trace 前置通过|
|B7|APK nativeLibraryDir 中 ELF 可执行；复制到可写 app data 后执行被拒绝|
|G0|独立 PRoot/loader 与 Arch glibc ELF 在单 APK 中执行成功，不依赖 Termux App|
|G1|同一 SDK 6.0.0 应用的多个容器拥有独立 Activity、Task、Surface/BufferQueue|
|G2|Smithay 接收真实 xdg_toplevel/configure 和 ARGB8888 wl_shm 提交；产品输出见 Phase 3|

## 当前约束

宿主可执行资产放 nativeLibraryDir，PRoot 的可写临时目录放 app 私有目录。
APK 必须声明 INTERNET；Android 的网络权限边界也影响 guest socket。
Guest PATH/pkg-config/LD 环境须与 Android Bionic 隔离；设备不是构建 Mesa 的环境。
控制与 Wayland Unix socket 由 guest bind 到 filesystem，再由 PRoot 映射给宿主。
后台 cached 应用的子进程可能受 Android phantom-process 管理；前台正常不证明后台长驻。
GPU 使用 KGSL，L1/L2 的最终输出结论见 [Phase 4](device-validation-phase4.md)。

本页无独立探针工程或 SSH 服务依赖。当前复验使用产品 Debug 入口，
[验证索引](device-validation.md) 说明各 Gate 的范围；完整权限重验和当前 Release 尚未执行。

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
