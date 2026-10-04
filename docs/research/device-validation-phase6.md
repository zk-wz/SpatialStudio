# Phase 6：离线终端、窗口集成、输入与媒体验证

> 实现基线：单 APK、离线 rootfs/overlay、单 PRoot/Smithay。真机证据须按软件版本和固件使用。

## 离线与应用供给

foot、terminfo、字体及基础工具随 APK overlay 提供，离线安装后可直接启动终端。
额外应用由签名项目目录提供固定版本，当前NOTE九入口候选安装管理见
[应用中心验证](appcenter-direct-links-validation-20261004.md)。

OS 6.1 的功能样本已验证 Thunar 4.20.9 目录访问/新建目录、Mousepad 0.7.0 UTF-8 打开/
编辑保存、GIMP 3.2.4 PNG 画笔/XCF 保存重开、LibreOffice 三窗和格式往返。
这些明确版本的证据不授予当前发布ZIP或升级版本完整审核状态。
2026-10-04的Chromium 153.0.8010.36-1候选完成本地HTTPS安装管理、基础网页、
正常关闭与使用后重装；实际L0/GPU初始化失败未修复，完整输入/媒体/头显仍未证明。
2026-10-04 后续 NOTE 九入口/323包新发布已完成七包逐款安装、离线卸载和缓存重装；
LO三入口共包，guest绝对desktop软链接扫描修复后一起消失/恢复。启动同步占用/重复BUSY/
终态恢复已有实际双提交证据；内置图标512px与许可已在APK核对。最新Debug基础smoke
16.8秒通过、未清数据，完整G3/G5/输入/文档保存与头显仍未证明。
失败排查、版本、命令和清理均在上述应用中心验证。
D-Bus/Glycin 的 PRoot 兼容只用于受控 wrapper，不支持未知远端执行字段。

## 窗口与输入

Linux 容器严格承载 xdg window geometry，透明 CSD 不进入内容边缘。
自主 geometry 变化通过 Rust/JNI/Host 更新尺寸；自然尺寸、自由 resize、固定对话框
约束和媒体比例分别处理。明确 parent transient 在父 Surface 合成，临时扩展 root 后
恢复；popup 渲染、hit-test 和外点关闭使用一致坐标。

低于 PICO 下限的固定窗口保持 geometry 居中与输入逆变换；内容四角小圆角 alpha 裁切
独立于 Android 透明 frame。所有非 launcher 路径须实际消费中央契约。
实际图片、Calc 对话框、Impress 菜单和 GIMP resize 有 PixelCopy/操作验证。
实体拖动、完整目视、佩戴长稳与当前候选版本复验仍开放。

IME/text-input、双向文本剪贴板与 Pulse → FIFO → Android AudioTrack 已实现。
Chromium/mpv 通用音频自动链通过，头显实听未验收；中文/密码框 IME 全矩阵待验。
Back 由能力注册表/desktop 显式声明；Swan 重复投递按同一输入去重，不穿透其它窗口。
Thunar Alt+Left、Chromium BrowserBack 与默认 GIMP 窗口回退有真机验证，实体鼠标侧键及
最新 Release 尚未验收。键盘/剪贴板正文不入日志。

## 媒体与性能

Guest mpv 是 Turnip/Vulkan Wayland L1 路径。Host media-bridge 是独立 Android 能力：
Debug 使用 libmpv，Release 使用 framework MediaPlayer；不透明接管其它 Linux 应用。
Host 视频 fit-center、decoder buffer 与布局 resize 解耦，32 次连续 resize 无额外
surfaceChanged；PixelCopy/reference、暂停/Surface 重建/关闭已有 Debug 验证。

framework AVC 最小 Gate、无窗口 Codec2 1080p60 decode-only、HEVC/AAC/reference/共存
稳态分别通过各自基线，不能当作当前 Debug libmpv 的性能结论。
libmpv 的短时 AVC、软件解码、外置字幕和暂停重建已验证；各种格式、实时同步/长稳及
头显仍开放。Guest 60fps 共存性能未达标，驱动采样及限制见 [Phase 4](device-validation-phase4.md)。

当前功能任务在 [Phase 6](../progress/phases/phase-6.md)，逐款审核在
[Phase 6.3](../progress/phases/phase-6.3.md)，不以出窗或单次截图替代完整应用验收。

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
