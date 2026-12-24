# 窗口身份、首帧与尺寸（1）

[首页、窗口与系统协作](README.md)

## Linux内容圆角抗锯齿

2026-10-15，PICO Swan、Android16/API36、PICO OS6.2.0；Debug客户端清单1.0.37，供给deepseek-harness-20261015-r2，APK SHA-256为`77f02349d2e5462f8db46df625dd654184b3b8c3ee8ff4f57c6be0e28c35735c`。同签名覆盖安装、未清数据，沿用与签名供给匹配的冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`，未变更应用包、首窗比例、透明frame或圆角半径。

问题与证据：现有Chromium实际Surface为1577×1102，左上与右下24×24区域的alpha只有0/255，放大可见逐行阶梯。原`rounded_corner_cutouts`以每行整数矩形清除圆外像素，没有亚像素覆盖率。非launcher的12dp透明frame用于避开系统32dp外框裁切，可见内容另设8dp圆角；粗糙来自内部裁切，不能通过继续扩大透明frame解决。

修复：移除FBO的整像素scanline清除，在既有最终GPU blit上使用高精度圆形距离计算一个物理像素宽的alpha覆盖率；预乘RGB与alpha同步衰减，保持内部像素清晰且避免暗边。四角共用`content_rect`与半径，保持外部popup/transient、原有纵向翻转、每帧透明clear及radius=0矩形路径，不增加CPU读回或上传。

实际像素：1920×1080方向探针的四角逐像素镜像一致，16px半径获得`0,14,45,60,92,139,155,204,236,253,255`共11档alpha；四象限红/绿/蓝/白及中心蓝正确，半透明边界的PNG原色保持饱和（误差≤2），未见暗边；重复呈现的alpha完全一致。新方向FNV hash为`15729397130852663693`，在这些像素断言通过后同步更新smoke参考；旧版本hash失败事实不改写。

正常入口终端取得2148×1200实际画面，缩放到1400×900后实际字符网格内容约1393×893；Activity重建及重复采样均保持连续alpha，正常关闭通过。终端自身保留透明顶行，缩放纹理边缘存在约1级量化差异，检查扣除透明余量并容许2级误差；不能把字符网格余量误判为圆角不同。共享Turnip/Vulkan与Zink/OpenGL的L1固色实际四角、中心RGB(16,32,48)及真实L1路径通过；popup配置/提交/像素变化/外点关闭、subsurface叠放像素与各窗口正常关闭通过。原始报告为`tmp/rounded-corners-session/render-regression.md`，专项57项断言通过，不等同完整矩阵。

主机67项window-host JVM、7项renderer同步检查、模块边界、Rust格式与Android原生交叉编译通过。一次正常终端开闭及五项共享渲染用例串行执行，只关闭本轮自有窗口，不跑完整smoke或额外压力循环；本地像素、对比图与报告位于`tmp/rounded-corners-session/`，PixelCopy设备临时文件已清理。此项不改变P6-011整体回归状态，内置媒体播放器仍使用原Android圆角路径，未在本轮重测。

官方核对：2026-10-15访问[中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[窗口圆角FAQ](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_视频_视频常见问题_能否修改窗口圆角或创建方角窗口？.md)，当前索引声明6.1语料，FAQ说明WindowContainer圆角为固定32dp且无修改API；本项目BOM仍为6.0.0，不据6.1语料推导新版API兼容性。本次只修改既有GLES内部内容裁切，无SDK变更。PixelCopy证明提交给Android的像素，PICO Shared Space最终合成和头显光学观感仍待用户目视确认；Android Release不在本轮范围。

复现构建与观察入口（首次构建需先按README准备项目内工具链，设备操作遵守scripts窗口预算）：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :spatial-window-host:testDebugUnitTest checkModuleBoundaries -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.37.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db --console=plain)
bash scripts/install-linux.sh --configuration Debug
python3 scripts/device_debug.py windows
python3 scripts/device_debug.py capture --window-id <刚列出的目标windowId>
```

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
python3 scripts/device_debug.py windows
# 基于刚列出的目标windowId执行capture；不要使用历史ID。
```

参数依据为[foot官方配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)，
2026-10-05经Linux HTTPS核对；像素请求受output scaling和字符网格约束。
未证明：头显物理大小/舒适度、所有用户字体/缩放组合、实际手动resize体验及当前Release。
当前实验使用Debug；实际窗口尺寸、文字清晰度及授权/文件操作仍需对应动态和头显证据。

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

## 系统关闭后恢复窗口的空间位置

2026-10-09用户要求在PICO系统关闭未保存文档后，保存确认继续承载于关闭前的位置。GIMP3.2.6-2及当前窗口策略由管理员确认完成，当前客户端清单1.0.16标记verified，停止该应用专项测试；本项属于共享宿主恢复，不重新开放GIMP审核。

当前SpatialWindowHost在非配置重建的Activity销毁后保存Linux窗口模型、尺寸和父子关系，发送正常关闭，700毫秒后为仍存活的Guest窗口创建新generation的PICO容器。WindowContainerRegistry同时变更容器tag；现有记录没有空间位姿字段，打开使用既有模板的初始放置。用户报告与该实现边界一致，空间位置是否可恢复尚待当前SDK及普通应用UID验证，不把Surface像素当空间位置证据。

官方中文llms索引2026-10-09读取成功，语料声明PICO OS6.1；项目冻结Spatial BOM6.0.0，设备OS6.2.0。[窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)的placement只定义相对存活锚点的方向及偏移，新窗口朝向由系统决定；[打开关闭](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)的同名非空tag复用承接仍存在的窗口，不能单凭该说明推断销毁后会保存绝对位姿。项目冻结的 Spatial SDK 6.0.0 `WindowContainerProperties` 只提供 `beforeSettingPlacementConfiguration`，其 `PlacementConfiguration` 是锚点窗口、方向和偏移量；`SpatialContainerManager` 对外提供打开、按 tag 复用、恢复前台、关闭和尺寸调整，没有面向普通应用的绝对位姿读取或写回接口。设备实际加载的 `/system/framework/spatial-sdk-foundation.jar` 与项目 BOM 6.0.0一致；本轮只读检查未发现可用于保存/恢复关闭前空间位置的公开接口。官方文档也没有把销毁后同tag重开定义为位姿恢复，因此不能把 bundle 中自定义字段当作有效位置协议。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 受限：当前普通UID无位姿读写能力 | SDK公开接口只有锚点方向偏移 |
| PRoot | 不改：窗口位置不在Guest协议内 | Wayland只传窗口内容和父关系 |
| Linux公共环境 | 不改：应用不能提供PICO绝对位姿 | 恢复位置由宿主容器管理 |
| 共享平台 | 待PICO提供接口后实现位置快照 | 当前恢复只保存尺寸和身份 |
| 应用自身 | 不改：保存提示与文档恢复已正常 | 与GIMP或具体应用无关 |

因此本问题当前不能通过合法的应用配置或共享层启发式解决；不写入伪造坐标，也不把关闭前屏幕像素、窗口尺寸或标题当空间位姿。保留现有恢复机制，窗口会在系统默认位置重建；已达到当前设备和SDK能力边界，停止本范围兼容尝试。若未来SDK提供容器位姿快照/恢复接口，再在P6-018中实现“关闭前读取→新generation打开时写回”，并对用户接受的空间定位语义做一次Debug真机复验。

---

[前篇：快捷方式、托盘与最小化（2）](activation-2.md) · [后篇：窗口身份、首帧与尺寸（2）](windows-2.md)
