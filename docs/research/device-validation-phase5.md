# Phase 5：多窗口、父子与生命周期验证

> 基线：PICO Swan B3110、PICO OS 6.1.0；OS 6.2.0 另有完整 Debug G3/G5 基线回归。

## 已验证

G5 Debug 矩阵覆盖方向、同进程双 toplevel、两个进程独立出帧、parent 关闭协调、
popup 显示/外点 dismiss、subsurface 覆盖、可见性停帧/恢复、窗口上限拒绝和重复开闭。
真实窗口身份使用 WindowId/LaunchId/Surface generation，不能用 PICO 临时数字 ID。

`draw_render_elements` 为 top-first，popup 树先于不透明 toplevel，单树 subsurface 顺序
保持不变。popup 自身 buffer commit 重绘 owning toplevel，不只观察父 commit。
输入 motion 先于 button，motion/button/axis 后发 wl_pointer.frame。
当前明确 parent transient 与 popup 留在父容器合成，完整语义见
[Phase 6](device-validation-phase6.md)。

调试 visibility 使用显式 pin 才能稳定覆盖 PICO 观察器；pin 不是佩戴可见性验收。
父子正常关闭与重复回调收敛通过。窗口上限默认 8；拒绝路径不遗留容器或 Surface。

## 未证明

干净四窗 L1 P50/P95 性能基线尚缺，不能引用未按本轮 window ID 过滤的数据。
完整输入、保存取消、未知后台 writer、佩戴长稳和 Release 在后续阶段验收。

```bash
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 3
```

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
