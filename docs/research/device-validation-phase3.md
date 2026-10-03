# Phase 3：Wayland 与 Host 出图验证

> 基线环境：PICO Swan B3110、PICO OS 6.1.0，Smithay 0.7、Adreno 840。

## 已验证与当前约束

app 私有 Wayland socket 由 PRoot 映射为 `/run/spatialdesktop/wayland-0`。
真实 wl_shm client 的 xdg_toplevel 从配置、提交到 Host EGL/PICO Surface 出图通过，
solid RGB 0x33/0x44/0x55 的基线全帧 hash 为 `17802141219270220581`。

Android BufferQueue 不能假定未损伤区域保留，Smithay 绘制区域必须覆盖输出，
客户端 damage 只约束上传。每窗逻辑 FBO 加 `Transform::Flipped180` blit 保持方向；
不能因读回首行来自底部而重复翻转。当前透明圆角会影响全帧 hash，实际断言按脚本采用
中心像素和方向探针，不能沿用不含圆角的整帧常量。

服务端 close/configure 后显式 flush；事件源只读配合 pacing timer，避免 BOTH interest 忙循环。
实际键鼠 receipt 与终端交互、三侧关闭和重复开闭基线通过；多窗时 adb input 落点不稳定，
不能把命令被接收当作目标 client 消费。

## 未证明

L0 为诊断路径，不承担 GPU Gate。当前完整中文 IME、实体输入/焦点、长稳及 Release
验收开放；GPU 正确性见 [Phase 4](device-validation-phase4.md)。
完整 Debug 窗口复验：`scripts/smoke-device-linux.sh --full --quick --loop-count 3`。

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
