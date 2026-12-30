# 构建、签名与回归边界

[安装、应用目录与供给](README.md)

## 合并版Debug构建与真机覆盖安装

2026-10-26，合并提交cc63c54及本地未提交改动共同构建，PICO Swan B3110、Android16/API36、PICO OS6.2.0；APK为Debug、versionName=1.0、versionCode=1、targetSdk36、arm64-v8a，PICO Spatial SDK BOM6.1.9。应用中心仍使用客户端清单1.0.46、tabby-20261022-r1本地testing供给和SHA-256为9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db的匹配冻结overlay，不将清单版本当作APK版本。本轮未构建或安装Android Release。

Ubuntu本机构建沿用既有项目工具及经schema校验的本机配置，未完成或宣称全局工具链/插件迁移；具体兼容准备见[开发环境](../../research/delivery/build/toolchain.md#ubuntu合并版构建兼容验证)。远程新增的两项SDK/NDK选择测试清空环境后隐式依赖系统javac，已在测试setUp创建独立JDK目录并显式传入JAVA_HOME，21项配置测试通过，不修改产品JDK解析语义。重建宿主PRoot/talloc、迁移已有ARM sysroot及数据库到新约定位置，并补齐项目内autotools、Meson1.11.2后继续编译；目标包更新曾输出ARM hook的SIGILL，未把这些hook当作宿主运行通过，后续交叉编译与检查正常完成。

主机结果：Rust格式与工作区测试、18项生产Guest生命周期、PRoot seccomp、窗口关闭、4项有界剪贴板、7项renderer同步及7项stop barrier通过；Debug assemble、529项JVM测试和模块边界通过。后置生产libalpm分页/缓存/事务检查、19项实际Mesa等待函数边界、37项JNI声明/导出、AArch64、16KiB LOAD对齐及APK离线资产检查通过。前置与Android/后置部分在同一源码和匹配输入下分段执行，未重复已通过的前置套件。

最终APK SHA-256为933cf70c8fbe680ec3b4ed5d57cdc4ab7a452cadb94965ea89400c86c1660f3c，大小863563542字节。复用设备既有Debug证书签署，706个非签名ZIP成员逐项SHA-256保持；设备base.apk的SHA-256与本机最终产物一致。经统一ADB执行一次基础smoke并覆盖安装，16.0秒完成，dataReset=false；未卸载、清数据或重装rootfs，rootfs与home目录身份保持。targetSdk、arm64-only、Debug探针、rootfs20260815 READY、foot/yay/AppStream离线组件及无设备pacman -Syu检查通过。

当前PID的Logcat确认SpatialSDK Version Name为6.1.9，onboarding-ui收到visible=true、focus=true，所属SpatialStubActivity处于resumed并reportedDrawn；本次采样无FATAL EXCEPTION、UnsatisfiedLinkError或NoClassDefFoundError。引导完成标记仍不存在，未自动点击或越过首次引导。实际引导像素、完整流程/音效、新管理页交互与头显观感待用户体验；本轮未新建Linux测试窗口、未跑GPU/窗口矩阵，不继承旧版完整Gate、应用审核或性能结果。本地目录与HTTPS文件服务已启动，USB反向端口按本机配置恢复。

```bash
bash scripts/smoke-device-linux.sh --configuration Debug
```

## Release换签清数据与应用中心空列表

2026-10-08，用户执行本会话交接的Release构建、带`--allow-data-reset`的安装及静态smoke；安装输出明确报告签名冲突卸载重装。Android删除同包私有数据，包含rootfs、Linux home、已装Linux应用、私有下载缓存及管理页设置。该选项确实允许此行为；默认交接附带该选项且正式来源尚未就绪，是本次交接缺陷，不是GIMP、PRoot或Gradle弃用警告导致的环境损坏。

用户报告已重装Linux基础环境，但应用中心没有任何应用。本轮首次ADB只读检查确认安装为非DEBUGGABLE的Release；已存在目录和文件服务的USB reverse。随后检查期间设备被换装为Debug；最新APK摘要与已验证Debug产物一致，本轮未执行该换装。构建出的Release APK不含assets/appcenter/，Debug APK包含config.json及两个公开信任文件；app/build.gradle.kts仅为debug变体生成这些资产，SpatialApplication仅在BuildConfig.DEBUG为真时创建ProjectRepository。因此Release的下载目录为空，APK注册表本身不授予安装资格；重装rootfs/overlay只恢复基础环境，不能恢复已删除的应用。当前Debug日志确认rootfs20260815及guest-base达到READY。用户报告下载列表仍为空，本轮实际状态为catalogAvailable=false、discoverCount=0，USB reverse为空，本地目录和文件服务健康；用户明确USB一直连接。按本机配置运行AppCenterServer/scripts/device.py恢复两个USB转发后，调用同一StoreController刷新，catalogAvailable=true、catalogError=null、clientVersion=1.0.13及全部14个下载项恢复。再执行一次Mousepad正常安装流程，真实HTTPS文件服务发送约508MB合集、签名事务Completed、appInstalled=true、reindexFailed=false；实际包版本、封闭来源、卡片图标和14项分类检查通过。目录及下载安装现已恢复，此前home、全部旧应用及应用自身功能恢复仍未证明。

用户smoke报告位于tmp/smoke-device-20261008-203742/report.md，只有APK/targetSdk/ABI及Release静态断言；其中数据重置False只指smoke再次覆盖安装同签名APK的这一步，不否定此前install已清除数据。脚本现明确报告此范围与重置所属步骤，安装入口也在执行前说明换签删除范围；交接默认安装命令不再附带清数据授权。

已有tmp/vscode-release/linux-home-and-settings.tar.gz及backup-check.json，记录为此前10月7日换签准备的home/设置备份，不包含最新完整rootfs或后续修改。它不能承诺恢复本次清除前的数据；只能在明确目标环境和恢复路径后按备份实际内容恢复。未发现本次换签前的完整环境备份；已删除且未备份的内容目前无恢复证据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不同签名不能保留私有数据覆盖 | 安装报告签名冲突，明确执行卸载重装 |
| PRoot | 不改：不是运行时语义错误 | Linux环境位于被Android卸载删除的私有目录 |
| Linux公共环境 | 恢复：基础环境与应用、home分别处理 | rootfs/overlay不包含此前下载安装的应用 |
| 共享平台 | 修复：恢复USB连接及目录，落实安全交接 | Debug转发丢失；Release来源尚未实现 |
| 应用自身 | 不改：不逐款增加安装或启动绕过 | 下载列表为空发生在共享来源创建之前 |

恢复原Debug本地应用中心需要Debug环境及匹配签名目录，签名再次切换仍会删除当前Release私有数据，不能作为无损恢复命令执行。保留当前Release则需接入固定签名来源和有效HTTPS信任，再同正式签名覆盖升级并验证目录、下载与安装；当前正式来源未实现，不通过移除Debug限制或继承开发CA绕过。最新设备为Debug，基础环境、14项下载目录和一次真实应用安装恢复已有直接证据；当前本地服务通过USB reverse访问，ADB服务重启或USB重连会清除临时映射，不能由线缆仍插着推断映射存在。出现该条件时重新运行AppCenterServer/scripts/device.py并刷新目录；不以重复换签或重装rootfs处理网络连接。原失败与恢复状态在tmp/appcenter-restore/before.json及refreshed.json，签名安装和图标/列表复验在tmp/appcenter-device-20261008-210530/。此次恢复无APK换装或数据清除，保留已装应用；完整用户数据恢复与正式供给仍开放。

## Debug 控制入口与回归范围

目标OS6.2的`dumpsys activity broadcasts`已明确记录CLOSE_WINDOW、READBACK等请求
被`mBroadcastConsumerDeferApply`延迟。完整smoke的关窗、读回、输入、窗口上限和GPU
供给统一走显式RuntimeProbeService，以实际回执和像素断言交付，不依赖广播返回文本。
所有WindowHost操作排到主线程；没有改SDK接口或产品窗口关闭语义。

2026-10-05核对PICO官方[全球英文索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)
（语料声明PICO OS6.1）与[WindowContainer生命周期](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)。
中国大陆中文/全球中文及中国大陆英文索引本轮工具访问失败，全球英文索引可读；生命周期
页面经Linux HTTPS读取。文档描述生命周期与空间焦点/可见性是不同状态，但不能证明
OS6.2的广播交付。本轮延迟结论来自真机，工程BOM保持6.0.0，不进行SDK升级。

方向探针的独立PixelCopy复核为1920×1080，四象限颜色/分界与16px圆角完整。
与独立生成的RGBA参考逐像素比较，仅7个圆角边界像素有alpha254/1等取整差异，
其余2073593像素一致；这是Surface截图证据，不能等同于原始GL读回。
推断全帧hash差异可能与边界采样有关，实际GL差异来源和可复现参考仍待核实，
不宣称完整G3/G5当前回归全绿。仅向本轮新建方向探针发送关闭请求，未向其它窗口发送关闭请求。

## 复验与 Release

Debug 真机入口（拖放实现验证同时遵守[应用接入规则](../../maintenance/DISTRIBUTION.md#72-应用接入与部署)）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :compositor-host:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

Android Release未在该范围验证，当前实验使用Debug。



换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。

## 测试集上传验证

2026-10-06，PICO Swan / Android16 API36 / OS6.2.0，固件incremental
`20260929123621`；使用设备已有Debug APK，SHA-256
`8b4ee79cf56f47a5488b73fd3c520bfdc498a62e56a7f1bb4842128042748a3c`，
versionName 1.0、versionCode 1、targetSdk 36。本轮只修改主机测试集工具，不构建或安装APK。

具体问题是三种复制模式是否符合数据边界：`all`只删除目标测试集，`diff`只补相对路径
缺少的名称且保留同名及目标独有文件，指定路径只替换该子树。以实际文件存在性和内容
断言为停止线；不启动测试应用，也不扩张为窗口、GPU或性能Gate。
实现依据为[Android ADB官方说明](https://developer.android.com/tools/adb#shellcommands)
的shell参数引用规则和[Python tarfile官方说明](https://docs.python.org/3.11/library/tarfile.html)
的归档类型。源只接受普通文件和目录，执行前检查目标父目录，避免跟随符号链接。

主机Python 3.11.5 / Bash 5.3.9 / GNU tar 1.35，12项复制与初始化回归、18项本机配置检查通过。
覆盖旧文件删除、同名文件保留、目标独有文件保留、指定文件/目录替换、中文/空格及shell
特殊字符、隐藏文件、空目录、源路径越界/符号链接、目标父目录符号链接、未初始化拒绝，
以及下载SHA失败返回非零和临时文件清理。归档仅为本次传输的临时载体，不作为Git供给输入。

Debug通过统一ADB和`run-as`在app-private Linux home的独立临时测试目录运行生产复制逻辑：
整体复制后写入目标同名修改和独有文件，补缺确认修改保留并新增缺少文件，指定目录替换
确认该目录的独有文件删除而其它目录保留，再整体替换确认旧树清除。中文/空格、隐藏文件
和空目录通过。临时测试树、传输归档和脚本均清理；未卸载、未清APK数据/rootfs/Linux home。

实际`device diff`补充23个缺少的文件，`local diff`补充55个；已存在文件按名称保留。
本地模拟器移除仓库测试目录的直接PRoot绑定，使用持久home副本；客体`exec`确认UTF-8文本
及默认MP4存在；独立临时夹具在客体改写后，模拟器home内容改变而本地源不变，夹具已清理。
设备内默认文本/MP4存在性也通过。这里只证明文件复制和可访问性，不声明对应应用出窗或媒体播放通过。

初始化的真实网络核验：三张图片及155471534字节的4K源由初始化脚本下载并校验通过，
默认14423025字节MP4独立直连下载及校验通过。629402840字节WebM直连开始下载且有实际数据，
约180KB/s时停止重复下载；本轮没有重新完整下载这个文件。原有完整WebM以及其它五个
远程素材均按当前`.remote-files`的大小/SHA-256核对通过。迁移保留本地额外生成素材，
Git归档供给及可编辑源的独立中间目录已删除；用户之后运行初始化仍按脚本删除本地生成目录。
未证明：新机器全量初始化的一次性网络完成时长和低速网络恢复体验；复制功能验收不依赖
再次下载相同的完整素材。下载器不设置大文件总时限，连续60秒低于1024字节/秒时失败重试。

复验命令（初始化删除本地生成目录，all删除所选目标旧测试集，按需选择）：

```bash
python3 scripts/test_push_test_cases.py
python3 scripts/test_project_config.py
./scripts/init-test-cases.sh
./scripts/push-test-case-linux.sh device diff
./scripts/push-test-case-linux.sh device text/utf8-sample.txt
```

Android Release未安装或运行；`run-as`上传只支持Debug，Release不开放同一ADB私有目录写入。
正式keystore构建、换签安装及静态smoke命令见
[Release用户验证](../../research/delivery/appcenter-direct-links-validation-20261004.md#release-用户验证)；
换签会清app数据/rootfs/home，需重新准备环境。静态smoke仅断言无probe receiver及非DEBUGGABLE，
不验证上传、文件打开、窗口、像素或头显目视体验。

## PICO Emulator 6.1 管理页窗口化导航

2026-10-17用户要求管理页按PICO窗口模型重构并根据实际画面迭代。六个模块由窗口外TabBar（默认仅图标，hover展开标签，supportContent；图标固定24dp、文字固定字号/行高）；六个官方分类由窗口外左侧无标题Augment（130dp，SideNavigation内容）常驻展示，左侧12dp/右侧6dp内边距，条目104dp并加spatialHoverEffect，标签默认可见；刷新按钮位于应用中心标题行搜索框右侧，使用等宽描边圆形箭头并在点击时旋转600ms；刷新按钮容器使用fillTertiary（与搜索框同级底色），安装等主按钮使用SpatialUI默认主色，设置SegmentControl选中项使用fillPrimary/labelPrimaryLight；详情返回为窗口上方左对齐的圆形IconButton Augment（透明容器，透出Augment玻璃），不再占用左上缩放角；应用中心搜索并入窗口标题行；底部Toolbar移除；应用卡片补充分类与版本并改为三列；“其他应用”分类标签缩短为“其他”。官方Subwindow宽度固定360dp且高度随主窗，无法满足“更窄、常驻、无标题”的要求，因此分类面板改用Augment。

验证环境为PICO Emulator 6.1.0 bundle（x86_64、API 36），Debug APK同签名安装。`adb exec-out screencap`仅得到空间背景，不含空间合成窗口；视觉核对使用宿主窗口PrintWindow捕获：应用中心确认左侧分类Augment（无标题）、标题行搜索与刷新、三列卡片；详情页确认左上返回Augment；设置页确认顶部SegmentControl与单列内容。TabBar仍使用supportContent的hover展开；模拟器内未能稳定取得展开过程画面，拉伸问题保留待真机复核。临时默认页/详情探针只用于对应截图，随后恢复首页默认。

`verify-design-style.sh`（app源码，传入5个app自有颜色）无错误；`:app:assembleDebug`、`:app:testDebugUnitTest`与`checkModuleBoundaries`通过。TabBar悬停展开动画、头显射线/近场交互、英文界面、列表/横向溢出与Release均未验证，不能由模拟器画面扩大为真机或头显验收。

截图与浏览器依赖沙箱只保留在项目忽略的`tmp/`，未提交。

## 常规回归取消批量图形窗口

2026-10-30，用户明确要求回归脚本不再连续弹出图片窗口。本轮共享矩阵在subsurface用例创建前中止，实时Linux窗口快照为空；不继续未完成用例，不以局部证据宣告整套通过。此前实际文件管理器、播放器及截图保存专项证据保留。

smoke_device.py已删除GPU图形、方向、全屏、几何、多窗口、父子、popup/subsurface及开闭循环的执行代码；所有模式只读取安装摘要、ABI、持久化rootfs状态和已有文件。--full只增加静态GPU供给检查，旧--loop-count/--quick/--skip-install不能恢复开窗；缺少环境明确失败，不执行安装、启动、输入、会话准备或供给。主机严格只读替身覆盖默认、旧完整参数、环境缺失、摘要不符及拒绝清数据，相关11项检查通过。

最终正常Debug在Swan OS6.2.0/API36上执行旧命令形态`bash scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1`，只读12项全部通过、6.8秒；APK摘要匹配，rootfs、overlay及GPU供给静态文件齐备，未创建窗口、启动应用或执行Guest命令。此结果不代表GPU动态渲染或头显体验通过。

## Release 启动画像与 ARM64 像素转换

2026-12-30，PICO Swan B3110，PICO OS 6.4.0（20261221031107），Android 16 / API 36，SM8850P，4 KiB 页。工作台 1.3.0（6）。以下分开记录头显 Debug、同机原生小样和本地 SBK 未签名 Release；未安装 Release、未修改系统编译策略，未提交平台或推送。

### 选择启动路径

[12 月 28 日的 Android 构建](https://github.com/zk-wz/SpatialStudio/actions/runs/52225648350)来自 `fbfab35b2083`，已有依赖提供的 ART 画像，不能当作 Rust 重构后的对照。本轮基线 `1defdf1311bf` 合并了 4,076 行规则，但没有工作台自身的规则。首帧可比的 85 个自有方法中，基线没有一个带 ART 标记。

用 pico-cli 在保留已有环境、会话停止且无 Linux 窗口时，冷启动一次 Debug 首页（APK SHA-256 前缀 `26adac81ced0`）。通过 `am start -W --start-profiler` 以 `--sampling 300 --clock-type dual` 采样，ART 记录 84,950 条、6,980 个方法，无溢出。取主线程首次 `Choreographer.doFrame` 返回前的调用，另取随后出现的首页操作、图标和本地化绘制。没有测量应用中心首次进入、Linux 窗口、输入法或空间切换。探针改变时序，不用这次启动时间推断收益。

前四组固定原生输入和快照，仅替换画像，按相同参数重跑 R8 和打包；第五组从提交重新生产，包含下述像素优化。用每版 `mapping.txt`、原始签名与残留签名定位 DEX 方法体，取五组共同匹配的 955 个首帧方法，排除歧义、仅内联和无代码项的路径。按未压缩 DEX 在 APK 中的实际起点，统计 `code_item` 头和指令覆盖的不同 4 KiB 文件页，重叠只计一次。

| 输入 | 首帧代码页 | 自有方法代码页 | APK 增量（字节） | R8 单次耗时 |
|---|---:|---:|---:|---:|
| 原有依赖画像 | 377 | 60 | 0 | 88.25 s |
| 只补实验版 ART 方法 | 377 | 61 | 104 | 80.14 s |
| 再整理 21 个自有类 | 367 | 56 | 90,106 | 86.89 s |
| 扩至 319 个首帧类 | 259 | 50 | 385,558 | 80.36 s |
| 交付版，316 个类及 43 个方法 | 262 | 46 | 380,454 | 未单独计时 |

只整理自有类收益小。保留实际经过的 PICO、Compose、Activity 和 Lifecycle 类，移除混淆短名和被合并的类。将文件起点每次平移 64 字节，遍历一个页面，基线为 363 至 389 页，交付版为 254 至 266 页。减少的是样本指令分布的页数，不是实测缺页、内存、帧率或启动耗时。代价是 DEX 从 1 个变成 2 个，合计从 10,788,520 增至 11,167,480 字节；4 个后续绘制方法从 4 页变为 5 页。

### 生产和验包

以 `a92c434b9bcf` 重新生产组件和独立工程。两份画像与快照逐字节一致，1,169 份输入验收通过。AGP 8.13.2、R8 9.5.39，独立工程 `./gradlew --console=plain --no-build-cache --max-workers=3 assembleRelease`，基线和交付版分别用时 275.369 s、156.235 s。各一次，Gradle 守护进程和依赖缓存冷热不同，不据此认定构建提速。三组实验画像编译各耗时 0.130 至 0.173 s，无额外采集任务。

未签名 APK 从 77,637,940 增至 78,018,394 字节（+0.49%），交付版 SHA-256 为 `79771c6beaa7f29a4fdddcc0e175898bb498ff617dee5d3afd6b54d1aabd89c6`。按 ZIP 条目 CRC 与长度比较，仅两份画像、两份 DEX 和 `libspatial_native.so` 变化；后者展开后小 80 字节。SRT 逐字节一致。OpenCV、ONNX Runtime、OCR 三库占基线原生条目压缩体积的 77.8%，无重复载荷证据，不移除业务依赖。5 个项目原生文件、13 个 AAR 库、SRT 加载段、49 个 JNI 方法、21 个回调、PICO 反射、XML 服务、ZIP 对齐及补丁供给验收通过；通用环境 `261222`，Wine `261215`。

主 DEX 命中全部 316 个目标类。核对两份 DEX 的校验值、方法索引和最终画像：工作台 29 个、PICO 14 个方法全部命中，包括 33 个 `HS`、6 个 `HSP`、4 个 `HP`。`baseline.prof` 和 `baseline.profm` 合计增加 1,347 字节。清单保留初始化器和接收器，使用项目现有 ProfileInstaller 1.4.0 在宿主将成品画像转为 ART 015 成功。头显安装和后台编译策略均为 `speed-profile`，但实测 Debug 为 `run-from-apk`，不证明平台签名包已使用画像。后续应在获授权的正式包上[核实 ART 编译状态](https://developer.android.com/topic/performance/baselineprofiles/debug-baseline-profiles)。

### ARM64 同机取舍

Rust 1.100.1，Android AArch64，优化等级 3、单代码生成单元、panic abort。同进程固定 CPU 4，预热后交错执行 7 对，以下为每版中位数。头显支持 NEON、LSE、Dot Product，不等于所有兼容机型都支持。25 万对无竞争成功的原子比较交换和交换，通用目标 3.590 ms，LSE 5.609 ms，`oryon-1` 6.122 ms；不外推至竞争、多线程或 Guest。预乘循环原本已用 NEON，启用 Dot Product 未生成点积指令，0.791 ms 变为 0.813 ms。不提高指令集下限，不改 ThinLTO。

采用 `9fac76dc7879` 的 16 位等价取整和不透明像素直通。5 张仓库商店图标和 1 张启动图标，共 2,359,296 像素，每张逐字节比对一致。下表仅计像素循环，不含文件解码、跨进程传输或绘制。

| 每轮六图合计 | 原实现 | 新实现 | 合计胜出 | 单图胜出 |
|---|---:|---:|---:|---:|
| 预乘 | 4.261 ms | 3.214 ms | 4/7 | 37/42 |
| 去预乘 | 13.600 ms | 2.966 ms | 7/7 | 40/42 |

预乘的整轮结果波动较大。另用 256 × 256 合成输入重复 8 次，去预乘在全不透明时从 3.917 降至 0.491 ms，边缘样本从 3.057 降至 0.736 ms；随机透明度从 2.954 增至 3.063 ms，全透明从 0.348 增至 0.489 ms。没有为某种透明度再引入查表或多路分派。

### Debug 实机验收

Rust 格式与解码器 21 项测试、Android 拒绝缓存 3 项测试、模块边界、Debug 打包及离线资产检查通过。`pico-cli` 保留数据安装并核对本次 Debug APK（SHA-256 `31e06a2165032011e7206c40c128f634cb6ad98f2e1322dbfc33a54a879ff1cd`）。覆盖安装后首次冷调 Debug Provider 时 `AppGraph` 尚未就绪，在分派前被拒绝；同一作用域返回正常状态且无窗口后，解码 15 项、传输 13 项、故障恢复 11 项全部通过。最后一组超过宿主 70 秒等待，取回本轮时间窗内唯一对应的设备回执，核对请求标识与文件名，129 次复用、故障超时 5,433 ms、失败数 0，未重发。目录刷新在无前台时等待，不计作目录验收。

冷启动自动拉起的空会话已停止，收尾 `STOPPED`、Linux 窗口 0，息屏恢复并回读 10 秒。清除实机临时程序和回执、宿主及 SBK 试验目录、历史下载及未签名 APK，不改变签名或用户环境。

---

[前篇：目录 OTA 发布与网络](ota.md)
