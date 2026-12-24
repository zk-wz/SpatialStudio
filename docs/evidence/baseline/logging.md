# 产品骨架与日志验证

[早期实机基线](README.md)

> 已验证基线：PICO Swan B3110、PICO OS 6.1.0、SDK BOM 6.0.0。

## 已验证

单 APK 为 arm64-v8a，minSdk 35、targetSdk 36、extractNativeLibs=true。
正式签名基线包非 DEBUGGABLE。Spatial 初始化后的 density 为 2.0，Linux 默认
960×540dp 对应 1920×1080px；系统 wm density 不用于此换算。

容器打开产生独立 Activity/Task 与 Surface 生命周期。`closeWindowContainer` 返回后
Activity/Surface 异步销毁，返回值不能证明生命周期已结束；重复关闭按稳定 WindowId 收敛。
主窗口材质和 Linux 内容窗口材质分开管理。

冷启动、native 加载、窗口验证、Surface 事件通过 session/span/window ID 关联。
诊断 ZIP 通过 MediaStore.Downloads 导出，包含 manifest 与限量滚动 JSONL。
目标固件 logcat 过滤为 INFO+，DEBUG 证据从 JSONL 读取，smoke 不断言 DEBUG logcat。

## 当前未证明

最新 APK 的 Release、头显材质和最终显示体验未验收。日志/脱敏规则见
[路线图](../../progress/roadmap.md)，当前模块边界由 Gradle `checkModuleBoundaries` 检查。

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

