# Phase 6：离线终端、窗口集成、输入与媒体验证

> 实现基线：单 APK、离线 rootfs/overlay、单 PRoot/Smithay。真机证据须按软件版本和固件使用。

## 离线与应用供给

foot、terminfo、字体及基础工具随 APK overlay 提供，离线安装后可直接启动终端。
额外应用由签名项目目录提供固定版本，当前NOTE九入口候选安装管理见
[应用中心验证](appcenter-direct-links-validation-20261004.md)。

## 预装 foot 默认启动尺寸

2026-10-05：本轮交付Debug APK SHA-256
`d3100f5ab317f8094e0cb3a1a76b3e5a3746fcd456a6467bde4b637692c3c767`；
同一PICO Swan / Android16 API36 / OS6.2.0 / incremental `20260929123621`，
rootfs `20260815`。已装foot为Arch Linux ARM aarch64 `1.28.0-2`、MIT，
本轮不增加包或依赖，不要求用户下载终端。

`RootfsManager.FOOT_INI_BODY`随APK编译，主配置加入
`initial-window-size-pixels=1280x800`，字体保持14pt。安装provision及会话启动的
`ensureIdentityDefaults`写入受管`/etc/xdg/foot/foot.ini`；既有托管/确切旧出厂配置
可更新，用户自有系统配置和HOME配置保留。只指定初始尺寸，foot仍按字符网格重排，
Wayland/Host承接实际geometry及原min/max，不在compositor中按应用名称强制尺寸。

|属性|定义者|传输|消费者|更新/恢复|证据|
|---|---|---|---|---|---|
|终端初始尺寸|APK内RootfsManager常量|受管foot.ini→foot窗口geometry|统一Wayland/WindowHost/Surface|新安装及新会话刷新；foot保持普通resize|主机旧配置升级/覆盖保留、真机窗口快照及PixelCopy|

主机assembleDebug、所有Gradle单测和模块边界通过；rootfs-manager的Debug/Release
JVM各37项通过，覆盖新安装、旧托管/出厂配置更新、重复准备及HOME覆盖保留。
覆盖安装无换签、无数据重置；已核对设备APK与交付副本hash一致。Debug基础smoke
16.3秒通过，rootfs/overlay READY、AppStream、arm64/targetSdk及未运行pacman升级通过。

显式Debug `LAUNCH_TERMINAL`调用统一产品launcher：实际Surface为1270×778，
与请求1280×800的差异来自foot字符网格取整；PixelCopy与窗口快照尺寸一致。
截图中标题栏、四边、圆角及终端文本完整清晰，无拉伸、裁切或黑帧。受管配置已含
新尺寸，主共享存储授权仍allow。仅关闭本轮新建的空终端，截图设备副本已清理。

同一APK的并行完整smoke报告157.4秒，54项通过、方向hash及popup configure/commit
两项失败；不能把基础/终端尺寸成功提升为完整G3/G5全绿。失败范围继续归P6-011，
本轮不修改renderer或参考hash消除失败。

构建/安装/基础smoke及终端复验：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
scripts/adb-linux.sh shell am startservice -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeService -a com.zkwz.spatialstudio.action.service.LAUNCH_TERMINAL
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py windows
# 基于刚列出的目标windowId执行capture；不要使用历史ID。
```

参数依据为[foot官方配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)，
2026-10-05经Linux HTTPS核对；像素请求受output scaling和字符网格约束。
未证明：头显物理大小/舒适度、所有用户字体/缩放组合、实际手动resize体验及当前Release。
Release由用户按本文末尾正式keystore命令构建/换签安装，在程序中打开预装终端目视复核；
静态Release smoke不会验证实际窗口尺寸、文字清晰度或授权/文件操作。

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

## 跨空间拖放：系统前置与实现边界

2026-10-05 在 Android 16/API36、PICO OS6.2.0、Spatial SDK BOM6.0.0 上，用独立
Debug APK 的两个 Planar WindowContainer / ComponentActivity / Android View 验证。
APK SHA256：`e772511e0b7f055c559ff66a4a1d042509f646c488b6331be5c25bc4d29fe8b0`。
探针复用产品中央透明frame源码并实际裁切内容，安装未替换产品APK、未重启既有Linux
进程、未改rootfs/home；这是系统输入前置实验，不是Linux应用功能或Release验收。

用户选择鼠标并反馈测试有效；10次启动均获系统接受，9次目标接收，其中同窗3次、
A→B与B→A各3次。跨窗日志包含源EXIT、目标ENTER/LOCATION/DROP与双方ENDED，
拖动期间源/目标焦点可反复切换。一次离开窗口后无DROP，双方ENDED仍为true：
不能用Android `DragEvent.result` 推断Wayland目标已接收。10次系统接管均先发送
原触摸流ACTION_CANCEL，该事件不能在有效拖放会话中提前释放guest按钮。
额外120ms选项没有start_scheduled记录，不能把用户整体反馈当作该路径的日志证明。

实现路线：guest标准data_device请求→稳定dragId/源窗口→Android全局拖放→目标窗口局部
坐标→Smithay MIME/动作协商与FD传输。Android只携带本会话不透明token，不向系统空白处
发布guest文件URI；接收仍由应用决定，不按应用名称或应用中心名单适配。
保护范围只覆盖有效拖放会话；普通失焦继续释放键鼠，真正取消/销毁/断线必须终止并收敛。
正式桥已接入全部Linux窗口，契约见[guest-drag v1](../../protocol/guest-drag-v1.md)。
单seat租约在native started到达时建立，主线程开启系统拖放；DROP/CANCEL只转发一次，
源/当前目标Surface销毁、窗口关闭、会话停止和故障清理均收敛，旧token不能覆盖新会话。
客户端wl_shm图标限制512×512/10Hz并等比显示，不可读的可选图标使用通用文件图形。
JNI使用局部frame，坐标复用去透明frame后的Surface→buffer及native geometry命中变换。

当前产品Debug APK为837540860字节，SHA256
`297becd3865f36ea9c3d95a86927df9220fccd2ffb602dcb7086243dd7133916`。
实现提交`2837a37`；当前APK已核对设备SHA256。
本轮138项JVM测试（包含3项拖放状态回归）、61项Rust window-model/runtime-ipc测试、
JNI导出、模块边界与共同窗口契约检查通过。核心功能版本完整Debug smoke **54项通过**（146.7秒，
`--full --quick --loop-count 1`）：包含Vulkan/Turnip与OpenGL/Zink L1/中心像素、方向hash、
geometry/parent/popup/subsurface、关闭升级及开闭循环。首次运行的popup枚举/关闭升级
两项失败在完整矩阵复跑中通过，不据此宣称已定位其间歇根因。
当前APK只补充启动分阶段诊断日志，安装smoke **8项通过**（15.9秒）；未重复完整GPU/窗口矩阵。
安装未换签、未清除rootfs/home/本机文件授权。
Debug服务在实际Thunar注入pointer按下/移动后，已观测真实client的data_device请求和
native→Host started upcall；Host未接受启动，随后validated=false正常收敛，未伪造成功。
该注入没有物理Android按下流，尚不能确定拒绝发生在源所有权检查还是系统startDragAndDrop，
只证明客户端请求与失败取消链路；物理鼠标系统接管及数据消费仍待测试。
测试后关闭并恢复本轮Thunar窗口，没有批量关闭用户应用。

测试目录`~/SpatialStudio-DnD-Test`只含新生成的AVI；在Thunar中将其拖到空闲mpv，
再到窗口外松开并确认后续点击，用于验实际数据消费和取消恢复。测试文件暂留供用户手测；
结束后只删除该测试目录。临时系统前置探针已卸载并删除源码/APK，取证摘要仅留项目tmp。

Thunar→mpv、其它工具包、异步启动、实际窗口销毁/重建期间拖放、客户端图标最终空间反馈、
手柄/手势和Release仍未证明；上述系统前置与单测不能替代产品数据传输验收。
Release复验命令见下节，用户仍需同一鼠标实测及头显图标/命中确认。

官方依据：[PICO拖放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_拖放-ui-组件.md)
与[Android View拖放](https://developer.android.com/develop/ui/views/touch-and-input/drag-drop/view)。
访问于2026-10-05；PICO索引声明OS6.1语料，当前OS6.2行为以上述Debug实测为准。

## 复验与 Release

Debug 真机入口（拖放实现验证同时遵守[应用共同契约](../../.agents/skills/spatial-app-deployment/SKILL.md)）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :compositor-host:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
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
