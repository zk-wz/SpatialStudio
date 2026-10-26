# Phase 6：离线终端、窗口集成、输入与媒体验证

当前配置、构建、安装及后续实验统一使用Debug APK和本地testing来源；未获用户当轮明确要求，不进入Android Release专项或交接换装命令。已有用户明确安排且实际执行过的Release事实保持其原验证范围。

> 实现基线：单 APK、离线 rootfs/overlay、单 PRoot/Smithay。真机证据须按软件版本和固件使用。

## 高级说明页与管理窗口统一滚动条

2026-10-15，PICO Swan、Android16/API36、PICO OS6.2.0，Debug应用中心清单1.0.38，沿用deepseek-harness-20261015-r3与冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。最终APK SHA-256为`42d49fb0671be426acf8189c327441854857a7354e6325aa7d98c5675263ac2a`，同签名覆盖安装且未清数据；不修改应用包、Guest身份、PRoot启动或已有GPU路径。

主窗口新增“高级”标签，采用用户审核的中文文案，配套英文资源：介绍PRoot/Arch Linux ARM与Wayland架构、分行编号的三项能力和限制、Guest root的`su -`/初始密码/`passwd`/`exit`操作，以及应用提议、PR贡献说明和独立的邮箱/GitHub占位文字。页面仅展示说明，点击不执行命令或切换身份，不生成虚假联系链接；本轮没有执行su或修改Guest密码。

公共`ManagementScrollbar`统一覆盖首页、应用中心分类/网格/详情、窗口列表、下载更新、高级、设置左右栏和顶部横向导航。样式为4dp圆角位置滑块、28dp最小滑块长度，滚动时显示，停止900ms后以180ms动画淡出；内容没有溢出时隐藏，绘制层不捕获输入。首页与下载更新同时具备纵向滚动容器；运行列表支持LazyListState，应用网格支持LazyGridState，其余正文与侧栏使用ScrollState。顶部标签为横向样式，并对齐最右侧设置标签下划线。

主机验证：最终Debug构建、99项app JVM测试、模块边界、23项中英文新增资源一一对应与XML解析通过；已有导航测试自动覆盖ADVANCED的保存/恢复与非应用详情约束。包含公共滚动条的前一份APK基础smoke用时17.6秒，targetSdk/ABI/Debug入口/rootfs/overlay检查通过；最终只调整设置标签的8dp对齐，重新构建/单测并保留数据安装，未重复完整GPU/窗口矩阵。

真机实际画面：1760×1200管理窗口中，中文高级页介绍、运行架构、三项能力/限制、root命令区及底部联系占位可读，段落自动换行。高级ScrollState、应用LazyGrid和分类侧栏都取得滚动中及静止后的PixelCopy；滑块所在列的最大alpha由189变为0，静止后该列非透明像素由854变为0。最终APK的应用网格滚动、分类侧栏滚动、设置页面及顶部标签对齐已取证。空窗口列表和未溢出的设置栏无滚动条；不额外创建Linux窗口来制造溢出。

证据范围：高级正文、命令/联系区和普通ScrollState的画面来自同轮前一份APK `671f165a5a4e5eb25bccf4f28b4d5d3b64fb6720508ce78539d1541b3220c517`，该部分代码与最终版相同；最终版补验网格/分类侧栏及设置导航。现场页面后续发生切换，且主窗口曾返回`Window doesn't have a backing surface!`，恢复前台后继续取证；英文切换未取得可靠运行证据，不记通过，不继续干扰现场界面。英文资源已编译检查，窗口列表溢出、顶部横向溢出、头显实体手感及最终光学观感未覆盖；Android Release不在本轮范围。

通过Debug既有`management_capture`、`management_tap`和`management_swipe`在当前管理Activity内串行取证，设备JSON/PNG在拉回后逐项清理。原始透明PNG及为阅读而叠加浅底的`*-on-light.png`保存在忽略目录`tmp/advanced-page-session/`；浅底图是分析视图，不是PICO Shared Space最终合成。没有新建Linux测试窗口、安装Linux包、修改文件授权或执行root操作。

构建使用项目内工具链与匹配的供给输入：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :app:testDebugUnitTest checkModuleBoundaries -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.38.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db --console=plain)
bash scripts/install-linux.sh --configuration Debug
```

## Blender应用中心下架与普通运行路径恢复

2026-10-18，按最终处置撤销全部用户态GPU早停实现和产品设计。`GuestAppLauncher`恢复普通环境合并，不再过滤或识别`TU_KGSL_HANGCHECK_MS`；对应测试、Mesa修订18补丁、制品清单及构建期临时防护均不存在，GPU供给保持rev17。静态检索确认SpatialStudio、scripts、upstream及版本清单没有该实验符号；未增加其它GPU进度监控、自动归因或按判断关闭Guest应用的替代实现。

客户端清单1.0.45基于已提交的1.0.42正式基线，官方应用列表、推荐顺序和展示资源均不含Blender；`blender.desktop`仅作为`manualOnly`隐藏入口进入共享策略，使手动安装不回落到“其他应用”。`no-blender-20261018-r1`由不含Blender的冻结基线生成，完整desktop审查46项通过；最终包含376个包、19个合集、21个下载应用，总大小12,323,325,725字节，目录SHA-256为`59400ecf6a0c6f5f94b25b7b62501b18666f509747a5a97e74f43a548914c672`，统一合集核验通过且没有Blender合集。Blender配方和已签完整合集独立保留，只供文档中的显式命令行安装、卸载与启动。

匹配Debug构建生成21个应用入口，app、app-catalog测试及模块边界随362个Gradle任务通过；APK SHA-256为`bc4d56fd065c84044c263b12f04fc98879b47a956bf66c8390b5cfc78b956e65`。同签名覆盖安装到目标真机，没有清除rootfs、Linux home或已装应用；Debug只读状态报告`clientVersion=1.0.45`、“全部”22项、“其他应用”4项、已安装6项，完整JSON中没有`blender`。本轮没有启动任何Guest图形应用、Blender、GPU探针或重放，不构成厂商问题修复或GPU安全验证；Android Release不在范围。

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

## AVF可行性结论

2026-10-12，PICO Swan、Android16/API36、PICO OS6.2.0，固件增量20260929123621。当前固件提供Gunyah且仅支持受保护VM；在保持现有固件、普通应用运行域和可信启动链的条件下，AVF暂不作为替代PRoot运行自定义Arch Linux的产品路线。重新评估须先取得固件认可的镜像签名或厂商提供的合法自定义客体启动支持。

### AVF受保护虚拟机最小演示

Debug真机已验证：独立应用通过开发管理权限导入受保护Microdroid，执行自行编译、由开发密钥签名的原生任务，完成vsock随机挑战响应并以退出码0结束，无需root或厂商为任务代码单独签名。这证明自有任务代码可在系统提供的客体中运行，不证明自定义内核、完整Linux、GPU或硬解可用。

### AVF运行Arch Linux ARM内核

官方linux-aarch64 7.2.9-1包的PGP签名及自有AVB封装本地核验通过，但真机pvmfw拒绝该AVB公钥，返回`Public key used to sign data rejected`并复位。阻断发生在Linux获得控制权之前，Arch内核本身的兼容性未验证；有效签名不等于启动固件信任该签名者。已达到当前范围的停止线，临时探针、镜像、密钥、APK及实例均已清理。

接口与引导合同依据：[Android16 AVF API](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/android16-release/libs/framework-virtualization/README.md)、[pVM镜像签名](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/android16-release/guest/pvmfw/README.md)。上述Debug证据不替代Android Release验收，也不证明AVF在其它固件或受支持签名条件下普遍不可行。

## 应用数据清除与重置

2026-10-09，PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815；最终同签名Debug客户端1.0.15覆盖安装，未清除Android应用数据、rootfs或Linux home。应用构建/部署skill及默认prompt已同步数据归属核实、确认与测试规则；14入口/12款软件逐款审计，8款固定版本策略覆盖10入口，Thunar、Mousepad、Remmina、QQ未启用，具体目录与理由见[应用数据记录](../../AppCenterServer/docs/application-data.md)。

本功能依赖已验证的结构化事务基线及固定数据策略，复用现有P6.1-008包移除/索引实现；该任务的完整共享依赖变更回归仍按原范围开放，不因本功能通过而勾选。

客户端使用APK固定的版本/desktopId/软件包身份及明确HOME相对路径，普通卸载保留数据；新增两项操作使用现有对话框组件和一次性确认，关闭详情取消待确认请求，过期或重复确认不执行。重置保留安装且不自动打开，LibreOffice三个入口共同生效。运行窗口、启动请求及真实Host UID后台进程检查在清理之前执行；共享文件系统实现使用SecureDirectoryStream及NOFOLLOW_LINKS，拒绝重定向根/祖先和共享数据库，内部软链接只解除链接。卸载成功才清数据，失败/未知不清理，清理失败单独报告，重索引不重复删除。

| Debug验证 | 实际结果与范围 |
|---|---|
| 主机模块 | 目录80项、rootfs42项、app99项共221项通过；服务器122项通过，覆盖版本/身份/套件、共享路径及其子路径、链接、后台helper、取消/重复、失败和重索引 |
| Android实际文件系统 | 自有app-cache夹具11项通过，8条策略逐一清除声明路径并保留自有文档；重定向根不删除任何目标、共享数据库拒绝及当前产品UID进程扫描通过 |
| imv重置 | 自建配置经取消与过期确认保留；新确认后Completed，三个声明位置不存在，5.0.1-4安装保留；通过正常应用中心入口启动 |
| 运行中拒绝 | 自有imv窗口存在时确认重置返回Failed，自建marker保留；仅关闭本轮窗口后继续 |
| imv清除卸载 | 取消保留marker，新确认后包卸载Completed、三个声明位置不存在、dataCleanupFailed=false；正常签名安装流程恢复5.0.1-4 |
| 普通卸载 | 另一次普通卸载/缓存重装中自建配置marker及文档正文保持，完成后精确删除自有夹具；不递归清理其他资料 |
| 实际像素 | 恢复安装后经正常入口及imv原生IPC打开480×300自建图片，等待解码尺寸后实际查看1600×900 Surface：红、绿、蓝、黄四块正确，比例居中；两次顺序开窗，无完整矩阵 |
| 恢复与清理 | 最终已安装应用及版本与本轮开始一致，GIMP个人sessionrc与先前已核实摘要一致；自有窗口、配置、文档及ADB staging清理完成，rootfs/home保留 |

本地目录和HTTPS文件服务本轮发现未运行，已启动并通过两项healthz、统一USB reverse及客户端catalogAvailable核验；恢复安装使用同签名目录和已核实缓存。没有变更分发身份、包签名或放宽来源校验。设备操作通过scripts/adb-linux.sh，临时脚本和证据仅位于tmp/app-data-management/及tmp/spatial-device-debug/；可复用的Debug入口为application_data_gate及application_data_request/cancel/confirm/state，只允许现有受控Debug调用者。

验证证明共享清理实现及代表性产品流程，不等于逐款登录后的全部资料实机重置，也不改变应用审核/GPU状态。PICO最终合成和头显中按钮布局/点击未作目视确认；APK Release不在本轮范围。

## LibreOffice恢复弹窗裁切与输入诊断

2026-10-16，用户报告当前LibreOffice弹窗无法点击；复用现有Debug窗口取证，未关闭用户窗口或清除配置。PixelCopy实际805×360画面显示文档恢复对话框，右侧说明与底部按钮被裁掉；这不证明应用主线程卡死。当前唯一有效Surface的peer仍为同一办公进程，恢复子窗口已通过显式parent迁入父容器。

事件显示父窗自然尺寸805×295、宿主最小高度360；子窗请求923×543后以临时溢出扩展父Surface至923×543，随后container_interactive重新应用父窗805×360边界，实际Surface缩回805×360。精确点击恢复列表复选框后，实际画面更新为未勾选；随后再次点击恢复原勾选，未执行恢复或丢弃，证明当前应用仍处理输入。共享宿主的迟到交互回调覆盖临时边界是已确认缺陷；修复后的实体点击与头显恢复流程已由用户确认正常。Android Release不在本轮范围。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前权限与窗口接口 | 现有容器可扩展至子窗所需尺寸 |
| PRoot | 不改：暂不修改调用和信号语义 | 当前没有Guest独有系统调用失败证据 |
| Linux公共环境 | 不改：保留套件及恢复数据 | 实际恢复界面已绘出 |
| 共享平台 | 修复：保留窗口所属的临时边界状态 | 溢出扩展后被交互回调恢复旧边界 |
| 应用自身 | 不改：不跳过文档恢复 | 尚未证明应用自身无响应 |

共享窗口层将自然约束与临时子窗目标分别保存在窗口所有者中，焦点回调、重复自然尺寸更新和Activity重建均消费当前有效边界；旧Surface尺寸与普通父窗resize不取消子窗扩展，只在合成器明确恢复时撤销。72项窗口模块单测（含三个临时尺寸事件顺序回归）、模块边界及Debug构建通过，匹配本机既有供给的客户端清单为1.0.42；修复APK SHA-256为a8b238b5ad93ebc5759f410bc88dbabd5064a75c4a239c74a17bfbb5a9ca84b5，用户授权后已同签名覆盖安装，dataReset=false，未清除Linux环境、配置或恢复数据。可复现入口为`python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.42.json --app libreoffice-writer --mode open`；共享回归为`bash scripts/smoke-device-linux.sh --apk tmp/libreoffice-dialog/app-debug.apk --full --quick --loop-count 1`。正常应用中心Writer入口重现恢复流程：先请求805×360，再为显式子窗扩展到923×543；迟到container_interactive仍应用923×543边界，当前Surface快照确认扩展尺寸保持。实际鼠标在12:40:16.777Z和12:40:17.874Z产生正常按下/松开事件，宿主与合成器按键去重均保留成对投递；随后恢复流程退出并进入正常Writer，期间未注入调试点击。恢复窗和Writer在抓取像素前均已由现场操作关闭，未取得本轮对应PNG；用户随后明确确认头显恢复弹窗已能正常点击并继续进入文档，原故障标已解决，不扩大为完整办公审核。最终固定APK的一轮完整Debug回归62/62通过，用时182.7秒，覆盖rootfs/overlay、单PRoot/Smithay、Mesa26.2.2 Turnip/Zink L1、方向、全屏、自然尺寸、显式parent、popup、subsurface及关闭，开闭循环为1；两次覆盖安装均未清数据，结束后实时窗口快照为空，自建窗口均已收敛。

2026-10-16联网读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[尺寸接口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)及[生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，索引声明PICO OS6.1语料，项目SDK仍6.0.0。官方资料只证明像素尺寸接口和交互生命周期，不证明OS6.2.0实际回调排序；本次排序与裁切结论来自当前Debug真机事件和PixelCopy。未新增或替换SDK接口。

## LibreOffice启动链与历史配置复核

2026-10-14，按用户要求实施启动修复，先在Debug客户端1.0.30及供给libreoffice-startup-20261014-r1完成签名升级，后与微信部署合入Debug客户端1.0.32及供给wechat-center-20261014-r2；LibreOffice26.8.0-3（主程序仍为26.8.0.3）、GTK3 1:3.24.52-1、Glycin2.1.5-8、入口包1.0.30-1和rootfs20260815。同签名覆盖未清数据，安装记录保持；应用中心标准签名升级Completed且reindexFailed=false。用户接受此前必需的内部沙箱关闭，当前PNG/SVG后端未恢复原namespace依赖，也未替换系统bwrap。正常办公验证范围在本节末尾维护。

历史成功配置来自Git中的24b4cfc预检及8376585的父版本：早期26.2.5-2和后来26.8.0-2均选择`SAL_USE_VCLPLUGIN=gtk3`、`GDK_BACKEND=wayland`，普通Guest UID1000，中文环境`zh_CN.UTF-8`。Writer、Calc、Impress分别传`--writer`、`--calc`、`--impress`，包装器直接执行`/usr/lib/libreoffice/program/soffice.bin`，收到退出81时至多重试一次。旧公共Glycin包装替换bubblewrap并直接执行loader，跳过其namespace隔离；这不是LibreOffice自身的`--no-sandbox`参数。当前GTK3/Wayland和三个入口参数仍保留，10月7日兼容复核部署撤回了直启及旧图像沙箱绕过；Git在8376585中保存该变更。

| 检查 | 初始26.8.0-2诊断结果 | 结论范围 |
|---|---|---|
| 应用中心目标包装器 | `/usr/local/bin/lowriter`、`localc`、`loimpress`均不存在，主包已安装 | 初始结构化入口指向缺失程序；修复后正常入口另见后文 |
| 上游入口及实际文件 | `/usr/bin/libreoffice`为指向Guest绝对路径的软链接；目标soffice脚本6621字节，主程序67720字节 | 宿主`test -f`跟随该链接失败，不是Guest主程序缺包 |
| 原启动器版本查询 | `/usr/bin/libreoffice --version`退出1，报`/proc not mounted` | 还未到办公界面、图像解码和空间呈现 |
| 不显示启动图的版本查询 | 增加`--nologo`仍退出1，报告同一错误 | 该参数不能修复挂载检查 |
| 主程序版本查询 | `soffice.bin --version`退出0，输出26.8.0.3 | 仅证明主程序可加载和查询版本，不证明GUI可用 |
| 同一真实UID的宿主与Guest对照 | 两侧均拒绝`/proc/version`；Guest stat为EACCES/13；两侧`/proc/self/stat`元数据可访问 | 拒绝不是PRoot单独产生，不能靠虚拟root补权限 |
| 真实procfs检查 | 宿主和Guest的`statfs(/proc)`均成功，类型`0x9fa0` | `/proc`真实挂载；单个受限节点不能代表未挂载 |

包装器丢失归公共供给检查：`GuestProvisioner.stageAppWrapper`在宿主对拼接的Guest路径使用`File.isFile`和长度检查；改为检查`/usr/bin/libreoffice`后，其Guest绝对软链接被按宿主根目录解释，检查失败后删除小包装器。修复按Guest根目录解析真实目标并处理链接边界，保留卸载后清理和存在检查。当前公共检查通过GuestProgramPath解析绝对/相对链接及PRoot本rootfs链接，拒绝循环、越界、缺失和不可执行目标；以非空可执行文件替代4KiB体积阈值。五项路径回归与完整supervisor模块单测通过，最终Debug三个包装器均存在且版本查询退出0。

原启动器的第二处错误归LibreOffice检查语义。[26.8.0.3上游start.c](https://raw.githubusercontent.com/LibreOffice/core/libreoffice-26.8.0.3/desktop/unx/source/start.c)用`stat("/proc/version")`判断proc挂载，所有失败都报告未挂载并退出；检查位于启动主程序前，`--nologo`和`--headless`不抑制它。补丁以真实procfs类型检查替代该节点存在检查，保留检查失败、非procfs和真实权限错误的反馈，以及原启动器的Java初始化、单实例转发、信号转发和退出码重启。这是应用源码的机制修复，不需要伪造`/proc/version`、在PRoot吞EACCES或只提供直启参数；该补丁已编译、签名并经标准事务安装；实际检查函数的有效挂载、缺失、拒绝和错误类型四项主机检查通过，最终Debug仍拒绝version节点但三个上游包装均成功查询版本。

沙箱问题单独判断：旧配置关闭的是Glycin loader保护；当前2.1.5-8已为PNG/SVG配置真实宿主隔离后端，其共享验证见[公共隔离解码](#公共隔离解码与运行边界)。最终Debug的三入口已显示实际界面与工具栏图标，Impress模板缩略图也正常，没有恢复旧bwrap直执行shim；其它格式和完整办公功能仍按各自证据判断。若实际仍依赖此前的沙箱关闭，按本轮用户接受范围恢复并记录具体作用域；不能误套Electron的`--no-sandbox`，也不能把保护状态改变当作已补足宿主namespace能力。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不从普通应用授予受限proc或namespace权限 | 宿主和Guest同样拒绝version节点，procfs真实存在 |
| PRoot | 不改：不伪造version节点的元数据或成功 | 原生同UID对照复现拒绝，无Guest独有错误 |
| Linux公共环境 | 不改：保留已安装套件及共享解码供给 | 主包存在，主程序版本查询成功 |
| 共享平台 | 修复：按Guest语义核验启动软链接目标 | 宿主检查失败删除三个实际入口包装器 |
| 应用自身 | 修复：用真实procfs类型判断挂载 | 上游将单节点EACCES等同未挂载 |

源码归档固定官方26.8.0.3，SHA-256为42116e256933aa575974e420ffa04f7cd7096f4b7ca5d0907ddeaf2a07f68f94；编译器为aarch64-linux-gnu-gcc16.1.0-1，仅重编同版本上游oosplash并保留Java、pagein及启动图。安装包SHA-256为aa44902c4a9fac2456eb4a787e4f8986aa1f37cfbadb7e2d98db965db9361efa；与原包逐成员比较，11663个文件或链接不变，仅启动器、包元数据和构建记录改变。最终设备oosplash摘要1fcef39d8fa13e2e15965515a4acb334a97cdda512d8a1f2677dad34e859cd9f与构建产物一致，bubblewrap仍为真实ELF。

初次1.0.30 Debug APK SHA-256为43cc1ba3de84a246a9d55f405c916e14bc973534c9888f356d01598b42c24473；构建243项任务与模块边界通过。供给包含372包、16个完整依赖合集和18个下载入口；CLI仍由普通Guest UID1000执行，三个包装器退出0。HTTPS文件服务启动校验343个历史合集约205GB，初始健康等待未就绪，未重启或跳过校验，完成后两个服务健康及标准USB转发通过。

三个正常应用中心入口的调试同步回执均为Command:TimedOut，随后仍创建有效Surface；不将等待超时当作启动失败。Writer在1.0.30完成独立测试文档编辑、ODT保存、新进程重开及PDF导出；ODT含测试标记，PDF头尾及8568/12387字节文件检查通过。1.0.32正常Writer入口、中文样本呈现、保留中文并追加合成标记后另存为均通过，未覆盖共享原始测试素材。用户明确所有现有输入均为可关闭的测试内容。

临时版本检查脚本、Guest回执及ADB staging已清理；初始诊断结果位于项目tmp/libreoffice-startup-analysis，当前编译、供给和运行证据位于tmp/libreoffice-fix。所有本轮办公窗口均已关闭，独立测试文档目录、临时输入脚本及重复源码子集已清理；未清套件配置、rootfs或原始共享测试集。版本查询、安装和共享消费者证据不扩大为完整办公审核。

最终1.0.32 APK SHA-256为fe8c98f87fa823217e595d65c8b6c31ce73b5196dfddd5c007f0bc34d1560e90；已安装oosplash摘要保持，三个包装器仍可执行，bubblewrap仍为真实ELF。Calc初次启动检查受到并行同签名部署重启影响，只补本入口启动一次；最终正常入口、19+23=42及ODS保存通过，实际ZIP内同时保存公式和数值42。Impress正常入口、图像模板选择及ODP另存通过；播放窗初次采样时目标消失，未将该次写为通过；补核保存后的ODP，新进程显示中文页面，F5播放的1249×789实际Surface正确，Esc返回编辑窗通过。后台visibility=0时PixelCopy曾取到旧帧，通过既有窗口管理显示Writer后当前中文页面更新正确；未把旧帧当作文档加载失败。Calc重开后实际1120×660 Surface显示42；最终受影响工作流取证完成。

本轮只覆盖上述受影响工作流，没有完整窗口/GPU、安全或性能矩阵；中文IME完整流程及头显最终合成待单独验收，三个入口保持unverified，未安排Android Release。用户随后明确继续自行操作并停止功能检查，此后不再执行设备操作；上述取证和自建测试清理均已在该回复前完成。

## 公共图像隔离实现与验证

2026-10-08，PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815。当前公共PNG/SVG后端在Android isolatedProcess内解析，GIMP3.2.6-2正常启动、图标及绘画已在真机观察，管理员确认正常使用。应用问题只保留[新建对话框父子关系](#gimp-新建图像对话框的迟到父子关系)。

共享隔离边界独立维护：宿主未提供user/PID namespace，原生unshare user为EINVAL，mount/PID/network为EPERM，不能由PRoot虚拟身份补齐。当前PNG/SVG使用明确的Android隔离合同，原bubblewrap保留给其它格式；不替换bwrap、不选择NotSandboxed、不伪造封印或删除接收检查。这是当前平台实现和真实能力边界，不列为GIMP现存故障或额外兼容目标。

上游依据：[Glycin2.1.5沙箱编排](https://raw.githubusercontent.com/GNOME/glycin/2.1.5/glycin/src/sandbox.rs)、[bubblewrap0.13.0](https://github.com/containers/bubblewrap/blob/v0.13.0/bubblewrap.c)、[Android真实隔离进程属性](https://developer.android.com/guide/topics/manifest/service-element#isolated)。

### PRoot过滤语义与共享内存验证

同源Android原生和Guest动作对照确认：原生ERRNO拒绝、TRAP(0)和TRAP(85)分发实际SIGSYS，KILL_PROCESS终止子进程；旧Guest在ERRNO、TRAP(0)及叠加规则下仍模拟创建共享对象，带标记TRAP和KILL则保留。具体缺陷是tracee/event.c把零si_errno作为宿主来源，sysvipc扩展随后模拟并写回成功；普通ptrace的SYSCALL_ENTER_START也可在内核过滤前产生副作用。RET_DATA不是来源身份，内核按动作优先级选择TRAP而非较弱ERRNO；不能强行改成errno来兼容。[Linux seccomp说明](https://docs.kernel.org/userspace-api/seccomp_filter.html)。

PRoot0008让内核先对原始调用号、架构、参数和指令地址作决定，再执行公共模拟；拒绝路径不进入扩展。跟踪prctl/seccomp安装结果、fork/线程/exec及TSYNC；安装在途保守关闭零标记兼容，缺少安全中介的旧次序或NO_SECCOMP返回EOPNOTSUPP，不假成功、不使用用户态BPF解释器。无法判断来源的TRAP保留真实信号；这不产生namespace，也不承诺所有ALLOW可模拟。

主机原生与PRoot各18项通过，覆盖两个安装入口、零/非零标记、叠加、条件参数、exec、TSYNC及listener；真正启动前继承的宿主TRAP也保持较强动作。ARM64产品会话18项均完成且无残留对象，普通Linux期望10/18通过；其余8项受Android外层TRAP影响，不能记绿。实际失败项调用194、tag=0、处理器1次、errno=EPERM且无创建副作用，符合内核优先级。当前已安装PRoot ELF SHA-256为c110d9baa9cc9bb0aae3d70555d8d49ae5532a6e701ac54ce4f7671e9752ed33。

libandroid-shmem0001修复实际无界等待：原库在无权写入的/data/local/tmp反复创建key链接，PRoot阻塞等回复。修复改用已有可写临时目录、传播真实错误并限制竞争重试，恢复IPC_CREAT/EXCL及尺寸语义，避免持锁连接自身死锁。Android直接链接库的11项检查和产品会话18项完成，无卡死；不能将此共享库缺陷归因于过滤器或靠放宽规则解决。

### 公共隔离解码与运行边界

当前配置为Debug1.0.13、Glycin2.1.5-8和入口包2.0.5-8；本轮同签名覆盖保留rootfs/home。共享XML包含及CSS优先级修复后，GIMP3.2.6-2经正常应用中心入口打开，2151×1219实际Surface的工具箱和面板图标恢复；新建1920×1080画布及画笔操作出图，用户反馈基本使用正常。Thunar800×646工具栏图标恢复，进入Downloads并点击后退返回home通过。GIMP当前只保留新建对话框父子关系问题。

当前候选图像解析只在真实Android isolatedProcess中执行，不初始化应用图、PRoot或空间窗口。Binder仅接受同应用真实UID，0600 SOCK_SEQPACKET端点校验真实SO_PEERCRED；不传路径或命令，输入输出必须有四项内核封印及准确长度、尺寸、步长。Host私有文件内容及元数据、网络/Unix、向父进程发信号和继承FD边界通过，服务缺失、崩溃、超时或合同拒绝失败关闭。实际身份与[bindIsolatedService实例规则](https://developer.android.com/reference/android/content/Context#bindIsolatedService(android.content.Intent,int,java.lang.String,java.util.concurrent.Executor,android.content.ServiceConnection))均由目标设备验证，不能当作原namespace机制完整等价。

Guest代理是受原seccomp限制的单线程Tokio字节传输，避免实际触发TRAP的glibc set_robust_list调用99；此处没有单独区分每个拒绝过滤器的来源，不概括为内核缺少该调用。PRoot虚拟化Guest对端UID时，代理用内核对端PID的宿主procfs有效UID锚定实际身份，不用虚拟root或硬编码UID。Parent检查封印、RGBA8布局和确切长度后只读映射并复制到应用私有缓冲，保留上游转换；明确存在CPU复制，不宣称零拷贝。

FD协议v1支持静态8位PNG、无外部文件/网络资源的SVG、RGBA8及有界缩放；不能表示的ICC/HDR/方向元数据、动画、16位PNG、裁剪和未实现包含操作明确拒绝。SVG增加UTF-8 base64 XML data URI的XInclude子集，仅parse=xml、完整根元素及嵌套包含，保留命名空间、外层CSS和内层SVG视口；不支持文件/网络引用、XPointer、fallback或文本包含，抑制xml:base/lang修正。累计原始及包含字节32MiB、展开结果32MiB、累计节点100000、包含深度8、最终XML深度128；输入/输出封印和工作进程保护保持。其它格式仍用原始loader和保护，缺宿主能力时失败关闭。依赖固定为png0.18.1、resvg/usvg0.48.1、roxmltree0.21.1、base640.23.1；usvg固定公开crate及通用作者CSS优先级补丁，由manifest和准备脚本管理，不编辑注册表缓存。

Guest默认PNG/SVG像素已通过；Parent临时故障配置返回未封印FD或错误长度均拒绝，恢复签名代理后成功。该接收检查在库8中保持；临时故障配置结束后清理。原语和传输不能替代应用可用性。

当前生命周期修复将隔离worker限定为至多32次请求、累计CPU达到1秒、空闲10秒或任何失败即回收。内核CPU软3秒/硬4秒和额外地址空间256MiB仅安装一次，不因复用提高或重置。代理等待D-Bus断开并设置父线程死亡信号；Glycin8在真实Guest独立配置中正常PNG/SVG后退出及父进程SIGKILL两项均确认无代理残留。GIMP纹理PNG、画笔SVG及Adwaita缺图SVG三种已安装图标实际加载成功且代理退出，这些是共享模块的定向验证；Debug1.0.13有界复用后的保护10项、传输6项及异常/生命周期10项均通过；33次真实PNG解码487ms，前32次同PID后回收，实际内核CPU3/4秒和地址空间硬限制不变，约5235ms超时、崩溃、空闲回收及恢复通过。以上26项为既有隔离与生命周期证据，本轮未重复全套；新包含操作继续受同一保护约束，不新建隔离架构。

缺图机制落到GTK3.24.52的gtk_icon_info_load_symbolic_svg：它用XInclude data:text/xml包装原SVG并施加主题CSS，原实现忽略包含内容，等价包装在真实Guest返回透明成功；画笔原图72个非零alpha像素，旧包装为0。该包装由上游机制构造，未截取实际GIMP请求；本轮进一步通过真实gtk_icon_info_load_symbolic调用验证，避免把等价输入当成所有实际图标的直接证据。[GTK上游](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gtk/gtkicontheme.c)、[XML包含规则](https://www.w3.org/TR/xinclude/)。缺口归SpatialStudio共享解码实现，并非宿主缺少权限。按命名空间及数据字节展开后再交SVG库解析；同时修正usvg将同一作者来源的important规则错误反序的问题，不重排输入样式或按图标名特判。主机10项像素/预算检查通过；真机产品socket11项通过，含真实调色像素及封印、外部包含/DTD/损坏XML/过深嵌套拒绝和拒绝后恢复。

真实Guest使用已安装的标准库8，通过GTK API加载画笔、橡皮和Adwaita后退三个符号图标，两套绿色/红色前景共6种结果均success、symbolic=true，分别72/91/62个非零alpha像素且每个可见像素颜色正确；stderr为空。画笔原图与等价包装均72个非零alpha像素，包装不再透明。临时程序只提供正常产品Wayland环境及明确测试颜色，不覆盖库、主题配置或保护；结果在tmp/glycin-device/xinclude-gtk-result.json。GIMP正常实际工具箱及Thunar工具栏截图补足真实消费者证据。

供给修复包括共享入口包同名不同字节的防护：2.0.5-7仓库包与旧缓存SHA不同，Guest GPG认可仓库包，PackageService对旧缓存返回7004，拒绝正确；改用2.0.5-8并在构建检查全部已发布快照，未关闭签名或删除错误。候选真机复验另揭示嵌套crate补丁被上层Git工作区静默跳过，构建已改为独立Git根及正反检查，新增复现此目录情形的回归；未通过候选不作为正常安装或运行证据。

正常签名Glycin8包SHA-256为51272886cdabc7db3674b88b832309945559fca87438f84ee18e8d9787f9a855；客户端1.0.13匹配目录SHA-256为553f0475e4ab141e1ede94c203cff2a7b36c93ddd784ee03b707e212c7eb7221。本轮Debug APK SHA-256为69bdb2c82e8b323c7023c4b91faa3dafea58148172c7e61b4cde8e0179fbb0a1，APK原生库经同一NDK strip后与当前产物一致，SHA-256为42695b0053b9c67abbc4133826a87c752db83c320342a06397c4dd78621a3a80；已安装库和代理摘要仍匹配修订8。构建及模块边界检查通过，新增解析主机10项、产品传输11项及GTK六种调色通过；原隔离/复用26项复用既有证据，本轮未重跑完整GPU/窗口矩阵。

GIMP证据为tmp/spatial-device-debug/20261008-180701-153343-capture/的工具箱、180902新建对话框、180925画布、181027画笔及181032-454753-collect/的日志；Thunar证据为181417工具栏、181706目录及182154-541977-capture/后退采样。本轮GIMP、Thunar各正常打开一次，GIMP最多主窗与一个必要对话框；看到用户绘画后停止干预GIMP，不丢弃用户内容，18:11:35随后收到窗口关闭且启动包装退出码0。本轮创建的Thunar窗口及Guest临时程序结束后按自有路径清理，应用默认配置及正式供给保持；该共享实现不授予原namespace能力，APK Release未安装。

Android Release未在该范围验证，当前实验使用Debug。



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

## Debug应用中心固定发布路由恢复

2026-10-08，用户报告应用不在分发服务中。本轮初始Debug应用中心返回catalogAvailable=false、discoverCount=0，USB目录和文件reverse均存在。GIMP尺寸修复交付APK固定glycin-owner-r8-20261008；目录服务已选择vscode-nosandbox-r6-20261008，实际HTTP检查旧固定catalog为404、新固定catalog为200，旧已签目录与12个合集仍在且可验签。服务入口只加载配置选中的单个发布，因此切换默认批次会撤销仍被客户端固定引用的路由；不是安装包被删除，也无需修改PRoot或应用启动配置。

服务从同一公开信任下加载最多64个保留的已签发布，各自继续提供固定catalog及精确应用版本install路由；/v1/testing/别名才跟随当前配置。启动完整验签和元数据核对，坏签名、符号链接、超限及不存在的选定发布拒绝；未知ID或版本仍404。客户端的固定ID、签名、有效期、本地身份和HTTPS校验未变，不改用最新别名，不跨发布混合依赖。

本轮未执行APK换装或数据清除。当前设备实际为Debug1.0.13，APK SHA-256为beda1242e8cd57c5108e1379399844241a53a08a2de42b878539ee1c1421785e，内置来源vscode-nosandbox-r6-20261008；GIMP修复APK与当前APK来源分别核对，不凭同名clientVersion推断为相同构建。只重启catalog进程，文件进程及USB映射保留。设备刷新恢复14个可下载入口，再经正常StoreController安装一次imv5.0.1-4：HTTPS实际传输491601700字节，签名事务Completed、appInstalled=true、reindexFailed=false，未打开应用测试窗口。旧、新两个发布各30个固定元数据路由及12个合集的HTTPS HEAD/大小/ETag通过，19项服务HTTP/签名/路径/切版测试通过。证据在tmp/appcenter-debug-repair/before.json、before-endpoints.json、installed-config.json、after-endpoints.json、installed.json、result.json及service-tests.log。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：设备网络映射及Debug访问能力正常 | 两个USB映射存在，刷新及真实下载通过 |
| PRoot | 不改：错误发生在Host目录请求阶段 | 旧固定目录HTTP404，未进入Guest安装事务 |
| Linux公共环境 | 不改：不重装rootfs或逐款补包 | 已签目录和完整合集仍保留 |
| 共享平台 | 修复：保留已签版本的固定服务路由 | 单发布加载在切版时撤销旧固定路径 |
| 应用自身 | 不改：保留原安装与启动契约 | imv正常签名安装完成，其他应用接口可访问 |

当前所有开发、诊断及安装实验使用Debug和本地testing来源，9个项目skill及其默认prompt、根规范与脚本规范已同步；自动Release换装交接要求与未执行的交接模板已删除。已实际执行的历史Release事实保持原范围，Android Release不在本轮验证和授权范围。本次不证明各应用完整功能或头显最终显示；只验证目录、合集可访问及一次真实签名安装。

## GIMP重装后的初始窗口尺寸

2026-10-08，当前Debug1.0.14、GIMP3.2.6-2、MEDIUM125%。用户保留的小窗口实际Surface899×614，PixelCopy已查看，工具箱和面板正常但编辑区窄。设备系统/etc/gimp/3.0/sessionrc已经是1720×976，SHA-256为f8c51790c5ef5e70cf7a0a897a2982a789d0501df96d8be571176dd3aeba5e1f；实际HOME为/home/spatialdesktop，没有GIMP3_DIRECTORY或XDG_CONFIG_HOME覆盖，个人.config/GIMP/3.2/sessionrc仍保存单窗口719×454。卸载重装保留HOME，个人会话优先使小尺寸继续生效。不是当前APK遗漏系统默认，也不是PRoot或父子关系缺陷。

GIMP3.2.6上游[系统sessionrc](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/etc/sessionrc)为单窗口800×600，2770字节，SHA-256为97fcaa1cdac0ef83feee4b4b1e8940e5c58a657d7c227c1e72acf056a652ff26；[session_init](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/gui/session.c)先读个人会话，不存在时读取系统默认；[官方窗口管理说明](https://docs.gimp.org/3.0/en/gimp-prefs-window-management.html)规定退出时保存位置和大小。访问日期2026-10-08。“全新配置首次启动”和“保留旧个人配置的卸载重装”必须分别判断，前者通过不能证明后者已恢复正常尺寸。

客户端RootfsManager只采用摘要匹配的原厂系统配置，将单窗口默认改为1720×976，其余工具箱、面板和记忆行为保留；个人会话与定制系统配置不自动覆盖。采用原子文件发布，启动和包安装后的公共GUI准备调用，覆盖先开终端再装GIMP的情况。窗口模型仍按自然尺寸及用户字号统一缩放和限幅，没有GIMP名称特判。该默认实现的Debug1.0.13制品SHA-256为bbc326ba4137b3dfbb7a9c6d896738149e474bdf7e0d863706fbea312fab85a2，37项rootfs-manager检查和模块边界检查通过；无个人会话的新profile首启2150×1266、调整后重开1800×1000，验证证据在tmp/gimp-size-restore/。这项默认配置仍有效，不将其宣称为旧个人配置迁移。

本次按用户要求修正实际已有尺寸：先保留个人sessionrc备份，再只把单窗口(size 719 454)改为(size 1720 976)，原子发布且保持文件权限，逐字节核对其余内容未变，包括左/右面板宽188/261和位置。同步经公共resize入口将原有GIMP窗口调整为2150×1266，使当前窗口尺寸与后续保存一致；用户窗口保持打开。此次没有产品代码或APK变更，没有删除个人配置、清数据、重装应用或修改其他应用设置。实际个人文件摘要由ed1f48026cf2405c87e0972c47ddfde0d521aef6da3eb48227a08a5c50d2ddbb变为00618b05f1c59adff00ad3d155c953d0e8d54f6dea5f87ce084ffc9d094484c5。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：宿主已支持目标尺寸 | 原窗口2150×1266实际出图 |
| PRoot | 不改：没有调用或权限兼容错误 | 实际个人配置719×454被正常读取 |
| Linux公共环境 | 不改：系统首次默认继续1720×976 | 当前系统文件及摘要确认已生效 |
| 共享平台 | 不改：使用现有resize和统一缩放 | 原窗口与启动副本均正确显示 |
| 应用自身 | 修复：按用户要求一次调整已保存的尺寸 | 个人会话覆盖默认，其余配置保持 |

动态复验一轮：先查看原窗口放大后的PixelCopy；再将修正后的实际个人sessionrc原样复制到独立临时profile，通过上游支持的GIMP3_DIRECTORY及正常GuestAppLauncher打开唯一自有测试实例，不在启动后调整它。该实例一打开实际Surface即2150×1266，PixelCopy已查看，工具箱、面板及欢迎内容正常。测试实例正常关闭，临时profile清理；再次读取实际个人配置仍是修正后的完整内容，原用户窗口仍2150×1266且有效。本轮验证的是当前保留会话文件的启动尺寸，不宣称已关闭并重开用户原窗口，也不覆盖其它个人偏好的迁移或PICO最终光学合成。

证据在tmp/gimp-current-size/result.json、windows.json、personal-sessionrc、system-sessionrc、resized-window.json、retained-start-window.json和final-windows.json；实际截图为tmp/spatial-device-debug/20261008-224451-231546-capture/（原窗口）、20261008-225101-890143-capture/（调整后的原窗口）、20261008-225146-601800-capture/（保留会话副本启动）。复查使用Debug窗口快照命令，再按实际返回的windowId调用同skill的capture；已有成功证据不重复开窗。此尺寸以当前125%字号档为准，其他字号沿用共享缩放，用户后续手动修改仍正常记忆。

```bash
python3 scripts/device_debug.py windows
```

本轮只验证Debug；Android Release不在本轮范围，默认不交接换装命令。

## GIMP 新建图像对话框的迟到父子关系

2026-10-09，PICO Swan、Android16/API36、PICO OS6.2.0，GIMP3.2.6-2、GTK3.24.52。本项只处理文件→新建的父子呈现；其它GIMP功能沿用管理员已确认范围，不新增图标或性能问题。本轮使用Debug，Android Release不在范围。

共享层仍支持迟到的真实父关系。窗口模型分开保存协议parent_id与实际presentation_parent_id，以presentation_revision处理迁移；目标根合成帧成功后退役旧显示端点，不关闭Guest对象或启动窗口丢失恢复。2026-10-08的63项模型、64项Host窗口JVM及单轮设父/换父/清父、resize/recreate实际像素通过；GIMP新建表单迁入主窗及一次取消后主窗保持出图也通过。这证明收到父关系后的迁移有效，不能证明对话框从未独立显示。固定[Wayland协议](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)允许映射后修改父关系，共享支持不能撤回。

本次核对设备libspatial_native.so与既有Debug构建摘要一致，已包含presentation_migrated实现；正常应用中心入口启动GIMP一次，按实际截图操作文件→新建，产生一个新建对话框。03:05:03.389 UTC创建，03:05:03.472独立容器打开，03:05:03.516映射；03:05:10.972才收到准确window_parent，03:05:10.975嵌入迁移完成，03:05:10.977旧容器退役。约7.5秒内合成器仍处理475帧，最大单帧27.846毫秒、相邻帧日志最大间隔111毫秒，没有render_failed；不是合成线程整体阻塞。2150×1266主Surface实际截图确认表单最终合入，实时Surface列表无独立新建对话框。原始证据在tmp/gimp-parent-regression/native-version.json、collect-created-dialog.txt指向的20261009-120507-428156-collect及20261009-120501-981898-capture。

第二个原因是应用未在显示前声明已知关系。[GIMP3.2.6对话框工厂](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/widgets/gimpdialogfactory.c)持有调用方传入的父窗口，但Linux分支只有dock_window_hint为KEEP_ABOVE时才设置transient_for；[配置默认值](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/config/gimpguiconfig.c)是UTILITY。当前个人及系统gimprc均无显式覆盖，因此走漏报已知父关系的默认路径；新建构造函数本身未提前显示顶层。[GTK3.24.52 Wayland实现](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gdk/wayland/gdkwindow-wayland.c)先把无父GtkDialog登记为orphan，收到非对话框窗口的focused configure后才补其父关系，因此等待长度取决于实际焦点事件，而非固定超时。以上固定版本上游源码访问日期2026-10-09。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：支持真实父子合成及独立端点退役 | 关系收到后5毫秒内完成嵌入及退役 |
| PRoot | 不改：未涉及调用、权限或路径失败 | 实际父关系正常通过Wayland到达 |
| Linux公共环境 | 不改：保留GTK的无父对话框焦点补偿 | GIMP持有准确父窗口却未提前声明 |
| 共享平台 | 不改：保留已生效的迟到父关系迁移 | 本次部署摘要及迁移时序均确认有效 |
| 应用自身 | 修复：采用上游窗口策略使已知父关系提前声明 | 保持在上方策略调用transient_for |

客户端RootfsManager对固定原厂系统etc/gimp/3.0/gimprc采用上游(dock-window-hint keep-above)默认选项，在GUI准备和会话启动持有本树使用权时原子发布。原包配置37763字节，SHA-256为e199a8c38fa877e6a0bea9e46d61ac8032740c287d7bbfc7cd8ea2bb7d217232；只采用完全匹配的普通文件，读取上限64KiB。定制系统配置和全部个人gimprc/sessionrc保持，个人偏好仍优先；既有系统sessionrc的首次尺寸配置独立保留。此选项也作用于GIMP浮动工具窗口的上层策略，不改变其它应用、隔离或PRoot，不用标题、PID、应用名称或等待时间猜测父关系，应用二进制保持上游。

最终Debug客户端清单1.0.16、APK SHA-256为079e0c284c266cfd80c1561fe3ad210ed324e3ae53f2fc046fc38bbd41d47867，设备已安装制品摘要完全一致。同签名覆盖安装未清数据；rootfs-manager的42项测试通过，包含定制系统及个人配置保留。本项交付沿用已安装APK与已签分发来源匹配的guest-base摘要9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db，目录来源vscode-cli-clean-r7-20261008；底座、注册表、目录及合集匹配校验全部保留，未把尚无匹配供给的新生成底座混入此包，开发目录原生成文件完整保留。系统gimprc采用后摘要c36c6c9be20583299603b0e9540f6e6a9aa069cb5f146d83d5902d45c9672491，当前个人配置无窗口策略覆盖，原尺寸2150×1266保持。

通过正常应用中心入口启动、按实际截图点击文件→新建，唯一新建对话框03:27:03.701747 UTC声明准确父WindowId，03:27:03.747首次映射，父声明提前约45毫秒；全程没有该子WindowId的container_opened，未经过独立显示或迟到迁移。主Surface的2150×1266实际截图已查看，表单直接显示在主窗中，实时Surface列表只有GIMP主窗及其它会话窗口。一次点击取消后03:27:59.503 Guest正常销毁子窗，主Surface继续有效并恢复编辑界面，实际截图已查看；随后正常关闭本轮自有GIMP，未关闭其它会话的Chromium窗口。本轮一次最小复现、一次有效新建复验；复验启动曾被同摘要APK再次覆盖安装中断，只恢复启动补齐操作，没有重复新建或全套矩阵。

最终证据为tmp/gimp-parent-regression/final-result.json、build-result.json、installed-apk.json、default-adoption.json、final-dialog.png、final-cancel.png及20261009-122813-134019-collect。原故障在上述固定版本及默认配置下通过，I06标已解决，不补记整个应用审核或无关Gate通过。用户以后显式改回其它窗口策略时其个人配置仍优先；共享迟到关系支持保持。PixelCopy只证明实际Android Surface，不能证明PICO最终光学合成。

## 多应用启动失败的现场区分

2026-10-08，最终Debug1.0.13、Glycin2.1.5-8、rootfs20260815，目标PICO Swan/API36。此前Thunar两次450/555ms后退出134、Firefox1.23秒后崩溃，首个致命链均为GTK主题图标经原bubblewrap提前退出并断言。当前共享签名库8正常安装且Parent/代理实际摘要匹配，独立正常入口串行验证：Thunar出窗并通过菜单打开Downloads，实际800×646 Surface目录变化正确，未重现旧致命链；本轮共享包含修复后的再次正常入口验证，工具栏图标恢复且后退有效；此运行段另有三次PNG kind=1、code=-15拒绝，未关联具体资源，不能据此猜测ICC或位深；缩略图D-Bus服务未安装的警告仍在，实际缩略图功能未验。未完成全部文件操作，不标完整应用可用。

Firefox157.0-2正常入口创建1600×1215浏览器Surface，工具栏实际可见，原图标断言未重现；新标签内容为空且子进程反复signal31退出，PRoot报告调用99、data=0、SIGSYS-blocked=0，VideoBridge IPC异常关闭。调用99为arm64 set_robust_list；拒绝具体来源尚需区分浏览器自身与继承过滤器，不能仅凭该信号宣称缺少内核功能，不放宽过滤或假成功。该路径独立于图像加载和封印适配，网页/媒体未通过。达到失败证据阈值后关闭本次自有窗口，未继续点击播放或反复启动。

VS Code修订5既有真实启动在setuid_sandbox_host.cc:166致命退出，约704ms、signal5；当前普通宿主UID、PRoot虚拟root和缺少user namespace不能满足真实SUID/root隔离。保留该保护配置的受限状态，解除条件为真实宿主隔离后端或用户明确接受限定降级，不自动改架构或追加关闭沙箱参数。图像修复不覆盖此问题。其余已测GTK消费者复用共享库与合同，但未逐款执行正常入口，不能把共享原语或上述应用结果推广为全部可用。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：原namespace/SUID隔离标受限 | 缺user/PID namespace，虚拟root无宿主权限 |
| PRoot | 待查：Firefox调用99的真实拒绝来源 | 子进程signal31，未伪造成功或吞掉信号 |
| Linux公共环境 | 修复：共享签名库8供给及代理退出 | 真实摘要匹配，三种安装图标及生命周期通过 |
| 共享平台 | 修复：有界复用和内嵌XML解析及CSS优先级 | 既有26项、新增11项及两款真实图标通过 |
| 应用自身 | 不改：不按应用关闭检查或切换主题 | Thunar/Firefox已越过旧图标断言，限制仍可见 |

本次证据位于tmp/glycin-device/及tmp/spatial-device-debug/：GIMP新建画布和笔点Surface、原图/包含包装像素对照、最终Thunar目录切换Surface、Firefox空内容Surface与调用99日志。独立应用入口串行验证，完整窗口/GPU矩阵未重跑；本轮GIMP及Thunar完成符号图标复验。自有测试窗口及临时Guest库/配置、Parent故障配置与FIFO转发已清理，标准本地服务USB reverse保留；其它应用审核及APK Release分别维护。

## 已测应用兼容改动复核与暂时回退

2026-10-07～08，PICO Swan、Android16/API36、PICO OS6.2.0、固件20260929123621、rootfs20260815；Debug客户端1.0.7，供给compatibility-audit-20261007，共享入口包2.0.5-6。按用户要求复核GIMP、Chromium、QQ、LibreOffice、VS Code及其它已测入口的初始错误、历史改动和当前实现；[完整复核](application-compatibility-audit.md)保存逐款判断及上游链接。

|范围|当前证据|
|---|---|
|撤回部署|真实bwrap恢复，SHA-256为3016d82c88481eeb15c1145ea82a591b11890faa6e957635b75bc148a1701e45，与当前包mtree匹配；compat/local direct-exec shim删除。浏览器默认关闭沙箱/忽略黑名单与Firefox content/sealing禁用撤回，LibreOffice恢复原始启动器，mkinitcpio exit0替代删除|
|实际程序|PackageService完整签名事务Completed、reindexFailed=false；code1.140.0-5、imv5.0.1-4及共享入口包2.0.5-6实际安装。code CLI不存在no-sandbox/disable-gpu-sandbox/ignore-gpu-blocklist，保留Wayland配置。CLI SHA-256为9c554a9e5c8c81095d7cffec04a5ff4fbd7b0b2b1577f457d8a3e28eb0abee3b，imv-wayland为2afbe18f1c28864a677f1ee7c764e14925677e774144b34b24093a2b1867c1f2，均匹配已验签包payload；源代码锁不应用imv倍率补丁|
|真实namespace|旧setns(-1)及unshare mount/net曾返回0，但对象不变且仍能访问原网络。0006撤回后setns无效FD为EBADF，unshare user为EINVAL，mount/PID/network为EPERM；ARM64五项namespace回归和七项SIGSYS回归通过，核对父进程完成标记|
|真实memfd|0007撤回Qt/PHP/apk名称特判；ARM64四种名称均创建与封印成功，封印后pwrite被EPERM拒绝；普通及Qt名称共享RX mmap成功。内核能力存在，不能笼统写PRoot不支持封印；Firefox只读重开/父子判据问题见独立根因节|
|LibreOffice原启动器|--version因/proc/version stat EACCES退出1。保留实际失败，不替换helper、不fake root权限或关闭保护|
|共享供给校验|旧客户端仅检查一个合集，拒绝完整升级计划中的另一应用；只读原计划精确为code5、imv4和入口包6。修正后只重验同一签名目录下精确版本的已缓存合集，核对重叠成员/摘要，原PackageService完整事务通过；缺缓存/未知包/目录漂移仍拒绝，未实现未缓存跨应用合集自动准备，任务P6.1-024开放|
|主机及构建|原生/PRoot加速/普通ptrace三路径的SIGSYS、namespace及memfd检查通过；包缓存校验包含缺缓存、损坏、版本错误、取消和目录漂移的Debug/Release单测通过。runtime迁移、目录/启动参数、窗口分数滚轮、app及模块边界检查通过；此处Release单测不代表Release真机安装|
|数据与预算|三次成功Debug覆盖各对应不同源码改动（保护回退、memfd语义、共享供给校验），均同签名且未卸载或清数据。一次构建未沿用项目Debug签名导致安装被拒绝，修正环境后覆盖，不用卸载处理。完整窗口矩阵0次，图片测试应用0次；新增memfd后不重跑已通过的namespace/SIGSYS，最后只核验包文件|

最终Debug APK SHA-256为b33bea34342122685628e910e2120f1f06fcfe1cdbee65edfdc33c505c18944a；PRoot0005/0006/0007原始构建SHA-256为338dc106def699cca0563357bdd81f914045fbfccbf7e899f984aaef4e8e1fee，BuildID为ed461a5462b78de74d04a7a151d8f54e741ede14。项目pacman配置实读不含DisableSandbox且签名Required。rootfs/home/现有应用数据保留，临时Guest探针及结果文件精确清理；脱敏结果在忽略的tmp/application-compatibility-audit/，不保存用户文件正文或凭据。

未证明：恢复保护后的各款实际功能、QQ未安装情况下厂商其余代码、完整namespace与安全隔离、Chromium实际GPU、Firefox剩余SIGSYS/图形及封印后端保护等价、实体滚轮完整单位与v120微小输入、Moonlight闪白/硬解、Remmina互联阻断机制、长稳、头显与Release。受影响启动profile重新标unverified；旧配置人工确认不授予新配置通过。当前普通应用UID未获得namespace能力，PRoot路径/fake UID不能授予真实内核权限，0006仅如实反馈；确切内核配置或拒绝规则仍不能仅凭errno断定。

Android Release未在该范围验证，当前实验使用Debug。



## 应用使用说明清空

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，VS Code 1.140.0-4、imv 5.0.1-3。按用户要求清空这两个配方的usageInstructions，并删除imv英文说明；默认说明留空，仅在用户明确指定该应用的说明内容时准备文案及翻译。已有详情逻辑只在说明非空时显示章节，未改安装包版本、启动规则或应用审核状态。

|检查|本次证据|
|---|---|
|主机|Debug构建、23项配方测试、78项目录测试、模块边界与skill/TODO校验通过；所有客户端版本生成的VS Code/imv说明为空|
|APK|clientVersion=1.0.6，两个入口usageInstructions均为空，翻译资源无残留说明；沿用项目内Debug密钥，签名与16K对齐通过，重新签名前后所有非签名成员hash一致|
|安装与数据|同签名覆盖安装成功，没有卸载或数据重置；rootfs/overlay 20260815为READY，AppStream元数据存在，未执行pacman -Syu|
|实际目录|一次app_center_refresh回执catalogAvailable=true；已安装和发现列表中的com.microsoft.VSCode.desktop与imv.desktop均为usageInstructions=""，版本分别为1.140.0-4和5.0.1-3|
|基础smoke|16.2秒通过，断言targetSdk 36、arm64-only、Debug probe及离线环境；完整GPU/窗口矩阵0次，Linux测试窗口0个|

安装APK的SHA-256为1068e996c942b2f1f9aeb1962fa76f827c96834da991467678e7e3fd621b2fb5。构建、APK核验及脱敏目录字段保存在忽略的tmp/usage-instructions-install/；设备上的本次Provider结果文件已删除。Debug复现从仓库根目录执行：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.6.json assembleDebug :app-catalog:test checkModuleBoundaries --console=plain)
bash scripts/smoke-device-linux.sh --configuration Debug --loop-count 1
```

本次未运行Release，也未佩戴头显检查中英文详情；用户仍需确认两款应用详情不再显示使用说明标题和正文。



## Chromium 网页视频全屏立即退出

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，Chromium 153.0.8010.36-1，Smithay 0.7（仓库锁定a166cf4c及已有补丁）。用户报告哔哩哔哩视频点击全屏立即回到普通网页。停止线为确认协议原因、修复同一空间平面的全屏状态、验证实际网页及共享窗口回归，不扩张GPU、硬解或PICO Full Space能力。

官方依据为[Smithay XdgShellHandler](https://smithay.github.io/smithay/smithay/wayland/shell/xdg/trait.XdgShellHandler.html)及[上游实现](https://smithay.github.io/smithay/src/smithay/wayland/shell/xdg/mod.rs.html)。本地锁定版本的`XdgShellState::new`默认声明Fullscreen能力，而`fullscreen_request`默认仅调用`send_configure`、不设置Fullscreen，`unfullscreen_request`为空。本项目此前没有覆盖这两个回调，普通窗口状态回执与客户端全屏请求冲突；这是共享合成器的功能缺口，不能按网站或浏览器特判修复。

通用处理现明确设置/清除Fullscreen并立即发送、flush configure；尺寸使用窗口现有逻辑内容区域，保留用户空间平面大小。resize、可见性及Surface重建沿用同一Smithay状态；进入/退出不创建新PRoot、合成器或PICO容器。`window_fullscreen_configure`只证明服务端回复，网页DOM与实际Surface像素另验。

|检查|当前证据|
|---|---|
|构建与主机|Debug构建、370项现有JVM测试结果及模块边界通过；100项Rust主机workspace测试与fmt通过，含63项window-model。没有把Android compositor的主机排除项写为单测通过|
|真实网页按钮|独立临时Chromium profile打开哔哩哔哩视频，按实际Surface截图确认全屏按钮位置，再经精确windowId注入点击；网页`document.fullscreenElement`进入全屏，后续独立复验连续16秒为真且播放时间推进|
|进入/退出|同一真实网页两轮进入/退出及第三次进入，DOM状态均匹配；不只观察服务端日志|
|缩放与重建|全屏中将内容Surface调至1400×900，重建Activity/Surface后仍为全屏；后续三次间隔采样共约36秒，视频时间18.8→30.8→42.8秒且未暂停|
|真实像素|重建后PixelCopy为1400×900，视频占当前窗口内容区域、地址栏/标签栏/网页侧栏隐藏；Chromium既有不支持启动标记提示条仍可见。PixelCopy不证明最终头显合成或空间位置|
|协议回归|`guest-window-probe fullscreen`每次重复两次相同请求；最终Debug完整矩阵64/64通过，184.5秒；含客户端实际接收/ack、重复请求、两轮进入/退出、Surface前后像素及尺寸严格一致、Turnip/Zink L1、parent/popup/subsurface和关闭两轮循环|

全屏回归另发现透明边缘的重复呈现问题：1920×1080静态四象限探针重复两轮配置时，前后Surface尺寸和全部RGB通道一致，只有圆角16px范围内7个像素的alpha变化1～3；原生全帧hash和PNG签名因此变化。最终FBO→EGL Surface的blit此前没有透明clear，alpha混合沿用旧swapchain内容；修复为每次最终blit也全窗透明clear。依据[EGL 1.5 §3.10.1](https://registry.khronos.org/EGL/specs/eglspec.1.5.pdf)，未声明保留的swap后缓冲不能依赖旧内容；前后实际像素检查保留严格签名，不增加容差，也不修改原有方向/GPU断言。该边缘问题与缺失Fullscreen回执是两处独立缺陷，补齐最终blit透明clear后，PixelCopy前后差异为0像素，完整64项回归通过；最终回归结果见上表。

本轮Debug同签名覆盖安装，无卸载、数据清除或rootfs重装。临时profile仅用于诊断，已关闭独立浏览器进程并删除profile；临时ADB forward已移除，调试端口随该进程关闭。截图、DOM状态样本及日志只留在忽略的`tmp/chromium-fullscreen/`和`tmp/spatial-device-debug/`，不提交页面正文或设备枚举。

未证明：头显实体鼠标/手柄多次点击、持续长时间播放与最终PICO合成、其他网站/应用的全屏、Chromium GPU/硬解及Release。本轮不改Chromium已记录的L0/GPU/沙箱限制。



Release smoke仅检查targetSdk、arm64、非DEBUGGABLE与无probe receiver等静态边界；用户仍须佩戴头显点击视频全屏，观察保持播放、退出、缩放及窗口重建。该Release流程本轮未运行。

## Firefox 缺包却显示已安装

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，供给Firefox 157.0-1。用户报告应用中心Firefox打不开且卸载报错。本轮停止线为核实实际安装状态、修复目录判断、恢复Firefox并完成一次卸载/重装和一次实际打开；完整窗口/GPU矩阵执行零次，最多同时一个Firefox窗口。

修复前实际`/usr/bin/firefox`、`/usr/lib/firefox`、`firefox.desktop`和pacman local的Firefox记录均不存在，应用中心仍报告`appInstalled=true`。启动输出为`env: "/usr/bin/firefox": 没有那个文件或目录`，卸载`plan_remove`返回7007及`unexpected error`。这是缺包后的错误已安装状态；现有证据不证明软件何时或由哪次操作被移除，不能推断为Firefox本身崩溃或包数据库损坏。

根因为APK精选入口的`execOverride`以`/usr/bin/env`开头，目录将argv首项自动当作TryExec，在没有真实desktop时仍以通用env存在判定应用已安装。[Desktop Entry 1.5的TryExec定义](https://specifications.freedesktop.org/desktop-entry/latest/recognized-keys.html)检查的是应用执行文件；通用env的存在不能证明其后目标应用存在。通用修复要求APK精选入口有实际desktop才列为已安装，保留env与wrapper的合法启动参数、用户入口及实际包所有权规则；缺入口时恢复安装动作并拒绝旧卡片启动，不按Firefox名称特判，不删除或改写pacman数据库。

|检查|结果|
|---|---|
|主机|app-catalog 78项测试通过，含env启动入口在未安装、实际安装、卸载及旧卡片启动时的回归；Debug构建与模块边界通过|
|覆盖安装|同签名Debug覆盖，未卸载APK、清除应用数据或重装rootfs；浏览器home不作清理|
|缺包状态|修复包刷新后`appInstalled=false`，恢复可安装入口|
|恢复与卸载|通过实际StoreController恢复安装；一次卸载返回Completed且`appInstalled=false`，随后重装返回Completed且`appInstalled=true`，错误字段为空；原有其他应用条目保持|
|实际程序|`/usr/bin/firefox`与pacman local的157.0-1记录恢复|
|实际打开|应用中心打开一次，出现单个Firefox空间窗口；PixelCopy为1600×1215，浏览器栏和语言欢迎页实际可见。`Command:TimedOut`仅表示长驻进程未退出，不单独作为出图证据|

本轮证据只留在忽略的`tmp/firefox-repair/`与`tmp/spatial-device-debug/`；Provider结果及PixelCopy设备缓存已按入口清理。Firefox窗口保留给用户使用，不新增测试profile或图片探针。Firefox原有内容沙箱/共享内存保护降低的适配保持，GPU、其他网页及完整浏览器功能不因本轮打开成功而扩大验证状态。

未证明：本次头显实际点击与最终空间合成、Firefox完整功能和Release。



本轮未构建或安装Release，也未运行Release smoke。

## Firefox 哔哩哔哩 HTML5 提示诊断

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0，Debug客户端1.0.6、Firefox 157.0-1、rootfs 20260815。HTML5提示的直接触发是AAC/Opus能力缺失，视频H.264声明仍可用；根因已定位并修复于SpatialStudio的PRoot信号兼容层，不修改Firefox、FFmpeg或网站检测。内容沙箱禁用提示是另一项仍保留的启动适配，不能将音频修复写为该限制已解除。

Firefox默认Linux音频在Utility进程解码，禁止Utility外音频。[默认偏好](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/modules/libpref/init/StaticPrefList.yaml)、[音频路由](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/ipc/RemoteMediaManagerChild.cpp)及[内容进程PDM](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/platforms/PDMFactory.cpp)表明media.allow-audio-non-utility=true可开放内容进程本地解码，不能描述为仅RDD回退。平台不再注入此偏好，当前用户默认profile中此前添加的确切true行已移除，其余偏好、标签页与数据保留。

### 两处PRoot根因与修复边界

1. PRoot将所有SYS_SECCOMP SIGSYS作为宿主拒绝处理，openat被返回ENOSYS。Firefox的[seccomp dispatcher](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/chromium/sandbox/linux/seccomp-bpf/trap.cc)却依靠带正数RET_DATA编号的SIGSYS调用文件broker；处理器未执行导致Utility的libmozavutil.so、libmozavcodec.so和libavcodec.so.63动态加载报Function not implemented。最小C程序在旧PRoot下同样handler次数0、errno=38，排除网站/包缺失判断。
2. 仅投递带编号信号仍不够。glibc fork/线程准备阶段会屏蔽信号；被屏蔽的宿主SIGSYS由Linux强制产生时，会清除已安装处理器并解除屏蔽，即使ptrace最后吞掉该信号也保留副作用。C fork子进程查询证实处理器变为SIG_DFL，第一次客户端陷阱杀死子进程；[Linux 6.12 force_sig_info_to_task](https://raw.githubusercontent.com/torvalds/linux/v6.12/kernel/signal.c)说明此行为。

[PRoot补丁0005](../../upstream/patches/proot/0005-deliver-tagged-seccomp-sigsys.patch)按[seccomp TRAP语义](https://man7.org/linux/man-pages/man2/seccomp.2.html)保留客户端siginfo、原始参数和内核的调用后PC，交由客户端处理器给出结果；跟踪成功rt_sigaction、fork/CLONE_SIGHAND、exec及SA_RESETHAND。仅对PRoot已吞掉且处理器丢失的陷阱，用原始内核ABI恢复处理器及原屏蔽位；无编号兼容和fake-root avoider保持，不移除过滤器或重执行被拒绝调用。恢复路径目前覆盖原生AArch64/x86_64及支持PTRACE_GET_SYSCALL_INFO的内核，不声称支持全部架构或所有过滤器。客户端自身的被屏蔽陷阱仍按内核规则终止。

此修复按信号来源和内核状态工作，无Firefox名称、网站、codec或窗口判断；使用同类带编号SIGSYS协议的其它应用可受益，但未证明所有应用、无编号客户端过滤器、多线程全部竞态或全部沙箱安全。内容沙箱、共享内存sealing、GPU及性能限制不能由本次信号回归消除。

### 验证与当前有效配置

|检查|证据与范围|
|---|---|
|主机回归|锁定PRoot源码及全部五个补丁，原生、PRoot加速与普通ptrace路径均通过父进程完成标记；覆盖原始参数、指定结果/errno、重复、fork/线程、无handler终止、被屏蔽客户端陷阱终止、无编号ENOSYS、fake-root结果、被屏蔽宿主陷阱后的处理器与屏蔽状态恢复|
|ARM64真机|相同七组检查全部PASS，PROOT_SECCOMP_SIGNAL_COMPLETE failed=0；无GUI探针|
|默认音频隔离|新临时profile显式allow-audio-non-utility=false、Utility enabled，内容沙箱未禁用；2秒H.264/AAC样本loadedmetadata/loadeddata/playing/ended，时间2秒、24帧、error=null；AAC/Opus与组合MP4声明probably、MSE=true|
|解码进程|Utility与RDD分别实际加载FFmpeg/FFVPX；该受控样本的内容进程未加载这两组解码库。默认路由禁止RDD音频和内容音频，结合实际AAC样本及Utility支持证据，证明Utility路径工作；不将RDD加载库误写为RDD音频|
|内容沙箱边界|前次用户默认profile在撤除内容沙箱参数后真实网页崩溃，最终恢复原有MOZ_DISABLE_CONTENT_SANDBOX=1；独立profile等级6成功的反例、共享内存崩溃根因及剩余SIGSYS见下节，不能将前次失败扩大为全部网页或PRoot必然不支持沙箱|
|最终网页|最终用户默认profile、原视频BV1fYay6gEVt：关闭网站登录弹层并单次点击播放后，同一Surface的两次间隔约54秒截图显示不同实际视频内容及进度推进，未出现HTML5不支持；沙箱禁用提示仍显示。当前profile无临时音频偏好，播放期间RDD与Utility均加载FFmpeg/FFVPX，进程环境只保留原content/shmem两项，不新增RDD/Utility禁用项；实际网页另有内容进程加载libmozavcodec，不凭库映射断言其承担AAC或所有内容解码均不存在；头显声音未验|
|构建/安装|全Gradle单测、assembleDebug及模块边界通过；PRoot改动后基础Debug smoke通过，最后两次仅启动元数据改动不重复完整矩阵。四次同签名Debug覆盖安装，rootfs/home/应用包保持，无卸载或清数据；最终APK SHA-256 4fb2950a209ddbe24f48a728434d4b42dd4ed146bafb0295ac198b16554c69b9|

媒体信号修复验证的Debug客户端1.0.6启动为/usr/bin/env MOZ_SHM_NO_SEALS=1 MOZ_DISABLE_CONTENT_SANDBOX=1 /usr/bin/firefox，RDD和Utility不新增禁用项，默认禁止Utility外音频。RootfsManager不生成spatialstudio.js，不写用户媒体偏好。PRoot产物BuildID为d75df8903e5d3ec024f34ac7eea1626a02ad87c5，补丁及未strip产物hash锁定于[版本清单](../../versions/manifest.json)；APK中的同BuildID产物经AGP strip后hash不同。构建缓存现按真实源码、补丁与依赖hash决定重建，避免修改C文件却打包旧PRoot。

本轮图片测试应用和完整窗口矩阵均0次；实际Firefox窗口验证两次，第一次检查撤除内容沙箱参数的边界失败，第二次使用最终配置。不同阶段的无GUI根因实验仅回答信号分发、fork/线程状态和默认音频解码问题，达到相应证据阈值后停止。临时脚本、profile、loopback服务与自建样本已清理；脱敏结果与实际网页PixelCopy留在忽略的tmp/firefox-root-cause/和tmp/spatial-device-debug/，不提交用户profile内容或机器枚举。

### 复现与Release未证明项

主机无GUI回归命令：

```bash
bash scripts/test-proot-seccomp-linux.sh
```

当前版本应用审核范围保持；新的PRoot修复没有补写应用完整矩阵、安全或GPU Gate通过。头显声音、硬解/GPU、长期播放、全部网站/codec、内容沙箱真实网页崩溃、sealing及正式Release仍未证明。本轮未构建或安装Release，后续实验仍使用Debug。

Android Release未在该范围验证，当前实验使用Debug。



## Firefox 共享内存崩溃根因与沙箱边界

2026-10-08，用户已授权按根因分析实施共享内存源码修复。范围为Firefox真实memfd只读交付，不扩展为完整namespace兼容；保持默认内容沙箱、真实系统调用结果和接收端安全检查。前次诊断的因果证据如下，源码整包构建与实际网页验证单独记录。

### 版本与已定位范围

Firefox 157.0-1、Arch ARM rootfs 20260815、Android 16/API 36、PICO OS 6.2.0。前次内容沙箱采样使用Debug客户端1.0.6与PRoot BuildID d75df8903e5d3ec024f34ac7eea1626a02ad87c5；本轮设备已被并行兼容复核更新为包含0006的Debug产物，实读PRoot BuildID a0259a06685b9919dc014bafbb6eb6e79c4a01bc。两种基线的退出信号不能合并归因；当前启动契约与审核状态按[兼容复核](application-compatibility-audit.md)及Phase 6.3维护。

本轮确认的是撤除MOZ_SHM_NO_SEALS后出现的共享内存IPC校验失败及SIGSEGV（signal 11）。前次保留该参数时出现的SIGSYS（signal 31）、前次用户默认profile的失败现场仍未取得触发syscall和实际崩溃栈，不能声称已由本次根因全部解释。

### 可复现的致命调用链

|证据层|实际结果|判断|
|---|---|---|
|原始配置Firefox|独立无界面profile，不设内容沙箱禁用或共享内存封印禁用；父进程记录read-only dup failed (权限不够); not using memfd|父进程的HaveMemfd检测退回POSIX共享内存|
|子进程校验|紧接着记录shm is shrinkable??和IPDL protocol error: Shared memory PlatformHandle is not safe to map；已观察的退出进程为Web Content，signal 11|子进程仍按memfd封印标准校验父进程提供的普通共享内存，触发IPC致命错误|
|过滤器时序|多个已观察崩溃内容进程Seccomp_filters=2；成功启用Firefox沙箱的进程为3|这些内容进程在第三层Firefox过滤器安装前已失败，不能解释为内容seccomp策略拒绝后正常杀进程|
|Guest最小系统调用|memfd_create flags=3或11成功；ftruncate 4096成功；/proc/self/fd/N只读重开返回EACCES（13）；F_ADD_SEALS大小封印成功，F_GET_SEALS分别为6或38；fstat大小4096|实际memfd和封印能力存在；失败的是只读重开权限，不能称内核不支持memfd或封印|
|普通共享内存对照|shm_open对应fd通过/proc/self/fd/N只读重开成功；F_GET_SEALS返回EINVAL（22）|普通后端能够工作，但不提供memfd封印；父、子进程使用不一致的能力判据|
|因果干预|仅在临时无界面Firefox及其子进程加载诊断库，让memfd_create一致返回ENOSYS，均选择既有POSIX后端；未设置MOZ_SHM_NO_SEALS或MOZ_DISABLE_CONTENT_SANDBOX；有效等级6、seccomp/TSYNC=true、user namespace=false|原来的共享内存校验错误及signal退出均未出现；同一B站视频time=21.73、652帧、paused=false、readyState=4、error=null。仍有SWGL默认帧缓冲映射错误，不作为真实图形/GPU通过|

[Firefox 157.0 SharedMemoryPlatform_posix.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/SharedMemoryPlatform_posix.cpp)的HaveMemfd只在父/GPU进程验证DupReadOnly；该函数通过/proc/self/fd重新打开只读fd，源码明确指出Android SELinux可能拒绝。父进程检测失败后使用shm_open，子进程未执行相同重开检测而仍认为MemfdCanSeal成立；IsSafeToMap因接收到的普通fd缺少F_SEAL_SHRINK返回false。[SharedMemoryHandle.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/SharedMemoryHandle.cpp)的FromMessageReader据此调用FatalError；[ProtocolUtils.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/ProtocolUtils.cpp)在子进程执行MOZ_CRASH_UNSAFE。此处是由实际日志与锁定源码还原的触发链，不是取得了core/minidump的现场栈。

归因是Firefox共享内存能力判据与Android宿主权限边界的兼容缺陷；PRoot没有把这里的真实memfd替换为成功支持封印的假对象。锁定PRoot的proc路径处理保留/proc/PID/fd魔术链接，最小调用也实际获得可查询封印的memfd。只读重开EACCES与Firefox上游描述的Android SELinux限制吻合；本轮可访问的Android日志未提供对应AVC，因此具体拒绝的SELinux规则仍属于推断，不以它作为已经实测的策略结论。namespace可用性与这条失败链分别评估。

### 可解决性与保护要求

|目标|证据与可行路线|尚未证明|
|---|---|---|
|消除这条IPC崩溃|一致备用后端干预证明后端判据是原因；实施选择保留memfd，以强制写入封印替代被拒绝的只读重开，父子仍遵循相同大小封印判据|完整Firefox整包及真实网页待验证；临时ENOSYS库不能作为产品修复|
|保留真实封印保护|内核封印原语及下述主机/ARM64跨进程安全合同已通过；交付前检查实际FD模式并验证全部必需封印，不依赖forkserver继承的全局模式|可信生产者原有可写映射属于上游合同；不能声称任意进程的旧映射均被撤销或整体沙箱攻击面已经审计|
|原生namespace完整隔离|旧PRoot模拟unshare/setns成功及剥离CLONE_NEW*不能证明隔离；当前0006撤回假成功，Firefox仍报告user namespace=false|宿主内核配置、真实应用UID权限及SELinux边界未在本轮完整核验；不能通过伪造成功或降低安全校验完成此目标|
|剩余SIGSYS|旧无界面日志至少能确认一次Utility进程在解码器初始化后因signal 31退出；旧独立GUI样本也有两条signal 31，新GUI样本未复现|缺少实际syscall、si_errno、信号屏蔽状态及栈，未定位为同一根因，也不能再归为仅图形路径；当前一次不复现不等于修复|

[F_ADD_SEALS/F_GET_SEALS文档](https://man7.org/linux/man-pages/man2/F_ADD_SEALS.2const.html)说明封印由内核对同一inode的所有fd执行；F_SEAL_FUTURE_WRITE禁止后续write与新共享可写映射，允许已有映射继续写。备用POSIX后端没有同样的大小封印保证；关闭封印、返回假成功、宽松接收缺少封印的fd或全局禁用memfd均不作为保持保护的最终方案。用户已授权实施下述写入封印路径；namespace隔离和整体沙箱安全仍分别评估，不以提示消失或视频成功替代安全证明。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不伪造重开权限，以真实内核封印保护句柄 | 只读重开被拒，内核封印及其写入约束实测可用 |
| PRoot | 不改：沿用真实系统调用结果与信号修复 | 当前构建返回真实memfd及封印结果，未制造本次后端差异 |
| Linux公共环境 | 不改：不注入全局共享内存替代库 | 普通fd与库加载可用，后端差异来自浏览器角色判据 |
| 共享平台 | 不改：保留窗口、GPU与包事务职责 | 崩溃发生在IPC句柄校验，尚未进入实际窗口验证 |
| 应用自身 | 修复：以强制写入封印交付只读memfd | 父子能力判据不一致触发拒绝，接收检查应保留 |

### 源码修复实施状态

[Firefox 157.0-2补丁](../../AppCenterServer/apps/firefox/patches/README.md)在只读重开失败时先验证内核强制写入封印，再保留memfd能力；复制句柄留在FreezableHandle内，Freeze按句柄实际访问模式选择保护，避免forkserver继承全局模式的初始化次序依赖；必须成功添加并读回F_SEAL_FUTURE_WRITE、F_SEAL_SHRINK、F_SEAL_GROW、F_SEAL_SEAL才允许交付。普通Linux原只读重开路径保持，IsSafeToMap没有放宽。完整源码、补丁及构建脚本锁定，完整程序与签名整包已构建，发布目录及客户端1.0.8生成完成；Debug客户端1.0.8及Firefox整包已部署，未修改用户profile；实际网页由用户手动确认。

主机和ARM64 Debug Guest的同一[安全合同测试](../../AppCenterServer/apps/firefox/tests/memfd-readonly.cpp)均PASS：flags=3/11、接收进程在生产者创建映射前启动、SCM_RIGHTS传递及接收端再次复制；pwrite、扩缩容、打洞、新建共享可写mmap均EPERM，只读映射mprotect提升写权限EACCES，私有映射不能改变共享数据，已有可信生产者映射仍可写。不能添加封印的memfd、注入F_ADD_SEALS失败与F_GET_SEALS失败均拒绝。该测试检查共享内存交付契约，不证明任意进程不能继承旧可写映射或全部Firefox沙箱攻击面已经审计。

本轮真机实读PRoot BuildID ed461a5462b78de74d04a7a151d8f54e741ede14，包含并行兼容复核的0007真实memfd结果修复；没有把前次a025基线与本轮产物混为同一构建。当前实际网页、旧SIGSYS、头显声音/GPU和Release仍待确认；本轮安装核验新增GUI窗口0个，完整矩阵0次，安全测试一次即停止，用户接手播放测试。

### 交付制品与部署状态

当前Firefox157.0-2完整源码构建签名包大小79411068字节，SHA-256为4e512914b0b4b07fd9b9bb3a41b935d21351e2a0e2f74b7a3487166f3db15e2a；原包Arch验签、新包项目验签，完整资源树及厂商入口保留。封印适配及跨进程保护检查已通过，libxul摘要508a1b6ed393310da65cc291b23e4c52253c85d0998a775a0113cecaab5fb86c；这些结果不代表网页或媒体通过。

当前客户端1.0.13、供给glycin-owner-r8-20261008、Glycin2.1.5-8与入口包2.0.5-8正常PackageService签名事务Completed，reindexFailed=false，rootfs/home保留。最终Debug APK摘要及共享库实际文件核验见[公共运行边界](#公共隔离解码与运行边界)。Windows回环至WSL通过既有标准device.py建立USB反向，透传原HTTP/TLS；临时Guest FIFO连接已撤回并清理，不作为产品依赖。一次下载在243728384/563085927字节后ProtocolException，标准Range续传后完整摘要、签名及安装通过；断线根因尚未确证，不宣称转发长期稳定。转发仅记录目标端口、关闭原因、错误码和双向字节数，不记录URL或正文。

最终正常入口Firefox已越过GTK公共图标断言并显示浏览器工具栏，但新标签内容为空、多个子进程SIGSYS、调用99及VideoBridge IPC异常关闭，详见[多应用现场](#多应用启动失败的现场区分)。启动图标故障已解决；SIGSYS、网页、媒体、完整保护等价仍开放，Firefox不标可用。已结束本次失败验证并关闭自有窗口，不自动停用内容保护或强行进入播放测试。

正常开发连接使用以下入口；安装Debug须按本轮改动执行，不因文档读取而重跑。

```bash
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
```

Android Release未在该范围验证，当前实验使用Debug。



### 复现、验证预算与清理

在已运行的Debug Guest终端中，下面命令使用独立临时profile且保持产品与用户配置；原始配置错误可以在about:blank启动阶段出现，无需联网或反复打开B站。12秒timeout及5秒强制退出边界用于限制Firefox自动重建崩溃子进程。结束后仅删除本命令建立的profile。

```bash
mkdir -p /tmp/spatial-firefox-shm-diag
timeout --signal=TERM --kill-after=5s 12s /usr/bin/env -u MOZ_SHM_NO_SEALS -u MOZ_DISABLE_CONTENT_SANDBOX MOZ_LOG=SharedMemory:5 MOZ_SANDBOX_LOGGING=1 /usr/bin/firefox --headless --no-remote --profile /tmp/spatial-firefox-shm-diag about:blank
rm -rf /tmp/spatial-firefox-shm-diag
```

本轮完整矩阵0次、图片测试应用0次、自有图形Firefox窗口1轮（播放21.55秒、647帧，等级6，保留MOZ_SHM_NO_SEALS，仅证明该诊断配置）、无界面Firefox3个不同采样条件；最小C探针先确认调用返回值，再补封印约束和普通fd对照，各1次。原始配置自动化在崩溃后未返回结果文件，已保存其致命日志，并用无自动化、只开about:blank的SharedMemory日志定位；不将自动化超时算作另一个已定位产品缺陷。子进程多次自动重建属于同一Firefox采样中的失败行为，不是Agent重复创建测试窗口。因果干预与原语证据达到停止线后停止补测。

只终止本轮自有进程，临时profile、诊断库/源码、编译物和设备脚本精确清理；脱敏结果留在忽略的tmp/firefox-crash-deep/。本轮没有修改用户profile、清数据、重启PRoot或安装APK。头显音频、实际GPU/空间合成、长稳、旧SIGSYS、原配置完整隔离及源码修复均未证明；本轮未产生新的Release制品，后续实验使用Debug，头显验收仍由用户完成。

## 离线与应用供给

foot由APK离线资产提供，额外应用由本地签名目录及独立HTTPS文件服务提供固定版本。
当前服务与应用版本见下方对应供给记录；共享入口规则包随客户端版本锁定。
管理员确认十一个下载入口及内置foot可用，Firefox 157.0-1与QQ 3.2.34-53644完成可用性确认；自动矩阵、GPU/安全/性能
和Android Release按实际范围分别维护。当前版本、安装与图标证据见
[应用中心验收](appcenter-direct-links-validation-20261004.md)。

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

## 容器关闭与未保存文档

2026-10-05，PICO Swan / Android16 API36 / OS6.2.0，固件构建20260929123621，
冻结Spatial BOM 6.0.0。供给`note-apps-catalog-20261004`：Mousepad 0.7.0-1、
LibreOffice fresh 26.8.0-2。通用关闭方案已接入Debug，P6-003按管理员决定完成当前阶段任务；本节实际交互证据与Release未证明项分别保留。

### 当前关闭契约

- 正常关闭及默认Back只发`xdg_toplevel.close`，保留父模型、Surface、输入与client；
  保存、文件选择或取消交互没有强退倒计时。正常退出由guest销毁窗口后收敛资源。
- PICO系统叉号在本固件绕过finish/Back，不能由onDestroy否决原容器销毁。Host先detach
  旧Surface并保留同一Linux窗口，发正常close；700ms后若guest仍在，新建一次容器。
  稳定WindowId、进程、父子关系和中央透明frame/小圆角保留，generation隔离旧端点回调。
  普通客户端已退出时取消重建，不因每次正常关闭闪回窗口。
- 新端点等待Surface没有退出期限。休眠/后台期间显示未就绪不能授权丢弃未保存文档。
  SDK创建失败或尚未就绪的端点再次销毁只记录失败、保留文档，不自动循环；运行列表
  “显示窗口”允许显式重试。恢复不承诺原容器或空间位置保持。
- 运行列表独立“强制退出”要求确认整个实例、其它窗口及未保存内容的影响；不发正常
  close。native从已校验同UID的Wayland socket取得`SO_PEERPIDFD`，TERM并断开client，
  两秒后仍活才KILL，以pidfd poll确认真实退出；待退出身份独立于模型和关闭票。
  无pidfd时只可回退supervisor已登记launchId，不按应用名或数值PID猜进程。
- 全部Linux应用共用此流程；正常关闭一份Office文档不能终止同实例其它文档。

### Debug真机证据

同签名覆盖安装保留app数据、rootfs/home。只编辑本轮临时文档，用户已有文档不用于
自动强退实验；Thunar/imv等其它窗口保留至覆盖安装重启会话。Release未安装。

|场景|已验证范围|未证明范围|
|---|---|---|
|Mousepad容器丢失后重新承载|两次同WindowId、同peer恢复，旧容器销毁至新Surface约767/802ms；实际PixelCopy显示保存提示|最终空间位置与连续高频关闭|
|Mousepad保存交互|实际点击取消可回编辑器；再次关闭可重现提示；Save进入真实GTK文件选择，等待超50秒仍在；取消选择可回编辑器；Don't Save正常退出|文件落盘复验待完成|
|Writer容器丢失|同WindowId、同peer恢复约761ms，正文及Save Document提示实际出图，Debug点击Cancel返回|ODT保存、共享文档与首次重启复验待完成|
|用户实际PICO系统叉号|用户确认Writer和Mousepad均先消失约一秒、随后重新出现保存提示|回复未明确确认实体鼠标保存/取消按钮，不能将出图写为完整交互验收|
|受信任进程身份|真机Linux6.12内核日志`client_process_identity.pidfd=true`；主机真实Unix socket子进程身份、SIGKILL与退出测试通过|其它设备不在本次验证范围|
|暂时没有Surface|主机generation/显式重试/终态竞态单测通过；没有Surface的等待不会在产品中转为强退|最新APK未补测休眠→唤醒交互|

JVM两构建类型单测、模块边界及窗口契约检查通过，非Android依赖Rust workspace测试
通过。按用户要求暂停设备补测、不扩展异常场景；最新Debug完整smoke及文件保存尚未
完成。基础smoke已通过rootfs/overlay、
API36/arm64与Debug入口。测试程序临时文件/隔离Office profile在验证结束后清理，
私有日志和PixelCopy仅留项目tmp，不提交正文或机器身份。

### 复验入口与边界

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 scripts/device_debug.py windows
python3 scripts/device_debug.py capture --window-id <本轮临时文档窗口ID>
```

正常交互从运行列表“请求关闭”或应用内关闭进入；系统X需在头显实际点击。仅用临时
文档验证保存/不保存/取消、两级文件选择与等待、共享实例的一窗正常退出、明确强退及
同会话首次重启。静态smoke不覆盖这些交互，也不证明空间位置或最终实体鼠标体验。
Android Release不在该验证范围，当前实验使用Debug。
P6-003按管理员决定已完成当前阶段任务；逐款应用审核独立维护，本节不证明完整Office发布验收。

资料于2026-10-05通过Linux HTTPS核对：PICO中文llms索引声明OS6.1语料；
[容器生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)、
[打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
及本地6.0.0 AAR没有确认可取消系统关闭的前置接口；真机OS6.2实际叉号走销毁通知。
[Android onDestroy](https://developer.android.com/reference/android/app/Activity#onDestroy())是清理通知；
[xdg-shell](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)
允许close后询问保存或忽略，没有独立保存/取消回执。
[Linux6.6 socket UAPI](https://raw.githubusercontent.com/torvalds/linux/v6.6/include/uapi/asm-generic/socket.h)
定义SO_PEERPIDFD，目标内核实际支持与权限以真机日志/信号和退出证据判断。

## 整体界面缩放与首窗尺寸上限

2026-10-07：设置“常规 → 文字大小”提供大150%/中125%/小100%，统一放大
文字、图标、按钮、侧栏和自然窗口。普通root首窗外沿上限小880×600dp、
中1100×750dp、大1320×900dp，管理主窗口仍为880×600dp。Host读取LAUNCHER
小档基准、运行时Spatial density及中央child frame，经启动JSON传递小档内容预算与
initialWindowTransparentEdgePx单侧frame；UiScale先放大外沿再扣除固定frame并
转换为逻辑configure。当前density2、每侧12dp frame，三档外沿上限
1760×1200/2200×1500/2640×1800px，内容预算1712×1152/2152×1452/2592×1752px。
之后可以手动扩大；client min/max和固定窗口要求优先，不用限幅裁切固定对话框。
基准是声明的默认尺寸，不跟随用户手动改大的主窗口。文档格式、系统IME和PICO外框
独立；无倍率修订字段的旧MEDIUM150%迁为LARGE150%，旧EXTRA_LARGE也读取为大，
新设置写入linux.uiScaleRevision=2，偏好保留未知字段。退出应用进程重开后消费设置。

2026-10-06重启功能证据的Debug APK SHA-256
`449d9d2799e7557e69da2d64bd221e62980938a4a53dac27b4ba797eb02130f0`。
`assembleDebug testDebugUnitTest checkModuleBoundaries`通过：351项JVM无失败/错误/跳过；
window-model 61项、StopBarrier 7项通过；窗口共同frame契约静态检查通过。APK包含并行
会话的关闭/恢复实现，本轮验证不作为那些功能的独立验收。基础Debug smoke全部8项、18.2秒通过，
rootfs/overlay READY，同签名覆盖安装，未清app/rootfs/home。完整矩阵本轮未重跑，
上次EGL映射/进程退出失败保持开放。
Android16/API36、PICO OS6.2.0、arm64-only、rootfs20260815、GPU_PROVISION_REV8；
GTK3 `1:3.24.52-1`、LibreOffice `26.8.0-2`、foot `1.28.0-2`、Chromium `153.0.8010.36-1`。

当前固件的预装应用对照只检查安装清单及实际Window尺寸，未检查私人浏览内容或改系统设置：

|应用|版本|声明的默认尺寸|有效Android窗口frame(px)|
|---|---|---|---|
|系统浏览器|5.0.0|1440×896dp|主面板2880×1792，另有2880×148顶栏|
|文件管理器|1.0.0|960×600dp|1920×1200|
|系统设置|6.0.0|旧size/minsize/maxsize 1800×1200|两个面板1320×1200与480×1200|
|SpatialStudio应用管理中心|当前Debug|880×600dp|1760×1200|

系统应用没有统一的默认尺寸。产品按用户指定的本项目主窗口参考，预装浏览器不再作为
预算定义。dp是官方尺寸声明机制；官方索引声明OS6.1，冻结BOM6.0.0。面板设计dp由
系统映射为距离无关的角度单位dmm，Automatic当前等同Dynamic，推远时增大实际尺寸以
维持近似固定FOV；Fixed才固定世界物理大小。项目launcher和Linux容器均未覆写
Automatic，本轮未引入SDK接口或改变空间摆放。实际推拉角视场、清晰度及舒适度仍需
头显在相同距离/朝向比较，Surface像素不能证明最终空间合成。资料见
[PICO面板单位](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_单位.md)。

### 按字号放大的首窗上限

2026-10-07，PICO Swan / Android16/API36 / OS6.2.0，clientVersion1.0.5、
Spatial density2、单侧透明frame24px。最终Debug APK SHA-256
`4facee95d9703ab94fa72b72751b2d03a65d01d3e9f1809f1c60368d0cd9f868`。
`assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries`通过：
447项JVM无失败/错误/跳过；window-model63项通过，覆盖三档外沿、frame开/关、
不同density、自然比例及client最小/固定尺寸。APK包含工作区并行实现，不能将本轮范围
扩大为那些功能的独立验收。首窗三档实测来自同实现的前序Debug
`da32e5c0dce2c09f92f6f9586631fcfeff578e259c20313065fa172ed7a6aaf9`；
最终APK另修复Activity重建时重新读取旧Intent初始尺寸的问题。

公共launcher逐档启动独立foot，使用`--window-size-pixels=2400x1600`保证自然窗口
触发首窗限幅；不修改用户foot配置。DebugProvider只读取当前有效Surface。

|字号|外沿上限(dp)|内容上限(px)|实际内容(px)|实际外沿(px)|
|---|---|---|---|---|
|小100%|880×600|1712×1152|1712×1132|1760×1180|
|中125%|1100×750|2152×1452|2151×1423|2199×1471|
|大150%|1320×900|2592×1752|2592×1713|2640×1761|

foot按字符网格取整，三档除以各自倍率后的布局空间均不小于小档。应用自然尺寸小于
上限时不强制填满；这里只改变普通root首次configure建议，不重写xdg永久min/max。
管理主窗口仍880×600dp。最终APK的小档foot手动请求3000×2000px后，真实Surface为
3000×2000；Activity/Surface重建和同tag显示后仍为3000×2000，windowId与peer保留。
重建读取Host按WindowId/generation保存的当前尺寸，实际Surface变化同步更新快照；
不再回到旧Intent中的1712×1132首窗。PixelCopy检查3000×2000实际像素，终端标题、
测试行、光标及四角正常；这不能证明PICO最终光学合成。
测试只关闭本轮空白终端；三档与重建检查结束均恢复原MEDIUM125%偏好。
证据位于`tmp/font-window-cap/`及`tmp/spatial-device-debug/20261007-014134-267168-capture/`。

本轮因设备已换成Release，按根约定的Debug验证授权卸载并重装Debug，清除了app数据、
rootfs和Linux home。rootfs/guest-base overlay已重装并验证READY20260815；Vulkan loader
及GPU_PROVISION_REV8标记已恢复。旧home/设置备份未回写。GIMP3.2.6-2经现有签名合集
重新安装，事务Completed、appInstalled=true。完整Debug回归186.3秒、51/54通过；Vulkan/Turnip与EGL/Zink
均实际Mesa26.2.2/L1，EGL确定性中心像素、正常关闭无升级、限时窗口收敛三项失败，
矩阵结束后当前Surface列表为空。方向/自主resize/多窗口/parent/popup/subsurface、
强退进程退出和单次开闭循环均通过。不把尺寸专项扩大为完整GPU Gate或所有旧应用/
个人文件已恢复。完整报告为`tmp/smoke-device-20261007-014146/report.md`。
收尾时并行工作已覆盖为Debug `8fbb13b4df1a5eaa401d3d164f1462525f3654c9cdad6fa3e568b45d66e0a522`，
静态确认包含新首窗预算字段与当前尺寸入口；上述完整回归和重建像素仅证明固定的
`4facee95…`测试APK，不扩大为后续APK的独立验收。

2026-10-07补查管理员“打开时仍为880×600dp”的反馈：设备安装包仍为上述
`8fbb13b4…`，应用中心返回clientVersion1.0.6，检查时偏好为MEDIUM125%。
未覆盖安装APK、未重启会话、未修改字号偏好，保留已有Remmina与Moonlight窗口。
同一安装包上的实际GIMP3.2.6-2结果如下：

|启动路径|实际倍率|Surface内容(px)|含透明frame的外沿(px/dp)|
|---|---|---|---|
|应用中心正式打开路径，使用当前中档偏好|1.25|2151×1219|2199×1267 / 1099.5×633.5|
|公共launcher启动独立GIMP，进程环境显式指定150%|1.5|2592×1469|2640×1517 / 1320×758.5|

两次均核对当前Surface、native的`window_ui_scale`与Host的`container_opened`，
并查看PixelCopy：GIMP欢迎界面、工具栏、侧栏和四角正常。外沿宽度已随倍率放大，
高度按自然窗口比例保留，未强制填满750/900dp上限。大档检查只证明新进程采用150%
后的限幅链，不等于已复验用户在设置中选大并重启的操作；未新建或保存画布。
两个本轮空白GIMP实例均正常关闭，原用户窗口和MEDIUM偏好保留。
证据位于`tmp/window-cap-followup/`与本轮`tmp/spatial-device-debug/`。
管理员随后明确确认“现在比例已经正常”；按当前实际使用确认记录，不推断前一次
880×600dp反馈的根因，也不扩大为全部档位、画布工作流或所有应用验收。管理主窗口
保持880×600dp，已启动进程的倍率不会随偏好热切换。Release未补验。

复现构建、安装与完整Debug矩阵：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
bash scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release换签会卸载重装并清除app数据/rootfs/home，须重新准备离线环境和应用。
Release smoke只核对targetSdk/ABI、无probe receiver、非DEBUGGABLE等静态项；不覆盖
头显三档尺寸舒适度、实体拖动/远近清晰度或输入；这些属于平台尺寸策略的独立验收。

主窗口预算的foot证据来自前序Debug
`82d53f7abe45379a0a82b4f03106985c70d034efff9696fd040cd8958eb91d5b`的200%倍率，
公共launcher首窗Surface1712×1048，
实际容器1760×1096，宽度符合主窗口外沿预算、保留自然长宽比例；PixelCopy确认标题、
终端文字及四角正常。随后经同一Host resize入口扩大至2200×1400，Surface实际跟随，
没有重新套用首窗上限。测试只操作本轮空白终端，不输入私人内容。

|属性|定义者|传输|每个消费者|恢复/清理|实际证据|
|---|---|---|---|---|---|
|界面倍率|GuestFontSize及持久偏好|公共launcher环境快照→同UID Wayland peer，有界读取单字段|UiScale；Host请求尺寸/min/max；renderer树及popup/subsurface；pointer/finger轴逆变换；IME锚点正变换|root parent共用倍率，Surface重建保留，真正关闭清理|前序GTK/Thunar/Chromium像素及点击；当前foot125%|
|高清buffer密度|当前会话最高需求向上取整1或2|wl_output整数scale与物理mode同步|GTK/Chromium原生buffer及Smithay采样|会话内只升不降，逻辑桌面1920×1080，分窗呈现比例独立|前序GTK bufferScale2；当前1.25尺寸正确；前序1.5和小档尺寸正确|
|首窗上限|Host小档默认dp、实际density与单侧frame；UiScale按字号放大外沿|启动JSON initialWindowMaxWidth/Height及initialWindowTransparentEdgePx→第一次OpenContainerRequested→逻辑configure及物理Host请求|UiScale按自然比例限幅；应用布局；中央frame/圆角、Host实际Surface|预算不设永久max、不用于嵌入child；Activity重建使用当前尺寸，Surface变化更新快照；后续resize不重套首窗策略|2026-10-07 foot三档尺寸及3000×2000 resize/重建/显示；frame开/关及density变更的主机预算测试|

以下三档及应用对照像素来自2026-10-05先行Debug
`f5dadd5f5d8cd3af25598ceb1e9964341117ddcda3e456fb978d768f07b9297b`，当时首窗内容
预算1805×1026；只能证明倍率链，不能作为当前首窗尺寸。通用缩放机制保留，当前档位改为100/125/150%；这些旧截图不能证明2026-10-07按字号放大的首窗上限。
Writer1742×1026空白profile画面来自Debug
`6ed80f2d2be130659c54cf73991e1944fc2ba0d60ce72d4c5d5c9e3f0a8114cf`；
菜单来自Debug `21c100f1182cdba9d4ab6b44ba1f775c80a7f9b1517fecb883754918ea99aa46`：
popup按实际root可见区域及多级parent坐标由Smithay执行flip→slide→resize，实测configure
逻辑320×513、位置0×0并出现GTK滚动控件；尾项滚动操作仍需头显复验。

实际PixelCopy逐个定位当前进程持有的精确windowId，检查画面后才注入控件点击。
受控GTK3布局中的侧栏逻辑宽度均为200，三档实际像素如下；未修改应用字体或CSS字号：

|档位|Surface(px)|侧栏宽度(px)|
|---|---|---|
|小100%|900×657|200|
|前序中150%（当前大档倍率）|1350×986|300|
|前序大200%（当前无此档）|1404×1026|400|

小档在同会话输出密度2下仍保留原布局比例。大档初始configure触发自然内容重排，四角和
控件未出现非等比拉伸。Thunar独立配置中侧栏小档约170px、大档约340px，设备标签完整，
标题、菜单、按钮及图标同步放大。按大档截图点击“File System”后，路径变为`/`并正确选中。
经同一Host resize入口放大至2200×1300后，图标重新排列，侧栏仍340px，无初始上限钳制。
这些PixelCopy证明Surface像素与一次输入命中，不能替代头显最终合成和物理拖动体验。

Chromium使用独立临时profile和本地测试页，不添加force-device-scale-factor。大档实际
Surface1000×1026，标签/地址栏和页面按钮同步放大；160×40 CSS像素按钮呈现320×80，
点击后文字由“Input test”变为“Clicked”。已有GPU初始化失败/L0限制仍存在，不能据缩放
截图提高浏览器的产品审核级别。Writer独立空白profile启动尺寸1742×1026，实际截图确认标题/菜单/工具栏/状态文字和图标同倍率；文档仍12pt、100%缩放，格式未被设置改写。

### 保存确认后立即重启

文字大小页面单独提供“重启应用”。弹窗提示保存文档并结束后台任务，确认按钮为
“确认重启”；取消不会执行任何退出。设置保存锁同步取得，重启等待写入完成，
写入失败不退出；重启期间禁用设置/启动，包维护事务或rootfs/provision受保护写入忙时拒绝。
确认令牌一次性消费，旧令牌、重复确认不会触发额外重启，不持久化或自动重试。

使用现有RuntimeSupervisor独占停止入口，确认已保存时传递discardWindows=true，允许
尚有窗口角色的会话进入StopBarrier；普通停止仍要求空角色，不改变应用正常关闭的保存等待。
必须观察PRoot真实退出并完成compositor清理，再关闭全部Linux/终端及Host媒体容器。
最后使用Android makeRestartActivityTask重新创建默认launcher，等待新的Activity绑定成功。
Android Application进程可保留，Linux会话和主界面重新创建；不自动重开旧应用，不清rootfs/home。

当前APK真机通过Debug-only provider触发同一生产工作流：

- 中125%已保存；空白foot、独立sleep后台任务和可接受的MP4媒体窗口同时存在。
- 取消后foot和sleep仍存活，旧确认令牌不能启动；再次请求确认及重复确认仅执行一次重启。
- 结果FINISHED/RESTARTED；两个旧guest PID消失，nativeObservation=EMPTY，Linux注册窗口0，
  dumpsys仅保留新launcher实例，旧Linux与媒体Activity均退出；INFO app_restart仅一组started/ok。
- 重启后仍为MEDIUM125%，重新启动foot得到新peer，Surface有效1588×973，实际PixelCopy确认
  标题、正文及四角正常（1588×973截图SHA-256
  `0a9e7ed0b9a014fc0320b51612d2d2c6e638757a7576ce0ac6ddfa93cdaa7beb`）。
  旧应用未自动恢复；此后正常关闭本轮空白终端。

此验证覆盖真正的生产停止/容器关闭/launcher重建链，未通过头显实点弹窗，不能证明弹窗
位置、清晰度和按钮物理命中。失败/忙、保存等待及重复请求有JVM测试；未人为中断rootfs
安装来做破坏性真机实验。资料为[Android重建任务入口](https://developer.android.com/reference/android/content/Intent#makeRestartActivityTask(android.content.ComponentName))及
[PICO打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)；
官方索引OS6.1、项目冻结BOM6.0.0与真机OS6.2的验证范围分别记录，不引入SDK升级。

上述2026-10-05版本完整矩阵在Vulkan L1/中心像素/Mesa26.2.2/正常关闭通过后，EGL窗口虽然创建但未取得
有效Surface，最终Android进程退出、后续service被背景限制拒绝；原版重复同类失败。
系统exit-info记录UNKNOWN/status0、缓存态，无唯一崩溃/外部操作根因，不能归因字体、
不能宣称本轮完整G3/G5通过。明确diagnostic=true后native记录managed=false/scale1、
首窗1920×1080，仍出现该失败，普通首窗政策不是完整解释。当前版本完整矩阵尚未
跑通；P6-011保留开放，与另一会话关闭/恢复验证分别核实。
缩放后popup/parent、重建、连续输入、IME锚点与物理拖放
完整矩阵仍须单列，既有scale1底座通过不能替代三档的所有工具包。P6-013保持进行中，
设置页及舒适度仍待用户头显操作；Release未构建、安装或运行。

前序guest临时源码/ELF及独立profile已从`/tmp/ui-scale-validation`和
`/tmp/font-three-browser`删除。本轮空白foot及自建MP4媒体窗口均已关闭，
自建媒体测试目录和临时调用/测试可执行文件已清理；未改用户文档或浏览器配置。系统应用对照只启动原有Activity、读取
尺寸；本地APK副本已删除。当前APK、重启/进程/Activity证据在`tmp/ui-restart/`，系统对照在
`tmp/system-window-reference/`，像素证据在
`tmp/ui-layout-scale/`及`tmp/spatial-device-debug/`，不提交私有图片/log。没有清app数据。

复验（仓库根，先保存文档）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
```

在设置选大150%/中125%/小100%后，点击旁边“重启应用”：先取消确认核对窗口保留，
再保存全部工作并点“已全部保存，重启”，检查全部旧窗口退出、应用中心重开和设置保留。
随后重新开Thunar、Writer、Chromium和终端：检查侧栏/图标/菜单
同步变化、首次窗口不超过参考范围（client固定/最小尺寸除外），再手动扩大并检查点击。
当前实验使用Debug；脚本不覆盖头显大小、清晰度、物理点击/拖动和IME观感。

资料核对（2026-10-05）：[GTK3.24.52 Wayland窗口](https://github.com/GNOME/gtk/blob/3.24.52/gdk/wayland/gdkwindow-wayland.c)
确认整数buffer scale与逻辑坐标分离；Chromium来源及机制见
[界面设计](application-management-and-terminal.md#整体界面大小与首窗尺寸)。
[PICO官方窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)
区分初始尺寸与永久resize边界；索引声明OS6.1、冻结BOM6.0.0，设备实际OS6.2，接口语义
不能冒称当前固件全范围验证。本轮未引入新SDK API。popup约束同时核对固定Smithay源码
`PositionerState::get_unconstrained_geometry`和`get_popup_toplevel_coords`；
[上游xdg-shell规范](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)
网页访问受防护拒绝，当前实现以项目锁定的上游代码/API和真机菜单验证为依据。

## 文件剪贴板触发的 ANR

2026-10-06：用户报告打开任意Linux窗口即无法点击，随后SpatialStudio无响应；确认此前
在设备上复制过文件。实际安装APK为上一轮Debug SHA-256
`449d9d2799e7557e69da2d64bd221e62980938a4a53dac27b4ba797eb02130f0`，两次系统
ANR分别发生于设备时间00:44:41与00:45:19，LaunchActivity及LinuxContainerActivity均
输入派发超时。DropBox保存的两份应用主线程栈均为
`onWindowFocusChanged → offerAndroidClipboard → ClipData.Item.coerceToText → StringBuilder.append → AllocateInternalWithGc`，
出现134250504/268501000字节分配失败、256MiB堆上限及数秒阻塞GC；不是只依据窗口看似
无响应推断。native compositor线程当时在epoll等待，没有出现在主线程阻塞链。

直接触发路径为Android→Linux剪贴板同步在UI焦点回调中转换文件URI。
[Android官方ClipData.Item](https://developer.android.com/reference/android/content/ClipData.Item#coerceToText(android.content.Context))
说明coerceToText会尝试打开URI提供者的文本流并读入String，不是仅返回已经携带的文字。
该调用自提交`204ef94`（2026-08-21）存在；本轮字体/重启提交没有引入此调用，前一轮
交付版本仍包含此缺陷。没有读取或记录用户剪贴板/文件正文、具体URI或私有文件大小；
具体文件的提供者转换实现未单独分析。两次ANR直接栈证据不能排除其它独立稳定性问题。

修复统一ClipboardBridge：只接受首项inline text，跳过Linux origin、空值、URI-only与
Intent-only，不调用coerceToText、不解引用文件、不把URI路径当文字。最多64KiB UTF-8，
先检查CharSequence长度再toString，随后检查有界UTF-8字节数，超限整体拒绝；系统
剪贴板不清空、不替换。文件传输继续使用既有文件授权/标准拖放，与文字剪贴板分别处理。

修复APK SHA-256 `42a450cb6a690ef94950bb6a269a4471356d4c91d3644692b2c8d27330f0b26d`，
`assembleDebug testDebugUnitTest checkModuleBoundaries`通过，354项JVM无失败/错误/跳过，
共同窗口frame检查通过。同签名覆盖安装，未清app/rootfs/home；已核对设备实际包hash。
Debug-only clipboard_contract通过6项真实ClipData测试：普通中文、URI-only、声明text/plain
但只有URI、Intent-only、Linux origin和超限文字。方法不修改系统剪贴板，只输出类型/数量/
inline长度/是否接受；主机另外验证超限CharSequence未发生正文访问/复制，以及中文/emoji
UTF-8边界。实际终端Surface1588×973与Mousepad空白页783×641有效，逐一查看PixelCopy，
确认标题/正文/四角正常；新终端与Mousepad窗口保留供用户原文件复制后实体操作复验。
基础Debug smoke 8项、17.8秒通过；完整smoke尝试在已绑定socket、RUNNING与GPU资产
校验后，首个Vulkan探针启动被系统以background UID拒绝，27.3秒退出。系统记录相应
Android进程UNKNOWN/status0、importance400，无ANR trace，完整矩阵保持失败；不能
将这项既有生命周期问题归因剪贴板或宣称G3/G5全绿。

当前设备clipboard查询没有取得原文件URI，不能把上述固定ClipData测试或PixelCopy
冒称用户原文件复制后的实体输入回归；需要用户再次复制同一文件并在多应用窗口点击操作。
Release未构建、安装或运行，当前实验使用Debug；脚本不覆盖头显鼠标点击、跨窗焦点及系统剪贴板交互。
诊断证据保存在项目`tmp/anr-investigation/`及`tmp/spatial-device-debug/`，不提交原始系统
ANR/日志/图像。Debug provider受现有DUMP和shell UID约束，Release无此入口。

## 中文输入法与候选框

2026-10-05：已在统一 Host 输入桥实施候选显示修复尝试，沿用设备系统
`com.bytedance.pico.inputmethod/.PicoIME` 1.2.8，不按 Linux 应用名适配。用户原始对照为：
Shift 可切中文，提交内容来自 Android 输入法；同一输入法在其它一体机应用中候选可见，
在 SpatialStudio 内不可见。本轮用户按已准备的 Writer 空白页流程切中文、输入 `nihao`，
目视确认候选框已显示；这证明该 Writer 场景恢复，不扩大为候选选择、其它应用或完整输入矩阵通过。
修复同时补齐数个桥接缺口，尚不能唯一归因到某个单一改动。

Debug APK SHA-256 `d3100f5ab317f8094e0cb3a1a76b3e5a3746fcd456a6467bde4b637692c3c767`；
目标 Android 16/API36、PICO OS6.2、arm64。设备安装包 hash 已与本地 APK 核对一致，
同签名覆盖安装及 smoke 均无数据重置，rootfs/overlay READY，既有 home 和应用供给保留。
默认 IME 与 `show_ime_with_hard_keyboard=0` 未变，没有新增 Fcitx/IBus/Rime。
系统预装输入法与 APK 自带 Linux 引擎是不同边界；该设置不能单独解释其它应用正常的对照。

统一修复维护有界当前组合区 Editable、Android UTF-16 选区、batch 与 extracted-text
反馈，Wayland preedit 使用 UTF-8 偏移。finish 保留已输入组合文字；旧连接 close/write/key
及旧 Activity detach 不得操作新连接。重复点击仅请求显示，有效连接不反复 restartInput；
透明编辑器保留正常 View alpha，透明度由像素提供。候选列表和候选 View 仍由系统 IME 管理。

|属性|定义者|传输|消费者|更新/恢复|证据|
|---|---|---|---|---|---|
|编辑区启停/类型|text-input-v3 已提交 enable/content type/generation|Smithay→JNI→Host 主线程，稳定 owning WindowId|LinuxImeTarget/InputConnection|同窗重 enable 也识别为新编辑区；disable/leave/destroy/stop/fatal 清理|Android 16 项连接检查；Writer/Mousepad 实际 enable|
|光标锚点|text-input-v3 cursor rectangle|renderer 同源 root/embedded/popup/subsurface 原点→buffer 矩形及尺寸→JNI|LinuxImeView→CursorAnchorInfo，frame 由 View 全局矩阵计入一次|layout/resize 重发；Host 快照补发 late attach/recreate|5 项几何/UTF-8 JVM测试；Writer connection/cursor-target/cursor-anchor 日志；缩放/重建候选目视待验|

验证：assembleDebug、337 项 JVM、主机 Rust suite、模块边界与窗口契约通过；
Smithay 补丁在锁定 vanilla 文件上应用及重复应用通过。Debug `ime_connection_test`
在真实 Android Editable 上 **16 项通过**，覆盖组合区/UTF-8光标、选区/extracted、
newCursorPosition、batch、finish/单次提交、旧连接关闭/写入/按键隔离、密码禁学习及
大段提交不缓存文档；测试 View 未挂载，不控制用户输入，也不输出正文。

完整 Debug `--full --quick --loop-count 2` 为 **54/56**，157.4 秒；方向全帧 hash 与
popup configure/commit 失败，不能写成完整 G3/G5 全绿。方向探针等待映射稳定后定向
复验 hash/中心像素通过；popup 两次有 configure 和 outside dismiss，但复验未观察到
commit/present。前次同窗日志显示 focused/sighted 均 false、tier=Hidden，正常呈现节流
与失败同时存在；仅此不能断言唯一根因，也不通过强制可见或修改参考 hash 消除失败。
P6-004按管理员决定已完成当前阶段任务，完整设备回归仍归P6-011；下述实际验证与未证明范围保持独立。

已打开 Writer 空白文档和 Mousepad，Writer 真实 Surface 抓图确认空白页/工具栏完整。
Writer 曾在 Android windowFocus=true 时产生 connection/show-request/cursor-anchor；
用户随后确认 Writer 候选可见，尚未逐项验收选择/位置与其它编辑器。闲置 IME 隐藏状态
不代表故障组合态。用户反馈后脱敏快照为 inputShown/inputViewStarted=true、IME vis=3，
实际 Writer 光标矩形宽1、高31～35；candidatesViewStarted 仍 false，与目视候选可见并存，
不能用该标准标志判定系统自定义候选 UI。PixelCopy 只看
Linux Surface，不能证明系统候选 UI 或头显最终合成。用户测试步骤：

1. 在头显中点击 Writer 空白页，用实体键盘按 Shift 切中文，输入 `nihao`，暂不提交，
   确认候选可见、位置合理；选第二个候选，确认只提交一次。
2. 组合输入中点击原编辑区，确认候选/拼音不中断；切 Mousepad 重复，切回 Writer，
   确认没有串窗、重复字符或 Shift/Ctrl 粘连。缩放窗口后再次输入，检查候选跟随。
3. 若仍隐藏，保持组合态回复；再用应用中心现有搜索框作为原生 PICO SearchField 对照。
   它属于同 APK 的 launcher Planar，不是同一个 Linux 容器；不能把它的结果扩大为同模板 EditText 验证。

未知项：Writer 已确认流程以外的候选可见/选择/空间位置、物理与软键盘差异、切窗/resize/recreate/密码框
完整矩阵及实际故障时序。Android/PICO 失焦仍正常释放按键、清 Wayland 焦点并隐藏 IME；
候选 UI 是否导致误失焦未证明，未以持续保留 guest 焦点规避。Host 当前只镜像组合区，
未导入 guest 周边文档；跨已提交文本自动纠正/重组合、代码点删除不假装支持，原有
surrounding-delete 的 Unicode 语义仍需验证。showSoftInput=true 仅表示请求已发送。

复现与清理（仓库根目录、Debug）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
ime_request_id="ime-check-$(date +%s)"
scripts/adb-linux.sh shell content call --uri content://com.zkwz.spatialstudio.device-debug --method ime_connection_test --extra "request_id:s:$ime_request_id"
sleep 1
scripts/adb-linux.sh shell run-as com.zkwz.spatialstudio cat "cache/device-debug/$ime_request_id.json"
scripts/adb-linux.sh shell run-as com.zkwz.spatialstudio rm -f "cache/device-debug/$ime_request_id.json"
scripts/launch-guest-app-linux.sh lowriter --norestore --nofirststartwizard
scripts/launch-guest-app-linux.sh mousepad
```

证据位于项目忽略目录 `tmp/ime-analysis/` 与本轮 `tmp/spatial-device-debug/`，只导出
连接检查名称/布尔值、几何/焦点/长度；IME/键盘正文不入日志。输入检查 JSON、截图的
设备副本已清理，测试编辑窗口留给用户；结束后正常关闭并选择不保存测试文字。
Release未构建、安装或测试，当前实验使用Debug；中文候选、键鼠、切窗、窗口缩放和头显目视需要独立动态证据。

资料访问2026-10-05：[Android 候选 UI](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)、
[BaseInputConnection Android16](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/view/inputmethod/BaseInputConnection.java)、
[CursorAnchorInfo](https://developer.android.com/reference/android/view/inputmethod/CursorAnchorInfo)、
[InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection#requestCursorUpdates(int))、
[显示请求语义](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))。
PICO 中文官方索引当前声明 OS6.1，TextField 页未提供导出候选列表或嵌入候选 View 接口；
其声明不证明目标 OS6.2 头显的物理键盘候选可见性。

## Linux软键盘入口设置

2026-10-07：设置“常规 → 键盘”提供“显示虚拟键盘入口”和“隐藏虚拟键盘入口”，缺省隐藏。说明为“点击应用窗口时是否显示虚拟键盘图标，使用物理键盘时建议选择隐藏。”已有保存选择保留；缺省和非法类型均回退隐藏。布尔偏好linux.softKeyboardOnClick通过Application级SettingsRepository原子保存，成功后即时发布给各LinuxContainerActivity；已有、新建及重建窗口消费同一偏好，加载前不主动显示。关闭时仍建立编辑焦点、InputConnection和text-input桥，仅停止点击/enable后的showSoftInput与WindowInsets显示请求，并使用SOFT_INPUT_STATE_ALWAYS_HIDDEN；不在每次点击时hide或restartInput，不修改默认IME及全局硬键盘设置。管理页搜索框等Host原生输入区不属于此Linux窗口开关的范围。

资料访问2026-10-07：[PICO官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)当前声明6.1语料，项目BOM保持6.0.0，目标设备为Android16/API36、PICO OS6.2、arm64；[TextField页](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)提供keyboardOptions/keyboardActions，没有给出本项目可直接使用的键盘入口图标控制项。[Android焦点时软键盘显示](https://developer.android.com/reference/android/widget/TextView#setShowSoftInputOnFocus(boolean))与[显示请求](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))支持将编辑连接与显示请求分开处理，不能据此直接证明PicoIME自定义图标或候选UI的头显效果。

入口功能验证Debug APK SHA-256为37f35f6f2c51213641dc5e0e46127d6c584ef1dad120c06c85f24d4181a1a9ca，设备安装hash核对一致。同签名覆盖安装DATA_RESET=false，rootfs/overlay20260815 READY，home与应用数据保留；默认IME仍为com.bytedance.pico.inputmethod/.PicoIME，show_ime_with_hard_keyboard仍为0。当前设备已安装本轮Debug并选择隐藏入口；Release未构建/安装/验证。

验证：370项Debug JVM及模块边界通过；新增持久化/非法类型回退/单飞/保存失败保持旧值检查通过。真机真实Android Editable/InputConnection检查19项通过，包括关闭入口后编辑器及组合/选区保留、切换后原连接继续使用、UTF-8光标、单次提交、旧连接隔离与密码禁学习；该测试使用未挂载View，不能证明实际系统候选UI。实际诊断foot窗口取得Android焦点，开关即时将softInputMode从48变为51，两种状态下editorActive/editorFocused/windowFocused均为true；Activity重建后Surface恢复且隐藏偏好、编辑器和焦点保持。重启进程后偏好false也保留，最终基础smoke17.4秒通过。

完整Debug窗口/GPU矩阵为39/46通过、174.3秒；方向hash/像素、自主resize、双toplevel、parent、popup真实提交/像素/外点关闭、subsurface及两轮开闭通过，GPU供给修订/资产与vk/egl映射等7项失败。设备缺少完整GPU供给，不能把本轮写成完整G3/G5通过，也不能据此判定输入法改动导致GPU故障。固定最终APK新增的仅Debug窗口模式快照入口已单独核验，完整矩阵运行于相同产品实现的前一个Debug构建。验证期间另一次设备安装覆盖了APK，已重新安装固定本轮APK并核对hash，未用覆盖后的版本继承本轮结果。

文案和默认策略更新Debug APK SHA-256为a8e67cad6b65bcea223387eef8f19f48fea73f516e86ccc9aa802cb4c0602815，设备安装hash核对一致；370项JVM、模块边界、19项真机输入连接及17.5秒基础smoke通过，无清数据。缺省/非法字段隐藏与已保存true保留由主机检查覆盖；本轮未重跑GPU完整矩阵；用户已测试当前设置并确认有效，采纳简短文案及默认隐藏策略。

用户头显已确认“键盘图标不出现，中文候选框正常”，并在文案及默认策略更新后确认有效、采纳修改，证明当前设置及点击Linux应用与物理键盘中文输入场景达到需求。未证明：手柄/眼手专项、实际候选选择及物理键盘最终提交的单次性、点击组合态/切窗/resize恢复矩阵、没有物理键盘时的体验、头显设置排版和Release。头显验收时选择隐藏入口，点击Writer或终端编辑区，使用实体键盘切中文并输入未提交拼音，确认无键盘图标且候选可见；选择候选并确认只提交一次，重复点击和切窗后再次检查。恢复显示入口后核对能再次从图标唤起软键盘。P6-016按本轮实现、主机/Debug及用户头显确认完成；扩展矩阵和Release保持独立未证明项。

Debug复现（设备选择通过本机配置，临时请求文件用后删除，不导出输入正文）：

```bash
scripts/smoke-device-linux.sh --configuration Debug --quick
keyboard_request_id="keyboard-check-$(date +%s)"
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell content call --uri content://com.zkwz.spatialstudio.device-debug --method keyboard_settings --extra "request_id:s:$keyboard_request_id" --extra show_on_click:s:false
sleep 1
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell run-as com.zkwz.spatialstudio cat "cache/device-debug/$keyboard_request_id.json"
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell run-as com.zkwz.spatialstudio rm -f "cache/device-debug/$keyboard_request_id.json"
```

Android Release未在该范围验证，当前实验使用Debug。



## 媒体自然尺寸的桌面对照环境

2026-10-05：保留现有 Debug APK/rootfs/home 与用户窗口，未安装 APK、重置数据或修改
窗口尺寸配置。现有本地 AArch64 QEMU/PRoot + Weston 桌面已启动，1920×1080，
软件图形；Thunar 测试目录与 imv 的 1280×720 样例经桌面窗口像素确认，mpv
通过同一 Wayland GUI 会话完成160×90样例首帧解码并报告`gpu-next` VO；
未抓取mpv媒体像素，不以VO日志代替最终呈现证据。
用户在该模拟器实测反馈：低分辨率视频使mpv窗口非常小，底部播放控制条难以操作；
高分辨率视频窗口很大，疑似可能超出桌面。此为用户目视证据，未采集逐文件几何值，
不能将“疑似超出”写为测量结论；也不代表所有Linux桌面环境。
与mpv0.41.0默认auto-window-resize及未设置autofit的源码机制一致；该低分辨率
现象不作为SpatialStudio独有窗口缺陷，因此本轮保留尺寸策略。镜像可间接改变mpv
版本/配置、桌面合成器及输出缩放，应用可用autofit-smaller/autofit-larger调整自动
尺寸，Wayland合成器也可通过configure_bounds参与大窗口限制。
依据：[mpv手册](https://mpv.io/manual/stable/#options-autofit-smaller)、
[0.41.0窗口几何](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/win_state.c#L85)、
[Wayland区域处理](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/wayland_common.c#L3775)。

两端共同目录为 `/home/spatialdesktop/SpatialStudioTestCases/window-size-comparison`。
含9个6秒/8fps/无音轨的H.264 MP4、同尺寸18张PNG/JPEG及原始160×90 AVI，
横屏尺寸为160×90、320×180、640×360、960×540、1280×720、1920×1080、
2560×1440、3840×2160，另含720×1280竖屏。媒体约30.53MiB；全部28个媒体的
尺寸/编码/首帧解码通过，包含说明与manifest的30个文件在模拟器与真机均通过
SHA-256校验。样例及生成/校验脚本保存在本地测试目录和 `tmp/window-size-analysis/`，
不属于APK发布资产。

本地/真机mpv分别为`1:0.41.0-5`/`1:0.41.0-6`，imv均为`5.0.1-2`，Thunar分别为
`4.20.9-1`/`4.20.10-1`；上游mpv版本相同，包修订和图形环境并非逐字节相同。
未设置geometry/autofit/autofit-smaller或控制条缩放；图片测试必须显式选择相同
查看器，避免默认关联不同。逐个关闭旧播放器后直接打开，再比较空闲窗口拖入；
不先手动缩放。记录默认尺寸、控制条可操作性、大图约束与媒体比例。

复用/传输命令：

```bash
scripts/local-emulator-linux.sh gui
scripts/local-emulator-linux.sh gui-exec /usr/bin/dbus-run-session -- /usr/bin/thunar /home/spatialdesktop/SpatialStudioTestCases/window-size-comparison
scripts/push-test-case-linux.sh device window-size-comparison
```

真机已有Thunar保持运行；本轮自动新窗命令未观察到新的container事件，不能据此声称
真机目录已打开，用户在现有Thunar中按Ctrl+L输入共同目录。当前Weston默认小窗口
及控制条困难已由用户确认；逐文件两端geometry、imv对照、其它桌面合成器的bounds
效果及Release仍未证明，P6-007整体保持开放。此轮未更换APK，Release构建/换签/静态断言及头显
手测命令仍按[现有验证说明](appcenter-direct-links-validation-20261004.md)。

## 本机文件授权与文件系统视图

2026-10-05：PICO Swan / Android16 API36 / PICO OS6.2.0，固件 incremental
`20260929123621`；Debug APK1.0/code1 SHA-256
`6fef3e93779c92092d92265bc1e401b96a5d1ef534160aab0b53568ad32d80f8`，
rootfs基线`20260815`及当前本地应用供给环境；冻结Termux PRoot commit
`894e5789cd982e53d644bb3a13332f1d35e907ac`。本轮覆盖安装，无卸载/清数据。

产品会话增加 `-b /:/mnt/android`，`/mnt/shared` 为指向 `/mnt/android/sdcard` 的
客体软链接。Android根目录仅在独立入口呈现，Linux自身rootfs/home不替换；实际操作
由同一APK真实UID的Android权限决定。宿主绝对软链接经同一根绑定转换；不增加第二个
非对称storage绑定。已有非托管`/mnt/shared`保留并拒绝启动准备，不覆盖用户文件。

系统授权使用公开`ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`，目标固件解析到
`com.picovr.settings/com.picovr.fragments.ManageAllFilesDialogActivity`，缺失时尝试公开的
全应用授权设置页。启动页及设置“本机文件访问”复用该入口；用户已报告点击授权，
产品`Environment.isExternalStorageManager()`查询为true。状态不保存为偏好，Activity恢复
重新查询；无入口或查询失败给出反馈，拒绝广泛访问不阻止使用已有Linux私有文件。

`test-file-access-linux.sh`通过显式Debug Service和统一GuestAppLauncher运行合成文件Gate，
不是run-as直接运行的旁路PRoot。已验证：

- `/mnt/android/system`、`/mnt/android/etc`可访问；`/mnt/android/data/system`列举被拒绝。
- Documents中ADB创建的合成文件被Linux读取；Linux编辑后的文件从Android侧按hash复核。
- Documents、Download、Pictures之间创建、追加编辑、复制、移动、删除，以及复制到Linux home通过；包括中文和空格文件名。
- `/mnt/shared`与`/mnt/android/sdcard`、`/mnt/android/storage/self/primary`、`/mnt/android/storage/emulated/0`读取同一文件，绝对软链接未落回错误的guest路径。
- `appops ignore`时产品API报告false，读取/追加修改其它来源既有文件返回EACCES；恢复allow后实际操作通过。撤销广泛权限仍可能允许APK创建自身文件，这是Android自身权限范围，不作为越权。
- 强停并重新启动产品会话后，映射及共享文件/Linux副本保留。Gate恢复用户原allow状态，产品API为true；自身共享目录、Guest脚本/副本/回执均已清理。

前置为已有当前候选环境的`/usr/bin/python`；Gate不下载依赖，也不重装APK/rootfs。
操作会临时改变授权并重新进入前台，且显式重启进程，运行前保存/关闭用户应用。
构建、安装和复验命令：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/test-file-access-linux.sh
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
```

主机所有Gradle单测/模块边界通过，包括授权拒绝/变化/入口失败和软链接碰撞不覆盖。
同签名覆盖安装后原allow授权保留，无数据重置；文件专项Gate在上述APK通过。
完整Debug smoke运行144.7秒，G0、Vulkan/Turnip及Zink L1/中心像素、geometry、
多顶层/parent/popup/subsurface、正常关闭/升级及两次开闭循环通过；方向探针指定像素
通过，但全帧hash为`1701418549612244941`，不匹配脚本参考
`13130542287972177165`，因此整体smoke退出1，P6-011未验收。未改参考值来消除失败。

未证明：当前Thunar头显实际浏览/拖放/撤销返回交互、USB/SD挂载及热插拔、SAF-only或云
provider、其它用户/工作资料、权限变化时已打开FD/正在写入的行为、共享存储chmod/chown/
硬链接、当前Release。普通文件管理器若具有额外系统特权，其权限不会自动授予本APK。
所有guest共享真实APK UID；本机映射不是应用间沙箱，也不能替代Android系统隔离。

当前Debug复验在设置授权后，于内置终端进入/mnt/shared及/mnt/android，以可丢弃文件验证读写、复制、移动、重命名和删除。
Thunar可用性按管理员确认维护；当前本地来源仅在Debug提供，Android Release来源与交互分别待验。
检查拒绝授权、授权返回、重启以及同签名更新后的状态；Release静态smoke不执行此文件Gate。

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
当前实验使用Debug，用户仍需同一鼠标实测及头显图标/命中确认。

官方依据：[PICO拖放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_拖放-ui-组件.md)
与[Android View拖放](https://developer.android.com/develop/ui/views/touch-and-input/drag-drop/view)。
访问于2026-10-05；PICO索引声明OS6.1语料，当前OS6.2行为以上述Debug实测为准。

## 复验与 Release

Debug 真机入口（拖放实现验证同时遵守[应用接入规则](../../AGENTS.md#72-应用接入与部署)）：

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

## 空间窗口应用名称

2026-10-05，B3110 / PICO OS6.2.0 / Android16/API36，Spatial SDK BOM6.0.0，
rootfs20260815、Mesa26.2.2；最终独立构建Debug APK大小835672933字节，SHA-256
`6daa3629dc030bfd44fe256d5ba8cc0cfafd09588c99ef4ff00d7f09e5f1a96b`。
正式实现见本地提交`7aebfc7`。未换签、未清除应用数据/rootfs/home，测试只删除自己的desktop/script和新建窗口。
APK为本轮窗口命名独立构建，未包含共享工作区仍在编写的拖放改动；冻结libmpv及本地公开Debug来源资产复用已有版本。

### 接口与真机事实

- [Activity.setTitle](https://developer.android.com/reference/android/app/Activity#setTitle(java.lang.CharSequence))
  与 [setTaskDescription](https://developer.android.com/reference/android/app/Activity#setTaskDescription(android.app.ActivityManager.TaskDescription))
  是Android公开接口。2026-10-05读取PICO中文官方索引（语料声明OS6.1）及
  [容器声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，
  同版本SDK6.0.0公开接口未发现专用rename能力，不能据captionBar显隐字段推断改名。
- 实际Swan每个Linux容器为独立Task。同一终端的两个窗口分别保持`终端 · Name-A`、
  `终端 · Name-B`的TaskDescription label；焦点切换、SDK tagged restore、关闭互不覆盖。
  当前固件SystemUI实现读取TaskDescription label并处理变更；其制品只在本轮忽略目录分析，
  没有复制进Git。Task及系统实现证据仍不能代替头显导航栏最终光学显示。
- 客户端晚设置app_id、三次连续标题的最终值、用户home NoDisplay desktop的名称匹配，
  均经当前Provider及实际Task断言。Activity重建回执等待新的有效SurfaceView出现，
  随后相同WindowId、标题和Task名称保留；resize到1280×720后仍正确。
- Android侧受管PRoot peer的`/proc/<pid>/exe`实际是`libspatial_proot_loader.so`。
  该loader以首个NUL之前的argv[0]保留实际程序名；只读取这一字段并在前后校验stat starttime。
  真实peer可执行文件匹配本地Exec通过；不扫描/proc、不读取后续参数/环境，不沿进程树命名。
- Mousepad由真实StoreController启动并得到应用名；Terminal=true的Vim得到显式`Vim`名。
  终端派生且无desktop的Wayland测试程序使用自己的标题，不继承父终端名称。
  名称关联没有赋予额外关闭、parent或输入能力；这些事实不提升Vim或其它候选的兼容等级。

### 共享字段消费

|属性|定义者|传输|消费者|恢复点|证据|
|---|---|---|---|---|---|
|app_id/title/peerPid|Wayland模型与socket peer|同APK JNI回调→注册表|IO WindowNameController；标题250ms有尾更新|首次真实buffer后补发、app_id_changed与timer|晚到app_id/最终标题/实际peer Gate|
|applicationName/nameSource|本地目录、直接启动元数据、peer程序名|稳定WindowId注册表StateFlow|Linux/媒体Activity共用title与TaskDescription绑定；运行中列表|暂停态仍观察，重建重新消费快照，缩放不改名|Linux独立Task/重建/resize/restore Gate；媒体消费者代码审核，未单独做媒体名真机Gate|

### 验证与复现

隔离构建通过253项JVM单测、2项Rust元数据调度测试、模块边界与JNI导出校验。
最终APK完整Debug `--full --quick --loop-count 2` **56项通过**（144.2秒）：
包含G3 Vulkan/Turnip与OpenGL/Zink L1、方向hash/像素、geometry、parent、popup、subsurface、
关闭升级及开闭循环。本轮没有改GPU、frame或参考hash；前序其它APK曾有方向hash差异，
不能将这次通过解释为该差异根因已解决。GPU呈现没有升级为L2。
窗口命名专项 **18项通过**；本轮回归前已有2个窗口，专项保留，未批量停止既有会话。
原始报告保存在项目忽略tmp目录，不复制设备序列号或私有路径进Git。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 scripts/window_names_gate.py
# 独立构建的Debug产物可用项目内路径显式选择：
scripts/smoke-device-linux.sh --configuration Debug --apk tmp/window-names/app-debug.apk --full --quick --loop-count 2
```

专项使用现有guest-window-probe的metadata模式，首次使用前完整smoke负责stage最新probe。
头显最终导航栏名称/截断、实际系统最小化、Host媒体名称及Release尚未证明，P6-012继续开放。
当前保留Mousepad、Thunar窗口供用户查看应用名与标题。

Android Release未在该范围验证，当前实验使用Debug。



换签安装需卸载重装，`--allow-data-reset`授权脚本处理签名冲突并清除应用数据/rootfs/home，
之后重新安装离线环境。Release smoke仅做ABI/SDK、无Debug probe receiver、非DEBUGGABLE等
静态项；不会证明导航栏实际文字、头显清晰度、最小化/恢复、输入、保存、音频或长稳。

## 应用版本配方与 imv 供给

2026-10-06，PICO Swan / OS6.2.0 / Android16，Debug、targetSdk36、arm64-only。
imv上游5.0.1，项目包5.0.1-3，已通过管理员验证；当前供给见[单应用合集](#单应用完整依赖合集安装)。
APK安装保留应用数据、rootfs及home；当前管理页APK、构建与smoke结果见[管理页面](#spatialstudio管理页面)。
应用展示display随APK生成，含简短描述、详情简介、独立版本与空说明；
在线/离线消费同一本地配置，本机包版本读取通过。空使用说明不渲染标题或正文，头显目视与Release未验。

Gradle与服务器使用同一版本列表；当前配方、入口和冻结成员见
[当前供给](appcenter-direct-links-validation-20261004.md#当前供给)。
imv签名安装样本的目录准确字节、成员hash及base/overlay核对通过，
主机检查、构建与设备结果分别记录在[安装与呈现证据](appcenter-direct-links-validation-20261004.md#安装与呈现证据)。

imv仅在鼠标分支使用`pow(1.04, -dy * 0.05)`，直接调用浮点缩放接口；键盘和公共Host输入
不改。补丁结构、git apply正反检查、真实AArch64、项目OpenPGP包/仓库签名均通过。
独立包89344字节，SHA-256 `9892c9917de5617fa107d6d1728952cdc4889b977e50ae0f4ed1ad4156fb96a2`。
实际设备imv-wayland与workspace构建ELF逐字节相同，ELF SHA-256
`c9dc28cc1e5e546d766423362f8d0ea588ba4c7164723f2eec6ea39fa92c1b3f`。
编译工具：GCC16.1.0、Meson1.12.0、Ninja1.13.2、wayland-protocols1.49-1；冻结运行依赖
由本机配置的验签快照提供，工具版本与补丁回执随包记录。

客户端安装/启动/卸载规则固定在APK，当前按应用ID和精确版本下载唯一完整依赖合集；
安装、缓存与来源切换证据见[单应用合集](#单应用完整依赖合集安装)。

通过现有RuntimeProbeService结构化argv打开雪山JPEG，当前4032×2268图像在1600×900
Surface有真实像素；截图SHA-256 `6962c8a84dcdc05814badcb0a8558d49084e4c6aa03557111f22754b081cffbc`。
PixelCopy只证明Android实际Surface内容，不证明头显最终合成、完整缩放范围或鼠标舒适度。
管理员确认imv当前鼠标缩放灵敏度0.05已解决突然放大过快的问题，当前版本通过验证；反控偶发单格无可见缩放为管理员接受的当前使用表现。
当前供给应用及其版本的确认范围见[应用验收表](appcenter-direct-links-validation-20261004.md#当前应用验收)。
本节自动构建、安装与像素证据保持各自实际范围；Release另行验收。

复现：

```bash
AppCenterServer/apps/imv/build.sh 5.0.1
# 发布时在本机配置选未使用的新release ID，保持同一版本列表与冻结输入：
python3 AppCenterServer/scripts/build-release.py
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app imv --mode cycle
scripts/launch-guest-app-linux.sh /usr/bin/imv <guest可读测试图片>
```

应用源/编译/sysroot/包在 `AppCenterServer/apps/imv/workspace/5.0.1/`，APK在标准Debug输出，
局域网配置与证书私钥只在项目忽略目录；目录/文件服务和已安装应用保留供使用。
Release未构建或安装，当前实验使用Debug。

## Chromium普通简介与独立红字提示

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only。匹配wechat-center-20261014-r2签名供给及客户端清单1.0.32，最终Debug APK 842343657字节，SHA-256 `1ea8b843aead5054e28f1caf1651c55d63a457ee9409352b5124a0be27810d1a`；同签名覆盖安装并保留rootfs、home、账号和偏好，未重编或发布Linux应用合集。Chromium包153.0.8010.36-5及既有启动/审核状态保持。

普通description依[Chromium官方介绍](https://www.chromium.org/Home/)归纳为开源网页浏览器的用途和安全、快速、稳定的目标，不混入特供解码能力。按用户指定文案，在简介下方独立显示“特供版提升了解码能力，支持硬件解码”；中英文通过display.notice及客户端翻译同步。notice为有界可选文本，配方生成、APK解析、精确desktop/包身份合并及本地翻译完整传递，空值不显示；本地无关入口不继承官方提示，离线已安装入口保留本地文案。

详情使用与Slack社区客户端说明相同的StoreDetailNotice组件，字号14sp、颜色#925D60。最终Debug从正常应用中心工具分类进入Chromium详情，1760×1200的管理窗口PixelCopy确认普通简介与下方独立红字按序呈现；同一管理窗口进入Slack详情核对社区客户端红字样式保持。实际app_center_refresh输出确认Chromium的summary仍为网页浏览器，description与notice独立，全部20项包含19个下载入口及内置播放器。

31项配方测试、84项目录测试、99项app单测、模块边界及Debug构建通过；额外检查notice生成及256字符/类型边界，展示变化不改变软件包构建输入摘要。只复用管理窗口，未启动Chromium/Slack或执行播放、卸载、重置，不将展示更新作为新硬解/性能/GPU证据；本轮不安排Android Release。普通简介的资料访问2026-10-14，红字能力依据既有[特供版硬解验证](#chromium特供版商城供给与硬解完成)。

本轮截图、目录结果、构建/安装日志只留在忽略的tmp/chromium-store-notice，设备cache副本已精确清理，管理页返回全部。PixelCopy证明实际Android窗口像素，头显最终合成仍由用户体验确认。

## 应用中心搜索单行与播放器文案

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only。本机签名供给libreoffice-startup-20261014-r1匹配客户端清单1.0.30，使用冻结guest-base构建Debug；最终APK 839507384字节，SHA-256 `d59988effa0621cf7fac55893039737d6cf198cc2714ef4cdd48d4c70426d9b4`，按该固定副本同签名覆盖安装，未卸载、清除数据或切换服务来源。目录仍为18个下载入口及内置播放器，共19项全部，自装程序仍独立归其他应用。

SearchField的输入区域已为单行，原占位Text没有行数约束，170dp侧栏内显示“搜索应用”时发生换行。现设置maxLines=1、softWrap=false及Ellipsis，侧栏扩为210dp以完整呈现中文占位文字；内容列表保留两列及滚动条。最终Debug正常入口的1760×1200管理窗口PixelCopy画面确认“搜索应用”完整显示在一行，播放器卡片仍可见，没有触发Linux应用窗口。

按用户指定用途修订播放器卡片简介为“SpatialStudio 默认播放工具”，详细介绍为“SpatialStudio 默认的视频播放工具，用于浏览和播放本地视频。”配方display、中英文翻译及内置入口的离线回退共用该用途描述；不再展示硬件解码措辞，播放器实现、版本1.0.0与unverified审核状态保持。设备app_center_refresh核对实际文本，正常卡片点击进入详情后的PixelCopy画面确认新简介和详细介绍可见；未执行播放、卸载或重置。

访问2026-10-14的[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)声明PICO OS6.1语料，[SearchField组件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_searchfield.md)明确placeholder与textStyle独立配置；冻结SDK6.0.0的Maven类签名及BasicTextField调用确认输入区域本来使用singleLine。官方说明及字节码不能代替设备画面，上述单行占位文字由最终Debug截图证明。

Debug构建及模块边界检查通过，复用一个管理窗口取证，未重跑Linux应用或共享GPU矩阵。截图与目录结果留在忽略的tmp/appcenter-search-single-line，本轮设备cache副本已清理；本轮不安排Android Release，头显最终合成仍由用户体验确认。

## 应用中心全部列表滚动条与播放器SVG图标

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only，客户端清单1.0.29及既有签名testing供给，最终Debug同签名覆盖安装，未卸载或清除数据。APK 839005240字节，SHA-256 `29a7830a10cef76872295cdb83ec75d6003a9917a2cd1c74387b796be5bc542a`；播放器版本仍为1.0.0，应用审核保持unverified。

原“全部”筛选只接受DOWNLOAD来源，内置播放器虽已注册并归影音，仍因BUILTIN来源被排除。现由APK的builtinApps显式登记内置商店入口，StoreLibrary汇总所有官方可下载入口及这些内置应用；终端继续归开发且不进入全部，自装程序只归其他应用，内置来源和安装方式保持独立。

最终Debug目录实测：18个官方可下载入口及1个内置播放器，共19项全部；未安装Remmina仍有安装卡片，已安装项保持打开动作；本机vim.desktop只归其他应用，两集合不重叠，终端不进入全部。正常管理页点击应用中心后，PixelCopy实际窗口画面可见播放器卡片及新图标。

播放器图标由项目原创SVG绘制，使用蓝绿色底、白色播放键及两层窗口轮廓，没有生图、渐变、光效或纹理。管理员审核预览并明确通过后才替换；源文件位于SpatialStudio/app/src/main/assets/store-icons/spatialstudio-player.svg，经项目Arch构建域rsvg-convert导出512×512 PNG，源与输出摘要写入sources.json。真机图标审计确认固定资源store_spatialstudio_player、512×512且实际有494种像素，卡片及详情实际截图与审核图案一致。

应用列表、分类栏和详情右侧使用随滚动显示的滑块，停止900ms后以180ms淡出；内容不超出视口时不绘制。滑块按当前位置及可见比例计算，绘制不接管触摸输入。一次列表滚动截图可见滑块及位移，静止截图同一右缘892个采样像素全部透明；分类栏滚动可见滑块和其他应用条目；Firefox详情正常入口滚动可见右侧滑块和此前视口外的底部操作，无卸载或重置操作。

目录84项和app99项单测、模块边界及Debug构建通过。设备操作仅复用一个管理窗口，未启动Linux测试应用。Debug的management_capture、management_tap和management_swipe仅接受ADB shell，取已绑定管理Activity并校验存活及坐标，PixelCopy只证明该Android窗口实际像素，不代表头显最终合成或实体手感；本轮不安排Android Release。复现入口为scripts/adb-linux.sh的content call，须先截图确认管理页坐标再执行点击/滑动；不得把管理页像素坐标当PICO全局射线坐标。

截图、目录结果及构建/安装日志只存于忽略的tmp/appcenter-all-scrollbar，设备本轮cache副本已清理。界面回到应用中心全部；应用账号、rootfs与Linux home保留。头显最终颜色、清晰度及实体滚动体验交由用户确认，不扩大播放器功能审核或GPU Gate。

## SpatialStudio管理页面

2026-10-06，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only，Debug同签名覆盖安装，
应用数据、rootfs和Linux home保留。APK836054152字节，SHA-256
`9ebf2a8bd8acfbcc293502a9f076ab1e2b1ca405d1b44ba96dfb3801dbe56268`，设备安装副本一致。

主窗口由ManagementPage呈现SpatialStudio标题和五标签，顶部为透明黑色加粗文字，
以细下划线标明选中；AppCenter仅处理应用列表。左侧搜索及应用分类；
分类为透明圆角图标条目，选中浅底深色；全部仅列官方可下载应用，内置终端归开发，本机未收录入口独立归其他应用。
应用列表顶部不展示目录服务状态文案。卡片采用半透明中性底色；操作按钮为浅色圆角，保留SDK交互和禁用处理。
详情左侧独立圆形返回，右侧顶行图标、名称/简短描述/分类与主操作；正文按简介、
非空说明、含版本的详细信息和卸载排列。简介由本地配置生成，引用仅作编辑依据。
安装/卸载均单次点击自动准备并提交实际libalpm计划；没有二次确认或计划弹窗，包锁、保护包和运行窗口检查保持。
详情按desktopId更新安装状态，卸载完成后仍停留原页；离线说明快照不保留失效操作资格。
事件提示在底部单行覆盖，不参与页面高度；启动结果3.5秒、包事务终态4.5秒自动隐藏，
取消/恢复必要操作保持可达。计时不取消实际任务。窗口显示/关闭/强退及强退确认操作间距为12dp。

窗口关闭沿用正常关闭意图，强退仍需确认。“显示窗口”经StoreController和window-host，
使用原容器名称/非空tag调用openWindowContainer；Linux使用当前尺寸/父关系/generation，
媒体保留原始打开参数，参数私有复制并在关闭时释放。未知或关闭中窗口拒绝，
请求失败使用底部自动收起反馈，不释放正在启动的入口占用；迟到启动结果不覆盖新反馈。
显式失败恢复沿用generation隔离。返回true只表示请求已发出，不能冒称头显实际可见。
[官方打开窗口说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
支持同名称及非空tag复用窗口并调回前台；资料访问2026-10-06，语料OS6.1，冻结SDK6.0.0。

89项app单测及Debug构建通过；事务覆盖自动下载与提交、
重复请求互斥、准备/下载期间取消、释放失败保留计划、未知提交恢复及迟到回调隔离。
最终Debug16.4秒基础smoke八项通过，无清数据，rootfs READY 20260815，APK安装副本hash一致。
实际StoreController的imv离线卸载一次请求Completed，恢复服务后一次安装请求直接Completed，
其它应用/内置终端、入口版本和实际图标保留；此循环验证缓存安装，未重新验证完整下载流量。

空间调回面前未通过：用户确认只有最小化窗口能恢复，恢复仍位于原位置；已打开且位于
视野外的窗口没有回到面前。系统导航栏“问题反馈”窗口对照已由用户完成，系统日志显示
`reason moveTaskToFront findTaskToMoveToFront`，Dock为调用者，视野外时
`RecalcTransform=true`、`NormalContainerRecenterNeeded=true`。同设备对本应用窗口的
公开任务调前请求已进入位置判断，但视野外仍为`RecalcTransform=false`，保留坐标。
这证明Android焦点或进入位置判断不等于实际调回视野；不能将该项标为完成。
当前产品每次显示均请求原tag复用；要实现导航栏效果仍须明确PICO对普通应用的Shared Space
重新定位接口。没有保留临时任务调前入口、权限或系统反编译文件。

[Android任务调前接口](https://developer.android.com/reference/android/app/ActivityManager#moveTaskToFront(int,%20int))
要求普通`REORDER_TASKS`权限，其声明只保证任务前台，不声明PICO空间位置。
当前官方WindowContainer打开/恢复文档及SDK6.0.0接口未提供与系统Dock等价的Shared Space
重新定位调用；资料访问2026-10-06，当前更新说明为6.1.9，此结论不代表未来SDK或设备接口不可支持。
未证明：头显页面/按钮布局与底部提示时序、媒体窗口显示专项及Release。
完整GPU/窗口矩阵未在本轮重跑，popup限制归P6-011。Release未构建或安装，当前实验使用Debug；静态smoke不证明头显空间位置或页面点击体验。

窗口管理与下载更新统一标题24sp、占位正文16sp；
下载更新显示“待解锁”。设置左右两栏，左侧按常规/文件/关于显示分组与功能项，
右侧显示选中内容，选择可保留到Activity重建；文字大小大150%/中125%/小100%纵向各一行，
默认中，已保存值保留，重启按钮独立。文件访问读取系统授权状态，按行说明设备位置与Linux路径；
版本分别显示主程序和应用中心配置。首次无rootfs时首页可准备环境，已有环境无设置重装入口。

Debug客户端1.0.0，发布目录`note-firefox-20261006`，入口规则包2.0.2-1。
构建选择和本机配置在项目忽略目录。
官方及内置入口的summary/description/usage来自APK生成字段；空使用说明不渲染章节。
全部列表顺序/分类与终端开发的11入口基线保持。完整矩阵当前失败范围见本节。
这些证据不证明头显页面布局、物理按钮可达、底部自动隐藏视觉时序或实际保存流程；
头显逐页操作和Release仍交用户验收。

复现：按[Debug构建与安装](appcenter-direct-links-validation-20261004.md#复现与清理)生成
Debug并安装；运行`python3 scripts/appcenter_device_gate.py --app imv --mode cycle`核对直接卸载
与缓存重装。打开SpatialStudio检查顶部和详情，卸载后核对停留原页/安装按钮、底部提示不挤布局
及完成后自动隐藏；设置和窗口关闭用实体输入验收。编辑app.json的display后重编客户端可修改文案。

官方资料（2026-10-06，索引OS6.1，项目SDK BOM6.0.0、设备OS6.2）：
[Spatial UI概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_spatial-ui-概览.md)、
[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)。
本实现沿用DefaultWindowContainer与PicoTheme/Button/Text，通过ButtonDefaults.buttonColors
调整操作按钮，没有新增SDK窗口或生命周期调用；资料不代替当前固件头显布局验收。

## Firefox 供给与验收

2026-10-06，Firefox 157.0-1已部署到本地HTTPS应用中心并由管理员确认可用、百度访问成功，
客户端validation=verified，P6.3-011完成。审核适用于该版本及以下有效启动配置，
自动功能矩阵、GPU/安全/性能与Android Release分别记录。

|项目|值|
|---|---|
|来源|[Arch Linux ARM官方包](https://archlinuxarm.org/packages/aarch64/firefox)，aarch64、MPL-2.0，官方OpenPGP签名通过|
|标准包|71804732字节，SHA-256 `3087f45d5bd9dbc5df31c242ce79e03cb7cad7d84177b440a5ca92c107dec126`|
|安装体积|PKGINFO 291730943字节（约278MiB），设备实际占用未测|
|部署|note-firefox-20261006，runtime arch-arm-20260815-overlay-v1，profile firefox-wayland-v1|
|依赖集合|326包，新增Firefox/mailcap 2.1.54-3，共享入口包2.0.2-1；应用/运行库版本保持冻结|
|窗口链|复用Guest Wayland及现有窗口/输入/生命周期消费者，无新增Host呈现路径|

本地结构化启动argv：

```text
/usr/bin/env MOZ_SHM_NO_SEALS=1 MOZ_DISABLE_CONTENT_SANDBOX=1 /usr/bin/firefox
```

配置限定于Firefox，保留上游二进制及RDD/Utility默认沙箱；内容沙箱与sealing限制保持。当前PRoot信号根因修复、Utility默认音频验证与真实网页边界见[HTML5提示诊断](#firefox-哔哩哔哩-html5-提示诊断)，不能将本地样本通过扩大为内容沙箱全部兼容。
上游[SharedMemoryPlatform_posix.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/main/ipc/glue/SharedMemoryPlatform_posix.cpp)
提供变量影响sealing的代码依据；main源码只作机制参考，157.0精确源码对应未核实。
统一launcher提供Wayland、独立D-Bus及受管GPU环境；GPU变量存在不证明浏览器实际GPU加速。

|证据项|结果与范围|
|---|---|
|主机|供给/服务48项、app/catalog/package-manager 291项检查，Debug构建及模块边界通过|
|安装|实际StoreController签名事务新增2包、升级1包、移除0包，版本/入口匹配，其它已装应用保留|
|服务|独立HTTPS发送72102105字节，目录安装请求增加1|
|图标/描述|512×512实际绘制、11942种像素值，简介与生成字段一致|
|适配Debug|基础smoke21.5秒，rootfs/overlay READY 20260815，无签名冲突或数据清除|
|网页|用户使用临时独立profile确认百度可访问；实际Android Surface含中文正文与图片|
|收录客户端|verified及上述argv已打包并同签名覆盖安装；当前默认profile媒体验证见上方HTML5根因诊断，审核范围与GPU/安全/Release分别判断|
|渲染|捕获到L0帧；成功网页实际GPU路径、WebGL及硬解未核实|
|窗口|共享frame/圆角静态消费者检查通过；完整四角、resize和头显光学矩阵未运行|

网页Surface为1515×1151，SHA-256
`7f66063348b288e951d6e467f88aa7c9f5502edd7c9478acc27868f06b3c99f9`。
像素与日志保留项目忽略目录。默认profile和用户文档保留；临时测试profile已在无进程使用时清理。
管理员确认是当前版本可用性来源，媒体、保存、完整输入/自动矩阵及长稳没有独立通过证据。

构建、服务、安装与可选Debug复现命令见[应用中心验证](appcenter-direct-links-validation-20261004.md#复现与清理)
及[本地操作](../../AppCenterServer/docs/local-testing.md)。应用实验按用户指定范围执行。
Android Release未安装或运行，当前实验使用Debug。

## QQ Linux 安装验证

2026-10-14，目标PICO Swan B3110、Android 16/API 36、PICO OS 6.2.0、Arch ARM rootfs 20260815，使用Debug客户端1.0.28与本地testing签名发布`qq-nosandbox-20261013-r2`。QQ为Guest Linux应用，应用中心归社交；当前安装`linuxqq 5:3.2.34_53644-3`，入口`qq-wayland-unsandboxed-v4`，审核仍为unverified，等待管理员确认当前版本的登录后使用。

### 来源、供给与安装

[AUR linuxqq固定配方](https://raw.githubusercontent.com/archlinux/aur/986e89bfd4e1b1f969c1f0097696c5657e1b00e9/PKGBUILD)封装[腾讯ARM64 Debian二进制](https://qqdl.gtimg.cn/qqfile/QQNT/9.9.36/beta/9ee04bef/linuxqq_3.2.34-53644_arm64.deb)，厂商版本3.2.34-53644、渠道vendor-beta；不修改或编译QQ源码。厂商Deb为207538924字节，SHA-256为`181b895cb573548e396e54bb0548cca92ffdc1b1a4b018fa4551bb062385fdca`，SHA-512与所选AUR锁值一致，未取得腾讯独立签名。主程序`/opt/QQ/qq`为AArch64 ELF，SHA-256为`082bbf35eba9d6d348ed83b042c3bcefca2e9a772495b88fead57ef58a941da6`；许可证为LicenseRef-QQ。

[应用配方](../../AppCenterServer/apps/linuxqq/app.json)、[版本锁](../../AppCenterServer/apps/linuxqq/versions/3.2.34-53644-3.json)与[客户端选择](../../AppCenterServer/apps/client-versions/1.0.28.json)固定程序、依赖和入口。标准包`linuxqq 5:3.2.34_53644-3`为214382720字节，SHA-256为`671924556db4444063c021435de558e6d111935f6317a064fc959c0d275c7536`；项目OpenPGP签名，四个额外Arch依赖`gjs`、`js140`、`libdicom`、`openslide`均使用锁定hash及Arch官方包签名。标准包保留厂商payload、内置库和qq.desktop，添加pacman元信息，不执行Deb维护钩子。

签名发布包含372个固定包、18个应用入口和16个单应用完整依赖合集；`verify-bundles.py`逐项核对公开合集、签名目录、统一仓库数据库与成员后返回`ok`。Debug客户端同签名覆盖安装未清除应用数据，应用中心刷新显示`clientVersion=1.0.28`、`catalogAvailable=true`；QQ签名更新事务返回`Completed`，之后客户端识别本地安装版本为`5:3.2.34_53644-3`。

### 沙箱降级与启动复验

原始保护的`qq-wayland-v2`在Debug客户端1.0.25下两次从应用中心启动均于约0.75秒和0.59秒退出，未创建QQ窗口；会话输出包含`FATAL:sandbox/linux/suid/client/setuid_sandbox_host.cc:166`，要求`/opt/QQ/chrome-sandbox`由真实root持有且权限4755。目标文件实际属于Android应用UID、权限0755，当前普通UID及已验证的PRoot环境没有可用user/PID namespace；改文件模式或fake-root无法建立真实隔离。[Chromium SUID沙箱说明](https://chromium.googlesource.com/chromium/src/+/e93cf0b8/docs/linux_suid_sandbox_development.md)要求root所有权及4755，[Electron沙箱说明](https://www.electronjs.org/docs/latest/tutorial/sandbox/)说明`--no-sandbox`关闭内部进程沙箱。

用户明确接受仅QQ恢复早期无沙箱方案。中间验证确认只加入`--no-sandbox`已消除SUID致命错误，但当时共享`--use-angle=gles`入口报`EGL_NOT_INITIALIZED`且未产生窗口；同一Debug设备上的QQ专用参数对照一次性采用早期组合`--no-sandbox`、`--disable-gpu-sandbox`、`--use-angle=opengles`、`--ignore-gpu-blocklist`后创建640×575窗口并显示登录界面。由于这组图形参数作为组合测试，没有把单个参数认定为唯一原因；共享启动层仍补齐Wayland、ANGLE和禁用Vulkan参数，不对其它应用关闭沙箱或忽略GPU黑名单。

最终版本`qq-wayland-unsandboxed-v4`由应用中心正常入口启动，QQ主进程实收上述四个专用参数和共享Wayland/ANGLE参数；进程持续运行，640×575 Surface有效，PixelCopy在加载后显示完整QQ扫码登录界面。`Command:TimedOut`是启动命令三秒等待到期且程序继续运行，不代表退出；窗口、进程和像素共同证明原来的秒退故障在当前配置下已解决。Android宿主UID/SELinux隔离保留，但QQ内部沙箱已关闭，不将其记为安全隔离已通过。

当前只验证安装更新、正常入口、进程存活及登录窗口实际像素；未采集账号、聊天或文件内容。登录后聊天、文件、音视频、真实GPU加速与性能、长稳、完整窗口矩阵及头显最终合成仍需各自证据，审核保持unverified；Android Release不在本轮范围。包状态可在高级终端用`pacman -Q linuxqq`与`pacman -Qk linuxqq`复核。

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
./scripts/push-test-case-linux.sh local diff
./scripts/push-test-case-linux.sh device text/utf8-sample.txt
./scripts/push-test-case-linux.sh local images
./scripts/local-emulator-linux.sh exec /bin/sh -c 'test -f /home/spatialdesktop/SpatialStudioTestCases/text/utf8-sample.txt'
```

Android Release未安装或运行；`run-as`上传只支持Debug，Release不开放同一ADB私有目录写入。
正式keystore构建、换签安装及静态smoke命令见
[Release用户验证](appcenter-direct-links-validation-20261004.md#release-用户验证)；
换签会清app数据/rootfs/home，需重新准备环境。静态smoke仅断言无probe receiver及非DEBUGGABLE，
不验证上传、文件打开、窗口、像素或头显目视体验。

## Moonlight 启动闪屏与硬解诊断

### 当前设备启动与缩放日志

升级前2026-10-08的moonlight-qt6.1.0-7日志记录刚打开约2～3秒及拖动缩放闪屏，固件build为20260929123621。以下UTC区间保留公共同步缺陷的直接证据；当前版本与原故障复验结果见[弹窗根因及验证](#moonlight-手动添加计算机弹窗闪屏)。

| 范围 | 直接证据 | 判断边界 |
|---|---|---|
| 04:24:16.820～04:24:21.208的前次窗口 | Surface始终1608×791；258次L1 fence检查，46次未就绪并保留上一帧 | 启动时确有同步超时；没有反复重建Surface的证据 |
| 当前窗口04:27:08.353起的前三秒 | 137次呈现，42次fence未就绪均保留上一帧 | 没有逐帧闪白像素与fence的对应关系 |
| 04:27:28.843～04:27:31.600缩放段 | 127次呈现、116个新dma-buf；13次fence未就绪，7次保留上一帧、6次仍上传新纹理 | 同步缺口已落实到代码和执行路径；白帧因果尚未实验证明 |
| 当前窗口稳定截图 | Surface1768×1064，硬解警告、灰色背景与控件完整可见 | 单张截图不覆盖启动或缩放瞬态 |

升级前共享实现的具体缺口位于`native/crates/host-renderer/src/tree.rs`的L1导入：上一张完整纹理必须与新buffer尺寸一致，否则被过滤；fence等待5ms未就绪且没有匹配纹理时仍继续上传。缩放段在04:27:29.101、29.180、30.525、30.906、31.183、31.413出现这条路径，紧随其后的呈现均为`l1_allocations=1`，单帧耗时约24～38ms。`linear.rs`的`sync_start/sync_end`还忽略同步调用结果，现有日志不能判断这些调用是否成功。不能因为随后调用CPU缓存同步就认定GPU已完成；[Linux 6.6官方dma-buf契约](https://kernel.org/doc/html/v6.6/driver-api/dma-buf.html)明确区分缓存一致性与设备完成同步，调用者仍须等待buffer可读。本轮联网核对日期为2026-10-08。

当前共享L1已修正首帧/新尺寸同步、缓存同步错误和纹理历史合同，具体实施与动态证据见[弹窗诊断](#moonlight-手动添加计算机弹窗闪屏)。升级前六次未就绪上传证明该合同缺口存在；这些公共修复单独不能消除源附件残留，当前A840清屏分支修复后的原弹窗已复验通过。

升级前应用启动输出包含VAAPI初始化失败、VDPAU不支持Wayland、缺少Vulkan视频解码扩展及H.264最终选择yuv420p；这是硬解能力自检失败。[Moonlight 6.1.0自检实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/systemproperties.cpp)在隐藏SDL测试窗口检查解码器后销毁它，[主界面实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/main.qml)依据结果打开警告。日志中的多次渲染器初始化不能等同实际串流或Qt主窗反复换renderer；缩放时也会闪屏，不能将缺硬解认定为闪白根因。`guest_cmd_launch`的pending/TimedOut仅表示停止等待命令退出，窗口已正常映射；前次退出码0，未见该次Moonlight崩溃证据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不以硬解缺失解释主界面闪白 | 缩放也触发；Surface未反复销毁 |
| PRoot | 待查：仅有真实同步调用差异时再修 | 本轮未取得PRoot误传证据 |
| Linux公共环境 | 不改：保持当前签名依赖和GPU配置 | 自检错误不能证明公共包缺失 |
| 共享平台 | 修复：新尺寸就绪与纹理保留合同 | 公共同步缺陷及最终模块回归分别有证据 |
| 应用自身 | 不改：保持正常材质 | 当前源帧根因在芯片清屏分支，原弹窗已复验 |

本轮证据在本机`tmp/spatial-device-debug/`，不入库。复核入口为`scripts/device_debug.py windows`、按实时windowId执行`capture`及`collect`；用上述UTC区间筛选events.jsonl与events-native.jsonl，并对照session-output.log。本节保留升级前日志证据，当前同步返回值与弹窗像素证据见下述诊断；启动/缩放与头显逐帧对应、Release仍未证明。

### 当前设备硬解能力与接入条件

2026-10-08按管理员要求分析硬解可行性。本轮只读取设备`dumpsys media.player`、复用前述启动输出与既有宿主媒体证据，并核对官方源码；不启动播放、不开关窗口、不重启会话、不安装APK，完整矩阵零次。设备仍为Swan/Android16、固件build `20260929123621`，Moonlight Linux包 `6.1.0-7`。结论为：宿主具备硬解能力与已有实际使用基线，当前Linux入口缺少调用宿主硬解的后端；不能将Linux警告解释为整台设备没有硬件解码器。

| 格式 | 当前固件实际登记的非secure解码器 | 声明范围 | 实际验证边界 |
|---|---|---|---|
| H.264/AVC | `c2.qti.avc.decoder`及`.low_latency`变体 | vendor=1、software-only=0、hw-accelerated=1；Baseline/Main/High | 既有宿主AVC与1080p60解码基线保持；本轮未新解码 |
| H.265/HEVC | `c2.qti.hevc.decoder`及`.low_latency`变体 | 同上；Main/Main10及HDR profile | 既有宿主HEVC播放基线保持；Moonlight/HDR串流未验 |
| AV1 | `c2.qti.av1.decoder`及`.low_latency`变体 | 同上；Main8/Main10及HDR profile | 本轮仅枚举；实际解码及串流未验 |

三类解码器均声明Surface输出，能力点包含1920×1080且高于60fps；因此1080p60的AVC/HEVC宿主接入具有依据。但能力点、厂商hardware属性及max-concurrent-instances均不等同实际帧率、并发保障或头显时延，不能直接承诺4K/高刷/HDR。已有实际宿主范围见[媒体与性能](#媒体与性能)，当前Debug libmpv与旧framework成绩仍分别维护。[Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)也说明hardware属性由厂商提供；具体可用性仍须真实码流、实际codec与输出帧证明。

低延迟变体的能力记录含`feature-low-latency=0`，此处不是运行时开关或“不支持”：[Android16能力解析](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/media/java/android/media/MediaCodecInfo.java)将存在的feature登记为supported，值大于0才登记required。[KEY_LOW_LATENCY](https://developer.android.com/reference/android/media/MediaFormat#KEY_LOW_LATENCY)是独立的解码配置请求；该请求能否生效及实际时延须配置返回值和码流验证，不能只按变体名称或能力字段验收。

关于“警告前尝试硬解是否造成闪屏”：[Moonlight6.1.0的getDecoderInfo](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/session.cpp)会依次测试HEVC Main10、AV1 Main10、普通HEVC及H.264，并可能尝试软件HDR渲染；[自检入口](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/systemproperties.cpp)在Wayland专用线程里创建隐藏SDL窗口并等待测试完成，[主界面](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/main.qml)随后根据结果显示警告。[FFmpegVideoDecoder](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/video/ffmpeg.cpp)的test-only使用测试帧初始化并验证解码，不是远端串流。自检确实可能通过图形资源建立/销毁或GPU负载间接诱发呈现异常，但本轮没有取得自检区间与白帧的严格时序对应；警告尚未可见不表示自检仍在执行。升级前日志未成功调用Android解码器，缩放在自检完成后仍闪屏；当前桥自检已真实出帧并释放，持续频闪另由清屏分支修复及原弹窗复验证明，不能以获得硬解代替显示根因修复。

升级前Linux入口的VAAPI初始化失败，VDPAU不支持当前Wayland路径，Turnip未提供所需Vulkan视频解码扩展，最终选择yuv420p。Android的QTI codec通过MediaCodec/Codec2体系访问，并非安装普通Linux驱动或强制硬解选项就能获得；PRoot的路径映射/fake UID不创建该接口。Android NDK的[libmediandk](https://developer.android.com/ndk/guides/stable_apis#media)及[FFmpeg MediaCodec后端](https://github.com/FFmpeg/FFmpeg/blob/n8.0/libavcodec/mediacodecdec.c)证明Android原生路径存在，不证明Arch glibc程序可以直接加载Android Bionic库或已经打通本项目跨域接口。

| 路线 | 可行性判断 | 尚缺工作 |
|---|---|---|
| 保持现有Linux包，仅切选项/装依赖 | 当前证据不支持获得硬解 | 没有可用的宿主解码调用与帧输出契约 |
| 为Linux入口接入宿主硬解桥 | 有依据，属于新增平台能力 | 压缩码流IPC、codec适配、输出Surface/窗口身份、音画与关闭恢复 |

当前Linux应用通过独立`codec-bridge`接入通用MediaCodec后端，首版回传紧密YUV420而非RGBA，保留Guest GPU颜色转换与L1窗口呈现；此路线有CPU复制，是否满足帧率须实际连续输出验证。宿主Surface直接输出属于后续优化，`media-bridge`宿主播放器不冒充此协议。推荐最小目标为单路1080p60 SDR AVC/HEVC，验明实际QTI实例、连续输出、低延迟效果及空间缩放/重建后再扩张。串流协议、音频、输入、网络抖动和PICO最终呈现会影响端到端体验，不能以解码吞吐独自完成串流验收；不重启已闭死的Guest-owned L2路线。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：利用公开MediaCodec接口 | 当前固件登记三类QTI硬解，已有宿主基线 |
| PRoot | 不改：不以虚拟身份或路径模拟解码接口 | Guest缺后端，不是已证调用转译错误 |
| Linux公共环境 | 不改：不以安装通用驱动冒充宿主接入 | 现有VAAPI/Vulkan检测失败 |
| 共享平台 | 修复：共享MediaCodec协议与有界原生帧复制 | 正式APK输出真实AVC/HEVC帧 |
| 应用自身 | 修复：私有FFmpeg添加真实硬解后端 | 原程序不具备宿主跨域调用 |

本轮官方资料读取日期2026-10-08。PICO中文索引工具访问失败，采用中国大陆英文索引，语料声明OS6.1；[视频概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_video_video-overview.md)区分内置播放器与第三方Surface接入，不能证明当前OS6.2的码流性能，也不是现有Planar路径转ECS的决定。证据本地保存在`tmp/spatial-device-debug/`，不入库。当前共享桥与私有FFmpeg已通过正式Debug本机硬解及正常入口自检，硬解弹窗消失，保持unverified；AV1、Main10/HDR未开放，低延迟实际生效、Moonlight串流、高刷/共存、头显与Release仍未证明。管理员本轮已授权实施及必要验证，不重复无关完整矩阵。

### Guest 硬解实测与实施边界

2026-10-08，升级前Guest为FFmpeg n9.0.2/libavcodec63.1.102；固定H.264码流实测VAAPI无法创建设备、VDPAU无法打开X11 display、V4L2 M2M报Permission denied，Guest未见video或DRI节点。Vulkan缺少VK_KHR_video_decode_queue，命令exit0来自软件回退；系统FFmpeg未含可用MediaCodec后端。当前固件及运行架构不能向这些后端提供真实接口，停止该范围的兼容尝试，不以安装库、fake UID或放宽保护代替能力。

宿主公开MediaCodec在同一APK真实UID下已输出AVC/HEVC实际测试帧，证明受控跨域接入可行。AV1的Moonlight测试帧在已检查配置下未出帧，不能据枚举宣称可用，也不能据此否定所有AV1码流；AV1和Main10/HDR不纳入当前产品支持范围。不另建Android版应用、直接Surface呈现或替代运行架构，本轮只完成已授权的8bit AVC/HEVC共享协议与正常入口复验。

### Moonlight 硬解桥实施与验证

2026-10-08按更新故障流程复核范围：宿主公开接口有真实硬解输出，Guest缺少跨域调用是具体机制，共享桥属于管理员明确授权且实机可行的本轮目标；不改固件、权限、PRoot隔离或窗口架构。闪白只保留证据和待定位状态，本轮执行一次无窗口协议/性能检查及一次正常入口开闭，最大一个测试窗口，完整矩阵零次；达到本机硬解与弹窗证据后停止。

最终Debug客户端清单1.0.12，Moonlight标准包6.1.0-9，私有FFmpeg9.0.2/libavcodec63。APK SHA-256为575b169837eefc00420522f54ef4463a1cc34dcd5fa149cbfea5b0de10329067；同Debug签名覆盖安装，dataReset=false，未清应用数据、rootfs或Linux home。正常PackageService签名update为Completed、reindexFailed=false，实际安装版本6.1.0-9，既有已装入口及内置终端保留。目录签名、客户端身份及12合集/14入口统一数据库契约通过；本地开发USB转发仅改变配置端口，不改变TLS、签名或权限。

[codec-bridge模块](../../SpatialStudio/codec-bridge/AGENTS.md)及[协议v1](../../SpatialStudio/codec-bridge/PROTOCOL.md)由启动器注入端点与真实UID；Host只选非secure硬件AVC/HEVC，双方校验peer UID，尺寸、长度、等待与双连接预算有界，断开、异常或会话停止释放codec。宿主Image由NDK函数按真实crop、rowStride、pixelStride和buffer边界收拢为I420，Guest复制进AVFrame，明确为cpu_yuv_copy；保留单PRoot、既有Guest GPU颜色转换与L1呈现，不宣称零拷贝。

[FFmpeg源码补丁与构建](../../AppCenterServer/apps/moonlight/patches/README.md)固定来源/hash及工具链，附加库仅安装到usr/lib/spatialstudio-codec，本包ELF通过RUNPATH使用，不替换系统FFmpeg。Moonlight原程序、测试帧、自检和警告条件保留；原FFmpeg缺少Android公开接口的跨域消费者，PRoot不应虚构此接口。诊断工具匹配该私有库的源码、头文件和ABI，不将私有LD_LIBRARY_PATH注入其它系统应用。

| 正式Debug检查 | 实际结果 | 证明边界 |
|---|---|---|
| AVC/HEVC测试帧 | 各输出1280×720 I420共1382400字节，与软件参考逐字节一致 | 真实解码与plane收拢正确，不等同网络串流 |
| 1080p60素材，各120帧 | AVC 838.97ms、143.03fps；HEVC 826.57ms、145.18fps | 单次无窗口吞吐，不能承诺端到端60fps或头显延迟 |
| flush、EOS、close | AVC/HEVC均在flush后出帧，PTS12345/23456正确，正常释放 | 当前协议基本生命周期通过 |
| 不支持codec、10bit、越界尺寸、超长packet | 四项返回负状态并关闭 | 已检查的拒绝条件通过，非完整安全矩阵 |
| 正常应用中心入口 | Moonlight选择hevc_spatial，实际c2.qti.hevc.decoder.low_latency输出1帧后释放 | 原应用自检通过，非单纯枚举 |
| 实际Surface | 1608×791，计算机列表完整，无硬解缺失弹窗 | 自检完成后的PixelCopy，不覆盖全部启动瞬态 |
| 管理员目视 | 本次启动没有闪屏 | 一次启动改善；拖动缩放、重复启动及闪白因果未证 |

日志关键证据为07:18:33.045Z的guest_codec_open（hardware=true、HEVC、1280×720），07:18:33.165Z的guest_codec_close（frames=1、peer_closed）；session output记录Spatial MediaCodec hardware decoder及Chose SdlRenderer for codec hevc_spatial。原AV1/Main10尝试和VAAPI失败日志仍可能出现，随后8bit HEVC自检成功；不能将前面的不支持格式日志解释为全部硬解失败。[Moonlight6.1.0上游实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/video/ffmpeg.cpp)允许注册实际硬件FFmpeg decoder并以测试帧验证。本机证据保存在tmp/moonlight-codec-work及tmp/spatial-device-debug，不入Git。

AVC/HEVC本机硬解与缺失弹窗问题已解决；应用仍为unverified，管理员尚未配对，网络串流、音画同步、实际低延迟效果、高刷/共存、AV1、Main10/HDR未验证或未开放。当前Debug版本的清屏根因、窗口回归及原弹窗头显复验见[弹窗根因及验证](#moonlight-手动添加计算机弹窗闪屏)，不能将本机硬解通过继承为网络串流验收。

本轮自建Moonlight窗口、Guest临时协议/解码工具、码流与原始YUV、ART探针和候选临时库已精确清理；保留产品模块、签名包、最终Debug与脱敏结果。



### Moonlight 手动添加计算机弹窗闪屏

2026-10-09最终Debug客户端1.0.15、Moonlight6.1.0-9、Qt6.11.2、Guest Mesa26.2.2/GPU rev16，Host为Android16/PICO OS6.2、Spatial BOM6.0.0。APK SHA-256为1fcd9ef28f61e96785ab4c09f4dc4cc258b7c9d0f6c4f302b5f6b7b208e3f78d；同Debug签名覆盖安装，dataReset=false，未清应用数据、rootfs或Linux home。APK、GPU供给标记及实际加载库摘要一致；最终正常应用中心入口的添加计算机弹窗已打开并获得焦点，管理员确认“不再频闪”。该故障在当前版本及配置下复验通过，应用保持unverified，串流尚未配对。

根因的可观察机制位于Guest Turnip A840清屏分支：应用请求完整清屏后，实际附件仍保留旧底色，半透明模态遮罩继续混合形成反复变亮。[Moonlight6.1.0对话框](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/NavigableDialog.qml)复用ApplicationWindow内容树；[Qt6.11.2 Material Dialog](https://github.com/qt/qtdeclarative/blob/v6.11.2/src/quickcontrols/material/Dialog.qml)使用模态遮罩，[暗主题遮罩](https://github.com/qt/qtdeclarative/blob/v6.11.2/src/quickcontrols/material/qquickmaterialstyle.cpp)为0x99fafafa。RGB48底色正常混合一次约为169，再次混合得到218、237；源FBO在提交Host前已出现清屏残留，完整写掩码、scissor关闭、GL错误为零。焦点保持且硬解自检已释放，持续频闪期间未重建解码器。GPU内部失效究竟涉及固件执行、缓存还是其它状态尚未唯一证明。

直接根因修复为[0007](../../upstream/patches/mesa/0007-a840-use-gpu-blit-clears.patch)：仅在已识别Adreno840芯片的GPUProps设置has_generic_clear=False，使用Turnip既有GMEM/sysmem GPU blit清屏。保持真实GPU、图形API及正常材质，不按应用名称配置。发布时重建Mesa制品、更新manifest摘要并提升GPU_PROVISION_REV；当前标记为gpu-rev-16-mesa-26.2.2-a840-gpu-blit-clears。补丁选择的机制与独立对照一致，但有限采样及一次头显复验不证明全部工作负载或长期稳定性。

| 检查 | 实际结果 | 证明边界 |
|---|---|---|
| 修复前原弹窗Surface | 1608×791内容完整，背景169、218、237交替 | 源像素异常，PixelCopy不代表头显最终合成 |
| generic clear默认路径 | rev14缩放前后94个源样本中32个异常，验证层错误0 | 零报错不等于颜色正确 |
| GPU blit独立对照 | 同版实际Turnip，缩放前后94/94正常，清屏后均48，正常关闭 | 已有GPU路径的因果干预，不代替产品默认验收 |
| rev16产品默认路径 | 缩放前后94/94源帧均169，清屏后均48，实际验证层错误0，正常关闭 | 映射验证层且安装回调；没有进程芯片覆盖或替代ICD |
| 最终完整quick回归 | 178.5秒、单轮开闭，全部脚本断言通过 | Vulkan/Turnip及OpenGL/Zink真实L1像素、方向、全屏、自然缩放、双顶层/parent/popup/subsurface、正常及强制关闭 |
| 正常Moonlight原弹窗 | 正常入口实际出窗，添加弹窗Surface完整，底色169，管理员确认不再频闪 | 当前版本原触发操作通过；未扩大为全部头显场景 |
| 当前本机硬解 | 03:01:09.617Z hardware=true，QTI HEVC解码；03:01:09.746Z输出1帧后正常释放，应用选择hevc_spatial | 真实本机自检，不是网络串流验收；AVC独立通过证据见下述链接 |

既有共享同步、完整纹理刷新及透明输出修复保留。[内核dma-buf合同](https://docs.kernel.org/driver-api/dma-buf.html)要求先等待GPU完成，再以START/END包围CPU访问；错误和超时不能当成就绪。同步失败时保留同尺寸last_good，没有有效旧图的新尺寸整帧延期，最长1秒，不呈现缺失元素的树。[Smithay0.7.0损伤](https://github.com/Smithay/smithay/blob/v0.7.0/src/backend/renderer/utils/wayland.rs)相对于renderer上次看到的surface commit，而纹理缓存属于不同wl_buffer槽位；没有逐缓存图像的损伤历史时采用完整刷新，上传量可观测。这些公共合同修复单独不足以消除原频闪。

另有两项实际日志错误已独立修复，不能全部归为上述清屏根因。0005修复Kopper提前复用呈现信号量：绘制timeline不保证呈现等待完成，交换链图像重新获取后的等待才允许复用；异步回调完成后退休资源，保持已有未扩展WSI的QueueWaitIdle约定，依据[Khronos复用规则](https://docs.vulkan.org/guide/latest/swapchain_semaphore_reuse.html)。0006在最终附件准备处覆盖延迟及最终深度/模板CLEAR，并用完整读写访问掩码生成一次屏障，避免GENERAL路径分拆屏障后省略清屏写同步。最终Debug缩放前后94个源帧的实际验证层错误0，完整窗口回归通过；呈现VUID-vkQueueSubmit-pSignalSemaphores-00067及SYNC-HAZARD-WRITE-AFTER-WRITE未再出现。

交付构建还修复了公共缓存失效规则：重新解包锁定tarball恢复旧头文件mtime，移除结构字段后Ninja复用旧布局对象，曾导致GPU堆错读为1字节。源码布局检查得到新dev_info大小792、heap偏移8272；旧大小796、heap偏移8280，新heap.flags也位于8280，值为1，解释了错位读取。脚本现比较源码包、补丁、脚本及编译模式摘要，输入变化时清理对象缓存；rev16完整重建后真实堆分配、实际GL/Vulkan出图及完整回归通过。该构建问题与原弹窗清屏问题分别归因，不解释为宿主硬件能力缺失。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：维持当前权限与窗口架构 | 已有实际GPU输出及公开硬解接口 |
| PRoot | 不改：没有新增调用转译错误证据 | 异常在GPU清屏与混合路径 |
| Linux公共环境 | 修复：芯片清屏分支选择与附件同步 | 同版generic clear异常，GPU blit对照及产品正常 |
| 共享平台 | 修复：保留同步与纹理历史合同修正 | 公共缺陷独立成立，最终模块回归通过 |
| 应用自身 | 不改：维持正常材质与输入行为 | 源附件在正确清屏请求之后仍残留旧色 |

当前正常入口回执为Command:TimedOut，表示前台程序未在命令等待预算内退出；实际成功运行依据真实窗口、Surface、peer及交互证据，而非回执。目标进程只加载默认/opt/spatial-gpu库和ICD，没有LD_PRELOAD、验证层、芯片覆盖或替代驱动。焦点使用管理页同一“显示窗口”产品路径核对。[PICO官方窗口状态文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分focused、onstage与sighted；2026-10-08官方索引声明OS6.1语料，设备OS6.2状态及最终体验以实测为准。

本机硬解缺失弹窗已解决，AVC/HEVC输出、拒绝条件和协议生命周期证据见[硬解桥验证](#moonlight-硬解桥实施与验证)。最终Debug原弹窗频闪已解决；实际网络串流、端到端60fps及共存、AV1、Main10/HDR和清屏实现的性能差异未验证。Release不在本轮范围。自有诊断窗口、Guest读回库、验证层副本、缓存/等待开关及RD副本已精确清理，正常Moonlight保留供用户使用；原始证据仅保存在本机忽略目录，不入Git。

### 既有像素对照与硬解边界

通用输出密度修复保持：在Wayland client身份校验后、insert/registry dispatch前初始化output密度，提交/销毁同步surface树的output enter/leave，不按应用名特判。修复前Qt首绑scale1、随后才更新scale2，buffer_scale未同步，实际主界面被裁切；修复后首绑scale2、buffer_scale2、逻辑geometry1286×633与完整Surface布局已真机证明。完整布局通过不等于闪屏解决，当前状态见[弹窗诊断](#moonlight-手动添加计算机弹窗闪屏)。

升级前Moonlight6.1.0-7、Qt6.11.2与Mesa26.2.2的启动段密集PixelCopy取得以下证据：默认GPU180/180张、单项完整上传178/180张、单项Host blit透明clear179/180张均仍有背景169↔218或近白跳变；软件Qt177/180张在弹窗出现后保持169，未获头显确认。每轮180请求、缩略输出256×125、原Surface1608×791且没有resize。这排除了“末段稳定截图就证明启动无闪白”的说法，但没有证明具体责任层。软件路径未进入产品，也不计GPU Gate通过；当前完整刷新依据缓冲纹理历史合同、Host clear依据透明输出合同保留，各自修复范围与原频闪分开判断。

VAAPI/VDPAU及Turnip Vulkan视频扩展的宿主限制保持；图形GPU出图不等于硬件视频解码。升级前入口未接入Host解码，当前AVC/HEVC实际硬件输出及缺失弹窗已解决，见[硬解桥验证](#moonlight-硬解桥实施与验证)。网络串流、音画同步与实际时延不由本机解码或弹窗消失推导。

官方依据为[Wayland输出与surface合同](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)、[Qt6.11.2 Wayland窗口实现](https://github.com/qt/qtbase/blob/v6.11.2/src/plugins/platforms/wayland/qwaylandwindow.cpp)、[Moonlight6.1.0主程序](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/main.cpp)及[EGL交换语义](https://github.com/KhronosGroup/EGL-Registry/blob/main/sdk/docs/man/eglSwapBuffers.xml)；这些合同不能独自证明当前频闪根因。当前Debug构建与未证明范围统一见上述弹窗诊断。

## VS Code、Moonlight 与 Remmina VNC 安装

目标为 Guest Linux 原生 Wayland 应用；成功证据为固定版本签名事务完成、实际 pacman
元信息及程序/依赖存在、应用中心入口与代表性主界面。远程连接与串流、GPU/解码、
头显光学效果及 Android Release 分别记录，不由安装成功推导。

来源与供给：

|应用|版本与来源|当前适配|
|---|---|---|
|Visual Studio Code|微软官方ARM64 Deb 1.140.0-1790759479，当前封装为code 1.140.0-4|保留payload和许可，不执行Deb维护钩子；包内CLI及既有ChromiumLaunch提供Wayland/ANGLE与no-sandbox，Electron沙箱隔离降低|
|Moonlight|Arch Linux ARM签名moonlight-qt 6.1.0-7|qt6-wayland作为必需附加运行包随主包安装，沿用统一Wayland/音频/GPU环境|
|Remmina VNC|Arch Linux ARM签名remmina 1:1.4.43-3|libvncserver随主包安装；只作为VNC客户端，不启动服务端|

上游依据：[微软Linux安装](https://code.visualstudio.com/docs/setup/linux)、
[固定下载版本接口](https://code.visualstudio.com/docs/supporting/faq)、
[Moonlight ARM包与构建要求](https://github.com/moonlight-stream/moonlight-qt)、
[Moonlight ARM包](https://archlinuxarm.org/packages/aarch64/moonlight-qt)、
[Remmina ARM包及VNC可选依赖](https://archlinuxarm.org/packages/aarch64/remmina)、
[Remmina VNC说明](https://remmina.org/remmina-vnc/)。来源、hash及许可由各款版本锁维护。

配方extraPackages冻结供给；installExtraPackages指定其中必需运行组件，由生成的APK
注册表传到CandidateProfiles.installationPackages，再进入StoreController/PackageService的
完整签名事务。已有仅供给的extraPackages不改变安装目标；服务端不下发执行命令。
2026-10-06，Swan/Android16/PICO OS6.2 Debug：clientVersion 1.0.3，
实际APK SHA-256 `c1632817f5c917f004ce9dd5aa9d1e740bcfed37ea79a1c74e94f79a2f7136f7`。
签名发布`vscode-moonlight-remmina-r2-20261006`含361包/724成员，入口规则2.0.5-1；
保留原326包输入的非策略包版本及字节。三款真实客户端事务Completed，实际pacman版本、
受管file来源、主入口及512px APK图标一致；最终完整列表16入口审核通过。
qt6-wayland 6.11.2-1及libvncserver 0.9.15-1随主包实际安装，Qt平台插件libqwayland.so、
Remmina VNC插件与libvncclient.so存在。53项供给测试、完整Gradle构建/单测、模块边界及
最终Debug基础smoke15.8秒通过。三款仍unverified，待管理员确认指定版本及有效配置。

以下代表性内容检查中的VS Code版本为1.140.0-2；当前修订4的安装及CLI项目树证据见[终端命令入口](#vs-code-终端命令入口)。

代表性内容的PixelCopy证据：

|应用与内容|实际Surface|截图SHA-256|
|---|---|---|
|VS Code打开main.c，并在集成终端make/运行成功|1500×1000|`66b5f0596c24e294ffe6b1a23f508738b85147c4d585997531c035defef9eaec`|
|VS Code经Open Folder打开c-hello，显示项目树与Makefile/README|1500×1000|`589caff1237415ce81eeea6a4226a529f025d263bdedce6954760496050ca548`|
|Moonlight Computers主界面|1608×791|`2a29613fe91ecfb34c9abab7b6e6cc46fdce82738c56fc609afce36c5dc1381a`|
|Remmina主界面默认VNC协议，地址为空|841×559|`1efdba765b744b87f54ea475fd0c0f987b2f182fe4291b111b27505c79233044`|

Moonlight实际显示未检测到可用硬件视频解码器；启动能力自检中VAAPI初始化失败、
Turnip设备缺少VK_KHR_video_decode_h264/h265/av1，FFmpeg H.264最终选择yuv420p。
这证明当前探测未获得硬解，不证明串流帧率/时延或Android MediaCodec路径。
未提供远端服务，未建立Moonlight串流或VNC连接，未使用任何连接凭据。
VS Code扩展安装/智能补全/调试、GPU路径及性能、完整共享窗口矩阵和头显输入/光学效果未证明。

临时窗口均正常关闭，源码保留，生成二进制及临时runner清理；未清app数据/rootfs/home。
一次早期覆盖安装前置检查失败而命令继续执行，运行窗口曾中断；随后改为失败即停止，
覆盖安装与换源均要求无Linux窗口且受管会话已停止，最终检查没有遗留测试窗口。

Debug复现（匹配当前1.0.5供给与配置；前述代表性内容证据仍按实际版本记录）：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app vscode
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app moonlight
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app remmina
```

Android Release未在该范围验证，当前实验使用Debug。



正式keystore必须存在；Debug与Release签名冲突需卸载后重装，会清除app数据、rootfs及
Linux home，需恢复rootfs/overlay和应用。Release smoke只断言无probe receiver及非
DEBUGGABLE等静态项，不覆盖三个应用的实际功能、远程连接/串流、空间位置、透明边缘、
清晰度或头显输入体验。

## VS Code 终端命令入口

2026-10-07，Swan / Android 16 / PICO OS 6.2.0，Debug、arm64、rootfs/overlay
20260815。客户端清单为1.0.5，发布源为`vscode-cli-20261007`，实际包为
`code 1.140.0-4`及`spatialdesktop-app-entries 2.0.5-3`。
本轮独立保存并在安装后及CLI验证后核对设备APK SHA-256：
`4276779bdeabaab79908f74bc11277eb65ee1a086ca0923dc9ea41e6f5e7264b`。

微软Deb将命令链接创建放在postinst；当前重封装仅保留payload并不执行Deb维护脚本，
因此旧包含`/usr/share/code/bin/code`却缺少`/usr/bin/code`。
[上游CLI说明](https://code.visualstudio.com/docs/configure/command-line)规定Linux终端通过PATH使用`code`。
修订包通过版本锁声明目标与hash，直接提供由pacman管理的`/usr/bin/code`包装入口，
调用原厂CLI并带上现有ChromiumLaunch的Wayland/沙箱/ANGLE适配参数。
用户显式同名选项优先，argv和`--`后的文件参数保持。无需修改shell配置。

已验证：

- 主机66项服务端测试通过，包括真实Deb重封装、安装包内容、PATH运行、argv/选项覆盖、
  目标hash与路径拒绝、冻结依赖及同版本不可覆盖。Gradle `test testDebugUnitTest checkModuleBoundaries`
  与Debug构建通过。2602个原厂payload文件的内容及mode保持，仅增加`usr/bin/code`；
  相对前一部署发布，359个其它包及签名字节不变。
- 全部12个完整依赖合集的成员、hash、gzip及统一签名数据库核验通过。
  同签名Debug覆盖安装未清除应用数据，基础smoke16.5秒通过：arm64/targetSdk 36、
  Debug探针、rootfs READY及离线底座；未执行完整GPU/窗口矩阵。
- 已安装条目的install探针不执行升级，因此通过真实StoreController卸载旧主包、
  重启会话切换发布源后安装新包，签名事务Completed。实际包版本、受管本地来源、
  入口规则包、列表及图标检查通过。保留Linux home、测试项目和`.config/Code`。
- 新建foot终端运行bash，普通用户UID=1000。`command -v code`输出`/usr/sbin/code`
  （Arch的bin/sbin合并路径），`pacman -Qo /usr/bin/code`确认归属`code 1.140.0-4`。
  `code --version`输出1.140.0、commit `07f806f999227108933c2e30515b26eecc1fda74`、arm64；
  `code --help`输出使用说明。进入`~/SpatialStudioTestCases/development/c-hello`执行
  `code .`退出0并创建新的VS Code窗口；这条bash子命令未经过Host的Chromium argv适配。
- PixelCopy实图：foot 1588×973可见命令路径、包归属、版本及退出0；
  VS Code 1500×1000可见c-hello项目树、include/src/Makefile/README和编辑器。
  两张图均有实际内容、四边完整，没有全黑；不据此宣称头显合成或完整GPU Gate通过。
  原厂CLI仍输出`/proc/version`权限提示和Chromium选项转交提示，本次命令及项目启动成功。
- 已关闭本轮两个探针窗口并删除三份专属缓存脚本/日志，修订后的VS Code保留供用户使用。
  原始证据仅留项目忽略目录`tmp/vscode-cli-fix/`与`tmp/spatial-device-debug/`。

复验命令：

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app vscode --mode install
```

已安装旧包时须从应用中心卸载后重装；切换发布源前关闭窗口并停止Linux会话。
安装检查不会把已安装条目自动升级，也不能在活跃包服务中修改发布源。
终端手测为`command -v code`、`code --version`、`code --help`、在目标目录执行`code .`。

管理员对修订4的应用验收尚未确认，保持unverified；扩展、远程开发、完整GPU/性能、
头显目视及Release中的应用功能未证明。Release安装与静态smoke见[Release构建与安装](#vs-code-修复版本的-release-构建与安装)。



Debug与Release签名冲突需卸载重装，会清除app数据、rootfs及Linux home，须先备份并重新安装环境。
Release smoke只检查ABI/SDK、无Debug探针和非DEBUGGABLE等静态项；不会验证VS Code下载、
终端命令、项目编辑或头显画面/输入，以上仍须用户在Release实际操作确认。

## VS Code 修复版本的 Release 构建与安装

2026-10-07，用户明确要求执行Release构建、安装和smoke。本轮使用已提交且通过Debug验证的
`63f7cdd4c57a230ec26b8a41eac4cceb74ad22f6`建立独立worktree，未纳入工作区正在修改的
输入/应用分类代码。选择清单为`AppCenterServer/apps/client-versions/1.0.5.json`，APK固定候选
注册表锁定`code 1.140.0-4`。独立源码与构建目录已清理，签名APK及回执留项目忽略目录。

已验证：

- `assembleRelease checkModuleBoundaries`成功，Release构建包含原生组件、离线rootfs与guest-base，
  使用既有`scripts/gen-keystore.sh`生成的项目持久RSA2048密钥签名；密钥/配置权限0600且被Git忽略。
  `apksigner verify`成功，APK签名证书hash与该keystore导出公钥证书一致，未使用默认Android Debug签名。
- Release APK SHA-256：`76edabbe0401d01696765ecc416cfe51d8acd988b5e13ecc59f057427de33f55`；
  文件大小815133028字节。构建资产中存在离线底座与rootfs，候选版本与1.0.5清单一致。
- 换签前在停止应用后完整备份Linux home和管理页设置，并实际遍历gzip/tar核验归档可读。
  备份仅保存在忽略目录`tmp/vscode-release/linux-home-and-settings.tar.gz`，不提交个人数据。
- Debug→Release签名冲突实际触发卸载后重装，清除应用数据、rootfs、已安装应用及Linux home。
  安装后和smoke后均核对设备base APK hash与本轮签名制品一致。
- Release静态smoke通过，耗时15.0秒：targetSdk 36、arm64-only、无RuntimeProbeReceiver、
  DevProbeReceiver和BackgroundVideoBenchmarkService、非DEBUGGABLE。APK及实际设备均无DeviceDebugProvider。

边界与恢复：

当前真机为Release，Linux环境尚未重装，备份未回写。
在管理页首页点击“准备应用运行环境”并确认可重新安装离线环境；rootfs READY、foot/yay、
用户文件恢复及Release头显目视尚未验证。换签清除不会由静态smoke自动恢复。
当前代码仅在Debug创建本地测试ProjectRepository并注入配置/开发CA，Release不包含该配置，
因此当前Release不能通过本地测试应用中心重新安装VS Code；公网可信来源接入仍待实现。
本轮没有验证Release的`code`命令、项目编辑、GPU/媒体、输入或空间窗口画面，
前述Debug CLI实图证据不能替代这些功能验收，应用继续保持unverified。

复现命令（使用记录的已提交源码版本及本地正式签名配置）：

以下命令仅在用户再次明确要求该历史Release专项时用于复现，当前Debug实验不执行。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleRelease checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

当前keystore需保留以继续使用同一签名更新；缺少正式签名配置时安装入口拒绝回退到Debug签名。
安装与smoke报告、签名校验、制品hash和备份回执均在`tmp/vscode-release/`。

## C源码测试项目与工具来源

2026-10-06，使用项目测试集skill按差量上传六个小文件及Makefile更新，保留已有素材和home。
Guest UID下GCC 16.1.1、GNU Make 4.4.1编译两个C源文件，运行输出：

```text
Hello, SpatialStudio!
19 + 23 = 42
```

readelf确认ELF64/AArch64；主机make run也得到相同输出。Guest测试借助统一启动器和foot
执行，PixelCopy终端截图确认实际内容（1588×973，SHA-256
`91ae84034d32d2c3ddd36f374c78d101794fc98be553320e4fe3f083c58ff61b`）。
临时测试窗口正常关闭，测试runner、日志和生成二进制已精确清理，六份源码留在测试目录。
随后在VS Code实际打开main.c和完整c-hello目录，并在集成Bash终端执行make与./build/hello，
得到相同两行输出；截图见[三款应用](#vs-codemoonlight-与-remmina-vnc-安装)。
未安装C/C++扩展，智能补全/调试与头显输入未证明。

复现：在终端执行以下命令；源码说明与直接gcc编译命令见
[测试项目README](../../test-cases/development/c-hello/README.md)。

```bash
cd /home/spatialdesktop/SpatialStudioTestCases/development/c-hello
make
./build/hello
make clean
```

来源核对：固定官方rootfs包含Vim/OpenSSH/gcc-libs，没有gcc编译器、make、git、base-devel；
项目guest-base显式安装base-devel和git，GCC/Make由该包组引入。CLI管理边界见
[工具与示例设计](application-management-and-terminal.md#常用终端工具与开发示例)。

## 应用中心打开能力、全部顺序与文件选择对话框

2026-10-06，PICO Swan Android 16/API36、PICO OS 6.2.0、Arch rootfs 20260815，
客户端1.0.4 Debug APK SHA256为
`17f285636c47b105b00487f65007fbfff6a71afa80241d7dc949d12356b0f29f`。
同签名覆盖安装前确认无Linux窗口、生产停止结果STOPPED；安装后核对设备APK hash，
未清app数据/rootfs/home。Linux包与直链release保持vscode-moonlight-remmina-r2-20261006，
本次只修改APK动作/展示配置，不重编Linux包或覆盖已发布签名。

客户端storeOpenPolicies按desktopId及包身份独立控制中心打开能力，imv卡片与详情
显示禁用的“打开”；未安装项同时保留安装操作。策略不更改图形应用文件关联、启动argv、
窗口识别或审核状态。基础终端命令保留在系统环境，未收录有效desktop归其他应用。

已验证：

- 服务/配方54项测试、catalog 71项单测、客户端构建/JVM测试与模块边界检查通过。
  覆盖安装能力保留、离线策略、精确包身份、旧卡片拒绝及文件/窗口目录独立。
- Debug基础smoke16.7秒通过；当前完整16入口及全部图标实际解码/绘制核对通过。
- 真机实际libraryItems顺序以Thunar、Firefox开头，以QQ、Moonlight、Remmina结尾。
  imv为openFromCenter=false、launchable=false、action=NONE；调用实际StoreController.open
  返回Rejected:ENTRY，未创建Linux窗口。原有六个C源码测试文件保留。
- 原imv desktop保留Exec=imv %F及image MIME声明，文件关联未修改。本轮没有重新运行
  Thunar图片点击流程，沿用此前imv实图验证范围。
- 设备包及desktop枚举仅发现Thunar 4.20.10-1作为独立文件管理器，GTK3为1:3.24.52-1。
  未安装Nautilus/Nemo/Dolphin/PCManFM/Caja等其它文件管理器，也未安装xdg-desktop-portal。
  VS Code通过Electron原生文件/目录选择对话框接口打开文件夹，不是独立预装文件管理器；
  [Electron说明](https://www.electronjs.org/docs/latest/api/dialog)及
  [VS Code调用](https://github.com/microsoft/vscode/blob/main/src/vs/platform/dialogs/electron-main/dialogMainService.ts)
  支持接口关系。GTK具体后端由现有安装状态推断，本轮未追踪其内部调用栈。

当前无遗留测试窗口，不更改预装边界。头显卡片/详情中禁用按钮外观、未安装双按钮布局、
点击手感与图片“打开方式”完整操作仍待用户确认；Release未构建、安装或执行。

Debug复现（运行窗口正常关闭、会话安全停止后安装）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.4.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.4.json --mode audit --app imv
```

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release签名冲突需要卸载重装，会清除app数据、rootfs和Linux home，须重新准备
rootfs/overlay及应用。Release smoke仅断言无probe receiver、非DEBUGGABLE等静态项，
不覆盖实际打开/安装/卸载、文件关联、空间位置、透明边缘、清晰度或头显交互。


## 单应用完整依赖合集安装

2026-10-07，PICO Swan / PICO OS 6.2.0 / Android 16/API36、arm64-only；Debug clientVersion 1.0.5。
当前签名目录schema v4，每应用或套件一个含应用名/版本/内容修订的tar.gz，14个下载入口共12个合集。
LibreOffice三个入口共用一个套件包，内置foot不下载。合集针对APK真实rootfs/overlay基线，包含主包、
递归依赖、基线升级、GPU运行包、共享入口包以及签名DB；不是任意Linux发行版离线安装包。
客户端整体size/SHA校验、安全平面USTAR解包与成员核验后，交固定file仓库的PackageService求解安装；
提交前仅检查本地成员，无逐依赖网络回退。外部文件服务仅提供tar.gz，旧公开散包和旧目录已清理。
共享入口包2.0.5-3；同版本字节变化的构建拒绝检查防止旧缓存与新签名冲突。
切换来源须先停止旧会话/受管包服务；切换后仅清理旧release的受管repo/bundle缓存，不触及home和已安装文件。

供给66项主机检查、当前工作区package-manager 72项、app 93项、runtime-supervisor 68项、
模块边界及Debug构建通过；最终基础smoke 17.1秒通过，rootfs/overlay READY 20260815，覆盖安装保留数据。
Debug实际imv单合集安装Completed，HTTPS文件服务只传输490729542字节；入口包2.0.5-3及16入口/实际图标检查通过。
目录离线卸载与恢复目录后的缓存重装均Completed，文件服务累计字节前后均490729542，新增制品流量为0；其它入口及终端保留。
当前来源vscode-cli-20261007；旧驻留包服务拒绝切换后，正常停止受管会话，再从已下载合集安装成功。
设备已安装APK为838211572字节，SHA-256 `9ddc8378bf7731f686b692e85f8ad03c1244cb78df2407f0c8474e759eab9ce4`。
完整合集安装证据、制品hash与服务传输字节见[应用中心验证](appcenter-direct-links-validation-20261004.md#安装与呈现证据)。
当前应用审核不因运输格式变化重新授予GPU、功能矩阵或Release结果。

复现：

```bash
python3 AppCenterServer/scripts/verify-bundles.py
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app imv --mode cycle
```

Android Release未在该范围验证，当前实验使用Debug。



换签需卸载重装，会清除app数据、rootfs和Linux home；重新安装离线环境。
当前测试来源与开发CA仅进入Debug，Release不继承；Release smoke仅做无probe receiver、非DEBUGGABLE等静态断言。
脚本不覆盖头显安装进度、布局、清晰度、空间交互或实际应用功能；公网供给配置完成后才能另验Release安装链路。


## 管理页语言与Guest系统语言

> 验证：2026-10-07；PICO Swan / Android 16 / API 36 / PICO OS 6.2.0；Debug versionName=1.0，clientVersion=1.0.4，rootfs=20260815，glibc=2.43+r22+g8362e8ce10b2-2。

管理页语言通过`app.language`选择zh/en，缺省跟随系统：所有zh脚本/地区归中文，其余语言归英文。Android默认资源为英文，`values-zh`保存中文；设置显示“跟随系统 / 中文 / English”，提交成功才发布新快照，未知schema只读、未知字段保留。独立Compose资源Context只覆盖管理页，不调用全局Locale更新，不重建Linux会话。目录展示文案以稳定desktopId和语言为键，刷新时重算，安装/启动/审核身份不随语言改变。英文搜索占位为`Search`。

Linux GUI/终端每次启动从Application的系统配置独立读取语言；glibc localedef在受保护供给命令中按需生成UTF-8目录，成功后原子发布并复用。应用接收`LANG`、`LANGUAGE`和`LC_MESSAGES`，子进程继承；诊断及包服务保持C.UTF-8。中文保留CN/TW/HK/SG地域，脚本Hant缺地域时使用TW，Hans使用CN，其他语言以rootfs实际提供的源数据选择。未知源或生成失败记录`guest_locale_unavailable`，回退UTF-8与语言优先列表；这不证明对应应用已经安装翻译包。应用自行保存的语言偏好仍可能覆盖环境，已运行进程需重新打开。

### 已验证

- 主机覆盖zh、zh-CN/TW/HK、zh-Hant/Hans及非中文的缺省选择；偏好保存、写失败保留旧值、恢复系统与未知字段/语言；目录刷新中英转换不改变身份；locale编译复用、系统快照变化、失败不发布目录、Hant海外地区与Latin变体选择。176对中英资源的位置参数一致，442项全工程Debug/目录JVM检查、Android资源编译及模块边界通过。
- 临时Debug入口检查真实附着Compose语义树：英文导航、首页欢迎、应用中心分类/卡片名称与简介、窗口页、更新页、设置语言选项可见；英文偏好重启保留，中英切换后显示对应文字。最终Search文本已在附着Compose树中读取；这不是排版像素或头显光学验收。
- 系统`zh-Hans-CN`、管理页偏好`en`时，普通产品launcher启动的Python进程得到`LANG=zh_CN.UTF-8`、`LANGUAGE=zh_CN:zh`、`LC_MESSAGES=zh_CN.UTF-8`、倍率125%；`locale.setlocale(LC_ALL, "")`成功返回zh_CN.UTF-8。证明应用语言环境与管理页选择隔离，不由root/诊断路径代替。
- 最终Debug覆盖安装保留app数据、rootfs和Linux home，基础smoke17.4秒通过：targetSdk36、arm64-only、Debug入口、rootfs READY及guest-base AppStream均通过；未执行完整GPU/窗口矩阵。临时Compose语言入口、源码、Guest验证脚本/输出和设备cache结果已清理，正式APK不含该入口；运行时生成的有效locale作为正常缓存保留。

### 复现与未证明范围

从仓库根目录使用项目内宿主状态和同一签名：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew :app:assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --quick
```

头显检查“设置→语言”：在中/英/跟随系统间切换，逐页检查导航、Search、分类、详情、文件设置、状态提示及按钮的单行/换行与点击；重开后确认偏好保留。将系统实际切为英文或繁体后，恢复跟随系统，检查管理页默认值，并重新打开支持该语言的Linux应用/终端。非中文/繁体默认策略与locale选择有主机证据，本轮没有更改设备系统语言；不同GUI工具包及应用翻译包的实际界面、终端派生子进程和头显排版仍待验。未修改已有应用的个人语言配置。

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release换签必须卸载重装，会清除app数据、rootfs和Linux home，需重新准备rootfs/overlay与应用。本轮使用匹配Debug签名覆盖，没有清数据。Release smoke仅断言无probe receiver、非DEBUGGABLE等静态项，不覆盖语言切换、Linux实际语言、空间排版、输入与头显目视。

### 上游依据

调研停止线是确认管理页能独立读取双语资源、偏好持久与Linux的可用UTF-8语言环境，不扩展为Android/PICO系统语言设置器。按2026-10-07读取的[Android Compose资源文档](https://developer.android.com/develop/ui/compose/resources)使用stringResource及位置参数；该页更新于2026-10-01，工程保持AGP8.13.2/Kotlin2.0.0及现有PICO依赖。[GNU gettext语言环境规则](https://www.gnu.org/software/gettext/manual/html_node/Locale-Environment-Variables)与[LANGUAGE优先列表](https://www.gnu.org/software/gettext/manual/html_node/The-LANGUAGE-variable)说明LANG/分类变量与消息语言列表的分工；locale是否可用由本轮目标rootfs实际编译和glibc加载独立证明。

## 官方供给与其他应用分类

当前规则：全部仅列官方可下载入口；未收录本地desktop只列其他应用，按精确desktopId及实际pacman包所有权判断收录，同包辅助入口不继承官方分类。内置终端保留首页/开发，不计入全部。Vim的专门展示/图标/动作策略已移除，原始desktop与终端命令保留。

2026-10-07：最终Debug客户端1.0.5、targetSdk36、arm64，rootfs/overlay20260815，PICO OS6.2.0。主机Debug/JVM468项、Release JVM364项、服务端66项及模块边界通过；TODO133项与两个应用skill结构校验通过。Release JVM测试不证明Release APK或头显行为。

设备实际catalogAvailable=true，全部14个官方可下载入口，其他应用仅vim.desktop；内置终端为BUILTIN/DEVELOPMENT且不进入全部。官方下载及内置入口实际图标解码/绘制核对通过，Vim消费上游desktop图标，不再使用APK专门图标。临时用户desktop命名Firefox并声明Office/Graphics/Development，扫描结果仍为LOCAL/OTHER，未进入全部；随后精确删除并刷新，其他应用恢复仅Vim。最终基础smoke16.5秒通过，未运行共享窗口/GPU完整矩阵；同签名覆盖安装DATA_RESET=false，rootfs与home保留。

全部客户端版本清单核对：1.0.0/1.0.1各11个官方入口，1.0.2～1.0.5各14个，额外展示入口均只为平台内置终端；没有其它外部应用专门展示规则。生成器拒绝将无内置配方的本地入口添加为visibleEntries，且按精确desktopId及包身份消费分类、文案与动作策略；共包辅助入口不继承另一入口的审核或分类。构建审查将未匹配入口记为local-application；既有签名安装包与目录保持原字节，本轮未重新生成或发布Linux安装包。

头显中英文分类布局、搜索、详情返回及点击操作仍待用户目视；不授予应用新审核状态。原始证据保留在项目tmp/appcenter-source及tmp/appcenter-device-20261007-010804，临时desktop、设备请求缓存、验证脚本与固定APK副本已清理。

Debug复现：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --mode audit --selection AppCenterServer/apps/client-versions/1.0.5.json
bash scripts/smoke-device-linux.sh
```

Android Release未在该范围验证，当前实验使用Debug。



Debug与Release换签需卸载重装，会清除应用数据/rootfs/home并重新准备环境；Release smoke只检查非DEBUGGABLE及无probe等静态边界，不覆盖佩戴头显查看全部/其他应用、中英文分类布局、搜索、详情返回与打开操作。

## Remmina 连接 Windows 的协议与网络诊断

2026-10-07，Swan B3110 / Android 16 / API 36 / PICO OS 6.2.0；Debug versionName 1.0、targetSdk 36、clientVersion 1.0.6，rootfs 20260815，Remmina 1:1.4.43-3，FreeRDP 2:3.32.1-1，libvncserver 0.9.15-1。本轮目标是解决本地RDP插件加载失败及“无法准备图形环境”的启动阻塞；成功证据是同一产品Guest内实际加载RDP/VNC、普通launcher启动和窗口像素，不以插件文件存在或编译选项代替运行可用。

上游[Remmina RDP](https://remmina.org/remmina-rdp/)与[Remmina VNC](https://remmina.org/remmina-vnc/)是不同协议；Windows设置的远程桌面提供RDP，VNC需要远端另设服务。[Arch Linux ARM Remmina](https://archlinuxarm.org/packages/aarch64/remmina)把freerdp列为RDP可选依赖，原供给只安装libvncserver，导致rdp插件报libfreerdp-client3.so.3缺失。当前配方把freerdp和libvncserver纳入同一PackageService签名安装事务，应用名为Remmina，简介明确RDP/VNC；管理员确认与真实连接尚未完成，保持unverified。

### 当前供给与真机结果

- 版本锁固定FreeRDP 2:3.32.1-1、fuse3/fuse-common 3.18.3-1、sdl3_ttf 3.2.2-3、libcbor 0.14.0-1、libfido2 1.17.0-1、numactl 2.0.19-1的官方包与原始签名hash、架构/体积/许可证。新来源remmina-rdp-20261007保留原360个非入口包及其签名字节，只新增上述七包；共享入口包2.0.5-5与客户端1.0.6一致。未修改Mesa、GPU补丁、GPU_PROVISION_REV或私有驱动资产。
- 服务端78项测试通过；Debug构建、目录/全工程JVM检查与模块边界通过；14个下载入口的12个完整依赖合集通过整包hash、清单/数据库一致性和内部成员核验。Remmina合集206个包、414个成员、544310677字节，SHA-256为e8652b8a0c8446e4845cc90b51f72baf0c87af10bd03a4b50443091265cf8b67。
- 真机通过实际应用中心下载并安装Remmina与FreeRDP，事务Completed、入口重索引成功；受管来源、实际包版本、共享入口包及图标检查通过。同一单PRoot会话内remmina --full-version列出RDP/RDPF/RDPS，实际Running with libfreerdp 3.32.1，RDP plugin 1.4.43；VNC/VNCI 1.4.43同时保留。其它未供给协议/密钥环插件的缺库提示不作为RDP成功证据，也不声明支持这些能力；H.264 Yes仅为运行库功能声明，未验证实际远程解码。
- 普通产品打开Thunar与Remmina均成功取得实际Surface像素。Thunar为800×646，SHA-256为5be162dbad65a979c56d87d2e5481bc6100cf68ec30847a29a2cb1db157f5375；Remmina为841×559，SHA-256为d83695f2cb28a7d1bf6af0201f54b23984af7740fd97693d25c2fcc1275d75a0。已查看PNG：标题、菜单、控件可见，Remmina快速连接协议显示RDP，没有全黑或错误裁边；PixelCopy只证明Android Surface像素，不代替头显最终合成。
- 本轮同签名Debug覆盖未清app数据/rootfs/home；基础smoke16.3秒通过，检查targetSdk36、arm64-only、Debug入口、rootfs READY和guest-base元数据。没有重跑完整共享窗口/输入/性能矩阵。
- 独立运行既有GPU Gate的gpu_suite：单Smithay/PRoot、供给marker及Mesa版本、Turnip/Zink资产、Vulkan与OpenGL实际Mesa 26.2.2、L1路径、确定性中心像素、正常关闭与窗口收敛全部通过。未运行window_suite，不能把该专项写成完整GPU/窗口矩阵通过；结束后重新普通打开Remmina供管理员检查。

### 图形环境准备故障

故障设备APK提前指向尚未完成发布的应用源，受管来源与私有GPU前缀未就绪；日志为gpu-provision/error、6003、pacman gpu packages failed，阻塞发生在驱动依赖准备阶段。先恢复已发布来源与GPU供给，再完成新来源签名发布、切换服务并安装匹配Debug；最新gpu-provision为ok，普通应用与Remmina已实际出图。该错误由提前切换来源触发，不能写成GPU驱动二进制损坏；固定原有包字节与实际GPU结果限定本轮修复范围。

### 远端限制与复现

2026-10-07 06:54 UTC，只读复查确认当前Windows局域网地址与WSL默认网关均可连接TCP 3389，并返回有效X.224 Connection Confirm和RDP_NEG_RSP，selectedProtocol=0x00000002（PROTOCOL_HYBRID/CredSSP），证明Windows已形成可响应RDP协商的服务。协议字段依据见[微软RDP协商响应](https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-rdpbcgr/b2975bdc-6d56-49ee-9c57-f2ff3a0b6817)。原目标地址连接被拒绝，当前Windows地址由配置中的ipconfig只读查询确认；Remmina后续连接须使用当前局域网地址。WSL采用Python socket.create_connection发送RDP协商请求，未发送凭据、未进行认证或建立桌面会话；未读取Windows注册表、服务状态，也未修改配置或重启服务，不能据此确定监听恢复原因。

2026-10-07，头显重新连接ADB后，Remmina session output报ERRCONNECT_CONNECT_FAILED、freerdp_tcp_default_connect及transport_connect；头显shell连接当前Windows TCP 3389超时，实际产品Guest同样在8.02秒超时，而WSL仍收到RDP协商响应。只读网络查询确认头显与Windows当时处于不同网段，Windows RDP TCP入站规则已启用、覆盖全部profile且RemoteIP=Any；管理员确认头显连错Wi-Fi。切换到与Windows相同网络后，头显shell TCP检查返回0，同一产品Guest连接成功并收到RDP_NEG_RSP，selectedProtocol=0x00000002。当前网络建连阻塞已解除；Remmina 1.4.43实际运行FreeRDP 3.32.1及VNC 1.4.43再次核对通过，未改客户端、Windows设置、防火墙或网络转发，未关闭用户窗口、未清除数据；临时Guest检查输出已清理。

2026-10-07 07:18～07:21 UTC，按管理员要求在建立RDP连接时现场核验。实时枚举检测到Remmina连接窗口、有效Surface及visibility=2；临时PixelCopy核对到实际Windows桌面，Surface为1510×1179。为避免保留远程编辑器正文，完整PNG查看后立即删除，仅保留窗口/截图元信息与脱敏输入事件。当前连接记录包含61条native pointer接收样本、48条native key接收样本及68条pointer_button_detail；这些是限速日志样本，不是实体操作总次数。Android pointer_dispatch、中央pointer_button_route及native按钮按下/释放均关联同一稳定WindowId，grabbed_before/after在按下与释放后正常收敛。管理员在本次连接确认头显鼠标与键盘均可控制Windows，实际连接、远程画面及基础远程输入通过。

管理员随后确认前次输入失效的共存条件：头显与Windows仍通过PICO互联保持连接时，Remmina菜单可操作，但鼠标和键盘无法操作RDP内的Windows画面；建立RDP连接后，原有PICO互联窗口全部消失，但互联连接仍保持，只有真正断开PICO互联后RDP键鼠才恢复。该开启/断开对照由管理员确认，Agent本轮已核验可用RDP会话与native输入到达，未独立重跑PICO互联共存矩阵；记录为PICO互联与RDP共存的输入兼容限制，不推断具体输入捕获、重定向或Windows会话机制。当前有效使用配置为先完全断开PICO互联，再建立Remmina RDP连接；不能以互联窗口消失判断已经断联。

本轮未修改Remmina、Windows、焦点策略或产品输入实现；基础远程控制的可用配置由管理员确认，不能写成产品代码修复。07:21 UTC仅停止临时观察进程并清理观察脚本与临时上游源码，未切换Windows会话、断开RDP、关闭用户窗口或清除数据。

2026-10-07按pico-spatial-sdk读取官方中文llms.txt，索引声明PICO OS 6.1语料、SDK升级文档覆盖6.0.0至6.1.9；[窗口生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分可见与获得焦点。官方资料不代替OS6.2目标设备证据；本轮焦点范围以当前窗口快照与实际输入记录为准。PICO互联共存的底层输入阻断机制与Agent独立对照、完整快捷键/中文输入/滚轮矩阵、音频、帧率、H.264解码、持续连接、正式应用审核与Release仍待验，保持unverified。Windows地址与原始状态仅保存在忽略的tmp中；不读取、记录或保存凭据、按键正文与连接profile。

Guest终端运行remmina --full-version检查协议与运行库版本；先完全断开PICO互联；应用中心打开Remmina后，在左上协议选择RDP，再使用远端实际监听地址和端口。启动VNC不能访问仅提供RDP的Windows电脑。原始版本、事务、窗口、像素与smoke证据位于忽略的tmp；临时Guest版本输出和本次设备cache结果已清理，Thunar测试窗按精确ID关闭，未关闭用户窗口。

Android Release未在该范围验证，当前实验使用Debug。



Debug与Release换签会清除app数据、rootfs和Linux home，安装后需重新准备离线环境。当前本地测试来源与CA仅进入Debug，Release远端供给配置另验；Release smoke只断言非DEBUGGABLE、无probe等静态边界，佩戴头显打开普通应用、选择RDP、连接远端、显示/输入/音频与持续串流仍需用户验收。

## Chromium 启动配置与 GPU 实现

当前有效供给为Chromium特供版`153.0.8010.36-2`，默认r9，应用中心入口`chromium-spatial-codec-r9-v1`使用标准`/usr/bin/chromium --no-sandbox`包装器，保持原`chromium-host-codec-r2`登录profile；Debug1.0.18已通过签名事务更新。原官方`153.0.8010.36-1`仅作为软件解码基线，不再是当前商城版本。设备缺少普通UID可用的user/PID namespace，浏览器内部沙箱关闭；Android UID/SELinux隔离仍有效。硬解完成范围及标准包摘要见[商城交付](#chromium特供版商城供给与硬解完成)。

受管启动参数为原生 Wayland、`--use-gl=angle`、`--use-angle=gles` 和 `--disable-features=Vulkan`。这些参数只选择浏览器的显示后端，不伪造 GPU 能力。Guest 的 Turnip/Zink L1 共享窗口路径已经可用，但浏览器多进程 Wayland 窗口 GPU 仍需要真实 GBM/DRM 设备和 GPU 侧 Wayland 连接；目标设备的 DRM render node 打开被拒，Mesa 设备枚举也没有可用 GBM 设备。因此浏览器 GPU 进程初始化失败，窗口使用软件呈现。共享窗口 GPU、浏览器窗口 GPU 和视频解码是三个独立能力，不能由其中一个能力推导另外两个。

Chromium 153 的上游实现可参见 [Wayland 平台初始化](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/ozone_platform_wayland.cc)、[Wayland SurfaceFactory](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc) 与 [VA-API 封装](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/media/gpu/vaapi/vaapi_wrapper.cc)。这条证据说明缺少的是标准设备和权限契约，单独修改 EGL 参数或 Chromium 启动开关不能补齐它。

### Chromium 视频硬解接入条件

目标设备 Host 侧的 Android MediaCodec 可以输出硬件 H.264，但原版 Chromium 在 Linux 上寻找的是 VA-API、V4L2 或 DRM/GBM 媒体路径。Guest 没有可用的 `/dev/video*`、DRM render node 和 VA display；PRoot 的 Guest UID 也不能把 Android MediaCodec API 直接变成 glibc 进程可见的 Linux 驱动。当前共享 Host MediaCodec 桥是私有 Unix socket、CPU I420 复制协议，只被已明确接入的消费者使用，不能通过 `--enable-accelerated-video-decode`、libva 配置或普通环境变量让官方 Chromium 使用。

一次性 Debug 真机验证使用设备本地公开 H.264 High 1920×1080、60 fps 文件 `bbb-1080p60-60s.mp4`，通过应用中心正常入口在官方 Chromium 内打开；没有使用哔哩哔哩作为这次编解码测试。Surface 为 1141×1273，视频无错误，Chromium Media 事件报告 `FFmpegVideoDecoder`，`kIsPlatformVideoDecoder=false`。30 秒墙钟区间内解码计数为 874 帧，约 29.1 fps，丢帧 102；`requestVideoFrameCallback` 回调计数为 151，视频时间推进约 14.62 秒。源文件预期为 60 fps，因此软件路径未达到源帧率；回调数与解码计数属于不同统计边界，不能相加作为总帧数。该结果同时显示软件呈现/排队存在额外压力，但不能把所有丢帧单独归因于驱动。

本地证据保存在忽略目录 `tmp/stock-chromium-local-test.json`；测试窗口、临时 profile、flags 和媒体副本均已清理。没有为了这次判断重复开设视频窗口，也没有再用网站码流推断设备硬解能力；网站编码会随内容协商变化，不能作为固定性能基准。

|层级|当前结论|处理范围|
|---|---|---|
|宿主与权限|受限|Android MediaCodec 可用，但普通 Guest UID 没有 Linux VA-API/V4L2/DRM 设备合同；不伪造权限或设备节点|
|PRoot|保持现状|不把 fake UID 或系统调用翻译当成硬解驱动，不吞掉真实拒绝|
|Linux 公共环境|保持现状|Turnip/Zink 只负责图形，不承担视频解码队列；Mesa/ANGLE 参数不能替代媒体接口|
|共享平台|可评估的平台任务|若要跨应用复用，应建设 Host-backed 的标准 VA-API/V4L2/DRM 适配器，定义缓冲、同步、重置、错误和权限语义后再验证真实出帧|
|应用自身|原版可用但硬解受限|官方 Chromium 保持原包和 FFmpeg 软件回退；不在应用配方中加入专用解码源码|

标准Host-backed适配器只有与消费者已编译的后端、设备发现和帧内存合同一致时才能复用；2026-10-10核对固定ALARM Chromium 153.0.8010.36-1配方，其关闭VA-API并启用V4L2，因此通用libva后端不能直接服务该官方包。此为官方构建资料结论，运行时后端可达性尚未新增真机验证，来源与分步决策见[标准硬解规划](linux-standard-video-decode-plan.md)。较轻量的 GStreamer/FFmpeg 插件只能覆盖明确支持插件选择的应用，Chromium 的媒体实现是嵌入式的，仍需标准接口被其探测并正确消费。已立项P6-019并完成接口规划，下一步先核对固定包设备/输出合同，再做单一Host-backed出帧探针；取得标准语义、合法GPU内存与真实60fps证据后再决定接入，不修改Mesa或编译Chromium来绕过前置条件。

Android MediaCodec 的稳定接口范围见 [Android NDK stable APIs](https://developer.android.com/ndk/guides/stable_apis)；Linux VA-API 后端契约见 [libva `va_backend.h`](https://github.com/intel/libva/blob/master/va/va_backend.h)，GStreamer 插件能力声明见 [GStreamer element checklist](https://gstreamer.freedesktop.org/documentation/application-development/appendix/checklist-element.html)。这些资料支持“标准共享适配器可复用”的方向，但不证明当前设备已经具备该适配器。

Android Release 不在本轮范围。

## VS Code 关闭内部沙箱配置的部署与验证

2026-10-08用户明确接受当前PRoot环境下为VS Code添加`--no-sandbox`，要求同步供给并标记可用。原故障为Electron的SUID沙箱初始化致命退出；宿主普通Android UID及缺失user namespace不能提供原隔离。该配置关闭Electron内部沙箱，未补齐宿主隔离能力；作用域是VS Code配方的GUI结构化入口与包内`/usr/bin/code`命令。Electron对该参数的含义见[官方sandbox说明](https://www.electronjs.org/docs/latest/tutorial/sandbox)。

当前配方为code1.140.0-6，启动profile为vscode-wayland-v3，客户端清单为1.0.14，共享入口数据包为2.0.5-9，签名发布为vscode-nosandbox-r6-20261008。GUI及CLI均使用`--no-sandbox`与Wayland/ANGLE参数；CLI的ANGLE枚举同步为`gles`。微软主ELF摘要为3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b，原厂CLI脚本摘要为160a47a7a6a97c94b87eb614bc4f060d8d2252306a19122ee06159fff217c2e3，原程序及脚本保持。

主机验证：7项命令包装检查及25项配方检查通过，实际新包中的命令参数与两项payload摘要核验通过。发布包含368包、12个完整依赖合集、14下载入口；相对glycin-owner-r8-20261008仅code及共享入口数据包改变，其余366包及签名字节保持。运行验证预算为一轮应用中心正常启动、同一窗口项目树及源码、集成终端编译运行；不执行完整共享矩阵。Debug客户端已同签名覆盖安装，未清数据；18.6秒基础smoke通过。实际应用中心事务Completed，安装code1.140.0-6及入口包2.0.5-9，目录与已安装身份匹配。正常“打开”创建一个1500×1000的VS Code窗口，欢迎页、项目树及main.c语法高亮实际Surface通过；CLI由虚拟普通UID1000执行，版本、帮助及复用同一窗口打开项目退出0。集成Bash中通过实际键鼠操作执行make run，生成AArch64 ELF并输出Hello, SpatialStudio!及19 + 23 = 42，进程与窗口持续存活。用户要求按该接受配置收录，当前清单validation=verified，P6.3-024完成。

本地证据位于tmp/vscode-nosandbox，包含构建、发布、客户端生成、包内摘要和保留范围检查；临时功能素材限定为本轮创建的应用私有cache项目，验证结束后核对原素材摘要并精确清理；CLI脚本、帮助、设备日志及编译产物均删除。同一窗口已经出现用户扩展操作，保留当前VS Code窗口与扩展数据，未关闭或重开窗口。

运行证据：应用中心安装结果在tmp/vscode-nosandbox/center-install-9bb29d7c.json，CLI结果在同目录cli-result.log，终端实际ELF检查在terminal-elf.json，APK安装摘要在apk-install.json。欢迎页Surface见tmp/spatial-device-debug/20261008-215327-022857-capture，项目树与源码见20261008-215751-835911-capture，终端编译及执行输出见20261008-220850-117544-capture。实际Android Surface像素与头显最终合成分别判断；扩展市场现场已显示内容，但未验证Remote-SSH连接、扩展调试、GPU性能、长稳或完整Electron内部隔离。

自动按键验证须在一次ADB传输中连续提交同一按键的按下与释放；逐次跨WSL传输会拉长按住时间并触发重复输入。修正测试节奏后，同一终端的编译运行通过；没有为此修改产品键盘路径，也没有重开VS Code窗口。

本轮未安装或验收Android Release。用户可在正式keystore已配置的项目Linux环境中执行以下交接命令；换签卸载会清除rootfs、Linux home、已装应用及设置，先按现有备份流程保存数据。Release不启用Debug本地应用中心来源，这些命令的静态smoke只断言targetSdk/ABI及无probe、非DEBUGGABLE，不能替代VS Code的Release来源准备、重新安装、实际功能或头显目视。

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME="$PWD/../tools/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.14.json assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release --loop-count 1
```

## VS Code 正常命令的额外提示

用户报告Debug1.0.14、code1.140.0-6下运行`code .`显示`/proc/version`权限错误，以及use-gl、use-angle、disable-features未知参数提示。已直接核对锁定官方Deb中的shell入口与cli.js：前者只为检测WSL读取宿主受限文件，后者选项表缺少三项实际传给Chromium的字符串选项；正常GUI入口绕过CLI解析，因此不显示这组提示。权限拒绝不是PRoot文件翻译错误，CLI提示也不证明Electron拒绝了参数。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：使用真实uname信息代替受限文件 | 普通应用UID不能读取宿主内核版本文件 |
| PRoot | 不改：不全局伪造内核版本或权限 | 此读取只服务于应用自身WSL检测 |
| Linux公共环境 | 不改：包与依赖不缺失 | 原CLI已能启动、显示并运行终端 |
| 共享平台 | 不改：保持既有显示参数及窗口路径 | 误报来自CLI参数表，不是GPU执行错误 |
| 应用自身 | 修复：替代WSL信息来源并补齐选项类型 | 已定位两个具体CLI文本片段 |

参数传递链为用户`code .`→受管`/usr/bin/code`补默认参数→微软shell脚本→Electron以ELECTRON_RUN_AS_NODE运行cli.js→CLI以原始argv启动Electron GUI→Chromium解释显示开关。use-gl=angle选择ANGLE，use-angle=gles选择其OpenGL ES后端，disable-features=Vulkan禁用Chromium的Vulkan功能；最后一项不关闭Guest Zink→Turnip底层Vulkan。

候选code1.140.0-7仅对两个厂商文本文件作锁定修订：WSL检测改为`uname -r -v | grep -qi Microsoft`，保持确认、root保护和远程CLI流程；cli.js已知参数表补齐三个string选项，继续保留原始argv转发、未知参数及空值提示。补丁与原始/结果文件SHA256均锁定，主ELF保持3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b；不使用stderr过滤或全局/proc版本替身。

2026-10-09主机10项厂商入口/补丁检查及25项配方检查通过。完整签名发布vscode-cli-clean-r7-20261008包含368包、12合集和14下载入口；相对修订6仅code及共享入口包变化，其余366包和签名字节保持。新包仅改变两项文本，其余2601个文件字节保持。设备Debug客户端1.0.15的数据已与清单匹配，本轮未重复安装APK或清数据；实际应用中心签名更新为Completed、reindexFailed=false，已安装code1.140.0-7及入口包2.0.5-10。安装期间观测过本地包文件缺失和无事务的遗留数据库锁；确认包服务Idle、无pacman进程且无恢复标记后仅清理该孤立锁，正常签名更新通过，未以该恢复宣称公共包管理缺陷已修。

真实虚拟普通UID1000执行版本、帮助、code .和复用源码命令，均退出0；版本/帮助stderr为0，正常启动与源码命令stdout/stderr均为0字节。故意未知参数仍输出一条116字节提示。设备三个文件摘要与版本锁一致，WSL检查使用真实uname，原内核权限及三项未知参数提示已消失。原沙箱降级仍按用户此前接受的配置执行，未增加保护降级或显示开关。

本轮完整矩阵0次，先执行一次CLI启动；进程重启打断画面采集后仅补一次源码窗口，不重复版本/帮助检查，最多同时一个VS Code测试窗口。两次均有1500×1000的原生与Host出窗请求，采集时当前进程均无Linux Surface；Android前台为PICO互联StreamingGameActivity，期间Host进程两次重启。当前证据不能确定重启与串流、并发诊断或应用自身的因果关系，不把无提示、进程或逻辑出窗当作实际画面通过。达到两次停止线后不再追加开窗，图形画面与头显复验待合适设备状态下完成；旧修订6的项目/集成终端证据仅适用于其记录范围。

## 鼠标滚轮8单位与原版imv测试

2026-10-09按用户要求把公共鼠标滚轮连续距离从48改为8，轴符号保持转换，分数格不设下限，触摸板分支独立。Native同步按8连续单位换算一格120的v120计数；这项调整不保证使用格数的应用同步减速，极小分数的整数舍入仍未解决。协议依据为[Wayland指针轴说明](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_pointer)；上游没有规定一格必须为8，该值是本次用户指定的试用策略。

imv使用5.0.1-4、配方5.0.1-audit1，版本锁与构建回执的patches均为空。固定源码归档SHA-256为8949c1df4b933b1d324e02ce49f1834a4b73dd25fa8103579e0ed105149e080e；构建源码目录中的imv.c、viewport.c及wl_window.c与归档逐字节一致，未应用0.05鼠标缩放补偿。内部签名包SHA-256为29f01f9c16a57b3c29e4413dd2163fa122806f735e116b5b52f9cc25814c06b2；设备imv-wayland SHA-256为2afbe18f1c28864a677f1ee7c764e14925677e774144b34b24093a2b1867c1f2，与无补丁制品一致。无需生成新包或覆盖已发布字节。

最终Debug客户端选择1.0.15，使用本地testing供给vscode-cli-clean-r7-20261008；APK SHA-256为5d7e16a0dbb795b92def3e5a520e32f544a6844a0d2a24e5111ba5ffd1194276，安装后再次核对一致。保留原有9个Host媒体库，APK中的媒体字节与冻结的现有产物一致。窗口模块64项测试、模块边界及Debug构建通过；全库Rust格式检查存在其它既有改动的格式差异，本轮两处轴换算按格式器建议调整。覆盖安装未清数据，最终22.1秒基础smoke通过，rootfs/overlay仍READY。无补丁imv经应用中心完整签名重装事务返回Completed、已安装且索引成功；棋盘渐变测试图已按单文件方式上传。

动态验证未通过：当前应用中心空入口及显式测试图片启动均未取得有效图片Surface。最终Debug的显式图片启动已创建Wayland顶层，并收到Host的container_opened；45秒内当前Surface列表仍为空，未采集实际图片像素。清理时出现Android后台UID拒绝服务，测试脚本恢复前台后补一次检查，仍没有有效图片Surface；不能把后台拒绝、并行换装或启动的Command:TimedOut单独认定为图形故障根因。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 待查：区分后台限制与内容Activity未建Surface | 已创建容器，但当前Surface列表为空 |
| PRoot | 不改：没有错误系统调用或权限拒绝证据 | Guest已连接Wayland并创建顶层 |
| Linux公共环境 | 不改：保留无补丁签名包及原配置 | 实际二进制与原始构建摘要一致 |
| 共享平台 | 待查：核对容器请求至Activity的当前链路 | 请求成功不能代替实际Surface |
| 应用自身 | 不改：不恢复鼠标缩放补偿 | 公共滚轮参数已按请求修改 |

达到本轮停止线后结束补测；普通文本滚动未执行，整格/分数缩放、实体鼠标手感及完整输入Gate仍未验证。imv保持unverified，未证明可用或图片问题已解决；头显与Release未验，Release不在本轮范围。

本轮证据位于忽略的tmp/wheel8-imv/，包含独立测试APK、构建/安装回执、上游源码与字节码比对、当前窗口快照和启动日志。所有ADB调用经过scripts/adb-linux.sh；已对本轮两个测试顶层的精确WindowId请求正常关闭及显式强制停止，日志确认客户端断连，首个测试peer已退出；不处理其它任务的窗口。未使用的自有长文本夹具已按摘要核对后从设备与本地删除，保留已上传的标准棋盘测试图供后续测试。

## VS Code 视频解码路径现场监控

2026-10-12用户在已打开的VS Code内播放测试视频，报告整体流畅但画面和音频偶发卡顿。本轮只读监控现有窗口、进程、日志、库映射及Android媒体资源，不开测试窗口、不改变启动参数、不重启应用、不替换媒体库。设备固件20260929123621，已安装APK为DEBUGGABLE、targetSdk36；实际包数据库确认code1.140.0-7。当前VS Code窗口Surface1800×1125有效，窗口peer为5049，Host为13763；用户播放期间出现包含Media和VideoFrameCompo线程的媒体renderer10702。

当前播放没有使用共享Android硬解桥，运行证据指向软件解码：媒体renderer10702和GPU进程5524实际映射libffmpeg.so的SHA256均为24cba20c9c2b0ed6ef059313a22f22ff912e1dacf19ef845d198d03fe0934888，与原厂供给库一致；当前会话s-5a9d67db-0107-41f0-8b6d-bcd6a4187e90没有guest_codec_open等codec事件。可读的Android媒体资源管理器快照没有上述进程、当前Host或项目包的codec资源；两个Guest进程分别有32/19个可读FD链接，均无video/DRM/KGSL设备。GPU进程曾加载libva，但加载库不等于成功建立硬解会话。没有直接取得Electron内嵌媒体的decoderName或视频codec属性，不将具体FFmpegVideoDecoder、VPx等名称写成已实测；不以CPU负载或画面流畅程度单独判断软硬解。

同一播放区间，媒体renderer在30秒墙钟内累计47秒CPU时间；Host窗口实际走L0，30秒附近样本包含517次frame_presented，Host渲染P50/P95/最大为6.687/21.825/32.656毫秒。这是窗口提交和Host渲染耗时，包含视频及界面更新，不能称为视频独立帧率、解码吞吐或头显光学FPS；软件解码、页面软件绘制与音频偶发卡顿的具体因果仍待定位。当前应用没有现成远程媒体调试端口，本轮未为读取帧率重启或改造用户应用。

用户进一步确认：视频暂停或关闭后拖动页面分割线仍卡顿，视频解码不是该故障的必要触发条件。当前主程序请求ANGLE/gles，但GPU进程5524实际参数包含--use-gl=disabled及--type=gpu-process，与本次启动EGL初始化失败、后续L0输出一致；普通窗口Host GPU呈现不能证明应用自身在GPU绘制。窗口受管scale=1.25、整数输出buffer_scale=2，未取得应用实际DPR，不将输出整数密度直接等同客户端绘制密度。固定VS Code源码的[Sash鼠标移动](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/base/browser/ui/sash/sash.ts)、[SplitView尺寸布局](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/base/browser/ui/splitview/splitview.ts)和[编辑器组布局](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/workbench/browser/parts/editor/editorGroupView.ts)说明拖动持续触发布局及编辑器更新；当前软件绘制是首要优化候选，但没有拖拽专属主线程/栅格化trace，尚不能认定唯一瓶颈或按名称修改输入。UTC11:42:21前60秒没有有效抓取态pointer_motion样本，13次窗口提交的Host P95约4.923毫秒不作为拖拽性能证据；输入排队、PRoot和应用布局责任仍待分段定位。优先评估[共享GPU候选](electron-performance-adaptation.md#候选一原厂-electron-的-wayland-egl-gpu-路径)，不把视频硬解或降低全局清晰度当作分割线修复。

预检回读另发现较早一轮VS Code2322在UTC11:21:30.742939报告Fatal Wayland communication error，约13毫秒后共享会话报告guest control socket closed；随后恢复的当前Host和会话分别核对，不将旧故障归为本次持续播放崩溃。监控还记录到派生进程退出，未取得它们异常崩溃的证据；应用崩溃根因、音频缓冲及长稳未证。原始有界脱敏证据位于忽略目录tmp/spatial-device-debug/的electron-monitor样本、baseline-summary.json、decoder-evidence.json与splitter-evidence.json，不保存视频、文件正文、输入正文或原始命令行。监控进程只采集现存状态，Android Release不在范围。

## VS Code 集成终端字体诊断

2026-10-09用户在当前Debug环境确认，恢复共享Fontconfig默认规则后，VS Code集成终端的字符间距、重叠或符号错位问题已解决，`P6.3-024-I05`标已解决。设备安装code `1.140.0-7`、fontconfig `2:2.18.3-2`、ttf-dejavu `2.37+18+g9b5d1b2f-8`、wqy-microhei `0.2.0_beta-12`；此次确认限定终端字体，不补记完整应用审核、GPU、安全、性能或Release通过。终端独立字体设置的上游说明见[终端外观](https://code.visualstudio.com/docs/terminal/appearance)。

根因是离线guest-base漏掉标准Fontconfig配置生成结果。正常GUI环境为UID1000、`LANG=zh_CN.UTF-8`，无FONTCONFIG环境覆盖及已发现的用户字体设置；修复前`/etc/fonts/conf.d`只有README，34条`/usr/share/fontconfig/conf.default`规则均未启用，`monospace`和`Droid Sans Mono`错误选择比例字体WenQuanYi Micro Hei。字体文件本身齐全，明确指定DejaVu Sans Mono得到spacing=100；实际Surface截图确认英文提示符字距异常。离线delta仅解开基线ALPM数据库，没有基线bash/sh，宿主x86无法在该ARM增量根目录执行安装后的规则hook，打包又未补齐其纯文件配置结果。Arch官方[文件清单](https://archlinux.org/packages/extra/x86_64/fontconfig/files/)和[ALPM hook语义](https://man.archlinux.org/man/alpm-hooks.5.en)与当前ARM签名包中的`40-fontconfig-config.hook`及脚本一致；未把其它hook或所有应用故障归因此项。

设备调用原装`40-fontconfig-config`补齐34条缺失规则，未覆盖已有配置；普通UID1000复查后，`monospace`、`Droid Sans Mono`和`Liberation Mono`均匹配WenQuanYi Micro Hei Mono，显式DejaVu仍为spacing=100。离线构建脚本在安装完成后，以增量根目录为工作目录、guest相对路径为输入，在宿主运行同一上游纯Bash脚本，生成guest绝对符号链接并检查完整性；不执行ARM程序，不写应用字体特例，不调整字距或GPU参数。使用本地固定ARM签名包的配置执行生产脚本块，34条链接生成检查及Bash语法通过。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主 | 保持权限和GPU路径 | 字体读取与Surface正常，错误匹配发生在Guest |
| PRoot | 不增加字体特判 | 默认规则可读取，缺失的是配置生成结果 |
| Linux公共环境 | 在离线底座补齐上游规则生成 | 标准字体包提供conf.default及生成hook |
| 共享平台 | 保持窗口缩放和输入路径 | 字距异常来自比例字体匹配 |
| VS Code | 保持用户字体设置 | 标准规则恢复后用户确认原故障消失 |

Agent复用了现有终端截图；一次自有profile窗口出图后共享会话报`guest control socket closed`，恢复后一次补测在普通launcher前置阶段报4008 `font_defaults_unavailable`，均未取得修复后的终端像素。该catch同时包含字体、语言及编解码环境，标签不证明具体字体异常；此次GUI结果以用户后续实际复验为准，不将Agent未完成的检查改写为通过。完整矩阵0次，已停止重复开窗，自有诊断脚本、结果和临时profile已清理，未主动终止用户窗口或清除用户数据。

当前设备修复已验证；新的guest-base资产和APK尚未重建部署，后续新安装需按修正后的配方生成。Release不在本轮范围。

## SpatialStudio播放器4K60软硬解对照与默认内置

2026-10-10：目标设备PICO OS 6.2.0、Android 16/API 36，Debug客户端1.0.17同签名覆盖安装，未清除rootfs、home或应用数据；播放器1.0.0作为APK内置Host应用注册到应用中心“影音”，默认已安装，可离线直接打开，不依赖Linux可执行文件，也不伪造desktop Exec。下载项保持14入口/12合集；“全部”仍只汇总官方可下载入口。新播放器保持unverified，管理员确认和完整审核尚未完成。

素材为Big Buck Bunny/Sunflower原生H.264 High 3840×2160、60/1 fps、634.533333秒，CC BY 3.0；相对路径`videos/bbb-resolution-fps/bbb-source-2160p60.mp4`，155471534字节，SHA256 `c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`，已单文件上传到Debug Linux home测试集。来源、准备与复现见[素材说明](../../test-cases/videos/bbb-resolution-fps/README.md)。

实验使用现有Host libmpv/OpenGL播放器，硬解设置`hwdec=mediacodec`并禁止静默软件解码回退，软件组设置`hwdec=no`；两组相同`vo=gpu`、`gpu-api=opengl`、`gpu-context=android`和BALANCED呈现配置，从源视频30秒处开始，预热5秒，采样约30秒，各3次，以硬/软、软/硬、硬/软顺序串行执行。保留现有用户窗口，最多一个实验窗口，关闭后间隔5秒；这是Host视频输出探针，不是Guest标准硬解适配器验收。

|样本|硬解GPU输出更新fps|软件解码GPU输出更新fps|
|---|---:|---:|
|1|59.9821|7.9981|
|2|60.0073|7.9998|
|3|59.9914|7.9937|
|中位数|59.9914|7.9981|

两组实际`currentVo=gpu`，硬解`hwdecApi=mediacodec`，软件组为`no`，错误和意外回退均为0；系统codec记录观察到`c2.qti.avc.decoder`。六个样本的热状态均为Severe（3），电池温度45.0°C。此环境中GPU输出更新率中位数提高约7.50倍，证明设备原生硬解链路对本素材有明显收益；差异包含解码和帧交付/拷贝路径，不能解释为GPU计算性能提高7.50倍。

指标使用单调时间内TextureView接收GPU输出的`surfaceUpdates`增量，不能等同独立视频帧、完整解码帧数或头显光学帧率。两组decoder/VO报告丢帧均为0，但软件组仅约8次更新/秒，故这些丢帧计数不能用于宣称完整60帧播放。未证明冷机性能、功耗、长时间稳定性、其它编码格式、全部PICO环境共存或头显最终合成。Chromium源码与启动契约未变，结果不证明Chromium或Guest VA-API/V4L2/DRM接口可获得60 fps，也不证明私有CPU帧桥能保持该性能。

最终应用中心正常入口打开媒体库，实际点击选择该视频后播放，日志确认3840×2160、mediacodec与GPU输出，无错误/回退；正常入口约30秒区间为59.9944次更新/秒。暂停帧从实际TextureView抓取，参考帧相关系数0.999975、RGB MAE 0.318，视频画面有效；布局截图不包含TextureView内容，不能把其黑色占位当作真实黑帧。外框与内容角透明检查通过，未替代最终头显目视验收。选定媒体路径保存到Activity实例状态，最终构建通过、同签名覆盖安装并再次由应用中心选片播放，确认mediacodec/GPU和有效输出；实例状态恢复的完整动态矩阵未验。

复现入口`python3 scripts/video_decode_ab.py --seconds 30 --samples 3`；本次原始证据保存在不入库的`tmp/video-decode-ab/run/`，正常入口与实际帧证据在同级目录。程序拒绝错误后端、静默回退、计数重置和采样期间Surface重建。实验窗口已精确关闭，设备临时抓帧已清理，4K素材保留供用户使用。构建复用与现有签名目录匹配的冻结guest-base资产，未部署另项Fontconfig新资产，构建后恢复该项已生成资产供后续任务使用；模块单测、窗口契约、模块边界和目录生成检查通过。Android Release不在本轮范围。

接口语义参考[mpv官方手册](https://mpv.io/manual/stable/)及[Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)，官方接口支持说明与上述目标设备运行事实分别判断。

## Linux标准硬解首轮实施与Guest出帧

2026-10-10按照P6-019实施最小探针，使用当前已安装Debug客户端1.0.17、单PRoot与原有codec-bridge v1，不换装APK、不修改Chromium或其它应用、不创建空间窗口，也不关闭用户窗口。采用临时AArch64 glibc C程序，经RuntimeProbeService结构化argv由真实Guest进程运行；工具链接现有Moonlight私有FFmpeg9.0.2及真实h264_spatial后端，属于私有协议功能验证，不是标准消费者验收或新通用驱动交付。

程序在Android `untrusted_app` 域内运行，Guest逻辑UID1000不等于新增宿主权限。真实open结果为`/dev/cuse` ENOENT（2），`/dev/fuse`、`/dev/video0`及`/dev/dri/renderD128` EACCES（13）。run-as预查与真实Guest结果分别判断，最终结论以实际进程为准；不从单次errno推断内核未编译V4L2/FUSE，也不推断所有潜在虚拟设备方案不可能。

相同探针使用FFmpeg9.0.2已有标准`h264_v4l2m2m`后端初始化固定H.264素材，返回`decoder_open=-13`、Permission denied，未成功配置解码器。它证明当前真实设备合同不能被该标准客户端直接消费，不证明整个Host-backed接口永远不可实现；对应官方Chromium还需要其已记录的GPU帧池/DRM导入合同。仅加入VA-API驱动不能服务关闭该后端的固定官方包。

私有链路输入为[原生4K60素材](../../test-cases/videos/bbb-resolution-fps/README.md)，SHA256 `c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`。从30秒处向前seek到关键帧，丢弃30秒前输出，再预热300个视频帧，采集1800帧。真实Host事件为`c2.qti.avc.decoder.low_latency`、hardware=true、3840×2160、cpu_yuv_copy；最终连接释放事件2254帧包含关键帧预滚与预热，不能把其与采样1800帧相加。

|指标|首轮功能样本|范围|
|---|---:|---|
|Guest采样交付帧|1800|真实I420 AVFrame，3840×2160|
|采样墙钟|26.631066秒|预滚及300帧预热不计入|
|解码与CPU交付吞吐|67.590235帧/秒|无播放限速、无GPU上传或显示|
|PTS跨度|29.983333秒|1800帧，零相邻重复、零倒退|
|GPU/头显呈现|未测试|不能继承原生播放器或共享GPU成绩|

此为一个约30秒视频片段的功能/吞吐探针，非三样本standard基准，也未满足规划中60秒端到端GPU呈现验收。初筛曾包含关键帧预滚，结果300个采样帧/6.806713秒不能用于稳态比较；预热后样本按正确边界单独记录。热状态Severe（3）、电池温度45.0°C，不推断冷机或长稳性能。硬件帧已跨Bionic/glibc进入Linux，CPU复制并非必然无法达到60帧交付，但剩余GPU上传/格式转换和标准接口开销尚未计入。

独立内容检查取得源码时间35秒、PTS2100000、timebase1/60000的一张3840×2160实际硬解亮度图；用固定FFmpeg7.0.2对相同源时刻`extractplanes=y`生成参考图。8294400个像素逐像素一致，亮度MAE=0、最大差=0、相关系数1.0；只证明该帧亮度平面，未核验色度、GPU画面或头显合成。单帧抓取输出的速率不属于性能样本，首次主机取回参数错误的无效抓帧记录保留，修正后仅补一个有效帧。

本轮结论：第一关的当前真实V4L2设备及Chromium GPU合同受限；第二关证明私有CPU路径真实出帧及短片段交付吞吐，GPU呈现部分仍未通过；第三至第五关未实施，不将现有h264_spatial补丁称作通用Linux标准硬解。当前不安装未经验证的libva/V4L2/DRM替身，不创建设备节点、不改宿主保护、不降低素材规格，也不以复制共享内存冒充dma-buf。真正的平台设备兼容层与合法图像导入需要独立机制证据，不能由上述设备访问失败直接判定已实现或绝对不可行。

原始结果、输出图像、构建日志和探针输入摘要位于不入库的`tmp/linux-codec-plan/`；复现类别为固定FFmpeg标准后端初始化、私有Host协议出帧和指定源时刻亮度对照，临时probe不是产品命令。自建Guest程序与抓帧已精确清理，Host连接均peer_closed正常释放，本地临时源码/程序及构建入口按停止线删除；4K源素材及既有应用不变。没有交付新标准驱动或改变应用审核状态，Android Release不在本轮范围。下一步边界见[标准硬解规划](linux-standard-video-decode-plan.md)。


## 用户态V4L2队列与真实dma-buf消费

2026-10-10在当前已安装Debug客户端1.0.17、Android 16/API36、PICO OS6.2.0上实施[用户态队列候选](../../native/v4l2-codec/README.md)，未换装APK、修改Chromium源码或安装包。单PRoot、单Smithay保持；测试使用自行编译的glibc Linux视频消费者，FFmpeg9.0.2只负责MP4解复用和h264_mp4toannexb，不使用h264_spatial或FFmpeg解码器。适配库直接连接真实codec-bridge v2，核验Host UID；主机mock合同检查通过，不能代替真机硬件证据。

消费者以V4L2结构执行OUTPUT/CAPTURE多平面协商、MMAP、QBUF/DQBUF和STREAMON/OFF；目前经显式sv4l2调用调度，没有/dev/video设备或普通系统调用接入。真实解码器为c2.qti.avc.decoder.low_latency，输入为固定SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6的3840×2160 H.264 60fps素材，源30秒起点。Host CPU I420经socket交付后复制并转换到NV12，不能称为零拷贝。

当前真实Guest UID用O_RDWR打开/dev/dma_heap/system返回EACCES；O_RDONLY打开后DMA_HEAP_IOCTL_ALLOC请求O_RDWR缓冲成功，四个真实dma-buf可CPU映射。生产者使用DMA_BUF_IOCTL_SYNC写同步，VIDIOC_EXPBUF返回实际dma-buf FD；消费者按Chromium153队列导出的O_CLOEXEC方式取得FD，将NV12两色彩平面同FD/不同offset及pitch交给EGL_LINUX_DMA_BUF_EXT，再用external texture绘制。GPU fence等待完成后才重新QBUF，失败不回退CPU纹理上传。没有创建伪设备、memfd冒充dma-buf或改变宿主保护。该成功是Guest EGL图像导入，不改变既有Guest→Host L2/G4受限结论。

|样本|交付帧|GPU交换|首交换后墙钟|GPU交换速率|源PTS跨度|
|---|---:|---:|---:|---:|---:|
|CPU纹理上传诊断30秒|1807|1804|29.890364秒|60.320444次/秒|30.050000秒|
|真实dma-buf/EGL功能30秒，含抓帧|1688|1686|29.918098秒|56.320426次/秒|28.083333秒|
|真实dma-buf/EGL最终60秒，无抓帧|3268|3265|59.995797秒|54.403811次/秒|54.400000秒|

各组均零相邻重复及倒退PTS；输入提交包含关键帧预滚，不能与交付或交换数混用。交换计数在Wayland frame callback及GPU fence完成后增加，速率采用交换数减一除首交换后墙钟，既非完整解码吞吐也非头显光学帧率。最后样本提交3450个包，60秒墙钟仅推进54.4秒内容，功能可行但未达到实时4K60及规划至少59fps目标；不能当作源帧丢失率已通过。三组是不同边界的单功能样本，没有三样本交错统计，差值不能独自定位性能瓶颈。最终热状态Severe（3）、电池44.0°C，不证明冷机、长稳或其它PICO环境共存性能。

图形路径为Zink→Turnip，真实GL_RENDERER为zink Vulkan1.4 Adreno840；EGL导入扩展存在且四张真实图像创建成功。30秒功能检查取得1920×1080 GPU首帧读回及2151×1210 Android Surface PixelCopy，均目视核对为正确视频内容、颜色正常；后者来自实际窗口而非仅Bundle/JNI传参。60秒最终检查省略GPU readback/PixelCopy，保留同一真实消费路径；不是头显目视验收。原始构建、帧、窗口及结果保存在不入库tmp/v4l2-codec与本轮tmp/spatial-device-debug抓帧目录。

固定版本合同核对来源为[Chromium153 V4L2队列](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_queue.cc)、[Linux EXPBUF](https://docs.kernel.org/userspace-api/media/v4l/vidioc-expbuf.html)及[Linux6.12 dma-heap自测](https://github.com/torvalds/linux/blob/v6.12/tools/testing/selftests/dmabuf-heaps/dmabuf-heap.c)；官方结构及接口与上述UID上的实际结果分开判断。自行编译消费者使用相同队列与dma-buf/EGL消费形式，但未覆盖Chromium完整stateful状态机、GPU初始化或帧池路径，不能称为未修改的标准应用已经可用。

此显式库样本尚未覆盖普通设备发现及open/ioctl/mmap/poll、跨进程FD、source-change、完整drain/flush/seek和分辨率变化；最新分队列释放、普通libc调用与标准FFmpeg证据见[后续标准消费检查](#普通libc调用与ffmpeg标准后端硬解)。导出FD访问模式合同仍未补齐。最终加入非有限范围颜色拒绝及资源清理后，补一个5秒受影响路径smoke：四个真实dma-buf/EGL图像创建，297次交换、零PTS重复/倒退且无错误；短smoke不用于替换60秒性能结果。候选源码及构建入口保留供下一步实现；所有测试连接正常关闭，测试窗口自然退出，设备临时消费者、库及抓帧精确清理，4K素材与既有应用保留。P6-019继续进行，Chromium审核与硬解状态不变，Android Release不在本轮范围。


## 普通libc调用与FFmpeg标准后端硬解

2026-10-10在现有Debug 1.0.17、Android 16/API36、PICO OS6.2.0上验证native/v4l2-codec的可选libc诊断入口。使用原有单PRoot/Smithay、官方Chromium153.0.8010.36-1与设备已安装的Arch FFmpeg 2:9.0.2-1；未改Chromium包、源码或启动配置，未换装APK。固定素材为既有BBB 3840×2160、60fps H.264，SHA256为c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6；本轮不新增素材或上架诊断程序，Android Release不在范围内。

可选libspatial-v4l2-posix.so仅在SPATIAL_V4L2_DIAGNOSTIC=1与LD_PRELOAD同时设置时为/dev/video-spatialstudio-decoder提供open/ioctl/mmap/poll调用；未创建内核设备节点或更改Guest默认环境。真实/dev在当前UID下opendir返回EACCES，诊断目录视图仅枚举自身逻辑入口，不改变宿主权限。逻辑FD内核载体为eventfd，raw ioctl仍返回ENOTTY；该机制是有界兼容实验，不是完整V4L2驱动，也不能自动被Chromium的数字/dev/videoN扫描发现。

本轮补齐独立OUTPUT/CAPTURE分配、REQBUFS(count=0)释放与新存储重分配、未知尺寸TRY_FMT的占位协商、带溢出检查的负PTS、STOP/drain及LAST/EPIPE、EOS订阅、五秒连接续期、同进程FD别名和混合poll。每open一个worker独占媒体IPC，socket收发与NV12转换期间释放队列锁，格式/释放/停止操作等待事务结束后再修改存储。fork前等待事务结束，子进程关闭继承的底层连接，对旧逻辑FD明确返回EOPNOTSUPP，须重新打开；本机mock另覆盖子进程重新打开后再次fork。未实现完整SOURCE_CHANGE、seek/分辨率变化、跨进程FD、raw系统调用或编码合同。

|检查|实际结果|证明范围|
|---|---|---|
|自编译标准libavcodec消费者|使用未修改h264_v4l2m2m，源30..35秒取得300帧NV12；PTS30000000..34983333微秒，重复/倒退均0，drain到EOF|标准FFmpeg后端经普通libc调用消费真实硬解|
|设备原版/usr/bin/ffmpeg|标准h264_v4l2m2m输出300帧，progress=end，单样本墙钟6.14秒|原版CLI可用；无GPU呈现，不作为4K60性能验收|
|缓冲与连接持有|第一帧持有16秒哈希不变；子进程退出后父进程继续，最终300帧及EOF通过|超过Host十五秒空闲租期仍正常续期，未提前复用持有帧|
|软件参考|源30秒首帧Y平面8294400像素与固定FFmpeg7.0.2软件参考逐字节相同，MAE=0、max=0|该素材亮度正确，不代表其它profile/色彩或所有帧|
|普通FD→GPU→实际Surface|四张真实dma-buf经EXPBUF/EGL导入，Zink/Turnip显示；1920×1080 GPU首帧及2151×1210 Android PixelCopy画面均正常|实际窗口内容成立，不替代头显光学验收或Guest→Host L2/G4|
|无抓帧60秒GPU检查|提交3121、交付2940、GPU交换2939；首交换后59.995159秒，48.970618fps，源时间推进48.966667秒；PTS重复/倒退均0|功能可行但低于实时4K60及至少59fps目标，未通过源丢失率Gate|

Host记录真实c2.qti.avc.decoder.low_latency且hardware=true。路径仍含Host I420交付与CPU I420→NV12复制，再写入实际system dma-heap缓冲；不是零拷贝。锁等待优化后原版CLI累计callerWaitMs为0.384，60秒GPU为7.712，worker累计57041.768毫秒；这些是不同执行区间累计量，不能直接相加或当作GPU耗时。热状态Severe（3），未做冷机三样本、其它PICO窗口/高质量环境共存、长稳或编码测试。

20秒画面检查包含PixelCopy及首帧读回，780次交换、39.19fps并出现约六秒停顿，仅作为功能取证；随后独立60秒禁用抓帧取得上表48.97fps。此前显式sv4l2消费者的54.40fps属于另一调用边界，不能把不同运行样本当作严格性能对照。GPU交换在Wayland回调及fence完成后计数，既不是码流包数，也不是头显光学帧率。成功的帧间PTS顺序不能独自证明源帧丢失率通过。

初始诊断已定位并修正：目录枚举受限、FFmpeg零尺寸TRY_FMT初始化、seek预滚的负PTS及媒体IPC持锁等待。修正后的标准消费者、原版CLI、持帧/fork及GPU路径实际复验通过；对未支持的格式、控制和真实权限继续返回错误，不隐藏软件回退。完整标准设备/stateful/GPU前置条件缺口见[候选模块合同](../../native/v4l2-codec/README.md)与[标准硬解规划](linux-standard-video-decode-plan.md)。

可复现入口为native/v4l2-codec/build-in-arch.sh与tests/run_device.py，命令见[构建与检查](../../native/v4l2-codec/README.md#构建与检查)。本机mock只证明队列/错误/生命周期合同，不证明硬件；真机standard --hold、stock、posix-gpu --surface和独立posix-gpu --seconds 60 --no-capture串行执行。原始日志与参考位于不入库tmp/v4l2-posix/device-final-source、device-stock-final、device-gpu-final、device-gpu-steady及对应帧比较文件；实际Surface位于本轮tmp/spatial-device-debug目录。测试连接和窗口已退出，设备临时库/消费者精确清理，既有素材、播放器和应用保留。

固定接口来源为[Linux stateful解码器规范](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)、[Chromium153 V4L2设备发现](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_device.cc)及[FFmpeg上游V4L2后端](https://github.com/FFmpeg/FFmpeg/blob/n7.0.2/libavcodec/v4l2_m2m.c)，源码核对与目标设备结果分开。此阶段完成一个原版标准消费者的诊断接入，不代表GStreamer、原版Chromium、Linux编码或完整设备兼容已可用。P6-019与P6.3-010继续进行。


## 无root条件下的Chromium最小接入关口

2026-10-10按用户明确边界执行：单一SpatialStudio及其Guest、普通应用UID、无root、不改固件/内核/SELinux/设备权限、不改固定官方Chromium153.0.8010.36-1源码、包和启动契约。本轮先核对上游固定版本，再构建自编译无窗口消费者检查必要初始化接口；不安装APK、不运行Chromium或重复既有GPU/DRM拒绝检查，不把接口元数据检查当硬解性能或画面验收。当前Debug环境及上一节已验证FFmpeg硬解/GPU结果保持，Android Release不在范围内。

固定官方配方use_v4l2_codec=true、use_vaapi=false；对应media/base/decoder.cc在仅编译V4L2时选择该后端。media_switches.cc的Linux硬解总开关实际名称为AcceleratedVideoDecoder，在没有USE_VAAPI时默认关闭；GPU媒体客户端在该开关关闭时返回Unknown，不因适配器存在就自动启用。此为固定源码与配方判断，未在本轮执行原版二进制验证feature有效值，也未改变当前配置。编译存在、运行开关和可初始化/可呈现是不同条件。

V4L2Device与v4l2_utils枚举/dev/video0..255，按输入fourcc判断stateful：H264而非H264_SLICE可选择V4L2StatefulVideoDecoder。后者先S_FMT OUTPUT H264、width=height=0、sizeimage=4MiB（超过1080p），申请16个H.264输入槽并开启OUTPUT，再订阅SOURCE_CHANGE；驱动需从码流确定输出尺寸后通知。当前候选固定已知尺寸、四槽和EOS订阅只满足已验证FFmpeg用法，不满足这些初始化条件；不能把TRY_FMT零尺寸占位当作真正stateful初始化已实现。

新增tests/consumer_preflight.c只调用普通open/ioctl/close，使用候选自己的逻辑路径，不冒充Chromium数字设备发现。经build-in-arch.sh编译、tests/run_device.py --mode preflight在现有Debug实际运行；六项中两项支持、四项不支持，程序正常完成并输出initContract=UNSUPPORTED、chromiumExecuted=0、gpuVerified=0、hardwareDecoded=0。原始日志位于不入库tmp/v4l2-posix/device-preflight/preflight.log，Host codec事件为空，未创建解码会话或视频窗口；临时消费者与库已精确清理。

|必要初始化检查|实际结果|责任|
|---|---|---|
|M2M多平面/streaming及H264输入格式|支持|已有用户态队列合同|
|SOURCE_CHANGE订阅|EINVAL|候选未实现，属于可在应用内补的软件语义|
|零尺寸S_FMT OUTPUT|EINVAL|候选未实现码流驱动尺寸初始化，不能硬填素材尺寸|
|H264输入16槽|申请16返回4，未满足客户端最低数量|候选资源模型需重新核定预算；不是设备要求root|
|可见区域G_SELECTION/CROP|ENOTTY|候选未实现crop/selection及相应布局|
|CAPTURE DMABUF导入（可选路径）|EINVAL|候选仅MMAP；不据此断言所有Chromium路径必需该模式|

关键更正：Linux VideoDecoderPipeline::PickDecoderOutputFormat在V4L2未提供自定义allocator且有可直接呈现的输出格式时，可释放main_frame_pool并由解码器分配MMAP缓冲。故“Chromium总是必须先由GBM分配CAPTURE帧池”不成立；是否需要DMABUF导入取决于真实分支，不作为本轮强制扩展项。

当前NV12仍有独立呈现阻断：GPU媒体客户端在GL路径仅当supports_nv12_gl_native_pixmap为真才把NV12纳入直接可呈现格式，否则仅列AR24/BGR4；当前适配器只输出NV12。Wayland的SupportsNativePixmaps/IsFormatSupportedForTexturing依赖GBM设备，MaybeCreateGbmDevice要求可用drm_render_node_fd；既有目标设备证据为该节点访问被拒、Chromium窗口GPU初始化失败并使用软件呈现。CreateNativePixmapFromHandle的无GBM分支可以包裹已有dma-buf，但不能由此推导NV12 GL能力或实际SharedImage呈现成立。自行播放器直接EGL导入绕开了Chromium的格式选择合同，因此其真实GPU画面不能代替此条件。

本轮结论为当前NV12候选与固定官方包/现有启动契约尚不兼容，不宣称任何用户态方案绝对不可能。四项初始化缺口可以在SpatialStudio内实现，但仅补这些仍不能满足浏览器GPU格式条件；按第一关停止线，当前不扩展数字设备/syscall/跨进程FD中介、不以创建假设备、开启测试fake GBM或绕过保护取得成功。先有浏览器可呈现格式与真实GPU上下文的合法机制证据再推进Chromium专属必要合同；已经验证的FFmpeg标准诊断消费继续保留，不要求root或设备控制修改。GStreamer、VA-API、编码及更多格式不是此最小接入关口的必需任务。

固定一手来源为[Linux后端选择](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/decoder.cc)、[运行开关](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/media_switches.cc)、[GPU媒体客户端](https://github.com/chromium/chromium/blob/153.0.8010.36/media/mojo/services/gpu_mojo_media_client_linux.cc)、[stateful初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_stateful_video_decoder.cc)、[输出格式与MMAP分支](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/chromeos/video_decoder_pipeline.cc)、[Wayland格式支持](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)及[GBM初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_buffer_manager_gpu.cc)。下载至项目tmp/linux-codec-plan，contract-sources.json记录URL/SHA256；不复制上游源码入Git。stateful源码SHA256为b18de68f5f1fae37da5db74612fea17f6182db22046fa2e1fa9bdab1aefd0ac3，pipeline为0e43d78b9491354857f4beccddbbc30cfcd43544158d19ec62d3c3bc9914eae5，Wayland工厂为bfbfe57c74314fe66037860aa9618b35feb066aaf38c3d47e2964011d75ef4e8；源码合同与真机元数据、此前GPU事实及本轮未验证项分开记录。P6-019继续维护共享候选，Chromium硬解保持受限，应用审核不因本轮检查完成。


## 初始stateful硬解与SharedImage边界

2026-10-10～11在既有Debug 1.0.17、Android16/API36、PICO OS6.2.0及普通应用UID下继续实现公共V4L2候选；Chromium153.0.8010.36-1包、源码与启动配置未改，无root、不改系统权限/固件/内核、不换装APK，Android Release不在范围内。本轮数据流仍为Host真实MediaCodec→CPU I420→Guest NV12复制→实际dma-heap，GPU消费为既有Zink/Turnip→Wayland→Host Surface；没有新增零拷贝或Guest→Host L2/G4能力。

首先核对固定版本SharedImage工厂：shared_image_factory.cc仅在Ozone运行属性supports_native_pixmaps为真时注册OzoneImageBackingFactory；ozone_platform_wayland.cc在GPU侧由WaylandSurfaceFactory::SupportsNativePixmaps设置此属性，后者仍要求可用GBM且不是软件GL。CreateNativePixmapFromHandle能够包装已存在dma-buf不等于对应工厂已注册；GLTextureImageBackingFactory只接受EMPTY_BUFFER等自身合同，不能自动消费NATIVE_PIXMAP。故在当前浏览器软件窗口/无可用GBM情况下，单把NV12改成AR24/BGR4不能证明解决原版Chromium消费，不再做无依据的格式试错。来源为[SharedImage工厂注册](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/shared_image_factory.cc)、[Wayland运行属性](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/ozone_platform_wayland.cc)、[GL纹理工厂](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/gl_texture_image_backing_factory.cc)与[Ozone图像导入](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/ozone_image_backing_factory.cc)。这是固定源码合同与既有GPU证据的组合判断，未在本轮运行Chromium验证新路径。

公共候选补齐上一关四项初始化缺口：OUTPUT允许H264 width=height=0，输入最多16槽、捕获最多8槽；有界解析单包内完整Annex-B SPS的8bit 4:2:0逐行可见尺寸以配置Host。真实首帧到达、长度/尺寸/色彩验证完成后，才设置CAPTURE格式并发布初始SOURCE_CHANGE；解析到SPS或创建codec不算事件成功。首帧独立存储，在消费者订阅事件、G_FMT/G_SELECTION及分配CAPTURE后交付，不因新映射覆盖而丢失。Host已经按真实Image crop收拢输出，Guest选择区域为实际紧密图像全幅；输入停止时丢弃内部待交付首帧。输出dma-heap只按请求的实际capture数量分配，输入虚拟映射上限64MiB、capture映射上限128MiB并保持资源有界。

新增h264_dimensions.c不执行软件解码，按[固定Chromium H264解析语义](https://github.com/chromium/chromium/blob/153.0.8010.36/media/parsers/h264_parser.cc)与[Linux stateful初始化](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)核对宏块尺寸、4:2:0 crop、位深与逐行条件；未知/不支持的语法明确失败。跨包SPS、运行时分辨率变化、完整seek/flush恢复、其它色彩/profile、标准能力枚举及真实跨进程设备合同仍未完成。中途发现不同尺寸SPS返回ENOTSUP，不把旧帧布局冒充新配置。

新增tests/stateful_consumer.c仅用FFmpeg解复用与Annex-B过滤；设备配置、队列、poll和事件全部为普通libc/V4L2调用。它不从MP4填写设备宽高，也不调用sv4l2或私有解码器。以16个零尺寸OUTPUT槽启动，等待真实SOURCE_CHANGE，读取3840×2160 NV12与可见区域，再配置6个CAPTURE槽、检查源30..35秒300帧及LAST。最终真机为300帧、PTS30000000..34983333微秒、重复/倒退0、初始事件1次、drain=1，最终交付复验墙钟3.841860秒；这是含预滚的无GPU功能样本，不作为显示帧率。Host实际c2.qti.avc.decoder.low_latency、hardware=true，交付456帧包含预滚，最终peer_closed。

最终首帧Y平面8294400像素与固定FFmpeg7.0.2软件参考逐字节相同，MAE/max均0。原版设备/usr/bin/ffmpeg 2:9.0.2-1标准h264_v4l2m2m回归输出300帧、progress=end、无解码错误，CLI单样本墙钟3.92秒；不把CLI打印76fps当作GPU或光学帧率。既有普通POSIX混合poll、负PTS、FD别名、持有/续期、fork及释放重分配mock回归通过。独立构造SPS覆盖64×64、1920×1080裁切、3840×2160、4096×2160、拒绝高位深/隔行/非法尺寸/短输入及5000个有界随机输入，UBSan检查通过；这些主机结果不证明所有码流或真机1080p格式矩阵。

受影响GPU路径只开一个15秒功能窗口，四张真实dma-buf/EGL图像正常，922次交换、PTS重复/倒退0，首交换后14.881785秒、61.887736次/秒。该样本包含GPU首帧读回及Android Surface PixelCopy，仅作为功能证据；2151×1210实际Surface画面为正常BBB树木/草地、颜色正常，SHA256为6b681672b83242b3e1e37c9d58c4d0b14cff0db2bb7c03a203ee5ae2e3d6200f。GPU首帧1920×1080，实际GL_RENDERER为zink Vulkan1.4 Adreno840。源内容推进15.35秒，播放器按消费能力尽快提交，不代表影音时钟/音画同步已验；不是头显目视验收。

独立60秒无GPU读回/Surface抓帧样本完成3748次GPU交换，首交换后59.991631秒、62.458712次/秒，源内容推进62.45秒、相邻重复/倒退PTS均0；Host正常关闭，热状态Severe（3）。该单样本超过至少59次/秒阈值，但没有三样本、受控软硬解对照或影音时钟限速，不标记完整4K60性能验收通过，也不据此前48.97fps样本推断队列改动的独立收益。原始结果保存在不入库tmp/v4l2-posix/device-stateful-delivery、device-stateful-final、device-stock-stateful、device-gpu-stateful、device-gpu-stateful-steady，实际Surface位于本轮tmp/spatial-device-debug目录。无窗口硬解检查及两个GPU窗口串行完成，窗口自然关闭、最终窗口清单为空，临时消费者/库精确清理。构建与Debug入口见[候选模块](../../native/v4l2-codec/README.md)，新增stateful模式不进入应用供给或默认环境。原版Chromium硬解、设备/syscall/跨进程FD中介、SharedImage前置条件、长稳、头显与Release仍未通过，P6-019继续进行。


## 同FD播放恢复与标准控制查询

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下，以固定4K60 H.264素材验证公共适配器；没有root、权限/固件/内核改动、APK换装、Chromium修改或运行，Android Release不在范围内。设备与Host版本、CPU I420→NV12复制及诊断调用边界沿用上一节；本轮不创建视频窗口、不重复性能采样，也不把无窗口解码速度当GPU显示帧率。

按照[Linux stateful Seek合同](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html#seek)，自编译普通libc/V4L2消费者新增--restart：同一FD先播放30秒起120帧，在仍有输入/捕获背压的状态停止OUTPUT及CAPTURE，保留16个输入和6个捕获映射；确认旧队列DQBUF均EAGAIN，重新排队捕获缓冲并恢复两条队列，再从40秒前的关键帧开始解码。消费者没有重开设备、重新分配映射或调用私有解码API；两队列停止后候选关闭旧Host连接，恢复时创建新的真实codec会话。它不证明仅停止OUTPUT而保持CAPTURE、非关键帧恢复、分辨率变化或跨进程generation合同。

候选新增VIDIOC_QUERYCTRL及VIDIOC_G_EXT_CTRLS，为已经实现的V4L2_CID_MIN_BUFFERS_FOR_CAPTURE提供统一只读整数值4；这是适配器固定队列要求，不是虚构Host硬件能力。支持当前值/默认值、用户控制类及单控制NEXT_CTRL枚举；批量读取先检查所有元素，失败不部分修改值，error_idx指出失败项。只读控制S_CTRL/S_EXT_CTRLS/TRY_EXT_CTRLS返回EACCES，未知项返回EINVAL，媒体request返回EACCES，批量上限128。未新增Host profile/level、尺寸范围或QUERY_EXT_CTRL能力声明。语义依据[扩展控制](https://docs.kernel.org/userspace-api/media/v4l/vidioc-g-ext-ctrls.html)与[控制枚举](https://docs.kernel.org/userspace-api/media/v4l/vidioc-queryctrl.html)；控制数组/指针仍属于显式libc诊断边界，不等于内核copy_from_user或全局设备实现。

最终构建一次无窗口复验：第一段120帧，PTS30000000..31983333微秒，未drain；第二段300帧，PTS40000000..44983333微秒，drain=1。两段相邻重复/倒退均0，只有初始SOURCE_CHANGE一次，旧槽清空、第二段无前一30..35秒内容，sameFd=1、retainedMappings=1。真实硬解器两次均c2.qti.avc.decoder.low_latency；第一段墙钟2.357075秒、第二段2.614671秒，不作性能指标。控制查询值4、批量原子拒绝、只读写入拒绝及request拒绝在同一实际消费会话验证。

第一段首帧与既有FFmpeg7.0.2的30秒软件参考一致；第二段首帧与项目Arch工具链FFmpeg n9.0.1的40秒软件参考一致。两张3840×2160 Y平面各8294400像素均逐字节相同，不声明色度/光学画面或新GPU Gate。显式队列主机mock、POSIX混合poll/FD别名/负PTS/续期/fork拒绝/重分配回归通过，新增控制检查覆盖批量错误、只读、默认值、NEXT_CTRL、过大数组及空指针；主机检查不证明硬件。

原始日志、Host事件及两张PGM位于不入库tmp/v4l2-posix/device-stateful-restart-final，软件参考位于tmp/v4l2-posix/reference-40s.pgm；设备临时消费者和库已精确清理，两次Host会话均结束，没有新增测试窗口。命令见[模块指南](../../native/v4l2-codec/README.md)。完整seek/flush、跨包SPS、运行时格式切换、标准设备/跨进程中介仍未完成，原版Chromium继续受SharedImage/GPU前置条件限制，P6-019保持进行中。


## 媒体FD替换与活动会话保留

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下继续实现公共libc诊断候选；不使用root、不改系统权限/内核/固件、不换装APK、不改或运行Chromium，Android Release不在本轮范围。窗口预算为0，一次最终自编译标准消费者用例，复用4K60固定素材和此前软件参考，不重跑GPU性能或窗口矩阵。

posix_diagnostic.c新增dup2/dup3媒体FD支持：由真实内核执行原子替换，注册表锁与fork_gate保护同进程别名发布；成功后增加源对象引用并移除目标旧引用，旧对象等待最后别名或在途调用完成后停止worker及释放Host连接。失败不修改注册表或目标；媒体→普通、媒体→媒体及普通→媒体均支持，普通FD路径继续实际内核行为。dup2同FD只验证存在、不改变CLOEXEC；dup3同FD/非O_CLOEXEC flag返回EINVAL，非法FD返回EBADF；新增别名需预留128项预算，满时返回EMFILE而保留目标，覆盖既有媒体别名不需要额外槽。dup/F_DUPFD/F_DUPFD_CLOEXEC同步到同一fork门，继承逻辑FD仍拒绝消费。合同核对[Linux v6.12原子FD替换实现](https://github.com/torvalds/linux/blob/v6.12/fs/file.c)；此来源不用于声称目标设备内核版本或raw syscall已被拦截。

主机mock覆盖：普通FD被媒体别名替换、媒体对象被另一媒体替换并释放、普通FD覆盖媒体后不再执行虚拟ioctl、两种CLOEXEC行为、同FD、非法源/flag、128别名满额与既有别名覆盖、失败保留目标、关闭源后继续使用队列。原有混合poll、负PTS、续期、EOS/LAST、fork拒绝及释放/重分配仍通过；这些检查不声明硬件或完整多线程FD竞态覆盖。直接系统调用、SCM_RIGHTS、exec继承和epoll保持原有不支持边界。

最终真机自编译stateful消费者在真实Host首帧到达并配置16个输入/6个捕获映射后，dup2到普通FD，关闭原描述符，再dup3到另一个尚未开codec的媒体对象并关闭中间FD。被覆盖对象释放有独立零调用计时摘要，实际Host解码会话继续；随后通过新FD取得源30秒起120帧，在途停止两队列并保留映射恢复至40秒段，取得300帧及LAST。输出dup2=1、dup3=1、sourceClosed=1、cloexec=1；两段PTS30000000..31983333及40000000..44983333微秒，相邻重复/倒退0，旧槽/旧段帧0、初始SOURCE_CHANGE一次。两次真实c2.qti.avc.decoder.low_latency均hardware=true，分别276/318帧包含预滚及背压，均peer_closed；别名替换没有额外创建硬解会话。

两段3840×2160首帧Y平面各8294400像素，与既有30秒/40秒FFmpeg软件参考逐字节一致。墙钟3.611149及4.029248秒只保存功能样本，不作为GPU帧率或独立性能对照；没有新增GPU窗口、实际Surface或头显证据。源码通过AArch64构建（共享GPU探针头保留原有三处unused警告）、诊断库与主机客户端-Werror、Python/Bash检查及TODO校验。

原始结果位于不入库tmp/v4l2-posix/device-aliases-final，含stateful.log、两张PGM、Host事件及热状态；设备临时消费者、库和产物已精确清理，Host会话均结束。复现入口为[模块指南](../../native/v4l2-codec/README.md)中的stateful --restart --aliases。本轮补齐同进程FD替换，仍是显式诊断入口；完整标准设备/跨进程中介、动态格式、完整seek与Chromium SharedImage/GPU前置条件继续开放，P6-019与P6.3-010未完成。


## 原版Chromium硬解实测与链接边界

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下直接核对官方Chromium153.0.8010.36-1；不使用root、不改权限/固件/内核、不换装APK或浏览器包，Android Release不在范围内。一次独立浏览器窗口，私有临时profile、本地固定4K60 H.264素材和CDP元数据采样；不重复此前标准消费者或GPU性能矩阵。

设备实际/usr/lib/chromium/chromium为325782488字节，SHA256为8dee915b6acdd643cdb4198666c29c96e5ffec0ba39bd3338be3d49884eddf13，与版本锁官方安装包中同一文件完全一致；安装包SHA256为9ce0132a90ab76641e79a8fc07207fde472daab51a1a2702e982f96a35dcf228。ELF中可见V4L2StatefulVideoDecoder/V4L2VideoDecoder标识，仅证明包含标识，不能独自证明后端已运行；固定ALARM配方use_vaapi=false、use_v4l2_codec=true保持有效。

独立诊断沿用原生Wayland、ANGLE/gles、disable-features=Vulkan和已接受no-sandbox，仅追加--enable-features=AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL请求硬解。不修改默认启动契约，不注入候选V4L2库；此检查定位GPU及平台解码选择前置条件，不是完整适配器接入测试。视频为既有bbb-source-2160p60.mp4，3840×2160、60fps、H.264 High；本地HTML静音自动播放并跳转30秒，素材SHA256为c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6。

CDP Media报告kVideoDecoderName=FFmpegVideoDecoder、kIsPlatformVideoDecoder=false；SystemInfo报告video_decode=disabled_software、gpu_compositing=disabled_software、opengl=disabled_off，videoDecoding能力列表为空，GL实现(gl=none,angle=none)。浏览器日志实际出现Failed to initialize drm render node handle、EGL_NOT_INITIALIZED及Exiting GPU process due to errors during initialization。auxAttributes中的inProcessGpu=true是浏览器实际回退状态，本轮未设置in-process-gpu或single-process。请求硬解功能并未让原版浏览器使用硬件解码。

12.009718秒采样期间视频时间31.832630→43.743481秒，totalVideoFrames增加715、droppedVideoFrames增加401，差值314约26.15次/秒；两次paused=false、error=null。该差值是浏览器视频质量计数中的未丢弃帧，不能当作实际GPU交换、光学显示或完整解码帧率。未取得本轮Android Surface PixelCopy或头显画面，不声明像素/GPU Gate；单样本也不是受控软硬解对照。

实际ELF DT_NEEDED没有libavcodec/libavformat/libavutil/libffmpeg，目录未发现独立FFmpeg库，动态符号中没有avcodec/avformat/avutil公开入口。由此，替换Guest系统FFmpeg或预加载其公开avcodec接口不能改变该浏览器嵌入媒体栈。设备补充只读查询因Android拒绝后台启动RuntimeProbeService而未完成，已精确清理临时文件；随后在本地从同一官方包提取二进制，重新确认其SHA256与设备一致，用readelf核对全部动态符号。OpenH264仅有WelsCreateSVCEncoder/WelsDestroySVCEncoder两个未定义导入，没有WelsCreateDecoder；不能通过替换该编码器依赖为浏览器视频解码增加入口。提取文件检查后删除，不重复开窗。

固定版本源码中FFmpegVideoDecoder按codec ID调用avcodec_find_decoder，并通过自身帧池及get_buffer2管理三平面输出；没有通用V4L2设备选择入口。Wayland DRM render-node初始化还调用drmGetVersion验证真实FD，不能仅把KGSL FD传给GBM作为等价DRM节点。MailboxVideoFrameConverter为DMABUF帧创建NativePixmap SharedImage；当前SharedImage注册前置条件与此前结论一致，没有通过换RGB或软件帧宣称原版V4L2硬解完成。

进一步核对固定版本WaylandSurfaceFactory：CreateNativePixmapFromHandle确实有无GBM时包装真实dma-buf的局部分支，但SupportsNativePixmaps仍要求GetGbmDevice非空，并对软件GL明确返回false；SharedImageFactory据此决定是否注册OzoneImageBackingFactory。因此，单看dma-buf导入函数存在或让SwiftShader能显示窗口，都不足以证明平台硬解帧可以实际进入浏览器SharedImage路径。该源码核对没有新增真机GPU通过证据。

官方核对：[WaylandSurfaceFactory](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)、[SharedImageFactory](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/shared_image_factory.cc)、[固定ALARM配方](https://github.com/archlinuxarm/PKGBUILDs/blob/3d45100a45e945ac14f0fbb0c6e67c5540f9e6c9/extra/chromium/PKGBUILD)、[FFmpegVideoDecoder](https://github.com/chromium/chromium/blob/153.0.8010.36/media/filters/ffmpeg_video_decoder.cc)、[DRM render-node初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/common/drm_render_node_handle.cc)、[Mailbox帧转换](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/chromeos/mailbox_video_frame_converter.cc)。

| 层级 | 当前建议及依据 |
|---|---|
| Host | 保留现有UID权限；GPU初始化失败，禁止改设备控制。 |
| PRoot | 不伪造设备或成功；libc候选尚不能提供跨进程设备合同。 |
| Linux公共环境 | 系统FFmpeg已有硬解证据；替换它不能接管浏览器媒体栈。 |
| 共享平台 | 先寻找现有权限内真实NativePixmap/GPU路径，尚无完成证据。 |
| 应用 | 保持官方包及默认启动，平台硬解本次未生效。 |

原始installed.json、package-comparison.json、runtime-result.json、linkage.json及openh264-linkage.json保存在不入库tmp/chromium-standard-goal；浏览器正常退出、临时profile/HTML/设备脚本精确清理，最终Linux窗口清单为空。没有新产品代码或默认环境变更。P6-019与P6.3-010仍未完成；下一步须先解决合法GPU帧消费前置条件，继续补V4L2控制项或更换系统FFmpeg不能代替该证据。


## Chromium Host硬解源码候选

2026-10-11用户授权修改Chromium源码并使用专用服务器编译，本轮只做视频硬件解码。固定上游153.0.8010.36、commit507c6ee3e2f3b2ca0e660547e5b9ea4820c67f4c，0001新增Host v2/CPU帧后端，0002补Linux解码沙箱显式日志头；补丁及输入/结果hash检查通过。完整Wayland ARM64浏览器已编译成功（24路、关闭LTO/PGO/符号），ELF SHA256为69ce9e6894e9cbf04b24cc0b99dae0e82b98ab46734bb54bbf296994106480ac。独立POSIX客户端7项真实socket主机mock、正反补丁检查与ARM64后端编译证据保持；主机检查不能替代设备运行。

在当前Debug1.0.17、Android16/API36及普通应用UID下，将导出的独立运行目录部署到Linux用户home，并建立chromium-host-codec.desktop本地入口（“Chromium 硬解候选”，归其他应用），使用独立配置目录。归档与设备ELF摘要核验通过，应用中心正常打开该本地入口；官方pacman包153.0.8010.36-1、原入口及用户资料不变，未发布新签名供给、换装APK或进入Android Release。本轮属于源码候选的本地运行验证，不把用户目录部署记录成PackageService签名安装事务。

固定既有BBB H.264素材3840×2160/60fps（SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6）。浏览器Media域报告MediaCodecVideoDecoder、kIsPlatformVideoDecoder=true与3840×2160，Host guest_codec_open对应真实c2.qti.avc.decoder.low_latency、hardware=true、protocol_version=2及cpu_yuv_copy；同一会话关闭摘要记录1,704帧。暂停、seek到20秒及恢复播放均运行，未记录Media域错误；这证明Chromium源码候选实际消费了Host硬件解码，不能推导原版浏览器或通用Linux接口已支持。

自动测试时呈现检查未通过：启动结果Command:TimedOut不是成功回执；只读observe-windows报告PRESENT/registeredLinuxWindows=1，实际Surface列表为空，系统Activity快照没有本应用的Linux内容Activity，因此没有实际PixelCopy或头显画面证据。恢复应用前台后仍无Surface，具体原因待定位，不按应用名绕过PICO窗口合同，也不以视频元素可播放冒充空间窗口可用。自有测试窗口内30秒样本totalVideoFrames增加1,058、droppedVideoFrames增加777、requestVideoFrameCallback增加242（约8.07次/秒），视频时钟只前进18.02秒；这不是正常可见窗口的性能验收，既不能宣称60fps，也不能据此比较最终显示软硬解收益。CPU复制与软件合成限制继续存在，后续同条件软硬解对照与实际像素见下节；长稳及头显最终合成未验。

测试结束通过CDP关闭自有浏览器，删除临时ADB forward、调试端口参数、测试页面和本轮独立测试profile，保留运行目录及正常本地入口供用户使用；未关闭用户窗口或清除原Chromium资料。导出归档、摘要与原始证据仅保存在该应用workspace和项目tmp，补丁及复现入口见[源码候选](../../AppCenterServer/apps/chromium/patches/README.md)。P6.3-010-I05的当前供给与完成范围见[商城供给](#chromium特供版商城供给与硬解完成)，有效诊断见[分段诊断](#chromium硬解分段诊断与性能修复)；P6-019标准适配不因应用补丁完成。低延迟WebCodecs/WebRTC、加密、Main10/HDR、AV1、视频编码及浏览器窗口GPU未在本轮证明。

2026-10-11用户从头显打开本地候选后，只读当前窗口快照取得有效1971×1378 Android Surface，窗口身份为候选入口；最新同一浏览器渲染进程的Host日志再次记录真实c2.qti.avc.decoder.low_latency、1920×1080、hardware=true和protocol_version=2。此前自动测试时无Surface的状态已恢复，不改写当时样本；本次未干预用户网页、未抓取页面像素或完成同条件软硬解帧率对照，故不能宣称Chromium显示帧数提高或达到60fps。

## Chromium硬解分段诊断与性能修复

2026-10-11针对硬解消费路径性能低于软件解码的现象，用户授权编译媒体诊断版Chromium并在当前设备复验。本轮继续使用Debug1.0.17、普通应用UID、单PRoot/Smithay与既有BBB 3840×2160/60fps H.264；没有root、固件、权限或Android APK变更，Android Release不在本轮范围。固定Chromium153.0.8010.36源码与原GN配置不变，媒体/Viz trace及每2秒的有界累计诊断不记录页面内容或码流；不是将整浏览器改成低优化Debug构建。源码候选新增批量IPC、真实背压等待、8槽帧池及受控软件纹理缩放，未完成正式签名供给或管理员审核。

实际调用分段证明存在两处不同成本。r3旧传输有效出帧区间中，每帧接收约21.07ms、分配约7.16ms，约79.92次poll；批量头与先非阻塞读写、遇EAGAIN再等待将poll降至约14.49次，但仍需分配，因此仅改传输没有稳定播放收益。r4在最后VideoFrame所有者释放后才复用8槽I420内存，活跃2秒区间的接收中位11.20ms、分配约0.000285ms，旧路径分别约17.84ms及6.10ms；这些区间吞吐不等于整段实际60fps。回调排队约0.26ms、帧包装约0.035ms，没有证据支持将其列为主要瓶颈。所有权、generation、格式校验、Host两连接限制、超时、EOS与真实flush保持。

另一处独立瓶颈是Viz的SoftwareRenderer::DrawTextureQuad：原始4K纹理缩放到当前窗口，每次绘制约80～86ms；这发生在真实硬解之后，不能靠MediaCodec名称或额外解码速度消除。0003仅加trace；0004在显式SPATIAL_VIDEO_SOFTWARE_PRESCALE=1下，对边界精确的整数子区域、不透明、无颜色过滤且轴对齐缩小的BGRA纹理，先用libyuv双线性缩放至物理目标像素，再由Skia按像素对齐绘制。其它格式、非整数裁切、透明、颜色变换和旋转沿原路径。解码自然尺寸仍3840×2160，Android Surface仍1920×1080，不是降低源视频分辨率，也不是GPU/零拷贝。软件解码纹理实际高2178、可见高2160；最终实现对精确整数裁切提供同样缩放，避免仅优化完整硬解纹理造成不公平对照。官方依据：[软件绘制](https://github.com/chromium/chromium/blob/153.0.8010.36/components/viz/service/display/software_renderer.cc)、[媒体资源更新](https://github.com/chromium/chromium/blob/153.0.8010.36/media/renderers/video_resource_updater.cc)。

缩放像素改为受图像最后引用保护的有界所有权池。早期暂停黑帧与停更同时受空间可见性影响，不能仅以单点截图归因内存复用；最终采用SkData租约释放后才归还缓冲，避免依赖借用可变像素的生命周期。独立快照质量复验中，同一媒体时间戳20.000秒的暂停/seek画面取得真实1920×1080 PixelCopy，优化与原绘制的固定视频区域（x205..1715、y230..950）平均绝对差0.556/255、95%差≤1、99%差≤2、最大差4、PSNR50.37dB；目视内容、颜色与比例正常。最终r8直接写入8槽所有权池，由SkData::MakeWithProc的释放回调持有租约，RasterFromData发布不可变图像；最后引用释放后才复用，既省去二次复制又避免逐帧分配。质量结果覆盖本素材、时间戳和窗口尺寸，不能替代所有网页、格式、缩放或头显验收。

最终r8 ARM64 ELF SHA256为a193c517dc6e8eca3327c7ababf40bdf95e376bc901963e640c2ef094eeddfad，完整运行归档SHA256为42688406bbb2f181ae081445b07011923b4d60211ee1333650a56d12205f3837；完整增量编译、固定源码/补丁正反适用检查、设备ELF摘要通过。独立POSIX传输与内存池9项检查在快速及旧传输模式分别通过，覆盖完整12,441,600字节4K帧、分片与背压、8槽上限、指针复用、跨线程归还及最后所有者释放；主机测试不替代真机播放。

采样必须区分Android Surface存在、网页可见和PICO空间可见。实际日志记录focused=false、onstage=true、sighted=false、tier=0时，平台按既有Hidden合同停止帧回执；浏览器仍可解码及增加totalVideoFrames，但Viz的DrawAndSwap和视频回调可为0，PixelCopy重复最后画面。该行为未证明解码或缩放代码故障。未连续约束空间状态的早期对照只能作为分段定位线索，不能把计数中位数作为持续可见视频帧率。2026-10-11已核对官方全球英文索引（语料PICO OS6.1）及[WindowContainer状态](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)；官方定义焦点、完整入视野和部分入视野，不证明当前PICO OS6.2设备的具体时序，实际隐藏与回执以本轮日志为准。

最终性能实验仅在每个自有临时窗口使用当前Debug已有SET_VISIBILITY探针固定native合成回执为Focused，排除头显视线变化；官方、r8软件及r8硬解各3个30秒样本，r8关闭缩放优化另取1个控制样本，实际Surface1920×1080、viewport1536×721、同素材、同启动参数与预热。不改变产品可见性策略或后台节流，不伪造GPU/硬解；计数、media/viz trace及实际PixelCopy同时检查。每个条件finally执行UNPIN_VISIBILITY，正常运行恢复真实PICO状态。该对照属于固定回执节奏的Debug渲染实验，不是用户正常注视、其它空间窗口共存或头显最终显示验收。

| 条件 | 样本数 | 保留帧中位（fps） | 视频回调中位（次/秒） | 首样本Viz提交（次/秒） | 30秒视频时钟中位（秒） | Guest CPU中位（核） |
|---|---|---|---|---|---|---|
| 官方软解 | 3 | 25.70 | 34.36 | 26.13 | 29.99 | 2.30 |
| r8软解＋缩放池 | 3 | 50.46 | 48.16 | 47.52 | 29.99 | 2.41 |
| r8硬解＋原绘制 | 1 | 19.79 | 20.56 | 11.50 | 30.06 | 1.29 |
| r8硬解＋缩放池 | 3 | 49.15 | 53.72 | 48.16 | 30.02 | 1.24 |

硬解的真实后端为c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、Host v2/cpu_yuv_copy，同一测试解码会话累计7,522帧；Media域保持MediaCodecVideoDecoder与平台解码=true，没有回退或播放错误。官方及r8软件组为FFmpegVideoDecoder。单样本原绘制控制中，纹理绘制中位74.50ms、DrawAndSwap77.27ms；启用缩放池后，硬解纹理7.75ms/合成9.95ms，软件纹理7.62ms/合成9.72ms。单样本控制说明当前绘制成本，不能作为三样本中位或独立统计显著性。

对照证明修复绘制后，源码硬解候选的保留帧较官方约提高91.3%，但改版软解也明显改善；同r8硬解49.15与软解50.46fps接近，不证明硬解有显著独立显示帧率优势。硬解Guest CPU中位1.24核，软解2.41核，下降约48.5%；统计只包含PID集合稳定的Chromium进程，不含Android Host桥，不能据此宣称总系统功耗或CPU减半。全部热状态3；固定回执、顺序及未控制系统共存负载的限制保持。浏览器媒体保留帧/回调、Viz提交、Host GPU输出及头显最终显示是不同指标；尚未达到持续60fps、浏览器GPU或零拷贝Gate。

固定回执条件下，软硬解优化与原绘制同一20.000秒画面均取得实际PixelCopy，视频区域差异MAE0.556/255、PSNR50.37dB，95%≤1、99%≤2、最大4；截图检查色彩、比例和内容正常。官方、软件/硬件对照、原绘制控制均使用不同临时profile；结束精确撤销每个窗口的visibility pin并关闭自有浏览器，删除ADB forward、HTML及测试profile。

交付将现有chromium-host-codec.desktop（Chromium 硬解候选）指向r8，并显式设置SPATIAL_VIDEO_SOFTWARE_PRESCALE=1；用户既有r2配置目录和官方包/入口保留。通过该精确本地入口、独立测试profile再次取得真实4K画面与30秒播放，保留帧48.29fps、回调53.16次/秒；1280×720→1920×1080缩放、暂停/seek/恢复、实际视频进出全屏及PixelCopy通过。撤销诊断pin后重新显示同窗口，保留相同window/generation/peer/tag，正常5秒播放增加230次视频回调，证明正常可见路径仍更新；该短样本不充当长期性能或头显验收。交付入口没有诊断计数开关、CDP端口、测试URL或visibility pin。官方签名供给未替换，管理员确认、完整网页格式矩阵、长稳及头显验收开放。

本轮临时r3～r7运行目录与r3～r8诊断desktop入口已清理；应用中心只保留官方Chromium及既有Chromium硬解候选。r2运行目录保留作回退，用户配置未清除。最终自有测试窗口为空，全部visibility pin按对应windowId撤销；原始trace、采样、像素及构建归档保存在本应用workspace和项目tmp，不进入Git；公共源码锁与补丁按配方维护。


## Chromium B站实际视频播放诊断

2026-10-11用户以[指定B站视频](https://www.bilibili.com/video/BV13ehE6DE6L/)报告Chromium硬解候选1080P60播放及全屏卡顿。本轮使用Debug1.0.17、已部署r8、既有普通应用UID及单PRoot/Smithay；没有修改Chromium、Android APK、产品窗口策略或设备权限，Android Release不在本轮范围。候选入口仍指向r8并启用软件纹理缩放池，原用户配置保留；隔离登录配置副本仅在app私有目录用于测试，结束删除，没有导出凭据或用户配置。

未登录的新profile默认自动选择640×360；该次目视流畅不能证明1080P60表现，用户随后明确其卡顿来自应用中心Chromium硬解候选1080P60，并确认本轮新开1080P60窗口内目视流畅、点击全屏后明显卡顿。首次诊断中Guest控制连接关闭、会话FAILED/4006及Wayland通信错误使自有与原有浏览器窗口一起退出；该次没有有效完整帧率样本，不能归因硬解或诊断缓冲。原窗口不是测试脚本主动关闭。恢复时首次Guest重启出现字体默认配置不可用，随后重启Debug应用与会话恢复正常；没有清用户数据，退出根因仍未定位。

登录配置副本的初次正常30秒采样实际H.264/1920×1080、MediaCodecVideoDecoder、平台解码=true，保留帧51.94fps、视频requestVideoFrameCallback回调37.62次每秒，丢242帧，视频时钟前进30.04秒，缓存领先约70秒；普通可见性条件、页面负载及用户交互未固定，不能作为持续显示60fps。随后用户全屏交互与空间状态混入另一采样，末5秒回调降到约5.79次每秒；该段trace缓冲在约21秒填满，未覆盖末段，不用前段绘制耗时解释末段。后一次自动续播靠后内容的计数约30fps，退出全屏还触发其它视频连播，恢复段不能当作同视频对照。

最终停止线为一个自有窗口内固定同一片段的网页内/全屏各1个15秒采样：两组均seek到20秒、预热约5秒后测约25～40秒，实际输入计数约60fps，Surface2151×1183。只对该测试窗口使用既有Debug SET_VISIBILITY固定native回执Focused，排除空间注视节流；结束精确UNPIN_VISIBILITY，不改变产品可见性。页面视频CSS区域网页内862×485、全屏1721×890，devicePixelRatio均为2；包含图像缩放与回执诊断、Media/Viz trace和实际PixelCopy。该样本回答本页全屏的瓶颈，不是头显最终显示、长期稳定性或其它窗口共存Gate。

| 条件 | 输入计数（fps） | 保留帧（fps） | 视频回调（次/秒） | 丢帧 | 纹理绘制中位/P95（ms） | Viz绘制提交中位（ms） | 帧接收中位（ms） |
|---|---|---|---|---|---|---|---|
| 同片段网页内 | 60.01 | 56.36 | 50.13 | 55 | 3.43 / 4.45 | 5.99 | 0.308 |
| 同片段全屏 | 60.12 | 13.65 | 7.86 | 698 | 104.82 / 123.12 | 107.74 | 0.300 |

两组Media域均MediaCodecVideoDecoder、平台解码=true，H.264 high/BT709/未加密/1920×1080；Host对应真实c2.qti.avc.decoder.low_latency、hardware=true、v2/cpu_yuv_copy。每组视频时钟随约15秒墙钟正常前进，readyState=4，采样区间没有waiting或stalled，缓存领先约70秒，没有媒体错误；播放初始化/seek前的等待不计为采样区间网络卡顿。热状态3未改变，未测Host功耗，仍不证明系统全部成本。

已定位的主瓶颈在解码后的CPU纹理放大。r8的0004补丁显式要求destination宽、高都小于源子区域，网页内命中软件缩放池；全屏在DPR2下的物理绘制范围扩大并超过1080P源尺寸，两个缩小条件不再满足，PrescaleOpaqueTexture事件消失，原SoftwareRenderer::DrawTextureQuad回退成本从3.43升到104.82ms。60fps每帧预算16.67ms，当前全屏绘制明显超预算；帧接收中位约0.3ms及真实硬解证据不能消除该瓶颈。较早30fps片段同机制取得152.21ms绘制与3.19次每秒回调，说明不能把不同媒体区间混成一个性能值。先前BBB4K全屏仍是缩小、因此通过不覆盖本页1080P放大，全屏功能可用也不代表全屏性能通过。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留普通应用权限与当前CPU帧桥 | 真实QTI硬解可用，未具备通用GBM/DRM消费 |
| PRoot | 待查：单独保留首次会话退出问题 | 本轮没有定位退出原因，不能与全屏绘制混同 |
| Linux公共环境 | 不改：不调整全局DPI或降低视频清晰度 | 同片段网页内和全屏编码、解码器一致 |
| 共享平台 | 不改：保留实际窗口尺寸与可见性合同 | 固定native回执后仍复现昂贵纹理绘制 |
| 应用自身 | 修复：扩展受控纹理重采样覆盖放大 | 当前候选缩小条件使全屏回退原软件绘制 |

该结论解释已复现的全屏卡顿；用户此前普通网页内卡顿的完整状态没有保留，不能断言所有历史卡顿只有同一个原因，也不能将临时新进程较流畅归因重新登录、缓存或某个未控制因素。下一步针对通用纹理放大重采样补齐源码路径，维持源分辨率、颜色、比例和图像租约，再按本页同片段复验；本轮仅定位，尚未修复该项，不标应用审核或硬解/GPU性能完成。

证据为项目tmp中的本轮采样、trace、Host/native数值日志与PixelCopy；最终同片段目录diagnostic-20261011-183233，早期正常采样diagnostic-20261011-182621，30fps片段诊断diagnostic-20261011-182918。结束关闭自建浏览器，撤销所有测试visibility pin，移除临时ADB forward、测试profile及HTML，恢复精确原候选desktop并刷新应用目录；用户原配置和r8运行目录保留。真实PixelCopy全屏画面已检查，证明Android Surface内容与比例，不证明头显最终合成帧率。

2026-10-11用户再次反馈通过其他应用中的硬解候选正常入口打开，网页内仍比隔离诊断窗口卡顿，全屏也严重卡顿。只读复核当前desktop确实指向r8、启用SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，设备ELF摘要与交付一致；配置目录名称r2是保留的用户资料，不代表二进制版本r2。诊断与正常入口条件并不完全一致：正常入口使用原配置且历史首窗1971×1378，诊断使用配置副本、独立进程、2151×1183窗口及静音；最终对照额外固定Debug回执，不能替代正常入口性能验收。复核时当前没有有效Linux Surface，不能核实此前用户窗口的实际进程、环境、编码、回执与绘制分支；入口文件正确不证明全部运行消费已一致。下一次应在精确正常入口与原配置复现并核对实际进程及窗口几何，不清用户资料，也不把profile/缓存差异先当作根因。

## Chromium正常入口放大修复与r9交付

2026-10-11用户要求应用中心候选与诊断窗口实际能力一致，重新打开原窗口后，本轮在当前Debug1.0.17只读核实真实进程argv为r8、原r2用户配置，SPATIAL_VIDEO_SOFTWARE_PRESCALE=1与Host codec环境均存在，设备ELF摘要与r8交付一致。问题不是入口指向旧程序：原窗口Surface1971×1378、网页video区域1100×619 CSS像素、DPR2，约2200×1238纹理绘制已超过1080P源尺寸；原诊断窗口的862×485 CSS像素仍是缩小。实际原配置同片段trace证明r8网页内和全屏都没有命中缩放池，因而普通播放也卡。此结论替代“正常入口差异尚未定位”，不能将所有历史卡顿统一归因同一机制。

修复在Chromium共享Viz的0004补丁移除仅缩小条件，让相同受控不透明BGRA整数子区域、颜色约束和正向轴对齐变换使用libyuv双线性重采样完成放大、缩小或等尺寸输出。固定Chromium153.0.8010.36源码、Host解码后端、内存租约、原始不支持情形回退、4096×2160目标上限及8槽所有权池保持；没有降低视频源分辨率、强制修改用户窗口、全局DPI、后台可见性或保护配置。已核对固定源码中的libyuv ScaleARGBBilinearUp实现；补丁hash、正反适用及实际渲染池上限/租约/跨线程检查通过，服务器16项增量编译122.13秒完成ARM64链接与运行资源导出。

r9完整运行归档SHA256为8c6290f9329da87b0c76a9dcd4c7fca7031a332ed12a0e0f81ebb1e3cfef428e，ELF为8bf47bfce23785bfac632669f0263e2d2bd2692a29e89e8dd038789f06ff6f2d，设备安装后摘要匹配。现有chromium-host-codec.desktop从r8切至r9，原/home/spatialdesktop/.config/chromium-host-codec-r2用户配置、登录资料与安装的官方Chromium保留；r8运行目录留作回退，不创建新的应用卡片。

必要重启当前候选浏览器后，通过精确应用中心候选入口使用原用户配置、原1971×1378窗口、原声音设置，对指定B站H.264/1080P60同约25～40秒片段分别采样网页内和全屏各15秒；只临时附加本地CDP诊断端口，没有配置副本、强制静音、SET_VISIBILITY固定或窗口尺寸调整。采样前seek并预热，网络等待仅在seek初始化阶段，测量区间缓存充足、媒体时间随墙钟正常前进，没有媒体错误。r8/r9串行样本没有控制真实PICO注视和系统共存负载；r8记录普通/全屏末状态分别为可见性1/0，r9为2/2，保留帧与回调的前后差值不是严格受控统计增幅，绘制分支与每次成本有直接因果证据。

| 版本与状态 | 保留帧（fps） | 视频回调（次/秒） | 15秒丢帧 | 纹理绘制中位（ms） | Viz提交中位（ms） |
|---|---|---|---|---|---|
| r8原配置网页内 | 17.53 | 10.69 | 649 | 66.38 | 72.86 |
| r8原配置全屏 | 12.98 | 5.86 | 709 | 134.38 | 137.24 |
| r9原配置网页内 | 52.83 | 44.65 | 106 | 4.57 | 8.00 |
| r9原配置全屏 | 46.87 | 40.28 | 200 | 7.25 | 9.42 |

r9网页内与全屏均持续命中PrescaleOpaqueTexture，目标分别2200×1238及保持视频比例的全屏物理尺寸，证实实际消费者使用了新路径。Media域为MediaCodecVideoDecoder、平台解码=true、H.264 high/BT709/1920×1080；运行窗口与全屏实际PixelCopy已打开检查，视频内容、比例与颜色正常。目视检查不替代精确像素误差矩阵，也不宣称全部缩放/编码质量或头显最终显示通过。尚有丢帧，实际回调未达到稳定60fps；硬解、CPU纹理绘制、Viz提交与头显最终GPU显示不能混为一个指标。

原正常入口性能故障的昂贵放大回退已在最终Debug使用路径复验消除，P6.3-010-I06保留“已解决”摘要；完整应用审核、正式签名供给、持续60fps、GPU/零拷贝、其它格式、长稳与头显验收保持开放。结束恢复候选desktop为仅r9与既有优化开关/启动参数、原配置，不保留CDP端口、测试URL、强制静音或可见性固定；刷新应用目录并再次从正常入口打开，检查实际进程和环境，不清用户数据。临时HTML、ADB forward按本次归属删除，本轮没有Android Release或设备权限修改。

原配置前后证据分别为项目tmp的diagnostic-20261011-192208与diagnostic-20261011-192439，完整归档在应用workspace/diagnosis-r9/export，最终正常启动证据final-deployment-r9.json；机器信息与配置副本不入Git。

## Chromium r9剩余帧率与延迟分析

2026-10-11用户确认r9在小屏和全屏均很流畅，询问未稳定60fps的原因与继续优化价值。本轮复用最终原配置trace与样本，不开窗、不重启、不改源码或产品配置；仅分析已有数据，管理员反馈不自动完成供给、长稳或应用全部审核。证据为diagnostic-20261011-192439中的媒体/Viz trace、采样与新增latency-analysis.json。

| 分段指标 | 网页内 | 全屏 |
|---|---|---|
| 解码输出OnFrame频率（次/秒） | 60.08 | 60.31 |
| 解码输出相邻间隔P95（ms） | 56.33 | 55.91 |
| 视频软件资源创建中位/P95（ms） | 1.14 / 3.54 | 1.58 / 4.11 |
| 纹理绘制中位/P95（ms） | 4.57 / 5.70 | 7.25 / 8.54 |
| Viz绘制提交中位/P95（ms） | 8.00 / 10.37 | 9.42 / 11.16 |
| Viz提交频率，含网页UI（次/秒） | 56.49 | 47.80 |
| Viz相邻提交间隔中位/P95（ms） | 17.06 / 27.01 | 20.19 / 27.90 |
| 已采集的视频脚本回调频率（次/秒） | 44.65 | 40.28 |

硬解输出平均吞吐已约60fps，不能将剩余帧率直接归因为QTI解码器算力不足。60fps理想间隔16.67ms，现有软件合成的全屏相邻提交间隔约20.19ms、P95约27.90ms；平均单次绘制低于16.67ms并不保证整条流水线按时就绪。输出帧本身呈突发节奏，OnFrame相邻间隔中位8.53ms/P95约55.91ms，平均60fps不等于均匀60fps。这既可能来自码流重排、Host消费、IPC或线程调度，也可能与下游背压有关；trace没有贯通每个PTS的Host内部阶段，尚不能把这些候选归为某个已证明根因。

已证明的剩余成本主要在CPU帧消费与调度：Host出帧仍打包I420、socket传递、Guest建立软件视频资源并转换RGB，之后对全屏约3154×1774 BGRA纹理双线性放大、合成，再进入共享Host呈现。仅1080P60 I420帧有效数据约178MiB/s；全屏若达到60fps，仅目标BGRA写入约1.25GiB/s，不含源读取、转换和其它复制，这是尺寸推导的目标成本而不是实测带宽。Core当前5ms延迟Pump、非阻塞接收查询，约186次Receive/秒但真实出帧约60次/秒，存在空查询；可以作为优化候选，不能断言删除5ms等待即可解决55ms尾间隔，忙轮询还会增加CPU争用。帧包装OnFrame本身中位约0.012ms，当前没有证据支持优先优化它。

必须修正统计口径：此前44.65/40.28是JavaScript收到的requestVideoFrameCallback次数，不是已测头显显示FPS。官方[video-rvfc定义](https://wicg.github.io/video-rvfc/)说明主线程忙时可能漏收回调，应结合metadata.presentedFrames判断；本轮旧采样仅累加回调数，没有保存该字段，因此不能精确还原遗漏多少合成帧。全屏保留帧46.87、Viz提交47.80与脚本回调40.28本就不同；Viz还含网页UI，所有指标均不能独立证明最终显示47.8或40.3fps。已有丢200帧/15秒证明仍有真实丢帧，但回调漏收也会低估更新频率，不能把两者混成一个损失。

回调processingDuration中位网页内79.6ms/全屏78.1ms，根据官方定义包括同PTS编码包提交至解码帧准备就绪及相关处理，不是QTI硬件本身的执行时间，也不是每帧占用一个线程80ms。异步重排/排队存在时平均延迟可大于帧间隔；各trace有嵌套和并行，不能将Decode、Receive、Drain、纹理绘制、Viz以及Host时长直接相加。当前热状态3、真实注视和系统负载未严格控制，也未采集频率对照，不能独立归因热降频。

可以进一步优化，建议先补齐每帧PTS贯通的Host排队/出帧/打包、Guest读取/回调与呈现时间，以及回调metadata.presentedFrames和呈现回执；只做一次相同正常入口短采样定位延迟贡献，避免继续凭中位FPS改代码。随后优先验证空查询与提交/接收串行等待、重复转换/复制、出帧与合成调度，保持帧池上限、seek/EOS与真实背压；以P95间隔和丢帧改善为停止线，不牺牲清晰度或功能。当前目视已流畅，可以安排一轮有界低风险优化，但没有证据要求立即扩大为新的GPU/零拷贝架构；若目标升级为长稳持续60fps、4K网页或降低整机功耗，才评估更深层GPU消费与Host成本。该分析不是进一步优化已完成或持续60fps承诺。


### Chromium剩余出帧延迟诊断与r10采样

2026-10-11用户确认r9小屏和全屏均流畅并授权继续定位剩余60fps差距。本轮媒体诊断r10保持r9播放/渲染算法，仅增加generation/PTS关联的提交与收帧、worker排队、输出回调排队和5ms Pump实际延迟trace；增加视频回调presentedFrames、presentationTime、expectedDisplayTime与clock标记。完整优化编译15步143.9秒通过，POSIX传输9项通过；不是全量is_debug浏览器，不改变Android Debug1.0.17，不修改Host协议、权限、DPI、窗口尺寸、帧池上限或轮询周期。r10未替换正常入口，临时测试后恢复r9并刷新应用中心缓存、移除r10设备运行目录、临时desktop参数、CDP forward及测试HTML，原登录资料保留；服务器和应用workspace保留可复现诊断制品。

首轮diagnostic-20261011-201028通过video.requestFullscreen进入Chromium原生VIDEO全屏；PixelCopy中原生控件可见，约107个quad/次绘制、主要为TiledContent，视频纹理7.15ms之外总Viz绘制24.45ms。该轮普通/原生全屏解码帧通常比估计截止提前106/94ms，约905个接收帧中估计晚就绪7/0个；说明该样本的解码突发可被缓冲覆盖。原生控件全屏不是用户点击B站全屏的同一路径，该数据仅说明不同控件/图层能显著改变软件绘制负担，不当成B站实际全屏性能。此前r9也用VIDEO全屏取样，因此其40.28次脚本回调不能当成B站播放器按钮全屏的精确FPS。

受影响路径复测在同一个正常应用中心入口窗口进行，使用原登录profile、原尺寸、B站1080P60 H264/BT709流，未静音、未固定可见性、未隐藏网页控件。点击真实bpx-player-ctrl-full按钮，确认fullscreenElement为DIV/bpx-player-container而非VIDEO；PixelCopy可见B站1080P60与全屏控制栏，画面内容/比例/颜色正常。每段预热5秒并采15秒，证据为diagnostic-20261011-201628的windowed/fullscreen JSON、media/viz/wayland trace、latency-analysis、wayland-analysis及PixelCopy。

| 指标 | 网页内 | B站播放器全屏 |
|---|---|---|
| 解码输出OnFrame（次/秒） | 60.33 | 61.78 |
| 视频非丢弃计数增量（帧/秒） | 38.80 | 36.11 |
| 视频脚本回调（次/秒） | 32.76 | 33.38 |
| metadata.presentedFrames增量（次/秒） | 48.90 | 50.01 |
| Viz绘制提交（次/秒） | 35.75 | 35.84 |
| 视频纹理绘制中位/P95（ms） | 5.60 / 9.96 | 8.72 / 14.24 |
| Viz绘制提交中位/P95（ms） | 11.74 / 22.25 | 12.74 / 26.08 |
| Viz提交间隔中位/P95（ms） | 25.57 / 46.80 | 26.33 / 44.61 |
| wl_frame创建到回调中位/P95（ms） | 10.20 / 24.39 | 10.95 / 21.71 |
| 解码worker排队中位/P95（ms） | 0.14 / 11.03 | 0.12 / 7.98 |
| 解码输出回调排队中位/P95（ms） | 0.14 / 1.87 | 0.14 / 1.82 |
| 5ms Pump额外延迟中位/P95（ms） | 1.00 / 31.86 | 0.82 / 25.55 |

真实B站全屏约14个TiledContent/次提交，显著少于原生video全屏的约107个；视频有硬解但网页及纹理仍走SoftwareRenderer/CPU，最终共享Host路径仍L0 wl_shm。60fps预算16.67ms，软件绘制P95已超过预算；Wayland回调往返以及媒体Pump/worker的尾延迟也实测存在。这些是wall time，包含计算、系统调用和被抢占时间，不等同纯CPU执行时间，不能把嵌套并行段直接相加或将frame回调11ms单独归为合成器固定11ms等待。固定上游wayland_frame_manager.cc确认wl_frame_callback参与连续帧提交，正常回调驱动及背压不能为提高数字而关闭。当前共享层Focused及Visible默认都16ms，样本末可见性1不构成主动33ms节流证据；此前诊断中的未聚焦猜测已撤回。

复测中解码输出平均约60fps、提交至接收中位76.68/77.19ms，多数帧仍比估计呈现截止提前85.63/88.16ms；但worker排队最大140.20/68.39ms、Pump额外延迟最大130.30/90.53ms，约908/929个接收帧中估计晚就绪192/110个，负载下确有媒体线程调度尾延迟。该截止以回调expectedDisplayTime与PTS中位校准估计，遇到播放时钟调整不等同真实逐帧drop归因；不宣称所有晚帧或丢帧已精确定位。两轮热状态均3、网络缓冲充足，采样内无错误或网络waiting；未采系统频率/各线程CPU调度，不能归因解码器算力、热降频或某个进程争用。第二轮多段耗时同步增大，短采样差异不用于宣布r10退化或r9持续60通过。

统计以各层原始计数并列，metadata.presentedFrames按[回调规范](https://wicg.github.io/video-rvfc/)是交给合成的帧数，其增量约50而脚本仅33，证明脚本回调遗漏明显；它还可能包括尚未完成Viz/Host显示的帧，不等同头显真实新帧。下一阶段要精确显示FPS需贯通PTS与Wayland/Host实际新帧呈现回执，不能用该50或Viz36互相替代。

本轮完成有界延迟定位，正常入口保留用户确认流畅的r9，r10仅为可复现诊断。明确可优化范围是减少CPU帧转换/复制和缩放成本、压低媒体/呈现调度尾延迟；当前证据不支持先缩短5ms Pump、扩大帧池、关闭Wayland背压或强制隐藏播放器控件。持续60fps/长期功耗要求才值得继续做按PTS关联的线程CPU调度与Host出帧/呈现跟踪，再对单个有证据的成本作对照；本轮没有上线未经验证的调度优化，持续60fps、签名供给、长稳、头显最终合成及应用完整审核仍开放，Android Release不在范围。


### 最新r9与Host播放器4K60软硬解复测

2026-10-11用户要求停止当前优化源码修改，核对最新Chromium软硬解和自行编译SpatialStudio播放器的高清播放差异。本轮保持默认r9及Debug1.0.17/Host播放器1.0.0，不编译、不安装、不改产品源码或配置。复用原生BBB H264 High 3840×2160/60fps素材，155471534字节、SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6；不下载8K、插帧或转码。当前热状态3，测试保留系统与用户其它窗口，不严格控制CPU频率/系统负载，短时结果不替代长稳、共存矩阵或头显光学FPS。

Chromium软硬解都使用r9同一ELF、Wayland/ANGLE配置及SPATIAL_VIDEO_SOFTWARE_PRESCALE=1；软解仅在独立测试进程撤去Host codec环境变量，实际FFmpegVideoDecoder；硬解实际MediaCodecVideoDecoder、平台标志true，Host记录c2.qti.avc.decoder.low_latency/hardware=true、3840×2160、v2/cpu_yuv_copy，同一连接累计7,521帧含预滚、seek和预热。每种模式一个临时profile/自有窗口，先软件后三个片段再硬件三个片段；每段从源30/55/100秒开始，预热5秒、采30秒。独立Debug对照Surface固定1920×1080、合成器level2回执固定，均在结束精确撤销；实际网页DPR2，不能把Surface1920×1080当作软件纹理也只有该大小。无media/Viz trace和累计媒体诊断扰动；固定回执/尺寸与静音仅为测试条件，不改用户入口。

| Chromium r9指标 | 软解，3样本中位 | 硬解，3样本中位 |
|---|---|---|
| 视频非丢弃计数增量（帧/秒） | 31.98 | 40.46 |
| metadata.presentedFrames增量（次/秒） | 52.63 | 52.41 |
| JavaScript视频回调（次/秒） | 44.21 | 47.58 |
| 30秒区间droppedVideoFrames增量 | 799 | 588 |
| 约30秒墙钟内视频时钟推进（秒） | 29.35 | 29.89 |
| 浏览器Guest进程CPU平均占用（核） | 2.01 | 0.99 |

三个软件非丢弃计数分别31.98/30.66/34.66fps，硬件41.45/40.46/38.52fps。采样前后浏览器PID集合一致，CPU为SystemInfo累计CPUTime差，不含Android Host桥或系统codec；本轮Guest CPU中位约降低50.6%，不能宣称全系统CPU/功耗减半。droppedVideoFrames增量在本轮硬解更少，但非丢弃计数与presentedFrames明显不一致；前者按totalVideoFrames减droppedVideoFrames计算，后者按视频提交合成元数据增量计算，不是头显最终显示新帧。不能挑选40.46/31.98比值将其包装成已经证明显示帧率提高26.5%；送合成次数约52.4/52.6基本持平，独立实际显示FPS与具体计数差异未贯通归因。软件/硬件20.000秒暂停时刻PixelCopy整张PNG字节一致，播放采样无错误、无后端回退；不据一张静态帧宣布完整色彩/媒体矩阵完成。

这组为当前r9同版复测，不能沿用旧r8的49.15/50.46fps作为最新数值，也不能凭与旧数值不同宣称r9回归或硬解芯片变慢；版本、热/负载、采样片段及计数口径应分别核对，当前实验固定顺序非交错随机对照，未隔离独立因果收益。原始证据为diagnostic-20261011-203308的两组样本、latest-summary.json、媒体属性、实际像素、Host codec日志及final-cleanup.json。

自编译播放器指当前APK内置SpatialStudio Host libmpv/OpenGL播放器，不是Guest标准V4L2消费探针。复用既有video_decode_ab入口，在同素材源30秒开始、预热5秒、硬解及软解各一个自有窗口，各采约30秒；均vo=gpu/gpu-api=opengl/gpu-context=android、BALANCED配置，硬解hwdec=mediacodec并禁止静默软解回退，软解hwdec=no。实际模式、后端、错误、回退和Surface generation均通过脚本断言。

| SpatialStudio Host播放器指标 | 软解，复测1样本 | 硬解，复测1样本 |
|---|---|---|
| TextureView GPU输出更新（次/秒） | 7.39 | 59.63 |
| 采样墙钟（秒） | 30.05 | 31.08 |
| GPU输出更新数 | 222 | 1853 |
| 输出丢帧计数增量 | 155 | 0 |
| 视频时钟推进（秒） | 29.98 | 30.97 |

本次输出更新率约8.07倍，方向与前次各3样本中位59.99/8.00、约7.50倍一致。TextureView更新不是完整解码总数、独立视频新帧或头显光学帧数；不能把约8倍播放路径差异说成纯解码芯片吞吐提升8倍，也不能与Chromium送合成次数作同口径性能排名。原始证据为tmp/video-decode-ab/latest-r9-comparison的样本、模式断言、热/codec摘要及summary；两种模式均无错误或意外回退，热状态3、电池39.0°C。

结论：设备Android硬解在原生Host GPU消费路径上有明显播放收益，当前Chromium Host硬解＋CPU传帧＋软件合成没有证明同等的显示帧率收益，不能把“选择了硬解”“解码输出约60”或“视频源60fps”混成最终播放60fps。60fps视频在正常时钟播放下即便软硬解都足够快也不会凭空显示120fps；若要比较纯解码上限，需要同码流、同输出合同、取消播放限速的独立吞吐对照，本轮未进行该项。已有4K60已足以揭示两个应用消费链差异，8K/更高码率还会加大CPU原始帧搬运/合成负担或触及codec支持边界，不作为本轮必要追加验证。Android[MediaCodec输出合同](https://developer.android.com/reference/android/media/MediaCodec)区分Surface与ByteBuffer输出，mpv[硬解手册](https://mpv.io/manual/stable/)说明mediacodec的Android GPU消费要求；资料语义与本设备实际样本分别记录。按用户要求停止性能源码修改，默认保持r9及原登录profile，临时desktop、HTML/profile、forward和visibility pin精确清理，应用中心缓存刷新；签名供给已完成，长稳、持续60fps与完整审核仍开放，Android Release不在范围。

## Chromium特供版商城供给与硬解完成

2026-10-11：Chromium硬解已完成，限定当前r9视频解码后端、已验证H.264 SDR及正常商城入口。Debug客户端1.0.18使用匹配的项目内Debug签名覆盖安装，未卸载或清除数据。商城只提供“Chromium特供版”，描述为“Chromium特供版提升了视频解码能力，支持使用PICO Space Pro的硬件解码能力。”；当前固定版本153.0.8010.36-2、启动配置chromium-spatial-codec-r9-v1，位于官方应用目录，不在“其他应用”。标准包装器使用原生Wayland、ANGLE/GLES、Vulkan禁用、已接受的no-sandbox与SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，沿用原r2登录profile。

当前本地供给chromium-spatial-r9-20261011-r2包含标准Arch签名包、完整依赖合集及入口修订2.0.5-12。签名事务Completed，pacman版本与目录一致；标准包SHA-256为c11a6f46db457509cb65f877e217de3057e28c69c8aab529c99caf1fa8bc5161，实际/usr/lib/chromium/chrome的SHA-256为8bf47bfce23785bfac632669f0263e2d2bd2692a29e89e8dd038789f06ff6f2d，与服务器r9导出一致。旧入口修订2.0.5-11缓存的包及签名与新摘要不同，libalpm正确拒绝；以新修订生成不可变供给后解决，未关闭签名或覆盖旧同名缓存。

最终Debug正常app_center_open入口测试使用已有4K60 H.264素材，不设诊断visibility pin或固定Surface尺寸；普通窗口、进入视频全屏、Esc退出后持续播放均无媒体错误，PixelCopy核对实际画面，最终窗口清单为空。Host协议v2日志报告c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、cpu_yuv_copy，匹配本轮会话关闭时frames=2545。PRoot下/proc/PID/exe可能显示libspatial_proot_loader.so，不能仅凭该路径否定实际浏览器；安装版本、锁定ELF摘要、正常入口与真实出帧证据共同核对。证据在忽略目录tmp/chromium-server/store-review-20261011-221758，属于运行复验，不另行宣称显示60fps。

源码适配及构建方法已同步[商城配方](../../AppCenterServer/apps/chromium/patches/README.md)：固定上游153.0.8010.36与四个默认补丁、payload/hash、GN参数、完整运行资源树、源码检查、compile入口及锁定产物导入；第五补丁仅为可选延迟采样，不进入默认r9。既有服务器完整编译与本轮导入包一致，新固定depot_tools的整套源码编译流程尚未独立重跑。独立chromium-codec-r9清单可核验单浏览器配方；完整1.0.18清单同时引用其他已存在应用配方，不据此将这些应用的并行修改纳入本次提交。

清理了独立chromium-host-codec.desktop及旧r2/r8/r9私有运行树，保留.config/chromium-host-codec-r2登录资料与标准包；测试HTML和自有窗口已删除。先前未控制可见性的4K对照记录已判无效并删除，不提交临时探针、原始测试产物、APK或本机参数。

完成的是修改后Chromium的Host硬解消费及商城交付；共享桥不是通用Linux驱动，用户态V4L2局部能力独立维护，VA-API/跨进程设备/编码未完成。浏览器仍软件Viz与L0 wl_shm，CPU YUV复制不是零拷贝；持续60fps、完整媒体矩阵、GPU、长稳及头显最终合成仍开放，Android Release不在本轮范围。

## Chromium小红书视频卡顿待定位

2026-10-12 r12（153.0.8010.36-4）全量编译、导出及标准包签名完成，完整商城供给和正常入口已验证。独立候选已在Debug真机复用原登录资料复测；恢复时现存会话为一个小红书标签页，不清数据、不修改设备权限。P6.3-010-I08保持待定位，短时指标与正常入口通过不替代头显体验、长稳及所有网页验收。

真实小红书视频此前已确认MediaCodecVideoDecoder及平台解码属性，Android端有QTI硬件解码配置；硬解并非仅用于B站。此前720×1271视频在10.5秒墙钟内仅推进约2.86秒，存在缓冲，不能将其约8.9次非丢弃帧/秒当作解码吞吐上限。当前卡顿现场无video元素，说明整页卡顿还涉及媒体解码之外的路径。

r9非官方优化构建虽然is_debug=false，固定版本build/config/dcheck_always_on.gni仍默认启用DCHECK_ALWAYS_ON及EXPENSIVE_DCHECKS。细分计时的真实页面12秒样本中，图层划分约0.83秒，图层内容更新约4.40秒；ContentLayerClientImpl在每次更新中无条件构建绘制块及display-item调试JSON。临时图层合并参数和动画提示未证明产品收益，不进入正式配置。

固定本地页面的对照具有相同612个DOM节点、506个绘制块、6个输出图层、相同窗口和DPR；原诊断基线与去除逐帧调试JSON开销的候选分别采样12秒。图层内容更新总耗时6.256/0.493秒，渲染进程CPU约0.993/0.547核，页面生命周期更新P95约13.96/5.59毫秒。该对照证明无用快照序列化带来显著开销，不代表真实网页或头显显示已经稳定60fps。

r11最终有效实现为0006-verbose-paint-chunk-debug-data.patch：保留原即时调试快照，只在本模块VLOG级别达到3时收集，未收集时省略paintChunkContents字段；绘制失效、显示列表、几何和重叠判定及断言保留，不保存旧绘制缓存引用，不识别站点，不关闭页面动画。已固定源码与补丁摘要、正反适用检查，并接入新增配方版本的源码检查器和编译/导入入口。完整r11编译、导出及标准包签名完成；原四层硬解/呈现补丁保持，0005媒体诊断和临时SpatialPAC计时均未进入该产物。

用户当前小红书首页的r11样本具有1192个DOM节点、69张图片及一个动画，无视频元素。12秒内TaskDuration约10.71秒、ScriptDuration约1.08秒、样式与布局阶段约4.12秒；生命周期更新P95约14.35毫秒，BeginMainFrame P95约18.18毫秒，脚本长任务最大约339毫秒。实际切换视频分类的EventTiming记录响应约592毫秒，click排队约77.7毫秒、处理约414.9毫秒；该指标截至浏览器呈现边界，不含PICO最终合成。网页类别切换会改变资源及DOM，不用于与旧页面做严格帧率比较。详细源级采样仍不足以确定剩余开销的主要函数；普通UID下simpleperf因perf_harden拒绝，未修改设备属性或申请root。

r12采用上游面向用户的构建配置显式设置dcheck_always_on=false、enable_expensive_dchecks=false，保留CHECK、编译器加固、Host身份/长度/格式校验及既有沙箱支持边界。对应153.0.8010.36-4配方、args-r12.gn、compile-r12及导入脚本已锁定；独立Consumer全量构建约9351秒，归档SHA-256为0b4f6dc2e19ed61ea95c717e2fe858397c2e37a5030157af1440c460a058ad0e，ELF为f0dcb2efa6d8b6368fedf6fa121d9cd63687753ace2099bef428336852e2589a。APK仍为Debug；Android Release、设备系统控制、root及头显最终合成不在本轮范围。

同机r11/r12真实小红书推荐页12秒采样分别为1194/1188个DOM节点、67张图片，无视频；TaskDuration为9.774/2.631秒，生命周期更新P95为13.16/2.22毫秒。同一推荐→视频分类的原生Debug点击EventTiming为576/200毫秒，click排队60.8/7.5毫秒、处理369.5/129.1毫秒。网页资源存在少量动态差异，不能作为固定负载严格benchmark；指标直接表明本次现场主线程与点击响应改善，不证明所有页面或最终显示帧率。数值证据位于忽略目录tmp/chromium-server/xhs-20261012-145930、xhs-20261012-150318，未保存原始trace或页面正文。

r12候选真实小红书视频为1280×720 H.264 High SDR，Media属性为MediaCodecVideoDecoder、kIsPlatformVideoDecoder=true。18.752秒内媒体时间推进18.752秒，总计558帧、丢21帧、非丢弃28.64帧/秒，readyState=4且无错误；源约30fps，该样本不能用作60fps证据，也未与r11同视频做解码吞吐对照。实际Surface已查看，诊断截图及含私有地址的元数据及时删除。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前普通UID及可用硬件接口 | 未修改CPU调度、perf属性或系统权限 |
| PRoot | 待查：仅在有具体调用差异后评估 | 暂无本轮特定调用错误的因果证据 |
| Linux公共环境 | 不改：保留原包依赖及资源基线 | 页面可以加载，故障主要在浏览器运行阶段 |
| 共享平台 | 待查：浏览器修复后核对实际呈现延迟 | 浏览器EventTiming不覆盖最终空间合成 |
| 应用自身 | 修复：减少绘制诊断开销并重编优化配置 | 快照与优化构建现场指标改善，正常入口待验 |

补丁正反摘要检查、真实源码准备检查器集成、两版客户端资源生成及6项源码打包测试通过，相关目录/包管理单元测试通过；供给配方测试29项中一项既有断言失败，来源为原chromium-codec-r9精简清单缺少终端展示入口，未因本轮新增清单引入。TODO校验146项通过；本轮改动未提交，既有暂存改动保留。

数值证据仅保存在项目忽略的tmp/chromium-server/有界汇总，不入库原始trace、网页正文、输入或私有URL查询。临时样式/动画改动已恢复，旧测试标签页已清理；本轮恢复的是设备现存一个用户小红书标签页，登录资料保留，并按用户要求为该profile启用恢复上次会话。候选诊断已优雅关闭保存会话，连接与forward清理；正常商城入口已交付，临时本地调试端口不进入默认配置。

最终Debug客户端1.0.20使用项目原Debug密钥同签覆盖，未卸载或清数据；签名密钥不匹配的首次安装被拒绝后，核对项目内ANDROID_USER_HOME并重新构建，同签安装成功。供给chromium-spatial-r12-20261012-r1包含368包、12完整合集；Chromium合集653646994字节，SHA-256为ec2b8c9777ddffcd921764bd9fbad733c43df803963d5d984b07d32c1df21452。商城app_center_update签名事务Completed，实际pacman版本153.0.8010.36-4；正常app_center_open后实际/usr/lib/chromium/chrome摘要匹配r12，SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，原profile及会话恢复，未带remote-debugging、vmodule或图层合并参数。启动回执Command:TimedOut但进程、Surface与功能已实际成功，不能单凭回执判启动失败。

最终正常入口1971×1378实际Surface有正确视频内容；本轮Host v2配置c2.qti.avc.decoder.low_latency、hardware=true、1280×720、cpu_yuv_copy，关闭该视频时frames=1877。原生Debug点击关闭视频、推荐→视频分类并检查实际页面改变通过；截图已查看后删除。正常运行不启用诊断连接，旧r11/r12独立运行目录和过期DevToolsActivePort已精确删除，保留商城用户窗口。新版本validation保持unverified，I08待用户头显复验；软件Viz/L0、内部沙箱、长稳、稳定60fps及Android Release边界未改变。本轮未提交或push。

2026-10-12用户复验r12仍有明显网页动画与点击延迟，视频不是当前主要故障。现存小红书无视频、三个CSS动画；12秒TaskDuration约2.633秒、生命周期P95约2.66毫秒，但10秒有5个181～224毫秒长任务，动画回调最长间隔200毫秒。LoAF归因到公开脚本c4a1036f72a59a66faa6f3db3ef2377c.js的同一回调（offset20613），脚本耗时177～246毫秒，forcedStyleAndLayoutDuration=0；此证据不等于已定位浏览器底层缺陷，也不以屏蔽站点脚本为修复。普通刷新及临时HTTP缓存绕过都仍有该类长任务，绕过样本153～182毫秒；未删除Cookie、站点存储或磁盘缓存，缓存开关已恢复。

分类点击的浏览器trace显示DirectRenderer::DrawFrame单帧最长503.5毫秒；另一分类切换的DoDrawQuad聚合显示普通瓦片1714次共343.89毫秒（最长2.40毫秒），RenderPass图层43次共1800.30毫秒（最长61.47毫秒）。两次网页资源不同，不混作同一严格基准；均说明静态主线程均值不能代表过渡动画和点击送画成本。下一项为有界软件RenderPass候选：保留滤镜、遮罩、混合、裁剪和原始颜色，细分计时并只对无滤镜/遮罩图层比较直接图片绘制与原shader路径；成功证据为同窗口原操作延迟降低且实际像素正确，失败则回退，不新增站点特判或关闭动画。官方libyuv接口已核对，固定Chromium/Skia源码依据153.0.8010.36源锁及服务器匹配摘要；网页原始正文和trace不保存。候选未验证，不替换商城或标已解决。

背景滤镜细分候选（默认仍执行原算法）在同页分类切换确认所有慢RenderPass均有背景模糊：56次amount=85，另4次约14.86；BackdropFilter总耗时1998.66毫秒，Capture仅42.16毫秒，DrawFrame最长561.77毫秒。因此无滤镜直接绘制及零模糊跳过均不覆盖原故障，未发布。用户进一步确认滚动、悬停、按钮及详情动画都卡顿，按同一I08继续处理。

固定Skia版本4f574af2444846ceca4d277a8095c5d4229d175f的Raster8888BlurAlgorithm支持FilterResult::rescale，原maxSigma=135；本轮有界ARM64候选比较中间阈值，保留实际blur参数、裁剪、采样、透明及原窗口/DPR。固定自有8区域页面的原阈值/32阈值DrawFrame P95约722.80/500.47毫秒，仍明显慢；静态1971×1378内容区域像素通道MAE约0.0503，P99=1，最大差异2/255。该候选未达到流畅停止线，继续比较较小中间阈值，不作为完整修复或头显验收。实际页面Script长任务另行保留，未屏蔽站点脚本或修改缓存/登录数据。

中间阈值方案未达到停止线：环境变量8及编译期ARM64常量8的固定页面DrawFrame P95约469.72/463.67毫秒，BackdropFilter P95约74.18/60.84毫秒，仍有明显慢帧；各次进程、后台网页及调度状态不同，不能把此前32样本的差值作为已证明的稳定因果收益。原r12绘制路径和固定Skia源码已恢复，临时优化不进入商城。当前页面DPR=2而实际窗口与CSS宽度比约1.25，共享wl_output为整数2且尚无分数缩放协议；下一项仅以诊断缩放参数回答额外绘制密度是否改变瓶颈，窗口几何、字号和实际像素必须一起核对，不以降清晰度或改变网站内容冒充修复。

共享分数缩放复验：强制Chromium DPR=1.25的独立试验产生内容缩小及黑边，性能数字无效，参数已撤回。当前Debug共享合成器接入标准wp_fractional_scale_v1并沿用wp_viewporter，旧客户端整数wl_output保持兼容；r12未改启动参数，实际可见小红书页面DPR=1.25、逻辑视口1578×959，PixelCopy 1971×1378铺满且未见黑边。分类点击有界采样DirectRenderer::DrawFrame P95=182.06毫秒、最大187.94毫秒；此前整数密度采样约500毫秒，各次内容和调度不同，不能视为稳定同条件倍率收益，当前慢帧仍明显超出流畅预算。Debug编译及64项window-host、9项compositor-host单元检查通过；详情、旧客户端及resize/recreate输入回归尚未完成，I08保持待定位，不宣称动画卡顿已解决。复测后Surface失效，详情采样未取得有效画面，不将该轮计入性能证据；登录和用户标签页保留，Release不在本轮范围。

最终应用中心正常入口已重新出图，1971×1378内容铺满；最后快照为用户新标签页状态，未继续注入操作或改动用户输入。独立诊断参数和临时Guest绘制候选目录已移除，正常窗口不启用远程调试。剩余详情/旧客户端/重建回归及网页脚本阻塞、CPU背景模糊优化仍未完成。

### Chromium 本地动画复现素材

用户已接受动画体验并取消继续优化，自有动画素材、对应标签页和采样器已清理；未确认其完全等价于真实站点卡顿，不继续提出布局或绘制补丁。期间发现的共享窗口缩放和Android后台CPU退出问题按平台职责保留，不作为Chromium附加代码。

系统退出证据：ApplicationExitInfo记录两次宿主退出reason=9 EXCESSIVE RESOURCE USAGE、subreason=7 EXCESSIVE CPU USAGE、importance=400，描述为子进程CPU过高，检查区间约300秒；不能再把所有窗口消失归因于Surface隐藏。共享runtime-supervisor已增加specialUse前台服务候选，在真实PRoot启动前申请，仅在确认进程不存在/退出后释放，FAILED或未知退出保留；启动被拒绝时明确失败，不吞错误或修改系统CPU策略。依据Android [服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use)和[启动规则](https://developer.android.com/develop/background-work/services/fgs/launch)，Debug编译通过，runtime-supervisor的76项单元测试无失败；同签名安装保留数据，真机服务记录isForeground=true、specialUse类型及TOP状态启动许可。跨检查区间负载存活与停止恢复仍待验证；当前用户窗口存在，未为恢复诊断连接而停止会话。诊断配置DevTools连接失效，后续本地复测尚未产生有效新样本。PICO官方索引全球英文入口可读，语料声明OS6.1；具体生命周期页面联网失败，本次不新增PICO API或推断其Android进程优先级。

### Chromium 公共图形适配只读复核

2026-10-12按用户要求暂停新增浏览器优化代码，通过Debug1.0.20正常应用中心入口实际启动。受管chromium-flags.conf为Wayland、ANGLE/GLES和禁用Vulkan，未包含disable-gpu；本次启动日志出现多次eglInitialize OpenGLES failed / EGL_NOT_INITIALIZED，说明配置选择不等于GPU初始化成功。libgbm.so.1及其目标文件实际存在，stack trace的缺失路径提示不能直接作为库未安装根因。现有固定版本Ozone/GBM能力边界继续有效；GPU初始化失败的具体EGL调用与驱动分派还需独立定位，不新增Chromium渲染补丁。

本次启动窗口的72条Host frame_presented均为L0，Host呈现调用耗时P95 7.484 ms、最大57.874 ms；这是包含初始化的短片段，不是小红书动画区间，不能推导持续FPS或排除Host尾延迟。随后Chromium与VS Code的Wayland连接在同一毫秒附近关闭，Host记录Guest发起关闭，宿主仍存活；没有证据确认断开起因，不能当作后台CPU终止或用户主动关闭。窗口消失后的RUNNING状态和残留进程不能作为应用正常可用证据。本轮不清数据、不重启用户会话、不新增产品代码，下一步先获得有效窗口并核对EGL初始化、共享连接与帧回执，再进行本地动画时序对照；Release不在范围。

本轮继续只读复核：新正常入口进程的实际argv为Wayland、ANGLE/GLES、禁用Vulkan；实际environ含受管EGL vendor JSON、Zink override与Turnip ICD，无LIBGL_ALWAYS_SOFTWARE或LD_LIBRARY_PATH。独立无窗口Python ctypes探针在同一Guest启动环境使用系统libEGL.so.1：默认display与显式EGL_PLATFORM_SURFACELESS_MESA均eglInitialize成功（EGL1.5，EGL_SUCCESS），选择GLES2配置、创建上下文并surfaceless make-current均成功，glGetString实际renderer为zink Vulkan1.4 Adreno840 MESA_TURNIP。因此不能把ANGLE失败概括为Mesa/设备GPU不可用；尚未执行draw/readback或Chromium窗口GPU呈现，不能据此通过GPU Gate。探针脚本和设备临时上传均已精确清理，不新增产品补丁。

固定153源码读取进一步定位ANGLE错误在FunctionsEGL::initialize获取底层display及初始化/设备回退全部失败后返回；DisplayEGL使用libEGL.so.1和native-platform属性，而Chromium GetPlatformANGLEDisplay保留传递EGL平台的TODO。该差异是下一步对照对象，尚未取得浏览器真实native-platform值或GPU进程动态库映射，不能宣布唯一根因。尝试直接加载安装目录libEGL.so的诊断因其不导出所需EGL函数停止，没有对其库文件做替换或将诊断失败当作产品损坏。

系统ApplicationExitInfo补充：旧宿主pid13763后来退出为USER REQUESTED / STOP APP（importance125），当前宿主pid31757。该记录与更早连接断开的时间不同，不证明Wayland断开起因；也不能将此退出误归为CPU限制。新的正常Chromium窗口Surface有效但采样时visibility0，未将其计入动画性能成绩。

独立本地信息流诊断窗口的CDP SystemInfo确认glImplementationParts=(gl=disabled,angle=none)、gpu_compositing/rasterization=disabled_software；这是窗口图形能力状态，不代替Host Codec后端的视频解码证据。临时LD_AUDIT仅捕获动态库和符号绑定，确认初始化进程实际加载受管libEGL_mesa.so、libgallium-26.2.2.so、libvulkan_freedreno.so，未捕获真实EGL调用参数；不能据此认定平台参数错传。去掉审计后仅在独立诊断profile设置EGL_PLATFORM=surfaceless，仍重复Failed to get system egl display / EGL_NOT_INITIALIZED并回退软件合成，因此这一环境变量不是有效修复。用户随后接受当前动画体验并停止该专项，不再继续ANGLE探针或新增浏览器优化；上述初始化差异保留为未定位边界。诊断窗口已关闭，独立profile、设备审计库和本次ADB forward均清理；原用户窗口仍存在、Surface有效且Visible，登录资料未清理。无产品代码或默认配置修改，未宣称卡顿解决；Release不在范围。

### Chromium 最小硬解修订

用户接受当前网页动画体验并要求停止继续优化，保留最小视频硬解支持。新配方153.0.8010.36-5只应用0001 Host VideoDecoder及0002日志头文件编译修复；移除软件纹理重采样、绘制trace及绘制快照门控补丁，保持消费者优化GN参数与同一用户profile。服务器对已知媒体、软件Renderer、Skia blur及Blink诊断改动涉及文件先备份，再从固定官方源码归档恢复，仅重新应用两项补丁；不以混杂的诊断输出打包。共享全屏、分数缩放和runtime生命周期正确性不属于浏览器附加优化，保持当前有效实现。

主机9项实际Unix传输/帧池检查通过，配方输入及Python语法检查通过；服务器源码恢复、固定摘要检查及88项增量编译完成，编译516秒，导出r13。候选真机使用独立profile和相同4K60固定素材，Surface1141×1273、真实前台visibility2，无trace或固定可见性；21秒小窗/全屏硬解帧回调55.96/54.77次每秒、非丢弃统计58.50/57.17次每秒，丢31/59帧，媒体时间正常推进。软件FFmpeg对照小窗48.66次回调/秒、非丢弃53.97次/秒、丢120帧；单样本不证明稳定60fps、头显光学帧率或相对r12严格性能回归。Media域确认硬解MediaCodecVideoDecoder/platform=true、软件FFmpegVideoDecoder/platform=false；Host真实c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、v2/cpu_yuv_copy，关闭时累计3715帧。实际窗口像素内容/比例正常，seek100秒、暂停/恢复和全屏进入/退出通过；诊断窗口、profile和forward已清理，原用户窗口保留。签名标准包153.0.8010.36-5已生成，商城最终入口安装复验和清理结果见下文；首次启动异常仍保留回退来源，不清账号资料或其他应用工作区。Release不在本轮范围。

Debug1.0.21已同签覆盖安装，数据/rootfs/home未清理；客户端与签名testing来源匹配，商城更新事务Completed，正常入口chrome ELF摘要匹配r13。实际argv保持Wayland/ANGLE及既有chromium-host-codec-r2用户profile，未开启remote-debugging或重采样。正常窗口1971×1378的首次自动播放连接在1243帧后transport_error，原因未确定；重新播放后真实QTI连接累计8925帧，期间实际内容和全屏进入/退出正常，暂停后连接仍续期，关闭自有标签页时peer_closed释放。连接存活时长包括暂停/隐藏，不换算持续FPS；未连续前台的样本不作为性能成绩。窗口回执已关闭不等于会话完整落盘，重开仍出现恢复提示；原标签页随后可见，取消的两个自有测试标签页已精确关闭，未清账号profile或关闭用户网页。

源码当前只保留0001、0002，旧绘制补丁/生成器、旧源码配方、动画素材与诊断采样器已删除；本机清理约25.19GB重复产物，设备自有r13测试执行树/页面已删除，服务器旧诊断补丁和导出副本已清理。已签旧发布路由保持，另留一份r12 Debug APK/标准包作为首次启动异常的回退来源，不把其余旧代码重新纳入默认。当前最小源码和构建方法完整，真实出帧与功能复验范围明确；首次启动异常、完整应用审核/长稳及头显最终体验未闭合，Release不在本轮范围。

管理员随后确认当前r13浏览器基本体验可接受，接受相对Swan系统浏览器的响应损耗，明确不继续投入响应优化；独立Chromium清单标记verified，联合客户端验证记录保持同一支持范围。首次自动播放异常作为已知待定位记录保留，不因管理员体验确认改写为已定位；完整能力、长稳、头显最终合成及Android Release仍按独立Gate维护。

## Chromium与VS Code并发启动失效

2026-10-13，Debug客户端1.0.21、Chromium153.0.8010.36-5与code1.140.0-7。用户报告浏览器尚未打开完成时启动编辑器，出现不可交互、不可关闭的残留窗口；用户保留现场，本轮先只读取证。目标仍为Android16/API36、PICO OS6.2.0，内核6.12.58-android16；Release不在本轮范围。

产品日志确认首次两请求间隔约1.7秒。系统日志10:48:00.109、10:51:19.837及10:54:55.695均明确记录ActivityManager因Trimming phantom processes杀掉libspatial_proot.so，前台宿主仍存活；现场guest-init成为孤儿，TracerPid=0，浏览器主进程为僵尸，编辑器部分进程残留。其后出现Wayland通信ENOSYS及控制连接关闭。原RUNNING状态与有效Surface只是残留，不能证明应用仍运行或可交互。

固定[AOSP Android16 PhantomProcessList](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/am/PhantomProcessList.java)核对：子进程超过全设备上限时按宿主优先级排序，同优先级较老进程优先清退；前台服务不豁免数量限制。[ActivityManagerConstants](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/am/ActivityManagerConstants.java)默认32，读取activity_manager命名空间max_phantom_processes。现场dumpsys确认32，故不是应用中心并发按钮或GPU初始化报错独自导致此次失效；不以按应用名串行启动绕过根因。

用户明确接受将上限调至256并重启验证，设备配置写入与dumpsys实效256已核对，未关闭子进程监控，不改浏览器或编辑器保护配置，不清rootfs/home。此为设备级资源预算调整，普通APK UID不能自行提供该权限；它不证明默认32条件下双应用可用，也不证明无限进程、后台长稳或重启后配置持续有效。恢复默认使用`scripts/adb-linux.sh shell 'device_config delete activity_manager max_phantom_processes'`；缩回上限前应先正常关闭应用，避免再次清退运行中子进程。

共享运行层已增加独立PRoot存活观察，不等待Guest控制socket或输出EOF；确认退出才进入FAILED并结束待处理启动，未知观察保留状态，旧进程观察不得影响新会话。该变化不恢复被系统杀掉的程序或未保存内容，不伪造子树退出；异常恢复与孤儿回收仍按Phase6.2独立维护。79项运行层单测通过，包括独立退出观察、未知状态保留和取消。最终Debug同签覆盖，无卸载或清数据；APK SHA256为41705fc951fb1818fb75e39fb36b00780c897062d18395bd5de3ca2d7698edbf。无Linux窗口的独立退出实验确认：强制结束当前已核实身份的PRoot后，不到一秒观察到FAILED，日志明确exitCode=137；随后强停并重开APK清理该自有实验会话。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 修复：按用户接受范围将资源上限调至256 | 系统明确因数量清退PRoot，默认上限32 |
| PRoot | 不改：不伪造调用或隐藏子进程 | tracer已被系统杀掉，非已证PRoot调用缺陷 |
| Linux公共环境 | 不改：保留软件包与用户配置 | 当前证据没有依赖缺失或包事务故障 |
| 共享平台 | 修复：独立观察PRoot退出并报告会话失败 | 控制连接存活时原状态仍为RUNNING |
| 应用自身 | 不改：保留已接受启动配置 | 两应用子进程共同触发全设备资源限制 |

最终Debug从正常app_center_open产品入口相隔约1.7秒打开两应用，启动回执均为Command:TimedOut，只代表请求仍在运行；随后实际出窗、PRoot及两应用的TracerPid关联和进程存活确认通过。Chromium实际新标签页与菜单展开/收起正常；编辑器恢复既有项目及终端，File菜单点击响应正常，PixelCopy实际像素已检查。两窗口共存约三分钟后分别发送正常关闭，均收敛为空窗口清单，会话保持RUNNING，未强退图形应用、编辑文档或清理个人资料。本轮仅一轮双窗口产品复验、一次无窗口退出实验，不跑完整GPU/窗口矩阵；长稳、设备重启后的配置持续性、实体头显体验及Release未在本轮证明。两个问题按此限定配置标已解决，不改变应用审核或GPU状态。

复现类别：从应用中心打开Chromium，在其尚未就绪时打开VS Code；系统取证使用scripts/adb-linux.sh读取logcat、dumpsys activity settings及当前Guest进程状态。原始有界证据保存于忽略目录tmp/spatial-device-debug/20261013-115148-893733-collect，仅保留相关PRoot清退行，删除系统日志洪泛产生的大文件；本轮未创建额外探针或测试profile。

## Firefox当前标签崩溃与继承过滤冲突

2026-10-13，Debug客户端1.0.21、Firefox157.0-2、glibc2.43、PRoot现有0001～0008补丁，目标Android16/API36、PICO OS6.2.0。应用中心实际启动日志05:11:12.781UTC，主程序及Wayland窗口已创建，标题为Tab crash reporter；随后内容及媒体子进程反复调用99、data=0、SIGSYS-blocked=0，退出信号31。Linux会话保持RUNNING，父程序TracerPid仍对应存活PRoot，设备实效子进程上限256。本次故障已与前次数量清退PRoot区分，不是尚未发送启动命令。当前libxul.so摘要508a1b6ed393310da65cc291b23e4c52253c85d0998a775a0113cecaab5fb86c，与已签157.0-2构建payload一致。

固定[Firefox157 SandboxFilter.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/linux/SandboxFilter.cpp)对set_robust_list明确Allow；本轮直接联网取得文件SHA256为5e0d66aeed0fa8551ada38d27c99f073dd7ba72133f2b0f1676b9bce69b062eb，与配方官方源码树一致。其[Trap分发](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/chromium/sandbox/linux/seccomp-bpf/trap.cc)只把正数RET_DATA视为自身回调编号，零标记不是有效回调编号；不能把零标记直接解释为Firefox拒绝此调用。Android16的[Bionic调用表](https://raw.githubusercontent.com/aosp-mirror/platform_bionic/android16-release/libc/SYSCALLS.TXT)及[应用附加允许表](https://raw.githubusercontent.com/aosp-mirror/platform_bionic/android16-release/libc/SECCOMP_ALLOWLIST_APP.TXT)均未包含该接口，但这些上游表独自不能证明目标固件行为，下面以同UID会话实际对照为依据。

最小ARM64静态程序通过现有Debug诊断入口，在同一PRoot及普通Guest UID内运行一次，无GUI、额外会话或安装事务。三个子进程串行使用自身robust_list_head；程序只记录返回值、errno、信号编号和标记，不访问用户资料。独立诊断处理器把真实拒绝返回为ENOSYS，不冒充内核成功，不注入Firefox或产品配置。预定停止线是区分继承过滤与自身过滤，三项完成后停止。

| 对照 | 实际结果 | 判断范围 |
|---|---|---|
| 未加应用过滤器 | 调用失败，errno38，诊断处理器次数0 | 现有PRoot将宿主拒绝转成ENOSYS |
| 添加允许全部调用的过滤器 | 调用失败，处理器收到99、data0，次数1 | 自身允许仍触发继承拒绝，排除该测试策略自身拒绝 |
| 添加显式TRAP85过滤器 | 调用失败，处理器收到99、data85，次数1 | 自身拒绝仍按真实标记交付 |

三项子进程均正常结束，ROBUST_ORIGIN_COMPLETE failed=0。AArch64调用99为set_robust_list；未测宿主内核在其它UID或无继承过滤器时的能力，因此不能写成内核缺少该功能。现有PRoot加速过滤器使用RET_TRACE；对照自身过滤器为ALLOW，故观察到的RET_TRAP来自更早继承规则。真实应用日志与固定允许策略共同指向该宿主限制和PRoot分流兼容冲突；仍未直接转储Firefox每个线程的实际BPF，也未通过产品修复证明所有网页、媒体或其它后续限制已消失。

具体共享机制位于tracee/event.c的SIGSYS分支：guest_seccomp_may_apply为真时，零标记也保守交付给客户端；tracee/seccomp.c现有宿主兼容路径对set_robust_list返回ENOSYS，仅在没有客户端过滤风险时采用。这项保护避免吞掉真实客户端TRAP0，却不能辨别客户端Allow、宿主TRAP0的组合。不能因本次宿主来源已证，就把所有data0改为吞掉；[Linux过滤器规则](https://docs.kernel.org/userspace-api/seccomp_filter.html)规定按动作优先级组合，RET_DATA不携带过滤器身份，同优先级使用较新规则的数据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：记录当前UID对调用99的真实拒绝 | 允许全部调用的独立策略仍收到继承TRAP0 |
| PRoot | 待查：实现按完整客户端策略识别继承拒绝 | 当前仅记录存在过滤器，不能区分来源 |
| Linux公共环境 | 不改：保留glibc与现有依赖 | 固定程序摘要一致，未证缺包导致本次退出 |
| 共享平台 | 不改：不重启会话或更改开窗串行策略 | 会话、PRoot、宿主及其它浏览器仍存活 |
| 应用自身 | 不改：保留现有沙箱与封印检查 | Firefox允许99，未证其规则遗漏 |

建议优先评估共享PRoot的安全兼容修复：保存并准确评估成功安装的客户端过滤规则，覆盖架构、原始参数、过滤叠加、线程同步、fork及exec继承。只有完整客户端策略允许该原始调用且能证明拒绝来自继承宿主规则时，才使用已有宿主失败转换，返回真实不支持的ENOSYS；客户端TRAP0、带编号TRAP、ERRNO、KILL等拒绝必须保留，未知来源仍保守失败。规则快照必须与实际安装字节一致，解决并发修改和TSYNC的观察边界，不能只靠已知调用编号、过滤器存在位或应用名特判。此为候选方法，未实现、未证明足以恢复完整Firefox；不要求为本次分析扩展系统固件或替代架构。

原默认保护配置网页不可用。用户已明确要求Firefox与其它浏览器一样关闭内部沙箱，当前已按Firefox专属启动身份部署内容、RDD、Utility、Socket及GMP配置；共享内存封印及接收检查保持。该接受范围不授予真实namespace能力或完整安全隔离，既有来源诊断保留，当前部署与视频类型见[关闭沙箱部署](#firefox关闭内部沙箱配置与视频解码验证)。

本轮零次新建应用窗口、一次无窗口三项对照。采集现有Firefox Surface时目标已不在当前快照，未重新打开、未取得新的PixelCopy证据，不用早先的有效Surface状态补写本次画面通过。用户窗口和其它应用未由Agent关闭或重启；未换装APK、重装Firefox、修改用户profile、关闭保护或调整系统配置，Release不在范围。原始证据保存于忽略目录tmp/spatial-device-debug/20261013-141209-126553-collect及tmp/firefox-current-diagnosis的结果与来源摘要；临时诊断源码、二进制和设备目录已精确删除。

## Firefox关闭内部沙箱配置与视频解码验证

2026-10-13用户明确要求关闭Firefox内部沙箱，并要求在完成后判断实际视频播放是硬解还是软解。适用Firefox157.0-2、firefox-wayland-unsandboxed-v3，仅限Firefox及其子进程。启动使用官方MOZ_DISABLE_CONTENT_SANDBOX、MOZ_DISABLE_RDD_SANDBOX、MOZ_DISABLE_UTILITY_SANDBOX、MOZ_DISABLE_SOCKET_PROCESS_SANDBOX及MOZ_DISABLE_GMP_SANDBOX；不关闭Android宿主隔离，不改变PRoot的通用信号语义，不设置MOZ_SHM_NO_SEALS，不注入允许Utility外音频解码的偏好。

最终Debug客户端1.0.22已同签覆盖安装，APK SHA256为b1904c2a2259e0fc5ad8b1f5198638214f40ff22874ac54447069b1d45dd03e6；rootfs、home、Firefox profile及登录数据未清除。设备实际clientVersion=1.0.22，主程序环境确认五个关闭变量均为1，无MOZ_SHM_NO_SEALS。Firefox二进制及157.0-2签名包保持原字节，本次只调整启动契约及共享入口版本1.0.22-1；新固定已签本地来源firefox-unsandboxed-20261013-r1包含368包和12个完整依赖合集，元数据摘要a097bd88852c75c7f13598eaa56d606fadc09feefbbc77010c98669be33efd03，目录与文件服务均就绪，旧固定路由保留。

从正常应用中心入口创建一个自有Firefox主窗口，实际Google网页加载、地址栏输入、标签切换及视频播放控件响应通过。此前崩溃留下的Restore Session页能显示，未重置profile或删除会话恢复资料。主程序31689、RDD31860及对应内容进程在采样期间未观察到调用99/SIGSYS退出。正常xdg关闭后Guest在348ms完成close_ticket_closed，主程序和RDD均退出，窗口快照为空，无强制终止。一次辅助命令行远程导航因未接入同一D-Bus会话产生独立profile锁定对话框，已正常关闭；此诊断命令不进入产品启动配置。

视频使用本地H.264/AAC、1920×1080、60fps、30秒样本，SHA256为badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6；Guest ffprobe核对格式。只在about:logging临时启用FFmpegVideo:4及MediaFormatReader:4，未注入解码偏好、独立浏览器profile或额外调试服务。实际Surface出现不同视频画面，第一次截图time=4.383312、frames=265、dropped=80、paused=false、error=null；后续样本循环后time=2.345895、累计frames=1941、dropped=303、error=null。时间回到开头是30秒视频loop，累计帧数继续增长。此为播放及像素证据，有丢帧，不是60fps流畅度或头显声音验收。

| 实际观测 | 结果 |
|---|---|
| FFmpegVideo初始化 | Using preferred software codec h264；Codec AV_CODEC_ID_H264 is not accelerated；IsHardwareAccelerated=false |
| MediaFormatReader视频 | codec=h264；description=ffmpeg video decoder (RDD remote)；process=rdd；hw=false；conversion=AVCC |
| 音频选择 | ffmpeg audio decoder (Utility Generic remote)，未改用Utility外解码偏好 |
| 解码判断 | 本次实际H.264播放为CPU软件解码，不是Android硬件解码；不外推未测的HEVC、VP9、AV1、DRM或具体网站 |

固定[FFmpegVideoDecoder源码](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp)在Init记录实际IsHardwareAccelerated，Android MediaCodec分支受MOZ_WIDGET_ANDROID约束；当前包是Linux GTK/Wayland构建，现有宿主Codec服务没有Firefox接入。关闭内部沙箱解决当前过滤冲突，不会自动建立硬解通道。如需Firefox硬解，应另行评估Gecko Linux平台解码器与现有宿主媒体服务的接入、帧传输及生命周期合同；不能只设置启用加速偏好或把GPU合成算作硬解。本轮没有实现硬解，既有宿主权限限制保持。

主机启动/配方/入口/来源49项和app-catalog JVM81项检查通过，最终Debug构建及正常运行检查通过。应用审核保持unverified，管理员对新配置的完整工作流、网站HTML5提示、WebGL、声音及头显最终显示尚未确认；本地样本不自动关闭既有网站问题。该配置属于用户接受的内部隔离降级，不作为宿主能力修复、完整安全或GPU Gate通过，真实namespace限制仍受限；Release不在本轮范围。

本轮完整矩阵0次，正常主窗口开闭1轮，同窗网页与视频采样；辅助锁定对话框1个并已关闭，未关闭其他用户窗口。about:logging已停止，当前模块None；自有视频标签关闭，导航about:blank后正常关闭浏览器。设备上本轮9个精确命名日志、临时页面及视频已删除，未改持久媒体偏好；本地临时控制脚本和逐帧日志已清理，仅保留解码器摘要、关闭事件及Surface证据。忽略目录tmp/firefox-unsandboxed-check/decoder-result.log、window-events.json及tmp/spatial-device-debug/20261013-145343-304623-capture、20261013-145411-558598-capture、20261013-145521-547428-capture、20261013-145625-426596-windows保存本次证据。

## Electron新应用接入

2026-10-13按用户要求接入Discord、Postman、Obsidian、Slack，仅Debug本地testing供给。用户明确接受与Chromium/VS Code同类的内部沙箱关闭配置；当前Android UID下user/PID/mount namespace与真实setuid不可用，复用已有真机证据，不再反复测试保护失败。Electron官方说明其进程沙箱沿用Chromium且--no-sandbox关闭整个内部沙箱；保留Android宿主UID/SELinux，不能视为Linux浏览器内部隔离已实现。

官方Postman12.32.1提供Linux ARM64 tar.gz，Obsidian1.14.4提供ARM64 tar.gz；主程序摘要与e_machine=183已核验。Obsidian包内btime/get-fonts两个.node为e_machine=62，此上游包差异未修改，当前测试笔记库可打开，涉及这两个模块的功能仍未验证。Discord下载页ARM64选项属于Windows，Linux入口未提供已确认ARM64；Slack Linux下载未提供已确认ARM64。用户已明确接受两款使用标注非官方的ARM64 Electron客户端；Discord采用Vesktop1.6.7社区Deb，Slack采用Slacky1.0.0社区ARM64网页封装，原始Deb版本1.0.0-39。两者保留社区程序，不安装x86主程序，不冒充厂商原版。

新tar.gz封装保持原始资源树及锁定主ELF，映射至包内固定usr/lib目录，提供有界结构化命令和desktop，不执行下载脚本或安装脚本；来源URL/hash、主程序hash、包版本和启动profile入配方。固定根映射、越界/重复及外部链接拒绝主机3项通过。使用说明留空，数据清理策略未核实因此不启用。

上游依据：[Postman官方ARM64下载](https://www.postman.com/downloads/)、[Obsidian官方发行](https://github.com/obsidianmd/obsidian-releases/releases/tag/v1.14.4)、[Discord官方平台下载](https://discord.com/download)、[Slack Linux下载](https://slack.com/downloads/linux)、[Electron进程沙箱](https://www.electronjs.org/docs/latest/tutorial/sandbox)。本轮只做每款一次顺序正常入口检查，最大一个自建测试窗口，确认实际Surface及启动页后关闭自建窗口；明确失败先定位，不进行完整窗口矩阵，不清用户数据或登录。APK Release与账号功能验收不在本轮。

社区来源：[Vesktop1.6.7](https://github.com/Vencord/Vesktop/releases/tag/v1.6.7)、[Slacky1.0.0](https://github.com/andirsun/Slacky/releases/tag/v1.0.0)。两款主ELF已核对e_machine=183及固定摘要，GPL-3.0-only/MIT许可随配方保留；应用中心标题分别为Discord、Slack，简介使用正式产品描述，详情简介下以独立的柔和红色文字标示“该应用为社区客户端”。Slacky仍为网页封装，来源记录在配方元数据而不混入标题或简介。两款采用现有Deb封装，不引入自建浏览器或新的通用Electron运行时。

当前供给electron-apps-20261013-r3与客户端1.0.25匹配，372个冻结包、16个完整合集、18个下载入口。verify-bundles检查签名目录、合集大小/hash、成员表、gzip CRC及统一DB通过，合计9667338022字节；服务器129项、客户端目录/模块边界、app与package-manager单元测试及Debug assembleDebug通过。同签名Debug APK覆盖安装成功，未卸载、未触发数据重置，原有安装记录及登录资料保留。四款应用的商店简介已按正式产品文案核对；真机目录报告Discord/Slack正式名称，图标审计确认Discord、Obsidian、Postman、Slack及新绘制的SpatialStudio播放器均由APK图标资源解码，其中播放器图标为独立原创资源，不再复用mpv。未生成或安装Android Release。

首次从旧版同时升级Vesktop和Slacky时，目标Vesktop合集已完整下载但安装前失败；计划还含Slacky升级，而原校验器仅接受同目录已缓存的其它应用合集。package-manager现于提交前按签名安装回执补齐计划涉及的其它应用完整合集，仍校验目录版本、大小、SHA和成员一致性；主机测试覆盖双应用升级、损坏缓存修复和错误签名回执拒绝。最终Debug从Vesktop更新入口完成同一签名事务，Vesktop1.6.7-2、Slacky1.0.0-2均已安装。两款升级后各从应用中心正常入口打开一次，实际Surface有效且PixelCopy有非单色像素；自建测试窗口逐一关闭。调试同步启动回执仍为Command:TimedOut，不能据此否定实际出图。社区客户端提示的排版由Compose实现并经客户端测试覆盖字段流转，头显颜色与最终合成仍由用户目视验收；账号功能未在本轮读取或验证。

正常入口顺序验证，每款一次安装和打开，最大两个实际Surface：Vesktop关闭首窗后后台再次弹出窗口，与Slacky检查短暂重叠；已按精确窗口ID关闭本轮全部测试窗口。Postman真实Surface显示登录页，点击“Continue without an account”后显示轻量API Client的GET请求编辑界面；Obsidian真实Surface显示中文首次启动页，点击“快速开始”后产生测试Obsidian Vault并显示欢迎笔记及关系图；Vesktop首次设置完成后先显示ERR_CONNECTION_RESET，session output显示https://discord.com/app连接重置，同一进程随后自行显示Discord中文登录页；Slacky真实Surface显示Slack中文工作区登录页。四次调试open同步回执均为Command:TimedOut，但各自创建了有效Surface且实际画面可见，不能把此回执单独判为启动失败。首次Discord连接重置原因未定位，未改网络或应用；账号登录、Postman实际请求、Obsidian扩展与两个x86模块、Discord聊天/语音、Slack消息/通知及头显最终合成均未验证。四款测试窗口关闭后无Surface；稍后另有Thunar窗口出现，未干预。Debug登录资料及Linux文件未主动清理。

| 层级 | 当前处理 | 依据 |
|---|---|---|
| 宿主限制 | 保留现有Android网络与隔离，不作设备控制修改 | 四款主程序均有实际Surface，Discord后续可加载登录页 |
| PRoot | 暂不改 | 未取得可归因于PRoot的失败系统调用 |
| Linux公共环境 | 暂不改 | Postman与Slacky在线页面可见，Discord自行恢复 |
| 共享平台 | 记录调试启动回执超时，按实际窗口判断启动 | 四次回执超时但窗口均显示，原因为未定位 |
| 应用自身 | Vesktop暂不改；登录后功能由用户验证 | 首次连接重置后同进程加载登录页 |

## Firefox现有窗口新网页连接停滞

2026-10-13用户报告Firefox突然不能联网，Chromium仍正常，并保留Firefox窗口。首次检查时设备Android16/PICO OS6.2.0，运行中的Debug客户端为1.0.22，Firefox157.0-2使用firefox-wayland-unsandboxed-v3；进程14721由存活PRoot31647跟踪，五个Firefox内部沙箱关闭变量在主进程及Socket子进程14870均生效，Android原有隔离仍在。最小验证复用用户原Firefox窗口win-7479c176-0967-4287-876f-372ea77ba6f2，只在该窗口临时增加诊断标签，未由诊断操作重启、换装或改动用户profile。

原哔哩哔哩首页Surface可见且轮播图改变；这些像素不能证明新网络请求成功。在同窗新标签访问https://www.baidu.com/，地址栏持续显示加载状态，页面停留New Tab，超过一分钟未取得新内容；Firefox控制台SearchSuggestionController另有HTTP request timeout，但该错误不单独证明百度主请求失败点。相同Guest会话、相同Android应用UID的curl访问百度返回HTTP 200；Android Wi-Fi显示VALIDATED，默认及IPv4 curl均成功，IPv6单独请求报无法解析该域名。当前Firefox about:networking的DNS Lookup返回百度IPv4地址182.61.200.108及182.61.200.110，HTTPS RR显示NS_ERROR_UNKNOWN_HOST；nsHostResolver短时日志同时显示原生A记录解析成功、TRR未启用。HTTP和Sockets表在采样时为空，Socket进程存活且只见2个socket FD，未直接证明套接字创建调用失败。现有profile未见用户自定义network.proxy、network.trr或network.http偏好；当前浏览器运行时状态仍可能不同于磁盘配置。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持现有网络权限与Wi-Fi设置 | 同UID Guest curl HTTPS返回200 |
| PRoot | 待查：仅在取得具体socket调用差异时修复 | Firefox未见有效连接，curl共用PRoot成功 |
| Linux公共环境 | 不改：当前DNS及TLS基线可工作 | Guest curl成功，Firefox A记录已解析 |
| 共享平台 | 待查：区分窗口生命周期与浏览器网络 | 页面停滞时Surface有效，后因不可见分离 |
| 应用自身 | 待查：定位连接调度及Socket进程 | Firefox DNS成功但HTTP/Socket列表为空 |

首次诊断未取得Firefox主请求具体失败的系统调用或网络错误码。随后设备上的SpatialStudio更新并重启至Debug1.0.25，原进程和窗口已不存在；Firefox157.0-2从应用中心重新打开为新窗口win-4a22214f-0901-478d-826b-7e9dd96c46fd，原用户会话显示“Restore Session”恢复页，未点击“Start New Session”或“Restore Session”。仅在新标签访问同一https://www.baidu.com/，浏览器成功显示百度首页和当前热搜内容，随后关闭自建标签并保留恢复页窗口。此结果证明新进程当前可联网，不能证明旧进程停滞的根因已修复，也不能区分进程重启和客户端更新的影响；问题保持待定位，不修改产品代码。原窗口消失前曾因PICO可见性变为0而Surface分离，当时Firefox主进程及Socket子进程仍存活，未取得浏览器崩溃证据。首次诊断的短时nsHostResolver/nsSocketTransport日志及其临时文件已在进程结束后清理；忽略目录tmp/spatial-device-debug/20261013-151310-506302-capture、20261013-151857-150346-capture、20261013-152036-465816-capture、20261013-154657-018776-windows、20261013-222343-920413-capture、20261013-222525-690609-capture及20261013-222611-896849-capture保存画面/窗口证据，不进入Git。本轮未执行Android Release验证。


## Firefox157.0.1供给与软件版本展示

2026-10-14按用户要求保持Firefox当前正式软件版本，并核对其它应用的官方版本身份。取证时设备Firefox的application.ini为Version=157.0，pacman已安装包为157.0-2；1.0.29是SpatialStudio客户端清单版本，从未作为Firefox包版本。上游Arch Linux ARM已提供157.0.1-1，Mozilla正式源码及发布说明为157.0.1；来源为[Arch Linux ARM包页](https://archlinuxarm.org/packages/aarch64/firefox)、[Mozilla发布说明](https://www.firefox.com/en-US/firefox/157.0.1/releasenotes/)及[固定官方源码](https://archive.mozilla.org/pub/firefox/releases/157.0.1/source/firefox-157.0.1.source.tar.xz)。不把更新版本写成旧网络停滞的根因修复；用户已确认当前联网正常，原故障原因未明。

157.0.1源码SHA256为483bedee9059df2479e4531c443b1073c6ebaed3570bda0c164eb562ee241c4c，现有封印补丁在应用前后均通过检查，完整源码编译与Mozilla打包通过。上游157.0.1-1包的Arch Linux ARM签名通过，usr/lib/firefox之外的成员、文件内容及链接与固定157.0-1基包完全相同；新适配包仍用固定基包和冻结依赖，替换完整Firefox程序资源树。项目签名包157.0.1-2包含Version=157.0.1，包SHA256为960211e2119679b9d3eb16d7321e55138073c24de104c642a451162b74c323ef；属于官方源码加项目共享内存补丁的适配包，不是未经修改的官方二进制。仅Firefox专属五项内部沙箱配置沿用用户已接受范围，Android宿主边界与封印检查保持。

客户端清单1.0.29保留1.0.28的其它应用版本，仅Firefox升级为157.0.1-2，共享入口包为1.0.29-1。固定本地testing来源firefox-157001-20261013-r1包含372包、16合集及18入口，目录SHA256为f0659fe29aa7da9413f6eb5fe27a37156dc56d9ec05e8741b76ed8f7f0abf020；16合集的签名目录、大小/hash、成员、gzip CRC及统一DB核验通过，总计9667368947字节。源码供给区分上游构建基包与最终适配包版本；显式厂商更新要求可验签的历史来源及相同base/overlay/runtime/架构，依赖仍由原冻结成员和锁定签名核对。目录与HTTPS服务最终均就绪；HTTPS重载时校验历史合集超过启动脚本短时等待预算，没有重新启动或跳过校验。

应用中心此前显示完整pacman包版本，包含epoch和发行包/项目修订；没有使用SpatialStudio客户端版本替代软件版本。现在display.softwareVersions按经核实的精确包版本映射实际上游软件版本，APK中的presentation携带映射，CatalogStore解析，StoreMerger按实际已安装版本或未安装供给版本选择，详情页显示softwareVersion；原version字段继续绑定下载、事务、审核与数据策略。未知版本或非匹配入口保持实际包版本，不能借用新版或其它包的映射。社区客户端采用其真实客户端软件版本，平台播放器采用项目自有版本；下表只描述当前固定供给，不代表这些应用都是各自上游最新发行。

| 应用 | 软件版本 | 精确安装包版本 | 版本归属 |
|---|---|---|---|
| Firefox | 157.0.1 | 157.0.1-2 | Mozilla官方源码，项目适配 |
| Chromium | 153.0.8010.36 | 153.0.8010.36-5 | Chromium官方源码，项目适配 |
| VS Code | 1.140.0 | 1.140.0-7 | Microsoft官方ARM64 payload |
| QQ | 3.2.34-53644 | 5:3.2.34_53644-3 | 腾讯官方ARM64 payload |
| Mousepad | 0.7.0 | 0.7.0-1 | Arch Linux ARM官方包 |
| Thunar | 4.20.10 | 4.20.10-1 | Arch Linux ARM官方包 |
| GIMP | 3.2.6 | 3.2.6-2 | Arch Linux ARM官方包 |
| mpv | 0.41.0 | 1:0.41.0-6 | Arch Linux ARM官方包 |
| imv | 5.0.1 | 5.0.1-4 | 官方源码，项目适配 |
| LibreOffice三入口 | 26.8.0 | 26.8.0-2 | Arch Linux ARM官方包 |
| Moonlight | 6.1.0 | 6.1.0-9 | 官方主程序及项目媒体适配 |
| Remmina | 1.4.43 | 1:1.4.43-3 | Arch Linux ARM官方包 |
| Postman | 12.32.1 | 12.32.1-1 | 官方ARM64 payload |
| Obsidian | 1.14.4 | 1.14.4-1 | 官方ARM64 payload |
| Discord卡片 | 1.6.7 | 1.6.7-2 | Vesktop社区客户端，不是Discord官方客户端版本 |
| Slack卡片 | 1.0.0 | 1.0.0-2 | Slacky社区客户端，不是Slack官方客户端版本 |
| SpatialStudio播放器 | 1.0.0 | 无Guest安装包 | 项目自有Host应用 |

服务器141项、app-catalog 83项和app 99项单测通过，Debug assembleDebug及模块边界通过。最终APK内部注册表明确Firefox包版本157.0.1-2、软件版本157.0.1及客户端1.0.29；APK SHA256为1de5c5f08e13271889f74c8d20a259f6a85a8f6f37b86fa31816ff8f62f9714d。设备重连后先确认无Linux窗口，再同签名覆盖安装该固定APK并恢复本地服务反向端口；未卸载、重置或清除home。app_center_refresh返回clientVersion=1.0.29且catalogAvailable=true，app_center_update沿用正常签名安装路径，事务Completed、error=null；设备application.ini为Version=157.0.1，pacman本地记录firefox-157.0.1-2，安装与目录条目均返回softwareVersion=157.0.1。

本轮完整矩阵0次，仅从app_center_open正常入口创建1个Firefox测试窗口，截图1600×1215显示新标签页，点击其百度入口后实际Surface显示HTTPS百度首页，地址栏、页面正文和动态内容正常；正常请求关闭后Firefox窗口已移除，另有QQ窗口保留未操作。启动结果仍为Command:TimedOut，与此前浏览器长驻命令的超时行为一致，实际窗口出图、点击导航和关闭成功，不能以命令超时单独判断启动失败。设备回执及实际像素验证了当前正常访问；旧网络停滞根因仍未定位，不宣称升级修复该根因。详情UI消费的软件版本已由真机目录状态核对，头显详情目视、新版媒体解码与完整审核未验；旧157.0-2的H.264软解证据不代替新版实播。Android Release不在范围。忽略目录tmp/firefox-upgrade-20261013保存构建、签名、合集、固定APK及部署回执，实际Surface取证在tmp/spatial-device-debug，不进入Git。

## 微信 Linux 部署验证

2026-10-14，PICO Swan B3110、Android 16/API 36、PICO OS 6.2.0、Arch ARM rootfs 20260815，使用现有Debug APK、本地testing基线及单PRoot/Smithay会话。微信为Guest Linux应用，初始应用中心未提供；本轮检查官方ARM64程序能否复用QQ的厂商Deb封装供给。

[腾讯官方Linux页面](https://linux.weixin.qq.com/)显示4.1.13并提供ARM Deb；实际下载包身份为wechat 4.1.13.26、arm64，2026-10-12生成，大小211858460字节，SHA-256为`374732eda88a6f3a7e4eb315e64e5fac73ef17923d504d242964f19ed1b80c75`。链接为可变化的最新版入口，构建以固定hash拒绝上游替换；未取得腾讯独立包签名。许可证按厂商服务条款记录LicenseRef-WeChat。主程序`/opt/wechat/wechat`为AArch64 ELF，SHA-256为`71e22a172018bf250b7b70493382bf55024727144eb7f13cf9b312cdf02e5bbc`，RUNPATH为ORIGIN；主程序内置Qt 5.15.14及Wayland实现，不需要当前尚未实施的XWayland。

最小诊断将原payload放入Guest临时目录，HOME和XDG配置/缓存/数据目录单独指定，以`-platform wayland`启动，未添加QQ的`--no-sandbox`、`--disable-gpu-sandbox`或忽略黑名单选项。实际进程创建640×380有效Surface，PixelCopy显示完整扫码登录界面；点击自身关闭按钮结束测试。登录窗周围透明区域仍占内容尺寸，属于厂商Qt布局的现象，头显舒适度未验。

附属进程日志出现udev monitor、inotify配置读取、DRM render node权限及ANGLE EGL初始化错误；这些非致命日志未阻止登录窗出现，但不能据此证明内置浏览器、音视频或真实GPU加速可用，也不能从未显式关闭沙箱推断实际内部隔离成功。未登录或采集账号/聊天/文件内容；扫码图像只用于私有瞬时检查，不进入Git。Android Release不在本轮范围。

[应用配方](../../AppCenterServer/apps/wechat/app.json)与[版本锁](../../AppCenterServer/apps/wechat/versions/4.1.13.26-2.json)保留厂商payload，不执行Deb维护钩子；共享封装工具按锁定主程序hash创建`/usr/bin/wechat`相对软链接。配方依赖Qt动态使用的Wayland、字体、GL及官方运行库，标准包wechat 4.1.13.26-2为263548008字节，SHA-256为`44c05adab8c45c48edbd3c126a8f31fbe5bb22f11affcdf08a9b7361a7cc3b65`，已通过项目OpenPGP签名验证；CJK字体复用固定基线的文泉驿微黑，避免新增不在冻结输入中的Noto字体包。厂商命令/归档20项、配方31项及应用目录84项主机检查通过，本地签名发布`wechat-center-20261014-r2`完成373个包、19个下载入口和17个完整合集；全部合集及内部成员核验通过。微信合集为771791847字节，SHA-256为`e783848b2f4c88954675c821a983f29bd8c780e3c0380f233d9a9467c93725b5`，含143个包、288个文件成员；配套[客户端1.0.32清单](../../AppCenterServer/apps/client-versions/1.0.32.json)同时保留LibreOffice26.8.0-3，未回退其它应用版本。

最终Debug1.0.32构建、模块边界检查和同签名安装通过，应用数据保留。应用中心正常包事务完成微信签名安装，列表核验确认category=SOCIAL、来源DOWNLOAD、安装后操作OPEN，固定官方图标512×512；数据清理操作未启用。安装Gate修正为分别读取候选目录与精选目录，并仅检查本次目标图标；全目录审计仍检查全部图标，本轮不声称其它应用图标均达标。正常应用中心入口创建中文登录窗，随后用户已打开登录后的公众号文章；账号数据库、凭据与消息正文不进入日志或Git，主窗私有截图检查后删除；应用审核保持unverified。

### 文章滚动花屏：独立复现指向公共GPU链路

2026-10-15，微信4.1.13.26-2、文章进程WeChatAppEx的版本串Chrome144.0.7559.236，主程序Qt5.15.14；两者不能混同。GPU供给为Mesa26.2.2的A840 GPU blit清屏修订，实际驱动SHA-256为`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`。实际EGL上下文GL_RENDERER为`ANGLE (Qualcomm, Vulkan 1.4.354 (Adreno (TM) 840 (0x44050A31)), turnip Mesa driver-538.2.2)`，ANGLE版本为2.1.26681、厂商hash e3a9eb7146c8，确认文章使用ANGLE→Vulkan。厂商原始可执行文件不作产品补丁，应用审核保持unverified。

用户报告启动及滚动后仍异常；原文章1143×1105连续12帧与28次短滚动，第3～11帧持续整窗块状错位，包含正文、工具栏和底栏。实际为L0共享内存提交，不能从L1计数为零推断生产端未使用GPU。此前静态画面及短采样正常遗漏了异常，不能判定已修复；共享FBO尺寸检查也未被证明是文章故障的根因。

严格同帧宿主诊断APK SHA-256为`3cb98a159a745e9ec00113313a926697ff80a5e461fe794ef318565701cc675a`。源图在Host导入前复制，同次GPU输出在绘制完成、swap前读回，再复读源图；只持有WlBuffer对象，不额外持有Smithay缓冲释放引用。源图ARGB8888、1153×1115、stride4612、offset0、scale1；16帧中索引2/6/8/10导入前已损坏，同次输出对应损坏，全部源图前后逐字节一致。清理宿主诊断后的Debug仍复现；损坏不是由此次Host导入或绘制新引入，不能凭此单独归责厂商应用。

函数边界诊断进一步捕获GL读回刚返回的损坏图。实际为glReadPixels、BGRA/UNSIGNED_BYTE、1153×1115，pack row length0、skip0、无PBO、默认读framebuffer；直接写入Chromium共享映射。完整采样16张中索引8/13损坏，236次调用全部无PBO、未见GLES映射，排除该轮由切换PBO触发的假设。对应Vulkan图像到缓冲拷贝使用GENERAL布局、offset0、rowLength1153、imageHeight1115，尚未发现这些实参越界。

同帧对照分别覆盖CPU输出行跨度、实际GPU拷贝宽度及独立GPU目标，附加输出不用于显示，各组结束恢复所触及的GL状态；重复紧密读回作为时间控制。

| 对照 | 有效结果 | 限制 |
|---|---|---|
| 原始、紧密重复、1280像素CPU行跨度、再次紧密 | 16组全部逐字节一致，索引6/14损坏 | 实际Vulkan拷贝宽度仍1153，只改变CPU输出打包 |
| 原始1153宽、紧密重复、1152宽、再次紧密 | 16组公共像素全部一致，索引1/5/9/13损坏 | Vulkan确认对照行距改为64字节对齐，不支持未对齐读回假设 |
| 原始、紧密重复、blit到独立1280宽RGBA8目标、再次紧密 | 蓝色区域16组全部一致，索引8损坏；目标均完整、源GPU图像身份不同 | 支持源GPU图像已损坏，尚不能区分绘制指令与驱动执行错误 |

独立目标组使用Debug APK `076cb3bb09e23bc16089fea9bcd08f0dee004a0145036ea91e74273c9369d4b8`、宿主PID24553。第一批位于文章下方且16组全正常，没有用于证明花屏来源；返回蓝色区域一次PageUp立即捕获严重损坏，随后仅经pidfd核验重启GPU子进程、保留文章位置后取得上述有效损坏组。原始读回始终来自同一GPU图像，不能从较早的四组周期推断轮换图像故障。该损坏帧SHA-256为`bedda06a4401866ce1050de237167f7d8927db4b7333e1e36e21e5f361085765`。

使用锁定Mesa26.2.2已有的[TU_DEBUG_FILE运行时诊断](https://docs.mesa3d.org/drivers/freedreno.html#runtime-toggling-of-tu-debug-options)，在同一宿主PID24553、文章PID10410、GPU进程10445、同一蓝色区域内切换模式，各组16帧及64个平衡上下键，不重开文章。该文件只由临时AppEx入口声明，不改变其它应用或默认环境。启动日志确认专用文件监听；该产物编译掉了mesa_logd运行时变化日志，未把日志缺失当作开关无效。以设备同hash ELF的变量读取及通知函数指令核对tu_env.debug位置，只读取其8字节状态、不修改内存，直接核验每组标志及结束后的0x1默认值。

| 同进程绘制模式 | 实际标志 | 花屏帧/采样帧 |
|---|---|---|
| 默认，切换前 | 0x1 | 5/16 |
| 系统内存绘制 | 0x9 | 0/16 |
| 恢复默认 | 0x1 | 4/16 |
| 强制GMEM | 0x1001 | 8/16 |
| GMEM及3D附件载入 | 0x201001 | 11/16 |
| GMEM及禁用硬件分箱 | 0x1005 | 8/16 |
| GMEM及全缓存同步 | 0x1201 | 5/16 |

默认→系统内存→默认的可逆对照支持故障与GMEM相关绘制路径有关；系统内存模式仍由GPU绘制。这不是修复验收，也不能单独证明某条驱动指令错误或排除ANGLE发出的附件/同步操作问题。3D载入、禁用分箱及全缓存同步均未消除花屏，不采用这些开关作产品补偿；未将强制系统内存模式写入微信配方或全局环境。

既有明确生效的disable-partial-raster和noubwc对照仍花屏；早期sysmem正常而恢复默认也正常的跨进程采样不构成因果证据，已由上述同进程对照取代。临时1280源宽仅减轻大图异常，没有消除故障，已撤回。独立普通应用UID检查中，Zink→Turnip及ANGLE→OpenGL的清屏、纹理、BGRA/PBO及非默认打包布局检查均通过；实际ANGLE→Vulkan的三宽度读回72帧、原文章图片完整纹理绘制24帧均正确。强制GMEM下有CPU预期像素的完整图片与非零偏移局部绘制再各24帧通过，尚未独立复现文章的实际调用序列；不能据此宣称GMEM整体正确或应用已修复。

同进程GMEM对照后的部分独立检查曾被宿主退出打断，没有执行的多次绘制及模板附件探针不记为失败或通过。随后在Debug APK `b25b31834c9f5b3c9c01ef68b2026b99b419dc6d1d7841aff575d4ed0de22e10`、宿主PID28410下补完RGBA8及STENCIL_INDEX8附件、强制GMEM、非零偏移局部绘制，24帧与CPU预期一致，GL错误0。单个正确原语不能覆盖真实文章的调用组合。

使用缓存的Arch Linux ARM官方Khronos验证层1.4.363.0-1，重新核验签名有效；CURRENT-VALIDATION-ENABLED明确包含核心与同步检查。Debug APK `9a2321926b78c4ada9650db1e8dd598ce63845d7b21f54dd1756b97a34c695db`、宿主2680、文章GPU29763中确认实际映射该层，同窗32组平衡上下键及16帧PixelCopy采样，索引3/8/9/12/13/14/15花屏，宿主在本组内不变；日志未报告同步hazard，但同步检查存在覆盖限制，不能据此证明所有同步正确。

实际文章报`VUID-VkRenderingAttachmentInfo-None-12256`：动态绘制启用multisampledRenderToSingleSampled时，单采样颜色及模板附件storeOp为STORE，resolveMode仍为NONE，不符合[Khronos附件规则](https://docs.vulkan.org/refpages/latest/refpages/source/VkRenderingAttachmentInfo.html)。同一错误也出现在24帧完全正确的独立4倍采样程序中；两项设备创建VUID同样出现在正确程序中，均未认定为花屏原因。只读转发记录进一步确认：4倍采样实际用于32×64/64×64的R8小图及模板附件，1153×1115主图为RGBA8单采样、未启用该扩展，典型一帧14次索引绘制。记录限每进程3000行，只含附件、区域和绘制元数据，不含纹理、shader或正文。

准备转发取证时旧宿主2680因PACKAGE UPDATED退出，Android记录为installPackageLI；身份断言阻止了向旧PID发送信号。本轮未换装宿主。更新后的Debug APK为`77f02349d2e5462f8db46df625dd654184b3b8c3ee8ff4f57c6be0e28c35735c`、宿主15951，重新核对现存文章后通过pidfd只重建GPU3802，保留文章3422与窗口。替换GPU10609下取得上述元数据，同窗8帧暂正常；不与旧APK合并为同版本回归，也不记录为故障改善。

针对实际主图构造不出窗的GLES独立程序：1153×1115、BGRA纹理采样至RGBA8目标，每帧清屏后14次索引矩形绘制，逐次更新顶点缓冲，以CPU计算完整预期像素；没有运行微信页面、聊天或空间窗口合成。固定驱动仍为上述SHA-256，普通应用UID、同一PRoot会话、GPU主路径。下表均已检查原始像素，错误图呈现与文章一致的整图条块错位。

| 独立程序及条件 | 有效失败 | 错误图SHA-256 |
|---|---|---|
| 厂商ANGLE→Vulkan，验证层及监听器、无逐绘制转发 | step0/1正确，step2有1024531个错误像素，GL错误0 | `15e8841a9df1374e3907b08fa0ecbd2a750e5dc6f4b706c7321a26f1f52f6e02` |
| 厂商ANGLE→Vulkan，移除验证层、转发器和监听器，启动标志0x1001 | step0～2正确，step3有1030693个错误像素，GL错误0 | `77f7f7b19c7a247222106c4d0bab77a716e786284aab93785811ea770b33e09e` |
| Mesa EGL/Zink→Turnip，同样移除诊断层及监听器，启动标志0x1001 | step0～7正确，step8有905834个错误像素，GL错误0 | `2cc044198a1a9474205687caf214f5abcd6495fc8c77034e18b731b770f9fbc5` |

Zink程序实际报告GLES3.2 Mesa26.2.2、zink Vulkan1.4 Adreno840 MESA_TURNIP。因此微信页面逻辑、Host窗口显示和厂商ANGLE独有实现都不是复现的必要条件，排查收窄至两条前端共用的Turnip/KGSL及公共运行链路；尚未定位具体驱动指令、缓存或资源复用错误，不能将层级收窄写成已修复。

后续样本显示故障具有间歇性：带Host等待及不带Host等待的两套同进程GMEM/GMEM加unaligned_store/恢复GMEM/系统内存对照各64帧均正确，标志分别0x1001/0x5001/0x1001/0x9且退出前恢复0x1；原二进制单独开启unaligned_store及恢复gmem也均24帧正常，缺少恢复后的失败基线，不能证明存回开关有效，已停止该开关尝试。无纹理坐标颜色24帧正常也不能单独证明纹理上传有错。首次失败后才读取输入纹理与目标的变体24帧、循环滚动量的256帧，以及保留原二进制的退出回调24帧均未触发失败分支，输入纹理完整性和目标复读在独立程序中仍未取得证据；不把未执行的诊断分支记为通过。

最小复现的ANGLE与Zink源码SHA-256分别为`7772d8a8c0ec0d43abae2d5b471032fd6925a5b2e21b760b09496657373afaa3`、`c0970b38df0fc457d4eb675f30bf44435f94cb42e13fc20b6dbfa3460495bd1a`，二进制分别为`2c18e0f3a71f92bb4ad39885cfa95f847f492a55380a5774cd0e1ee81b6996bc`、`7d84a3b6cb7b7ae320e363201f557b019cfaebb919641c04a94692a4cf016236`，仅保留在忽略缓存tmp/wechat-cause供未结束的驱动定位复用，不进入产品或应用供给。公开参考BGRA为1153×1115，SHA-256 `1cbe68f00e18c6aace7963076da15628e3898c14429fbe5bfebffcf75333cdd9`；每次独立采样有24帧和30秒停止线，延长采样仅用于上述后置读取变体。

收尾已恢复厂商原始入口SHA-256 `5b7d8e57c5c5b55664699e9896e578c1189614156fd62d6497b9d720ce4ce3e3`。当前文章Surface已无效，但诊断GPU仍驻留，随后仅结束该文章3422/GPU10609进程树并确认两者退出；宿主15951保留，未清微信账户或用户数据。设备本轮37项Guest诊断文件及3项暂存文件已清理，包括验证层、转发器、预加载库、探针、像素和驱动控制文件；未改变微信厂商payload、应用配方、GPU供给或全局默认，当前没有保留实验开关。下一步应以独立负载定位共享GPU错误，原文章与主窗问题仍开放。

继续独立定位的离线结果：三张既有错误图采用8像素连续块唯一匹配，ANGLE无诊断层图有20292个错误匹配，全部保留横向32像素块内坐标，20262个保留逆滚动后的纵向8行块内坐标；Zink图17256个错误匹配两项全部保留。横向错位常按96像素步进，与A840分块宽度对齐一致，支持检查输出分块布局或步幅，但该规律不能独自证明GMEM寄存器错误。

随后使用完全由程序生成的逐像素坐标纹理，仍采用14次索引绘制，独立取得两次新的失败现场；不需要打开微信或读取文章内容。1152/1153/1248/1249/1344/1345宽度序列中，1152宽4帧正确，1153宽step2有1157612个错误像素，GL错误0；目标再次读回逐字节相同，SHA-256为`20007f9004be616eddb5aee3bbdd9cf3f1f4b4edcdb238e67c1b56cf4875f23f`，立即读取输入纹理则所有像素正确、FBO完整。后置CPU命令取证程序在首种1152宽step20有1156608个错误像素，重复读回SHA-256为`eefd140ac04e53ca3568db5080172ca62dfaeb9713ebcb1928e95d3ad3f3a8e6`，输入纹理同样完整。因此输入上传损坏及尺寸切换均不是这两次复现的必要条件，早期未执行的输入检查已由这些有效失败现场补足。

1152宽失败现场的三次提交中，相关BO仍映射、CPU命令解析无缺失；GRAS_SC_BIN_CNTL、RB_CNTL、SP_BIN_SIZE、TPL1_BIN_SIZE、TPL1_A2D_BIN_SIZE、全部RB_MRT_GMEM_DIMENSION及RB_RESOLVE_CNTL_3均编码1152×1120，未发现CPU提交尺寸错误。该记录不等于绘制期间的GPU执行状态。普通UID只读KGSL属性为GMEM18MiB、highest_bank_bit16；抢占计数接口返回EOPNOTSUPP，不能据此推断是否发生抢占。失败原图、元数据和源码保存在忽略目录tmp/wechat-cause/root-independent。

版本边界：宿主15951在2026-10-15设备时间20:12:44被PACKAGE UPDATED/installPackageLI终止，1152宽step20失败发生于20:12:09，本轮未安装APK。此后检查属于Debug APK `38d6e94e33f31ed97bdca5ff150d61d5c12cf3ae61c393a0af6097ccb2aa4678`、宿主16068，实际GPU库hash不变。更新后的各组未捕获新失败，不能把不同APK、不同背景负载的结果合并为回归或修复证明。

| 后续独立诊断 | 有效结果及边界 |
|---|---|
| 原始程序、坐标纹理、两个Guest尺寸并行、原厂GLES与Guest无窗口共存 | 短组各24帧正确；长组原厂512帧及Guest192帧正确；未形成失败对照 |
| 相同13个分块寄存器值的CRB/PKT4/恢复CRB写法 | 各64帧及各512帧均正确；替换次数和解析完整性已核实，不能证明包形式是根因，已停止干预 |
| 单context ringbuffer抢占粒度 | 默认组192帧正确，缺少失败基线；粒度修改组与恢复组未执行 |
| 提交末尾8个寄存器快照 | 192帧、576次提交正确；哨兵核验输出槽已写入，但提交末尾不代表绘制中的状态 |
| 只读同步调用元数据 | 192帧正确，576次提交、551次时间戳等待、583次退休时间戳查询、poll调用0；未证明源码可疑poll分支参与故障 |
| 临时上下文优先级对照 | 原厂512帧、Guest192帧均正确；Guest接受15，原厂请求1被内核改回8，未证明发生预期跨ring抢占，已停止干预 |
| 去拦截基线与单个subsurface空间窗口共存 | 分别192帧正确；自建窗口按30秒超时退出并解除Debug可见性固定，未关闭其它窗口 |

本地锁定Mesa26.2.2源码复核：Gallium的fd6_gmem.cc与Turnip的tu_cmd_buffer.cc均用上下文寄存器批量包写入上述A8xx分块尺寸，不能仅凭命令包类别推断错误；临时包形式对照也未提供因果证据。kgsl_syncobj_wait_any的poll返回判断与时间戳选择方向仍是独立源码疑点，没有原故障调用证据，不作为本问题根因或修复依据。后续逐像素分析已确认下面的布局错配机制，尺寸状态失配的具体来源仍未定位。

用户要求限制诊断侵入程度后，暂停新增进程注入、GPU命令改写、上下文参数干预、换装与重启；后续先分析已有证据和本地源码，仅做必要只读真机核验。此前关于“不允许显示”提示由某类操作触发安全风控的说法缺少直接证据，不作为设备或平台事实。已逐项确认并精确删除本轮31项Guest和4项宿主私有临时文件，复查匹配项为0；本地复现源码、二进制和证据保留，可重新生成这些临时文件。未修改微信payload、用户数据、GPU供给或产品默认；文章与主窗问题、具体根因及最终修复验证仍开放，Android Release不在本轮范围。

#### 离线逐像素重建：绘制与存回布局不一致

2026-10-15继续定位完全在本地进行，没有连接或操作设备，没有新增注入、GPU命令或运行参数干预。保留原始hash的五张失败图由tmp/wechat-cause/root-independent/analyze_store_layout.py离线核验，结果为同目录store-layout-report.json；源码模型只生成预期像素并比较，不修改原图。新增坐标图用于推导，先前公开参考图的独立Zink失败用于交叉验证。

模型将绘制布局宽度按A840的96像素对齐，将存回布局宽度设为1344，写入区域高度设为832；区域外沿用紧邻上一帧。两张坐标图及原始Zink图均逐像素完全匹配，包含清屏白色填充、32像素块内位置、96像素组、8行位置和跨组旋转。该结果确认这几张图存在绘制与存回布局不一致的可观察机制，不能再只概括为随机GPU损坏。

| 保留失败样本 | 实际图像尺寸 | 模型中的绘制分块宽度 | 模型中的存回跨度与区域 | 核验结果 |
|---|---|---|---|---|
| 坐标纹理，1153宽step2 | 1153×1115 | 1248 | 跨度1344，前832行更新 | 1285595像素，差异0 |
| 坐标纹理，1152宽step20 | 1152×1115 | 1152 | 跨度1344，前832行更新 | 1284480像素，差异0 |
| 原始Zink，step8 | 1153×1115 | 1248 | 跨度1344，前832行更新 | 1285595像素，差异0 |
| 无验证层ANGLE，step3 | 1153×1115 | 1248 | 跨度1152，最右一列未更新 | 已知1188790像素差异0，排除96805个未知填充像素 |
| 含验证层ANGLE，step2 | 1153×1115 | 1248 | 跨度1152，最右一列未更新 | 已知1188790像素差异0，排除96805个未知填充像素 |

三个Zink样本中，从第832行起与紧邻上一帧逐字节一致；两张ANGLE图最右一列与上一帧一致。存回跨度改为相邻的96像素候选后，已知区域均出现大量差异。832是由旧帧残留边界得到，1344是从错位寻址规律得到，两者不是CPU图像rowLength，也未被直接测量为硬件寄存器值。ANGLE未知填充区域明确排除，不能将其计为完整重建。

模型的坐标关系如下；W是实际图像宽度，R是模型中的存回跨度，Hclip是模型中的写入高度，q为分块组索引，(sx,ry)为绘制空间坐标。颜色来自对ry应用该帧滚动量后输入纹理的(sx,sy)，输入可见范围外在三个Zink样本中为白色；写入范围外取上一帧。所有除法为整数除法，mod取非负余数。

```text
P = ceil(W / 96)
q = (2 * floor(y / 32) + (floor(y / 8) mod 2)) * (R / 96) + floor(x / 96)
t = floor(q / P)
ry = 32 * floor(t / 2) + 8 * (t mod 2) + (y bitand 16) + (y mod 8)
lane = (floor(x / 32) mod 3 + floor(y / 32) - floor(ry / 32)) mod 3
sx = 96 * (q mod P) + 32 * lane + (x mod 32)
```

源码核对包括[锁定版本的分块尺寸写入](https://gitlab.freedesktop.org/mesa/mesa/-/blob/mesa-26.2.2/src/freedreno/vulkan/tu_cmd_buffer.cc#L933)及[GMEM附件存回](https://gitlab.freedesktop.org/mesa/mesa/-/blob/mesa-26.2.2/src/freedreno/vulkan/tu_clear_blit.cc#L5916)：前者设置常规分块尺寸，后者区分事件存回与CP_BLIT路径。CPU失败现场已编码正确尺寸，仅凭这些值不能唯一指定有效GPU状态。此前仅替换13个寄存器包形式的对照不覆盖所有存回状态；后续同尺寸复现与可逆对照已将独立同类故障定位到A8xx存回模式默认值遗漏，见下文，不以全局sysmem降级作为修复。

#### 原文章自动复现与布局模型对照

2026-10-16继续定位，Debug APK SHA-256为`fd856f71a837d58a924dc3664b5c39e2e1b3f90d011f5ba7756d7366e7b05527`，Turnip库仍为`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`。原文章取证与第一批独立程序均在宿主26029完成；后续宿主28833使用同一APK与驱动，按新会话单独记录。本轮没有换装APK、修改微信payload或更改全局GPU配置，Android Release不在范围内。

用户确认普通滚动即可触发并恢复原窗口可见后，复用同一文章窗口自动投递16次滚轮事件，前8次向下、后8次向上，单次Wayland轴值8对应120刻度；同时采集8帧，预算30秒、实际约20秒，无新文章窗口。滚动前一帧正常，采样第0、2、3帧严重条块错位，第4至7帧与第3帧哈希相同；第1帧正常，因此结果是7/8坏帧，不能写成全程坏帧或问题消失。停止输入后坏帧保留。后续只在已核对的工具栏位置点击一次刷新，截图哈希未变，未将其计为恢复成功或新一轮触发。原文章自动操作与下述脱离微信的同尺寸独立复现分别取证。

原始截图及事件时间线保存在`tmp/spatial-device-debug/20261016-001920-482888-wechat-live-scroll/`，正常参考图SHA-256为`75fb65b66f374007e24530fc1d169c278eba18bb7d10e777e3b145971003b585`，重复坏帧为`3bd835e2c9124538dac3ec93f3c1c2945811f9324002b59041826b758f8568f7`。自动脚本`tmp/wechat-cause/stable_live_scroll.py`要求显式传入当次有效windowId，目标丢失即停止；不重开微信、不跨窗重试、不输入正文，退出解除临时可见性固定并清理设备截图副本。

同一窗口日志独立确认源缓冲1153×1115、125% UI缩放、逻辑geometry起点(4,4)及可见区域914×884；Android目标为1143×1105。每边4个逻辑像素对应5个物理像素，因此截图是源缓冲去掉客户端阴影后的区域，不能直接把截图尺寸作为应用FBO尺寸，也不能把这10像素差异认定为花屏根因。源缓冲上传量5052060字节与1153×1115×4一致。

离线以两张正常截图建立唯一16像素行片段索引，再对真实坏帧验证此前独立ANGLE坏帧的布局模型：完整源1153×1115、四边裁去5像素、绘制布局宽1248、存回布局宽1152。下表为精确匹配的移动片段，内容纵向偏移由片段匹配推断，不是硬件寄存器读数。

| 坏帧 | 移动片段数 | 横坐标不吻合 | 主要内容纵向偏移 | 相邻存回跨度负对照的横坐标不吻合 |
|---|---|---|---|---|
| 第0帧 | 14961 | 8 | 149像素，12394段 | 1056跨度14929段；1248跨度14959段 |
| 第2帧 | 22632 | 25 | 450像素，11270段 | 1056跨度22191段；1248跨度21949段 |
| 第3帧 | 14208 | 0 | 0像素，14205段 | 1056跨度14043段；1248跨度13775段 |

第3帧中，能从正常参考取得输入的1157553个像素，1125361个精确符合“模型变换像素或原位置参考像素”之一；允许每通道差2时为1148405个。这只是坏帧构成描述，尚有未匹配像素及未知阴影/填充，不能称为真实文章全图零差异重建，也不能单独据此唯一指定旧帧保留、寄存器或固件行为。该对照建立真实文章与独立坏帧的布局联系，具体初始化缺陷由后续干预实验定位。离线程序不连接设备：

```bash
python3 tmp/wechat-cause/root-independent/analyze_actual_layout.py
```

为寻找稳定触发条件，独立程序只使用常规EGL/GLES或自有Chromium页面，公开TU_DEBUG=gmem仅作用于相应自有进程，退出即失效；没有进程注入、GPU命令改写、优先级调整或全局保护开关。以下正常样本均不能替代原文章复验或证明已修复：

| 独立检查 | 范围与结果 | 限制 |
|---|---|---|
| 默认FBO、纹理坐标插值及896×288交错绘制 | 1143×1105厂商ANGLE程序，默认与GMEM各72帧正常 | 截图尺寸与真实源缓冲不同，未覆盖完整微信绘制序列 |
| Android原厂GLES与Guest同时绘制 | 原厂1344×832共48帧，Guest ANGLE共72帧，普通并行均正确 | 不修改或强制抢占，未证明所有执行中状态交接正确 |
| 旧坐标边界程序 | 1152/1153/1248/1249/1344/1345各4帧，原文章仍花屏时全部正常 | 旧程序曾取得坏帧，当前条件下未达到稳定触发 |
| 两种4倍抗锯齿遮罩 | 32×64及64×64的R8纹理/S8模板，按EXT多重采样自动解析规则交错小图和1153×1115主图；24帧正确、FBO完整、GL错误0 | 只重建已观察到的尺寸、格式和切换，不等同于完整Skia状态 |
| 自有浏览器逐步与连续滚动 | Adreno840上的ANGLE/Vulkan，GPU合成及光栅化启用；各24张图坐标区域精确正确 | 使用Chromium自身截图，不能替代PICO最终合成或证明与微信状态完全相同 |
| 自有浏览器125%缩放 | 922×892逻辑视口、1153×1115截图，连续滚动24帧；每帧约84万内部采样像素在通道容差2内无错位 | 正常缩放有一像素采样偏移及编码跳变边界差异，校验排除相应边界，不声称全图字节相等 |
| 同进程交替调用Mesa与厂商ANGLE | 单PID中分别建立1344×832及1153×1115的EGL/GLES上下文，按各自库句柄取函数、显式解除上一上下文；各12帧全图正确、GL错误0 | 微信进程映射两套库不证明两者都在执行；本检查未复现，也不覆盖所有交错或执行中抢占 |
| 同进程双线程同时提交 | 上述两套上下文分配到两个普通线程，用一次起始屏障同时开始，各12帧正确、GL错误0、EXIT0 | 未修改优先级或抢占粒度，不能证明已覆盖真实故障发生时的交错 |
| 原厂公开分块接口与Guest并行 | 原厂48帧调用QCOM_tiled_rendering的开始/结束接口，Guest ANGLE72帧，均正确且GL错误0 | 该扩展不提供硬件分块尺寸查询，原厂未暴露AMD性能监视扩展，不能声称测得实际1344×832分块或排除全部状态交接问题 |

125%检查在宿主28833进行：初次Guest命令返回NotRunning，未执行绘图，已清理自有暂存；后台启动Debug服务被Android拒绝后，经应用正常入口进入前台，标准单PRoot/单合成器启动成功，再执行一次有效用例。控制端因过严appId断言提前退出，但已匹配自有浏览器父PID；浏览器继续完成24帧并正常EXIT0，之后只补采集和离线校验，没有重跑GPU。自有浏览器已退出、设备临时目录精确清理，最终未遗留新增Linux窗口。截图库和控制端限制分别保留，不把控制端错误当成GPU失败或GPU通过。

遮罩调用依据[Khronos EXT_multisampled_render_to_texture修订7](https://registry.khronos.org/OpenGL/extensions/EXT/EXT_multisampled_render_to_texture.txt)，原厂接口依据[QCOM_tiled_rendering修订1.6](https://registry.khronos.org/OpenGL/extensions/QCOM/QCOM_tiled_rendering.txt)，浏览器GPU配置依据[Chromium官方GPU说明](https://chromium.googlesource.com/chromium/src/+/HEAD/docs/gpu/using-gpu-hardware-in-headless-chrome.md)并检查实际renderer和featureStatus。当前安装的Chromium未编译headless显示后端，相关启动失败不计图形测试；有效用例均使用已有Wayland入口。源码和输出保留在`tmp/wechat-cause/root-independent/`的faithful-passes、overlap、mask-passes、browser、dual及tiled-overlap系列，实际图片不进入Git。后续只围绕尚未覆盖的具体条件继续诊断，不按正常样本数量宣布修复，不恢复侵入诊断。

#### 同尺寸自有窗口重新取得独立失败

2026-10-16在同一Debug宿主28833、同一Turnip库`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`上，新增自有wl_shm窗口与厂商ANGLE绘制程序共存，不启动微信，不注入进程、不改写GPU命令、不调整调度优先级。窗口源缓冲1153×1115，通过viewport映射到922×892逻辑尺寸，geometry为(4,4,914,884)，按普通启动契约设置本进程SPATIAL_UI_SCALE_PERCENT=125，实际PixelCopy尺寸核验为1143×1105，与原文章一致。窗口以30Hz更新完全自有图案，独立ANGLE使用普通EGL/GLES与本进程TU_DEBUG=gmem，先绘制两个896×288附件再进行14次主图索引绘制，预算24帧、单测试窗、30秒停止线。

前5帧正确，第6帧1259087个错误像素、GL错误0；目标第二次读回逐字节相同，源纹理读回全部正确、FBO完整。坏帧与重复图SHA-256均为`2d5f542ac82ce93fd0abd3627157a961a113444e9ae0f379f09d2f58b8f80901`。本地证据在tmp/wechat-cause/root-independent/shadow-case-125-first/，源码为shadow-window.py、shadow-angle.c和run_shadow_coexist.py。此前同一窗口未携带125%偏好时实际Surface为914×884、24帧正常；该差异尚不足以单独证明倍率或尺寸就是唯一触发条件。默认FBO需要先按1115高上下翻转坐标再应用旧布局公式，随后还原方向；此时1248绘制宽、1152存回跨度模型核验1188790个可确定像素，差异0，其余GMEM填充未知，不补写来源。

随后在一个新建的同尺寸自有窗口内保持同一ANGLE进程、源纹理和主绘制序列，取消两个辅助附件，按“窗口30Hz更新—窗口暂停更新—恢复30Hz更新”各24帧进行对照。第0组在step2和step8损坏，第1组24帧全部正确，第2组在step22再次损坏，GL错误始终0；所有失败后源纹理读回仍完全正确。两组保存的坏图SHA-256为`8ed0fcbecde793aca22cb81b5e4b5bddd310468fe55424778346a90d4205a329`及`3793041bbf4a3e56ac19d8d2f8f57635e8f3c064883ab6deccbf7aa01c83e515`，按同一默认FBO坐标翻转及1248/1152布局模型，各1188790个可确定像素差异0。该对照将故障触发收敛到并发宿主渲染与Guest GMEM存回状态失配；不再以“独立用例未再次失败”概括当前结果，也不把暂停绘制视为产品修复。阶段日志与源码为sequence-angle.txt、shadow-sequence.c和run_shadow_sequence.py，自有窗口及临时文件均已退出、清理。

只读源码复核发现Turnip没有显式设置A8xx的RB_RESOLVE_GMEM_BUFFER_CNTL及RB_RESOLVE_GMEM_DIMENSION，而上游XML存在FULL_IN_GMEM模式及专用尺寸。此处遗漏随后由下面的单变量与等长空操作对照验证，不能再仅凭字段名作为假设，也不将正常阴影裁边归为错误。各自有窗口已自然退出、设备临时文件和可见性固定已清理，宿主PID未变，Linux窗口无残留。

#### A8xx GMEM存回模式默认值遗漏的因果对照

2026-10-16已将独立同类花屏的软件侧缺陷定位到Mesa26.2.2 Turnip的tu6_init_static_regs：A8xx没有显式恢复RB_RESOLVE_GMEM_BUFFER_CNTL的FULL_IN_GMEM关闭状态。该函数既在命令缓冲初始化时使用，也用于分块上下文恢复前导；Turnip本身没有使用整帧GMEM存回模式，却未建立其已知默认值。实际错误像素符合1248宽绘制、1152跨度存回，1152正好对应1143宽宿主FBO的96像素对齐宽；已知CPU编码尺寸正确，未恢复的模式状态可解释为什么只核对常规分块尺寸没有发现错误。原文章与独立用例的布局指纹、损坏阶段及共同Turnip路径对应；本轮没有让原微信进程加载诊断驱动，仍须在产品修复后完成原文章针对性复验。

诊断补丁仅位于upstream/patches/mesa/diagnostics/0008-reset-unused-full-gmem-mode.patch，不在产品自动应用列表、不登记为产品GPU供给；从锁定tarball干净解包、应用现有0001～0007及该独立补丁后构建，未复用旧ABI对象。自有测试进程通过私有ICD文件加载临时驱动，不替换/覆盖/卸载现有GPU库，不更改微信、账户、产品启动参数或全局环境，不改运行中进程的命令流。补丁只有一个语义变化：本进程SPATIAL_DIAG_RESOLVE_DEFAULTS启用时，在上述正常初始化位置显式写RB_RESOLVE_GMEM_BUFFER_CNTL=0；对照模式nop发出同为2个dword的空操作，用于排除单纯命令长度变化。

两次实验各使用一个自有1143×1105宿主窗口，始终30Hz更新；同一ANGLE进程保持1153×1115默认FBO、同一源纹理和14次索引绘制，按三组各48帧切换本进程诊断配置。第一次是原行为、恢复默认值、原行为；第二次是等长空操作、恢复默认值、等长空操作。每次144帧、最多一个空间测试窗、30秒停止线，无优先级、抢占粒度、全局保护或系统权限干预。

| 对照 | 第1组坏帧 | 恢复默认值组坏帧 | 第3组坏帧 | GL错误与输入 |
|---|---|---|---|---|
| 原行为—恢复默认值—原行为 | 5/48 | 0/48 | 7/48 | GL错误全部0，失败后源纹理全图正确 |
| 等长空操作—恢复默认值—等长空操作 | 3/48 | 0/48 | 8/48 | GL错误全部0，失败后源纹理全图正确 |

两次恢复组共96帧，每帧1285595个像素均与生成的坐标图精确一致；这只证明独立用例的因果对照，不代替微信或完整GPU回归。四张保留坏帧各1188790个可确定像素均符合1248/1152布局模型、差异0；96805个未知GMEM填充像素排除。连续坏帧时最后一列保留的是最后正常帧，而非紧邻上一帧，离线模型已依据日志选择最后正常step。两组最后坏帧的重复读回均逐字节一致，源纹理全图精确正确。

首次诊断库SHA-256为`c6f26aafa5c953a24b50929928adf72a8476d850fe36eaf47bfdedf3da4cc832`，等长对照库为`7200409936db9c286e4f66c084cd65024e301dcafe43966f384f03ceda2e7fb9`；后者测试程序SHA-256、逐帧结果、各坏图hash及像素断言见本地tmp/wechat-cause/root-independent/resolve-causal-controls.json。可复核源码为resolve-defaults.c、resolve-control.c、shadow-window.py及对应run_resolve_*.py；离线验证命令如下，不连接设备：

```bash
python3 tmp/wechat-cause/root-independent/analyze_shadow_layout.py
python3 tmp/wechat-cause/root-independent/analyze_resolve_controls.py
```

单变量恢复与等长负对照确认该初始化遗漏对独立同类故障具有因果作用；精确的跨上下文寄存器保存/恢复过程、故障瞬间FULL_IN_GMEM硬件读数，以及哪个原厂提交留下该状态并未直接观测，不能进一步宣称已定位某版固件代码错误。修复责任在所带Guest Turnip公共驱动的状态建立/恢复，不需要修改微信公众号内容或按微信名称特判；原微信实测修复、主窗另一问题及完整GPU Gate仍未完成。本轮仅完成定位，诊断补丁没有推广产品默认。

所有自有Guest程序、ICD、临时驱动、控制文件、截图缓存和ADB暂存均已精确删除，空间测试窗自然退出且解除固定；宿主28833与产品驱动hash保持不变。Android Release不在本轮范围。

#### 公共驱动修复与修订17复验

2026-10-16用户授权实施修复后，将已取得因果证据的状态恢复转为upstream/patches/mesa/0008-restore-a8xx-gmem-resolve-mode.patch，SHA-256为`163d60cc94597e2f4912c14d0a246ef74a4f2f2fc5d517753a9dc2f5dce4cb4b`。补丁在A8xx正常静态初始化及分块恢复前导中显式写RB_RESOLVE_GMEM_BUFFER_CNTL=0，不含诊断开关、空操作、微信特判或系统内存绘制降级。GPU_PROVISION_REV上调至gpu-rev-17-mesa-26.2.2-a8xx-gmem-resolve-mode，版本清单记录补丁与制品hash。

完整GPU制品从锁定Mesa26.2.2源码重新解包并构建，摘要为`ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`，内含Turnip库SHA-256为`6aaba86008015a0ff6727b548956e11c7219bfe1e5576460f8048e4265f67cbd`；补丁两次应用、ELF与依赖检查、3项Mesa升级一致性、19项真实源码等待边界及84项runtime-supervisor单元测试通过。最终Debug APK SHA-256为`39912f7bfe3eae955276368289e63ef73052d0db8aa0bbd3bddd6f3353e1cadc`，构建及模块边界检查通过，内嵌GPU资产hash已核对。真机覆盖安装后，供给标记为修订17、Turnip库hash与上述制品完全一致。原APK及修订16驱动制品仅在项目tmp中保留回退依据；本轮不清微信数据、不安排Android Release。

最终Debug完成一次完整quick公共GPU/窗口回归，62项断言全部通过，用时192.4秒，dataReset=false；覆盖真实Vulkan/Turnip与OpenGL/Zink身份、L1实际像素、方向、两轮全屏切换、自然尺寸变化、双顶层、parent、popup、subsurface、正常关闭及自有拒退客户端退出。报告位于tmp/smoke-device-20261016-172121/report.md，没有因单项成功重复整套矩阵。

随后在同一宿主11485、产品修订17上运行此前有正样本的独立用例：自有Host窗口1143×1105与厂商ANGLE默认FBO1153×1115，Host活动、暂停、恢复各24帧，合计72帧、每帧1,285,595像素全部正确，GL错误0。只有该自有Guest进程选择GMEM诊断路径，使用设备正常产品驱动，没有加载私有诊断ICD或恢复开关。两次Host Surface捕获尺寸相符且像素hash变化，程序自然退出、解除固定、自有窗口与临时文件清理均通过；证据位于tmp/wechat-fix/product-repro/pixel-verdict.json及sequence-coexist-state.json。微信经应用中心正常入口启动后需手机确认登录，Agent未自行完成原文章采样；用户随后明确确认当前花屏问题已顺利解决，因此公众号问题I02标已解决，原场景通过来源为用户确认，不补写为Agent滚动取证通过。

构建显式选择现有testing发布匹配的1.0.38客户端清单与冻结guest-base：覆盖资产hash为`9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。工作区另一套基础资产配方及默认客户端选择与该发布不匹配，前置校验已拒绝错误组合，未改写既有签名发布或放宽校验。直接Gradle首次使用了另一把默认Debug密钥，安装被拒绝且数据保留；补齐项目Linux构建环境后，使用设备原Debug证书完成覆盖安装，未卸载。以下是有效构建入口，所有路径均在项目内：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
GRADLE_USER_HOME="$PWD/tools/gradle-home" bash SpatialStudio/gradlew -p SpatialStudio assembleDebug checkModuleBoundaries -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.38.json --no-daemon --console=plain
```

#### 普通上下文轮换与上游修复核对

2026-10-15继续使用普通EGL/GLES绘制定位，Debug APK SHA-256为`42d49fb0671be426acf8189c327441854857a7354e6325aa7d98c5675263ac2a`，宿主8934在两组前后均不变，实际Turnip库仍为`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`。本轮没有换装、重启或更改产品配置，不与旧APK失败现场合并为回归。

每组仅24帧、每端12帧、30秒停止线，完整矩阵0次、新空间窗口0个；单PRoot会话，普通应用UID。A绘制1344×832坐标图，B绘制1152×1115滚动坐标图，以管道保证每次A完整读回后才绘制B。Guest仅对自有测试进程设置Mesa公开TU_DEBUG=gmem，保证诊断选择分块路径，退出即失效；没有LD_PRELOAD、验证层、GPU命令改写、调度优先级或抢占粒度修改，不访问微信账号或文章内容。

| 检查 | 实际前端 | 有效结果 | 不能推导的结论 |
|---|---|---|---|
| 两个Guest进程轮换 | 两端均为Mesa26.2.2 Zink→Turnip | 各12帧全图正确、GL错误0、EXIT0 | 不能证明执行中抢占或全部状态恢复正确 |
| 原厂与Guest轮换 | A为Android原厂Adreno840 GLES，B为Zink→Turnip | 各12帧全图正确、GL错误0、EXIT0 | 未直接测量原厂每个pass的实际分块参数，不能证明两驱动所有交接都正确 |

两组未复现故障，达到预算后停止，没有追加压力或原样重复。结果没有支持“普通完成后的上下文切换必然遗留1344×832尺寸”的假设；执行中抢占、状态生效时机及其它背景条件仍未证明。第一组控制端在EXIT0后误尝试采集不存在的失败图，程序输出及24帧核验有效；采集分支已改为仅在失败时运行，没有为修正控制端重跑GPU。两组程序都已退出，二进制、日志与两条私有FIFO等自有设备临时文件已精确清理，复查匹配项为0。本地源码和输出保留于tmp/wechat-cause/root-independent的completed-switch及mixed-switch系列；后者Guest/原厂二进制SHA-256分别为`2030269439869e22242eb575d2590a03a57788cde5b7819b927d5c16599fac36`与`f0b88de9637d29c234b9e0b2ca3af53ffae495566f5caf99833654a9efb18eed`。

只读查询Mesa官方仓库提交与问题记录后，以下候选按具体前提分别处理，不升级或应用无因果证据的补丁：

| 上游候选 | 当前核对结果 | 对本问题的判断 |
|---|---|---|
| [动态渲染恢复时重发附件状态，5cb6e8cb8885](https://gitlab.freedesktop.org/mesa/mesa/-/commit/5cb6e8cb8885) | 锁定26.2.2源码已包含恢复分支及附件重发 | 不能把已存在的修复重复用作本问题修复 |
| [固件IB地址跨4GB预取回绕，118ec7f45b13](https://gitlab.freedesktop.org/mesa/mesa/-/commit/118ec7f45b13) | 上游要求命令缓冲跨地址边界且在高位段被抢占；锁定源码未见该标志，旧失败记录未留相应地址 | 保留为未证候选，不从CPU命令正确直接断言是该固件问题 |
| [A840命令存储回收RFC，MR44888](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/44888) | 草案针对opcode0故障，作者明确其底层根因未定；本问题无对应故障证据 | 不采用未合并缓存绕过，也不把该草案当已证根因 |

这两组早期正常样本及CPU元数据不能定位具体状态来源，也没有有效GPU状态或IB地址证据支持某个固件预取缺陷。当前软件侧因果定位以本分册A8xx存回模式默认值遗漏的可逆及等长空操作对照为准；不将早期正常样本作修复证明，不恢复运行中GPU命令改写或关闭保护。原文章产品修复复验及主窗问题仍开放。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：没有缺少真实GPU或显示能力的证据 | 同GPU的系统内存模式可正常产图 |
| PRoot | 待查：必要时核对GPU提交语义 | 尚无其具体错误证据，读回后共享图稳定 |
| Linux公共环境 | 优先查Turnip/KGSL公共GPU链路的GMEM相关操作 | 独立ANGLE与Zink均复现，同进程路径切换可逆改变文章异常 |
| 共享平台 | 不改：不以Surface尺寸或全量上传补偿文章 | 独立GPU目标仍有同样损坏 |
| 应用自身 | 不按微信名称特判，不把厂商ANGLE当作唯一故障源 | 无微信页面的Zink程序已复现相同像素损坏 |

私有像素、逐帧哈希及元数据保存在忽略目录tmp/wechat-cause与tmp/wechat-scroll；账号凭据、聊天及文件正文不进入日志或Git，主窗私有PNG检查后删除。完整应用矩阵0次，主窗I03、聊天、文件、音视频、小程序、中文输入、长稳、头显最终合成及管理员审核仍开放。Android Release不在本轮范围。

### 微信组合符号昵称缺字

2026-10-16用户报告当前群成员的特殊昵称全为方框，并提供可复制文本；诊断只保留字符机制，不记录昵称或聊天正文。当前Debug宿主11485、微信4.1.13.26-2、GPU修订17；1093×800实际Surface中，成员资料与消息昵称呈连续方框，而普通中文、图片及其它区域正常。截图SHA-256为`0b92ff8166fd8175c566e14da5ed3f6a4affbae9db4f296a6f3889a8a495a036`，私有PNG仅临时检查。

提供文本由常见汉字与U+20DE交替组成；[Unicode符号组合附加符号表](https://www.unicode.org/charts/PDF/U20D0.pdf)定义该字符为COMBINING ENCLOSING SQUARE，类别为Me。已补齐的Emoji字体不能单独证明该组合或其字体回退可用。本轮复用现有窗口、完整GPU矩阵0次、开窗0个；先以普通Guest UID检查已安装字体与码点覆盖，再决定是否补齐公共字体，不重启微信、不读取账户数据或聊天数据库。

普通Guest UID1000的无窗口检查确认Fontconfig2:2.18.3-2、FreeType2.14.3-1、DejaVu2.37+18+g9b5d1b2f-8及文泉驿0.2.0_beta-12。`fc-list :charset=<码点>`枚举实际注册字形：四个基础汉字均由文泉驿覆盖，U+20DE由Adwaita Sans与DejaVu Math TeX Gyre覆盖，Noto Color Emoji已注册并覆盖U+1F4E2及U+20E3。已有字体均未同时覆盖“基础汉字+U+20DE”，而“拉丁字母A+U+20DE”有Adwaita及DejaVu Math覆盖；`fc-match`对汉字与组合符号的联合请求返回缺少该组合符号的文泉驿，因此不能把匹配成功误当字形齐全。

初次检查排除Emoji字体未安装以及该符号在所有注册字体中完全缺失；当时覆盖存在组合层面的缺口，但不能单凭没有同一字体覆盖全部码点就定位微信为何全为方框。[Qt5.15公共字体回退源码](https://raw.githubusercontent.com/qt/qtbase/5.15/src/gui/text/qfontengine.cpp)包含逐字符查找其它字体的路径，说明跨字体渲染能力还取决于应用选择的引擎及排版方式。初次诊断未对运行中的微信注入、挂接或读取文字排版内部状态，也未完成替换字体因果对照；不宣称随意添加符号字体即可修复。随后用户要求扩展初始字体，已补齐同字体覆盖并部署，原昵称仍待视觉复验，I04现为待验证，见[供给与实际验证范围](#扩展初始中文与符号字体供给)。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持当前设备字体与权限 | Guest已能枚举所需单个码点 |
| PRoot | 不改：不对字符或应用增加特判 | 普通UID字体枚举与匹配成功 |
| Linux公共环境 | 待查：验证同字体覆盖组合的回退候选 | 当前汉字与组合符号分属不同字体 |
| 共享平台 | 不改：当前无GPU或Surface改动依据 | 普通文字与图片正常，仅该文本成框 |
| 应用自身 | 待查：核对实际字体选择与组合排版 | 单字形存在仍整段缺字，尚无内部证据 |

初次只读诊断没有改变字体资产、系统字体优先级或微信入口。设备自有检查脚本、结果、日志及传输暂存已精确删除，采集器已清设备截图缓存；本地私有PNG检查后删除，只保留无昵称、群内容及聊天正文的补齐前字体记录tmp/wechat-font/expanded/before-font-coverage.json。该次用户窗口与登录保持；后续字体部署和重启范围独立记录。

### 主窗口缩小留空

2026-10-14用户报告正常打开主窗口即异常。本轮复用唯一现存窗口，PixelCopy为1100×800，实际内容只占左侧中部小块，其余透明/空白，不记录聊天正文。窗口初始Surface2151×1210，随后自然尺寸与实际Surface变为1100×800；原生首帧上传统计10410840字节恰为2151×1210×4，后续3520000字节为1100×800×4，L0路径。截图SHA-256为`d145486f32138cdf866f3aa8f7b237941c10f712319e5699d325529f510d8308`，私有图像检查后删除。

修复前共享renderer仅在显式resize移除FBO；SurfaceReady重新attach改变实际目标尺寸却保留旧FBO，render_tree又只检查缓存是否存在。临时Surface上首帧创建的2151×1210纹理可被1100×800后续帧继续复用，绘制投影与最终纹理采样尺寸不一致。已在每帧渲染边界核对缓存纹理实际尺寸与目标尺寸，不一致才重建；相同尺寸继续复用。此改动属于共享目标缓存生命周期，不更改微信倍率或损伤上传策略；下述像素检查仅覆盖当次正常入口和尺寸变化。用户随后报告无变化，不能将缓存校验视为两种故障的已证因果，主窗问题I03与文章问题I02均保持处理中。

主窗图形共享对象元数据可读，直接读取FD内容被宿主拒绝，未扩大权限或读取用户数据库。此入口失败不证明源图损坏，也不能代替应用内渲染边界检查。

2026-10-15前次缓存校验Debug APK SHA-256为`02534b339ea3303930fdd8fb59b1add924d8a2666ae9f6855fc49409baba3483`，客户端清单仍为1.0.32，供给仍为wechat-center-20261014-r2；同签更新保留数据，无清除/重装rootfs。正常应用中心入口初次因本地目录服务离线失败，恢复目录、HTTPS文件服务及ADB反向端口后仅补一次打开，成功进入中文登录窗并以现有账号进入主界面；未更换账号或读取数据库。

主界面最终1098×800，实际Surface布局完整，无此前缩小留空。渲染日志分别记录临时目标2151×1210与收敛目标1098×800的FBO分配，截图SHA-256为`d39fa5ce9a7356c7ce03e3ccdb2839719f3f8faabb007bc30c875512db937789`，点击进入原公开链接所在列表后布局仍完整；所有主窗私有PNG检查后删除。本次结果证明该构建的正常入口及尺寸收敛正确，不将缓存校验单独视为公众号花屏的已证因果。

共享检查仅创建一个checker窗口，在1920×1080与1143×800两种实际Surface尺寸取证，分别1947和840个方格中心采样点与已知RGBA完全一致，零错色/错位。图片SHA-256分别为`517f5ed372c527fe8131f0677f24bf31d0ce7a703478998bf362f69714c19447`与`27fcd6613db2d032f0ab2c2c6681a166cbda3d8afa6336b3ac705aad863a747d`。当前容器丢失入口触发正常关闭，窗口与Guest均退出；没有完成恢复，不能据此标记Surface重建通过。仅关闭本轮自建测试窗口，所有临时可见性覆盖已解除。

从微信内打开用户原公开文章链接一次，独立文章窗口1143×1105，静态和一次16脉冲短滚动截图均正常。渲染日志显示临时2151×1210纹理随实际尺寸切换为1143×1105；截图SHA-256为`fb8d41a5a93d39ba8a935ec1743463ac7808941a32fee487c1a494ad5cb928b4`和`4f4d6565a56e180e7a136588010c1b95521a407737ab46a9b6b8efe82291818d`。本页主要为大幅图文，未捕获用户新报告的打开瞬间异常；不能用单次正常采样关闭文章花屏问题。保留微信及文章窗口供用户复现，未发送消息或改动账号数据。完整矩阵0次，未验证头显最终合成、Surface恢复与Android Release。

## Chromium启动耗时分段诊断

2026-10-14，用户报告点击应用中心Chromium或点击超链接后等待出窗很久，要求区分应用启动、设备容器延迟与定时开窗。本轮只分析并采样，不修改运行代码、启动参数、PRoot、GPU、应用供给或设备系统设置；Debug客户端现场为1.0.29、Chromium实际安装153.0.8010.36-5，PRoot会话已RUNNING约160秒，浏览器首次启动前没有存量Chromium窗口，PulseAudio尚未在本会话注册。完整矩阵0次，正常app_center_open入口1轮，确认链接来源后补1轮浏览器未运行时的xdg-open及同窗口的已运行转交/直接调用对照；两组串行、最大1个自建窗口，不重启或关闭用户窗口。

下表从同一设备日志的事件时间计算；零点为ADB诊断请求前取得的设备时间，入口首段包括ADB调度，不能视为精确手柄点击计时。Surface轮询直到12.37秒才观察到目标，这包含采样工具开销；真正Host首帧由frame_presented日志定位在9.407秒，不能用轮询完成时间夸大产品延迟。

| 事件 | 相对请求秒数 | 说明 |
|---|---:|---|
| 音频启动命令发送 | 1.172 | 之前有入口解析与离线环境准备；各项占比未细分 |
| 音频等待结束 | 4.173 | 常驻命令等待Exit，精确3000ms后TimedOut |
| Chromium启动命令发送 | 4.180 | 在音频等待后才执行 |
| Wayland顶层角色创建 | 7.082 | 尚无首块图像，不能称窗口内容已就绪 |
| 首次图像提交触发容器请求 | 9.219～9.220 | native container_size_requested与Host请求相邻 |
| 容器打开调用返回 | 9.260 | open请求span约38ms；不等同头显最终合成 |
| Android Surface创建/attach | 9.369～9.370 | 首次图像后约150ms |
| Host首帧呈现 | 9.407 | 首次图像后约187ms |

事实：Chromium命令已发出后约2.90秒创建Wayland顶层角色，再约2.14秒提交可呈现图像；应用命令至首图合计约5.04秒。此时序支持延迟主要在前置音频与应用初始化，未显示拿到可呈现图像后又长时间等待设备容器。不能据此拆出PRoot、动态链接、字体/资源读取、浏览器服务或软件渲染的成本，也不能宣称5秒不可优化。本轮是已有会话内的新浏览器进程，不是清系统文件缓存的冷启动基准，没有P50/P95或重启首会话统计。采样后Android宿主PID发生变化且测试窗口消失，PixelCopy未取得该目标；未重开凑截图，窗口内容、头显出窗时刻和最终合成未直接目视证明。已有首帧/Surface日志属于对应证据，不能代替最终像素。

代码责任链为StoreController.open→resolveInstalledLauncher→prepareStoreLaunch→GuestAppLauncher→RuntimeSupervisor；首次开窗来自wayland-core handlers.rs的真实buffer commit→on_window_request→CompositorHost主线程post→SpatialWindowHost.openLinuxWindow，无定时开窗。当前等待首图是为了应用自然尺寸、父子关系及首次配置，并非等待整个浏览器或网页加载完成。自然尺寸调整后的500ms settle只约束后续resize处理，不延后此处容器请求；SpatialWindowHost的postDelayed用于已有容器恢复，非首次启动。

GuestAppLauncher的launchArgvResult统一等命令Exit最多3000ms，超时不杀进程；ensureAudioSidecar先同步调用此接口，PulseAudio使用--daemonize=no，因此首次音频启动会占用3秒前置预算。已注册音频时直接返回，本项不是每次点击都必然发生；服务真实就绪时间尚未测量，优化节省量不能直接承诺完整3秒。Chromium自身同样等Exit3秒，但窗口事件独立派发，此等待主要控制请求反馈和starting状态，不额外串联在首帧后。当前Started仅证明fork取得PID，并非exec成功或Pulse socket可用，不能直接以Started取代实际服务就绪验证。

每次应用中心点击重新刷新本地desktop/包目录，ensureProvisioned也重复读取APK中的guest程序字节并与安装目标全量比较，检查应用默认配置和marker；已存在的keyring与GPU marker只是本地检查，本轮没有下载、重装或密钥初始化记录。重复准备应按APK资产版本、rootfs版本和会话生命周期缓存，执行前仍验证实际入口身份及关键文件；不能跳过签名校验或把失效入口当成功。应用内部通过xdg-open或desktop Exec打开链接通常直接进入Guest默认浏览器，不经过StoreController的上述Host点击准备；同实例同profile能否复用、默认浏览器是否正确、是否丢失激活请求须核对实际链接来源。用户已确认链接来自Linux应用；实际xdg-mime查询http/https的默认处理器均为chromium.desktop。补测xdg-open调用已完成，下列对照不经过StoreController；从自有Guest脚本中的时间开始计算，排除Debug launcher准备脚本时的音频等待。仍未直接操作用户VS Code/QQ里的原链接，不能把音频3秒等待归为全部超链接慢的原因。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：本轮不调整固件或资源限制 | 首图到Host首帧约0.19秒，无多秒容器瓶颈证据 |
| PRoot | 待查：分离启动文件访问与系统调用跟踪成本 | 会话已运行，浏览器命令至首图约5秒 |
| Linux公共环境 | 修复：用实际音频服务就绪代替等待命令退出 | 首次音频前置精确等满3000ms，未实施 |
| 共享平台 | 修复：按版本和生命周期复用准备结果 | 每次点击重复目录刷新与程序字节比较，未实施 |
| 应用自身 | 待查：采集初始化与同实例转交的内部阶段 | 首图仍需约2秒，已运行直接转交也约2秒 |

Linux链接补测使用同一个浏览器配置和公开百度HTTPS测试地址，未操作用户页面或恢复提示。Debug客户端仍为1.0.29，正常产品环境的Guest脚本直接调用/usr/bin/xdg-open；浏览器未运行时，脚本调用至Wayland角色创建约3.406秒、首图提交约5.226秒、Surface约5.373秒、Host首帧约5.403秒。实际PixelCopy已查看，百度页面正常，右上角显示此前宿主重启留下的未正常关闭恢复提示，未点击恢复、清数据或更换profile。

浏览器已运行时再次xdg-open，同一windowId与peerPid保持，无新toplevel_created/container_open，脚本结束时原浏览器窗口仍存活；转交命令exit=0的实际Guest日志耗时约3.151秒，之后同窗帧更新约3.280秒。为了区分默认处理器查找与浏览器转交，再在同窗直接执行/usr/bin/chromium加同一公开URL，exit=0约2.014秒、随后帧约2.371秒，仍无新容器。两次是顺序单样本、环境负载未严格控制，因此只能支持默认应用路径和新浏览器调用本身都有成本，不把约1.14秒差值视为xdg查找的精确因果耗时或保证收益；Host frame_presented不直接证明具体网页已完成加载或头显焦点成功。Chromium调用诊断同时记录大量stack_trace_posix文件打开警告，初次还有GPU初始化退出错误，属于进一步归因候选，不能按错误数推导耗时占比或通过隐藏日志代替修复。

链接对照结束正常关闭唯一自建窗口，窗口清单确认无Chromium，最初xdg-open命令正常exit=0；精确移除14个自有查询/计时脚本与输出，没有清用户配置、浏览记录或系统缓存。冷/热链接元数据与清理回执保存在忽略目录，不保存用户URL或正文。本轮给出诊断与候选，不修改运行实现或宣称优化已通过复验。

优化优先级：先消除音频前置固定退出等待，保持失败可观测和音频能力；再按代次缓存重复离线准备，保持入口和维护互斥语义；最后在固定配置下对浏览器启动做有界CPU/文件访问归因。常驻预热浏览器可能降低重复链接的冷启成本，但占内存/CPU并改变进程寿命，尚未作为产品默认。提前显示占位只能改善等待反馈，不能缩短首帧计算；已按后续需求在真实首个空提交时实现旋转占位，并保留自然尺寸和明确父子关系，见[旋转占位](#linux窗口旋转占位与首帧切换)。

2026-10-14联网读取PICO官方中国大陆中文索引与生命周期页失败，全球中文及中国大陆英文索引也失败；全球英文[llms索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)可读，声明PICO OS6.1语料，实际目标设备为OS6.2。由索引进入生命周期与打开/关闭WindowContainer页面均不可读，本轮不宣称新的官方容器时序保证，不更改PICO接口；以上耗时依据真机日志和当前实现。忽略目录tmp/chromium-startup-20261014保存脱敏事件、版本和测量脚本，无页面正文、输入正文、链接参数或凭据。无Android Release验证，问题P6.3-010-I11保持待定位。

## 普通Arch桌面与空间窗口启动时序对照

2026-10-14按用户要求补充普通Arch Linux桌面基线，范围为原生Wayland应用在KDE Plasma/KWin和Sway中的映射时机，对照现有Debug1.0.29的Chromium153.0.8010.36-5启动证据。本轮仅阅读上游协议与实现并复用前次采样，没有新增设备窗口、改启动代码或构建APK；不是同硬件原生Arch速度测试，不能给出启动慢多少倍、净多多少毫秒或浏览器初始化5秒不可优化的结论。Arch发行版不单独决定窗口时机，桌面合成器与Wayland/X11路径须分别判断，不把此结论推广到X11窗口首次装饰或占位显示。

[Wayland官方xdg-shell协议镜像](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)规定：角色建立后先无buffer commit，收到并确认初次configure，之后提交buffer才满足mapped条件；映射允许显示，不保证当下可见。页面首次配置的宽高为0表示客户选择自然尺寸，并非本项目特殊等待。[KWin上游xdgshellwindow.cpp](https://raw.githubusercontent.com/KDE/kwin/master/src/xdgshellwindow.cpp)的handleCommit先核对isConfigured和surface buffer，再markAsMapped；[Sway上游xdg_shell.c](https://raw.githubusercontent.com/swaywm/sway/master/sway/desktop/xdg_shell.c)在map事件执行view_map，而非收到new_toplevel就把没有内容的窗口当作已显示。来源为访问当日上游main/master，实现对照不替代目标Arch已安装桌面版本与真实时延。官方GitLab协议入口不可读，使用协议仓库镜像；Arch Wiki的Wayland/PipeWire页被访问保护拦截，没有据其失败页面推断具体配置。

普通Arch Wayland可见内容的链为应用创建角色→初次配置/确认→应用绘制并提交首buffer→已有桌面合成器映射/绘制→输出。SpatialStudio在相同的首buffer条件之后，增加JNI上行→Android主线程→PICO容器打开→Activity/SurfaceView的Surface创建→JNI回传→Host EGL目标绑定/绘制→Android/PICO输出。普通桌面可以在收到角色时就建立窗口管理对象，这与实际内容可见是不同事件；该采样版本的SpatialStudio也在new_toplevel建立原生模型，但把PICO容器创建放在首buffer之后以取得自然尺寸和明确父子关系；后续已实现[旋转占位](#linux窗口旋转占位与首帧切换)，此处保留改动前的耗时基线。因此此前角色创建到首buffer约2秒是应用产图阶段，不能当作普通Wayland桌面已经显示而本项目额外扣住窗口的2秒。

| 阶段 | 普通Arch Wayland桌面 | 当前SpatialStudio | 优化判断 |
|---|---|---|---|
| 启动入口 | 桌面解析入口并启动进程 | 刷新包/desktop目录，重复离线文件核验 | 当前额外准备可按版本与代次复用 |
| 音频前置 | 音频由会话服务及客户端连接机制承担 | 首次音频等常驻命令Exit满3秒 | 退出等待不代表就绪，优先改实际就绪检查 |
| 进程初始化 | 原生系统调用、库/资源及图形初始化 | 额外PRoot跟踪，当前Chromium还有GPU失败回退 | 跟踪、资源和GPU成本尚未分开，不承诺倍数 |
| 可映射时机 | 初次配置确认且首buffer提交 | 同样等首buffer；不等网页加载完成 | 此门槛无凭空额外定时等待 |
| 首buffer之后 | 已有合成输出中映射并绘制 | 新建PICO/Android承载和Surface，再绑定绘制 | 当前约0.18～0.19秒整段，有并行准备候选 |
| 首窗尺寸收敛 | 首次配置与窗口管理规则决定，必要时再配置 | 自然尺寸首buffer后可能按空间预算追加resize configure | 评估更早传递建议边界，尊重客户尺寸与父子契约 |

前次普通入口首buffer到Surface约150ms、到Host首帧187ms，Linux链接入口对应147/177ms；这是当前链路整段实测，不是与普通Arch相减后的净差值，也不是PICO最终头显显示时延。典型桌面会使用已有显示输出，不需为每个Linux顶层窗另行创建Android Activity/SurfaceView，因此当前首次出图有真实新增串行承载步骤。若合法的非可见准备接口及稳定尺寸/父关系允许，可评估把容器/Surface部分准备与应用绘制并行；目前尚未证明PICO该准备方式，不能默认开启空窗、复用错误尺寸或破坏窗口身份来获得提前出窗。

另一个候选是首窗预算更早沟通：协议configure_bounds允许在初次configure之前发送建议边界，仍由应用选择适合的自然尺寸；当前new_toplevel的state.size=None，首buffer决定目标，超预算时send_resize_configure可能多一次布局和绘制。它不是每个首窗必然额外握手，也不阻止已有首buffer绘制；本次日志未量化其单独成本。只有核对Chromium/GTK实际消费及固定/父子窗行为后才决定实现，不能直接把所有首窗强行改固定大小。

目前优化顺序仍是音频固定退出等待、重复准备与链接转交、浏览器首buffer生成成本；约0.18秒的宿主承载优化属于较小项。若要比较一般Arch的绝对秒数，应使用真实原生Arch桌面，记录桌面/协议、CPU/GPU、浏览器版本与构建、配置/扩展、缓存冷热及同一测试地址，分别测角色创建、首buffer和实际呈现；本地WSLg/PRoot模拟器、跨架构浏览器或与头显不同硬件不能作为同条件净成本证明。问题P6.3-010-I11仍待定位，优化尚未实施。


## Linux窗口旋转占位与首帧切换

2026-10-14～15按用户要求实现无文字旋转占位，使用PICO Swan、Android16/API36、PICO OS6.2.0与Debug客户端清单1.0.32。保留单PRoot会话、单Smithay及既有GPU主路径；正常Chromium仍为153.0.8010.36-5，未改变其启动参数、个人配置或应用供给。占位只改善应用建立窗口后的等待反馈，不消除音频前置等待、PRoot或浏览器初始化成本，P6.3-010-I11继续待定位。已运行浏览器接收链接而未创建新toplevel时，不另建占位。

实现依据[Wayland官方xdg-shell协议镜像](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)：首个空commit可确认真实xdg_toplevel已开始配置，初次configure后客户确认并提交真实buffer才满足映射条件。窗口角色刚建立时app_id、标题、parent仍可能随后声明，因此以首个空提交请求占位，而非在点击入口或角色建立瞬间猜测未来窗口。占位是Host的等待界面，不向Guest提交假buffer，也不把它标作已映射。此前读取PICO中国大陆中文索引失败，全球中文/中国大陆英文回退也失败；全球英文[llms索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)声明OS6.1语料，直接容器/生命周期页面未能读取。本次复用既有open/resize/自定义Activity接口，以OS6.2真机验证行为，不宣称新增官方时序保证。

wayland-core在真实root的首个空提交经on_window_request(preparing=true)打开容器；已声明parent的窗口继续在父树内合成，不创建独立占位。Android LinuxLoadingView在原内容区域绘制深色圆角背景和浅色旋转弧，无“加载中”文字，动画只负责绘制。首buffer取得自然geometry及min/max后用同一WindowId和presentationRevision更新尺寸与约束，不关闭重开容器。应用等待或退出遵循原角色/关闭状态机，无定时模拟完成；诊断探针的10秒延迟仅用于稳定观察，未进入产品启动路径。

真实内容成功交换到当前Android Surface后，Native经独立onWindowFrameSubmitted传WindowId、不透明SurfaceHandle和presentationRevision；CompositorHost在主线程核对现存handle，再由WindowContainerRegistry核对generation/revision置contentReady。Activity根据该状态隐藏动画，同一窗口呈现真实Linux画面；Surface丢失和重建复位等待，旧端点回执不能使新端点提前完成。清屏、readback、容器OPEN与固定超时均不能代替真实首帧。Debug默认capture-window仍读取Linux Surface；新增显式capture-window-ui用Android Window PixelCopy读取等待UI，两种来源独立标记，依据[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)与[SurfaceView](https://developer.android.com/reference/android/view/SurfaceView)，不可把UI截图当作Linux像素，也不可把任一截图当作PICO最终光学合成。

初验发现临时1712×963目标切到1920×1080时，逻辑尺寸已等于新尺寸，handle_window_resize提前返回导致EGL仍持有旧尺寸；现将物理目标resize与逻辑configure去重分开，首个临时Surface不反向配置客户自然尺寸。另一路并行工作补齐FBO实际尺寸校验，最终构建包含该公共修复。回归又发现客户紧接首帧从1600×900增长到1920×1080时，较早排队的自然尺寸覆盖了后来的resize；现统一在主线程按回调顺序更新/派发/清理pendingClientResizes，保留最新请求。两项均属于公共尺寸与异步请求语义，不按应用名称特判。

2026-10-14的Debug制品SHA256为2e3334396268a61cdf852221f5eaa1de639d2d9bb85cd23b809cc2b28ee527d3。该版本受控loading用例实际Android UI两帧可见不同弧角、无文字；同一WindowId从contentReady=false切至true，Linux Surface为1920×1080且四象限交界精确位于960/540，无比例失真；Activity重建后同窗恢复真实内容。loading-exit用例在未提交buffer时销毁角色，占位自动消失，窗口清单确认无残留。Chromium经应用中心正常入口实际1971×1378 Surface可见新标签页，等待UI在就绪后完全透明；保留原浏览器恢复提示，未恢复旧标签或清profile。该制品的证据不冒充后续版本全部复验。

2026-10-15回归基线制品02534b339ea3303930fdd8fb59b1add924d8a2666ae9f6855fc49409baba3483（同清单1.0.32，包含上述FBO修复）方向hash/像素、两轮全屏状态ack及前后Surface一致通过；自主几何测试确实检测到请求覆盖错误，立即停止矩阵并保留失败，不按原配置重复运行。修正后最终Debug制品SHA256为a4a2cb6a39b261002cae1c190f3b9cfe3c248d13c4cf686ab0908e71de5a6ba2，该构建含请求排序修复；安装后被并行微信会话的诊断Debug替换，因此不冒充已在a4a2制品完成全部动态复验。

后续复用并行微信会话的138793e1118d461ba68f84d511efd0638fb45964d6927aa2f8ed7820c47441b3诊断Debug，该版本包含同一占位与请求排序修正，另含显式按目标arm的临时shm源对照；本轮不设置该诊断标记、不覆盖安装或操作微信窗口。当前138793诊断Debug的loading用例再次取得两帧不同旋转弧、1920×1080四象限自然尺寸及同窗重建恢复；loading-exit在首buffer前退出后无残留，两项起止APK摘要一致，保留两个微信窗口；自主geometry resize与无反馈循环、单进程双顶层、显式parent单容器、popup真实像素变化/外点关闭、subsurface层级、stubborn显式强退及单轮多窗开闭全部通过。方向/全屏复用02534b基线证据，未在当前诊断版重复完整矩阵，不宣称同一最终制品完整smoke全绿。晚到父关系另以必要的三个测试顶层顺序完成设父、换父、清父、再设父和销毁，端点数量按3→2→2→3→2→2收敛；清父后保留相同WindowId/Guest，真实帧使重新独立的窗口退出占位，关闭后无残留。该小几何探针的640×360 Surface中，300×200圆角以外仍有buffer颜色；最小平面内的几何裁剪保持P6-007待核对，本项只通过端点/首帧状态，未宣称该截图的全部裁剪正确。

Chromium最终通过应用中心正常打开，真实app_id为chromium-browser，Surface1971×1378、contentReady=true；同一WindowId仅一次container_opened，约2.01秒后收到隐藏等待UI的事件，此数仅为单次开窗至内容回执间隔，不等于全启动耗时或保证收益。测试脚本原按chromium精确匹配而未找到目标，读取实际窗口身份后复用原窗完成检查，未重启重开。实际Surface浏览器控件截图已查看，完整页面仅在内存采样、不保留页面正文，随后正常关闭自建窗口。

主机检查：Rust格式及可在Host运行的workspace测试通过，保留一项原有ignored；Android合成器模块9项、窗口模块67项通过（含3项contentReady代次/关闭/重建测试），JNI导出、Debug构建及模块依赖检查通过。设备更新均同Debug签名覆盖安装，无卸载或清数据，rootfs/home保留；前次微信主入口恢复通过；本次更新后的恢复请求又被并行会话换装中断，当前微信窗口由该会话继续排查，不承诺文章子窗口的现场恢复。Release未安排，头显最终合成及实体操作体验仍开放。忽略目录tmp/window-loading-20261014保留本次有界测试报告、脱敏事件与像素，设备端本次截图/查询缓存按请求清理；只关闭本轮测试窗口。


## Codex官方桌面应用兼容核验

2026-10-15，PICO Swan、Android16/API36，固件增量20261013025840，现有Debug APK、Arch Linux ARM 20260815、单PRoot与Smithay运行域。官方Linux桌面应用当前名为ChatGPT并包含Codex，ARM64 Deb版本26.1007.71326；固定来源、下载hash、主ELF及新增libusb依赖见[配方版本锁](../../AppCenterServer/apps/codex/versions/26.1007.71326-2.json)。官方[Linux桌面说明](https://learn.chatgpt.com/docs/linux/linux-app)明确支持ARM64与Arch，原生Wayland仍为实验性支持；这些上游支持不等于Android普通应用UID可用。

### 实际启动与命令隔离

完整官方资源树在独立临时目录经现有Debug的结构化LAUNCH_ARGV入口、Guest uid1000启动，参数为原生Wayland及独立临时用户目录。主进程约501毫秒后以信号5退出，明确报`No usable sandbox!`，并有DRM枚举权限拒绝；未产生可供核验的应用画面。先前精简夹具只报告缺少Electron应用资源，已补齐后才得到上述有效启动结论，不能将精简夹具结果作为兼容判断。

独立执行包内`codex sandbox linux -- /usr/bin/true`，返回`error building bubblewrap command: cannot establish app-server socket mount isolation`，未执行目标空操作。该错误证明此版本的命令隔离准备失败，尚未定位其具体调用及根因，不将其单独解释为内核未编译某能力。官方[沙箱说明](https://learn.chatgpt.com/docs/sandboxing?surface=app)要求Linux bubblewrap或具备非特权user namespace的辅助程序；[已有宿主隔离核验](application-compatibility-audit.md#底层对照与可解决性)来自先前固件，应区分证据版本。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留真实权限边界，原图形配置受限 | 原程序明确报沙箱不可用，已有运行域未提供相应隔离 |
| PRoot | 不改：不伪造namespace或setuid成功 | 路径和身份虚拟化不能授予宿主内核权限 |
| Linux公共环境 | 不改：保留原命令链接及签名依赖 | 原主程序已运行至图形沙箱检查 |
| 共享平台 | 不改：现有证据不指向窗口或输入错误 | 失败发生于出窗之前，未取得Surface |
| 应用自身 | 修复：按接受范围仅关闭本应用图形沙箱 | 用户已接受，图形启动不代表命令隔离恢复 |

### 当前交付边界

[配方](../../AppCenterServer/apps/codex/app.json)保持原程序、现有chatgpt命令链接及原生Wayland，仅按2026-10-15用户明确授权在图形入口关闭Electron沙箱，Codex命令保护保持；[客户端清单1.0.33](../../AppCenterServer/apps/client-versions/1.0.33.json)新增一个开发分类入口，名称为“ChatGPT”，unverified，使用说明为空。本地testing供给codex-center-20261015-r1包含375固定包、20下载入口及18完整合集，全体签名、依赖、基线与成员校验通过，细节见[供给核验](../../AppCenterServer/docs/codex-validation.md)。

最终Debug构建、模块依赖检查、应用模块99项与目录模块84项测试通过；同签名覆盖安装、API36/arm64/Debug入口及rootfs基础检查通过，dataReset=false，未清rootfs、home或已装应用。应用中心真实下载1052519430字节合集并完成签名安装，实际软件包26.1007.71326-2；安装状态、开发分类、APK收录身份及512×512图标核对通过。正常产品入口实际出窗，早期仅显示加载标志，随后现有同一窗口进入登录页；登录页PixelCopy为1363×950、SHA-256为`4d4242a7bb3228d04562ef286d2137571a03afb04303267f9c24d88def2ca274`。早期账号路由查询超时不再作为持续启动阻塞，未证明其最初超时原因。

### 登录按钮与默认浏览器

用户报告点击登录未跳转；当前Guest uid1000中，HTTP、HTTPS和默认网页浏览器查询均意外返回chatgpt.desktop。有效用户HOME为独立绑定的files/linux/home，其mimeapps.list仅显式设置codex回跳，缺少网页默认项；官方desktop又声明HTTP/HTTPS处理能力，未配置默认浏览器时回退选中ChatGPT自身。外部登录链接因此重新启动未带应用中心图形参数的原始入口，日志再次出现沙箱不可用。既有Chromium脚本与配方摘要一致，已具备被接受的Wayland及图形参数，本次无需改浏览器程序或增加保护降级。XDG默认选择规则见[默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)。

当前用户执行`xdg-settings set default-web-browser chromium.desktop`成功，随后HTTP与HTTPS默认均为chromium.desktop，codex回跳仍为chatgpt.desktop。此项是当前用户的持久配置修复，未修改公共rootfs默认值，未证明新建空HOME的浏览器选择。修复后在当前登录界面点击一次Continue to sign in，既有Chromium窗口新增认证标签，实际PixelCopy确认请求已到达OpenAI认证服务。1971×1378截图SHA-256为`7b40c04e6ab96c54ad9f2119da5f2491d3b5e00bddae5ee41154e49491a501b1`；页面返回`unsupported_country_region_territory`及`Country, region, or territory not supported`。浏览器未打开的问题已解决；当前认证受服务区域限制，未完成账号登录或回跳，不把网络策略拒绝当作应用启动故障。本文不记录认证链接参数或凭据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留现有Android权限和网络边界 | 浏览器已收到认证服务的明确响应 |
| PRoot | 不改：保持现有路径与进程语义 | 标准默认浏览器查询和设置成功 |
| Linux公共环境 | 修复：当前用户网页默认设为Chromium | 原默认误选ChatGPT，修复后按钮实际跳转 |
| 共享平台 | 不改：保持正常窗口与输入路径 | 同一窗口点击后认证标签正常显示 |
| 应用自身 | 不改：保持官方认证和回跳处理 | 当前剩余失败由认证服务明确返回 |

本轮最小原配置启动及命令隔离检查各一次，按接受配置正常入口启动一次，登录修复后单次点击复验，复用用户现有Codex和Chromium窗口，未运行完整矩阵或关闭用户窗口。临时原程序、诊断目录与传输文件按精确路径清理；固定来源、构建回执及脱敏证据保留在忽略的应用workspace和项目tmp。登录完成、本地项目修改、命令隔离、GPU、头显与管理员审核仍未验证，Android Release不在本轮范围；不扩大为关闭Codex命令保护。

## 浏览器安装后的默认关联与设置页切换

2026-10-15，PICO Swan、Android16/API36，固件增量20261013025840、Arch Linux ARM20260815，保持单PRoot与Smithay。用户要求当前及未来浏览器安装包自带缺省默认浏览器初始化，并允许浏览器设置页重新选择。当前最终供给Chromium153.0.8010.36-7、Firefox157.0.1-4、客户端1.0.35；供给、输入锁及规则见[安装后策略](../../AppCenterServer/docs/browser-defaults-validation.md)。两款主ELF与既有版本一致，未扩大既有内部沙箱降级。

### 安装身份与明确默认项

两款新包携带各自的标准PostTransaction钩子，公共算法检查XDG明确默认项，缺省才初始化，不把临时回退到ChatGPT当作用户选择。HTTP、HTTPS与HTML已有有效项保留，仅补缺；专用协议不改。Chromium包装设置CHROME_DESKTOP=chromium.desktop，修正上游chromium-browser.desktop与实际Arch入口不一致，依据为[匹配版本源码](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/common/channel_info_posix.cc)。

Debug1.0.34的真实签名升级完成，两款版本6/3及两个ALPM钩子执行记录均核实，当前用户Chrome默认保持；但独立复验发现钩子按UID反查先命中Arch的alarm账户，错误HOME写入失败。此前只检查切换后UID1000，不能证明用户和HOME正确。修订7/4改为按spatialdesktop查询并核对UID1000、/home/spatialdesktop，再runuser执行；修复源码的真机root入口返回preserved，实际桌面用户Firefox选择保持。最终Debug1.0.35已完成真实签名升级，实际版本为7/4；两项ALPM安装后钩子执行记录已取得。复验实际已安装的两个root入口均返回preserved及成功终态，用户名、UID与HOME为spatialdesktop:1000:/home/spatialdesktop，原Chrome默认与codex关联保留。

### 功能与原生改选

Arch构建域10项检查通过，使用真实xdg-utils覆盖空默认、已有选择、部分配置、失效入口、系统默认、GIO关联和手动改选后的保留；包内钩子生成与锁定亦通过。设备独立配置中，Chromium和Firefox各自初始化HTTP/HTTPS/HTML成功；随后调用另一款规则仍保留原选择，codex专用关联不变。普通用户配置检查与root安装入口分别取证，不互相替代。

Debug1.0.34正常入口取得Firefox画面；用户开始使用该窗口后予以保留。独立Firefox临时profile打开设置页，实际点击Make default后，桌面用户三项默认均变为firefox.desktop。设置页前后1600×1215 PixelCopy SHA-256分别为`e5d10d89259e75e80cabf0b80c07b04dfacc7505e176ba8f03e5f7143968fb68`与`c1ec3cd318e71bb97366e20e5c06237531d69d0783111d348f201faf06580c67`。临时窗口已正常关闭，图形检查期间保留用户正在使用的原窗口；后续必要Debug覆盖重启会话，HOME及个人资料保留。

Chromium独立配置取得正常画面及原生设置页，随后当前全部窗口Surface暂不可用，按钮目视操作停止。改用Chromium自身make-default-browser入口，返回0，HTTP/HTTPS/HTML实际恢复为chromium.desktop，codex仍为chatgpt.desktop；原生入口直接调用SetAsDefaultBrowser，依据为[同版本实现](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/browser/chrome_browser_main.cc)。此项证明原生设置默认动作，不能写成Chromium按钮目视验收；最终修订的主程序与包装相同，安装路径另行验证。

最终本地供给browser-defaults-20261015-r2包含375固定包、20下载入口及18完整合集；全体公开合集的签名、整体/成员、数据库与基线核验通过，目录与文件服务均ready=true。Debug1.0.35构建、模块依赖及183项应用/目录测试通过，同签名覆盖dataReset=false，rootfs20260815与HOME保留；原生设置动作证据来自相同主ELF及包装的1.0.34，最终安装策略在1.0.35单独复验。最终已安装版本的两款空配置初始化与交叉保留再次通过；临时profile、脚本与本轮查询缓存已精确清理。Chromium按钮目视仍未完成，Android Release与完整GPU/媒体矩阵不在范围。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：沿用当前UID与权限 | 标准用户默认配置可正常读写 |
| PRoot | 不改：保留原进程和路径语义 | 按明确桌面用户切换已实际通过 |
| Linux公共环境 | 修复：包内仅补缺，并使用正确桌面HOME | 原始alarm与桌面用户共享UID1000 |
| 共享平台 | 不改：沿用统一签名包事务 | 包内标准安装后钩子承担安装策略 |
| 应用自身 | 修复：Chromium声明实际desktop身份 | 原生设置动作已选中正确入口 |

## DeepSeek Harness官方源码桌面端接入

2026-10-15，目标固件20261013025840、Android API36、arm64-v8a，使用Debug1.0.37及deepseek-harness-20261015-r2本地testing供给；同签名覆盖安装dataReset=false，rootfs20260815与Linux home保留。固定官方0.2.1-alpha.3源码适配包0.2.1.alpha3-2完成376固定包、21下载入口、19完整合集核验，应用中心真实签名更新及全部22项通过；183项客户端单测和模块边界检查通过，当前应用保持unverified。

原开启图形沙箱的入口和标准4755权限对照均在辅助程序归属检查阶段退出；普通Guest中的文件uid1000无法提供真实root归属，对照结束恢复0755。用户随后授权现有及未来应用有沙箱开关、且开启无法正常使用时使用关闭参数，无需逐款确认；修订2据此固定--no-sandbox及Wayland参数，应用中心与包内desktop统一经过专属启动器。原图形隔离仍受限，未伪造能力。

最终正常应用中心入口实际显示750×958中文欢迎页，应用名称为DeepSeek Harness；添加API Key进入配置页，空输入时保存禁用，返回登录入口可见。欢迎页实际Surface SHA-256为4c0d01cd5fd86683b87493777b0d991df8bdb063d4e21b9764f4a996b00ee4c4，配置页为7da1d1b44da3c2675196dff487a30a69e61df4b14e7da55d6715ccd355c2d49a。未输入或读取凭据，登录、模型请求及实际智能体任务未验证。

普通Guest uid1000下，Node24.21.0、Koffi及node-pty模块加载通过；捆绑Python3.12.14、NumPy2.3.5和Pandas3.0.1导入及数值运算通过。修订2将运行时移出虚拟ASAR路径，官方模块默认路径的隔离探测返回full，原ENOTDIR路径错误已解决；这不代表命令执行已通过。

按上游只读与工作区写入配置分别启动shell，均返回125和exec failed: Permission denied；相同UID不经隔离启动器的同一shell返回0。未执行到文件操作，未证明读写边界通过；实际拒绝位置待定位，不能据此认定内核没有Landlock。PRoot加载器来自APK原生库目录，其与授权路径的兼容关系仅是待核实方向。完整来源、签名和分层建议见[适配记录](../../AppCenterServer/docs/deepseek-harness-validation.md)。

ChatGPT名称修订3保持，当前已安装版本26.1007.71326-3；修订3与修订2的4128个非.PKGINFO成员类型、权限、链接及摘要一致，仅更正名称和包元信息。本轮未重测ChatGPT登录及任务。

原带沙箱入口及权限对照各一次；本轮两次误用前台服务调用触发Android超时，crash日志明确为ForegroundServiceDidNotStartInTimeException，修正为项目既有普通startservice后完成参数检查一次及最终正常入口一次。诊断调用错误导致过宿主退出，未作为应用故障修复或能力结论。窗口串行取证，自有检查窗口和临时目录已清理，用户profile保留；头显目视、完整GPU矩阵及Android Release不在本轮范围。

### 主页面连接状态反复切换

2026-10-15，修订2及Debug1.0.37下，用户报告左下角连接状态循环；固定源码确认该提示对应界面与本地后台的Connection状态。稳定后台上30秒观察有30次WebSocket异常关闭，码1006、无关闭原因，约每2000毫秒成对发生。短时底层观察进一步记录EFAULT，没有应用主动终止或WebSocket协议错误。

独立普通Guest对照使用同一Electron内嵌Node24.21.0：本地连接单写2字节、合并写2字节与1字节分别成功收到2和3字节，合并写2字节与空Buffer报EFAULT，Node错误字段syscall=write。同版ws空载荷Ping同样失败，1字节Ping收到Pong。结合上游每2000毫秒的空载荷心跳实现，确认空缓冲写入失败导致连接关闭与自动重连；尚无内核调用追踪，Electron/Node、PRoot与宿主的责任边界待定位，当前安装包未修复。完整对照与分层建议见[连接诊断](../../AppCenterServer/docs/deepseek-harness-validation.md#主页面本地连接反复重连)。

原窗口采样被一次APK覆盖更新中断，该事件晚于用户报告；之后正常入口补充一次取证。一次错误字段诊断脚本的变量引用错误另外导致后台退出，已停止该诊断并恢复正常入口，新后台运行已确认。检查器已关闭，自有测试进程与设备临时目录清理；未读取凭据、消息或用户画面，未修改供给或启动参数。图形沙箱与受保护命令结论保持独立，本轮未构建安装APK或执行Android Release。

### 空WebSocket帧发送修复与复验

2026-10-15，修订3及Debug客户端1.0.38采用与原供给一致的冻结Linux基线，实际覆盖安装dataReset=false，rootfs20260815、Linux home及用户配置保留。应用中心执行0.2.1.alpha3-2至0.2.1.alpha3-3签名升级，结果Completed且重建索引成功；实际包数据库及已安装壳归档摘要核对通过。供给deepseek-harness-20261015-r3的376包、19完整合集和21入口核验通过，公开目录SHA-256为19474e0cbde1bb9a81f710ae6d1f408ccd7588e8ed29c17c72b30a220ff2851b；原32批次保留，扩容后实际服务加载33批次。

修复覆盖后台ws8.22.0及桌面壳ws8.21.3，空载荷只发送完整帧头，保留空消息、Ping/Pong和Close的协议字节与回调；不改变两秒心跳、超时检测、认证或命令保护。两份依赖各20组协议检查、31项配方检查、20项服务检查及183项客户端单测通过，最终壳归档和生产运行时完整性均核验通过；来源、固定摘要和打包目录处理见[修订3记录](../../AppCenterServer/docs/deepseek-harness-validation.md#修订3空帧发送修复)。

正常应用中心入口打开原工作区，窗口一次；后台同一PID上只读观察60秒，2条连接保持存活，58次Pong、0次关闭、0次底层错误。独立真实双向空Ping/Pong、双方各两条空消息及空Close均通过；关闭码1005表示正常未携带状态码，未见1006或EFAULT。图形启动器实际保留--no-sandbox，原反复重连问题已解决，命令权限问题和应用审核仍开放。

设备恢复前台后取得1600×1025有效Surface；实际左下角区域没有重连提示，稳定连接时上游隐藏指示。PixelCopy原图SHA-256为c1609d32c932a401f18efebccfc4fd441053eaec39ef8a3a397b6a7cce928d87，仅核对状态区域，原图和临时区域图已删除。观察器、检查器端口、自有进程及设备临时目录已清理，用户应用保持打开；未读取凭据或网络正文。未扩展模型任务、完整GPU矩阵、头显目视或Android Release验证。

## Discord部分表情显示为空框

2026-10-15用户报告部分图标呈长方形空框，而相似图标在其它位置正常。本轮仅诊断当前已打开的Discord（Vesktop1.6.7-2）Debug窗口，不安装、不重启、不改变字体或启动参数；完整矩阵0次，新建图形窗口0个。一次PixelCopy取得2045×1148实际Surface，频道名及窗口内标题的部分Unicode表情为空框，铃铛、普通按钮图标、消息反应的彩色表情和图片正常；无整窗几何错位、分块花屏或裁切迹象。截图SHA-256为`57b9e2117cd5f53d899531eb72b49c0b4b265d8b18097cfb366bf7f2edcb390b`，不保留截图、频道名、用户资料或消息正文。

同一PRoot会话通过既有普通应用启动入口运行一次无窗口只读检查，实际UID1000；未读取Discord账户配置或聊天数据。Fontconfig2:2.18.3-2、DejaVu2.37+18+g9b5d1b2f-8、文泉驿0.2.0_beta-12已安装，另有Adwaita及Liberation字体。`fc-list :charset=<十六进制码点> --format='%{family}\n'`枚举全部注册字体，不以fc-match返回了某个字体就认定其包含字形。

| 字符 | 全部注册字体的覆盖结果 | 对照意义 |
|---|---|---|
| 📢 U+1F4E2 | 无 | 现场标题同字符为空框 |
| 👍 U+1F44D、💻 U+1F4BB、区域指示符 U+1F1E8 | 均无 | 当前字体覆盖存在公共缺口 |
| 🔔 U+1F514 | Adwaita Mono | 现场频道中的铃铛可以显示 |
| 😀 U+1F600 | DejaVu Sans | 部分普通字体包含少量表情 |
| ✔ U+2714 | 多个普通字体 | 符号支持随字形而异 |

`fc-list`无任何Emoji专用字体，`pacman -Q noto-fonts-emoji`确认该包未安装；`fc-match emoji`与sans-serif均回退到文泉驿微黑，不能提供上述缺失字形。`/etc/fonts/conf.d`已有34条标准规则，与此前VS Code缺失规则的故障不同。公共底座的`scripts/guest-base/build-in-wsl.sh`默认包清单只有DejaVu与文泉驿两项字体，未声明Emoji字体，和设备现状一致。Android字体不会因宿主能显示某表情而自动成为Guest Fontconfig的字体输入。

已确认的事实是字体供给缺口及现场缺字符号相符；最有依据的根因是文字位置缺少Emoji回退字体。消息反应中的彩色表情能显示，与Discord在这些位置使用独立图片资源的机制一致；本轮未附加渲染器调试器读取DOM，因此不把截图内每个正常表情都断言为已核验的img节点。没有证据表明SpatialStudio不支持该类图标或GPU拷贝遗漏特定字符；首次诊断未实施修复，随后补齐字体后的正常入口因果复验已通过，见下节。

Chromium的[Linux表情回退实现说明](https://chromium.googlesource.com/chromium/src.git/+/671511b00e2d6c374a3079c1c379d2d0dfad32fe%5E%21/)明确通过Fontconfig寻找可用Emoji字体，并警告将Emoji字体全局置顶可能改变数字等普通文字；[Noto Emoji官方说明](https://raw.githubusercontent.com/googlefonts/noto-emoji/main/README.md)提供Unicode彩色表情字体及Linux支持说明。建议在共享Linux字体供给补齐固定版本、签名及许可的Emoji字体，保留标准字体回退规则；同时处理存量环境升级和新环境底座，避免给Discord单独替换字符、覆盖CSS或禁用GPU。本轮未生成字体包、未部署此建议，也未证明所有彩色字体格式或所有应用都可用。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持现有权限和显示接口 | 当前Surface能显示文字、图标及彩色图片 |
| PRoot | 不改：不增加字符或应用特判 | 同UID字体枚举正常返回，缺少实际字形 |
| Linux公共环境 | 修复：共享字体供给补齐Emoji字体 | 无专用字体，多个缺字符号覆盖为空 |
| 共享平台 | 不改：当前不调整窗口或GPU链路 | 现象与缺字覆盖相符，无传输损坏证据 |
| 应用自身 | 不改：保留当前页面与入口 | 尚无应用资源或文字内容错误证据 |

已达到本轮分析停止线，用户窗口保持打开；设备临时脚本、传输文件和只读检查结果已精确删除，本地截图及含窗口标题的JSON已删除，只保留无用户正文的字体枚举和尺寸/hash摘要。初次诊断未清用户数据、未做字体补齐前后对照；后续修复与复验见下节，头显最终合成和Android Release仍不在本轮范围。

## 共享Emoji字体自动供给与复验

2026-10-15用户要求环境初始化自动获得Emoji字体。实现沿用APK离线基础环境供给：构建阶段自动下载并校验固定版本字体，设备新rootfs安装时写入，已有环境每次会话启动前检查并补齐；设备首次使用无需联网请求字体。独立APK管理目录不受旧冻结overlay覆盖，也不改pacman包拥有的字体文件或ALPM数据库，因此保留当前应用合集与签名基线，未重签或覆盖历史供给。

来源为Google官方[Noto Emoji v2.051](https://github.com/googlefonts/noto-emoji/releases/tag/v2.051)，commit`8998f5dd683424a73e2314a8c1f1e359c19e8742`，OFL-1.1；固定输入见`scripts/fonts/noto-color-emoji.json`。`NotoColorEmoji.ttf`为10673480字节，SHA-256为`72a635cb3d2f3524c51620cdde406b217204e8a6a06c6a096ff8ed4b5fd6e27b`；随附许可4301字节，SHA-256为`6a73f9541c2de74158c0e7cf6b0a58ef774f5a780bf191f2d7ec9cc53efe2bf2`。原始官方字体不做子集化、字形修改或格式转换。

Gradle preBuild调用`scripts/fetch-shared-fonts-linux.sh`及`scripts/fonts/prepare.py`，校验缓存或下载文件的固定大小和摘要后原子发布APK资源；有界重试三次，失败阻止构建。资源与许可一起进入APK。RootfsManager在新安装的provision中调用SharedFontProvisioner，RuntimeSupervisor在启动已有PRoot前调用同一实现，由app组合根注入资源流；目标为`/usr/local/share/fonts/spatialstudio/NotoColorEmoji.ttf`及同目录`LICENSE.txt`。目录及目标文件拒绝符号链接，资源大小和摘要再校验，同目录临时文件fsync后原子替换；已匹配文件不重写，失败清理临时文件并保持旧文件，安装或会话不会伪报成功。会话下次启动可重试，不另建PRoot、后台下载服务或应用名称特判。

保留34条标准Fontconfig规则；没有把彩色字体全局强制置顶，没有改中文、英文、等宽字体、用户CSS或Discord启动参数。字体以共享资源供所有使用标准字体回退的Linux应用发现；不保证应用内置字体引擎、全部组合序列或未来新增字符都自动可用。

主机RootfsManager与字体供给共48项、RuntimeSupervisor84项测试通过，合计132项；新增检查覆盖首次安装在READY前执行供给、已有目录补齐与幂等、错误摘要保留旧文件并重试、目标/祖先链接拒绝及清单路径越界。Debug构建和模块边界检查通过；新rootfs首次安装路径由FakeExtractor单测覆盖，本轮未清设备数据重装整个rootfs。

最终Debug APK SHA-256为`fd856f71a837d58a924dc3664b5c39e2e1b3f90d011f5ba7756d7366e7b05527`，同签名覆盖安装成功，未卸载、dataReset=false，rootfs20260815、Linux home、Discord登录及原频道保留。应用中心clientVersion1.0.38与`deepseek-harness-20261015-r3`供给保持。通过实际应用中心打开Vesktop1.6.7-2一个窗口，启动前共享供给已自动完成；设备目标字体摘要与最终APK资源及上游锁一致。

普通UID1000复查`fc-list`，此前缺失的U+1F4E2、U+1F44D、U+1F4BB、U+1F1E8均有Noto Color Emoji覆盖；U+1F514、U+1F600、U+2714也有该字体覆盖，原有字体仍可枚举。`fc-match emoji`返回Noto Color Emoji，无需专属配置或额外手工执行fc-cache。最终2045×1148实际Surface中原先空框的公告喇叭、电脑及多个频道分类表情恢复为彩色，铃铛、普通图标、中文和布局正常；截图SHA-256为`88d4bfc12e12a638d8086491a97c376ef70cbe5c3461f775fc29f8f41e9d537d`。字体补齐前后的同版本应用画面与覆盖差异完成因果复验，`P6.3-029-I03`标已解决；不改变应用整体审核状态。

本轮只进行一次最终Debug部署和正常入口图形复验，完整窗口/GPU矩阵0次；初始化网络独立性由资源内置与实现路径证明，未额外断网重装设备。窗口保留打开；设备两次无窗口字体检查脚本、传输文件和结果，以及本地包含频道内容的截图、裁片和窗口快照均已精确删除，只保留字体、版本、尺寸与摘要等无用户正文记录。头显最终合成、全部Emoji、语音功能及Android Release不在验证范围。

## Postman卸载后的目录与下载连接恢复

2026-10-16，用户反馈在应用中心普通卸载Postman后条目消失，无法重新下载。设备为既有Debug客户端清单1.0.38，供给deepseek-harness-20261015-r3，Postman包12.32.1-1及原启动配置未变；本轮不构建或安装APK，不清除应用数据，Android Release与应用功能审核不在范围。

故障时设备USB reverse为空，本地目录服务健康检查失败。实际客户端刷新得到catalogAvailable=false、discoverCount=0、installedCount=22，Postman不在已安装列表；APK仍登记Postman，已签服务目录包含21个下载入口及Postman精确身份。共享目录不可达时，客户端仅保留本地已安装入口；因此普通卸载后该入口不再显示，不能据此判断应用下架或不允许下载。未证明本次连接丢失由卸载触发，USB/ADB重连与开发机进程停止的具体时间未取证。

恢复本地目录服务并通过既有device.py建立配置中的USB reverse及Windows回环relay后，客户端真实刷新catalogAvailable=true、discoverCount=21，精确集合与1.0.38客户端清单一致；全部列表恢复21个下载入口及内置播放器。Postman恢复为DOWNLOAD来源、installed=false、action=INSTALL。文件服务冷启动需读取历史471个合集共267.66GiB计算hash，管理脚本45秒健康等待先于实际监听结束，不能将该脚本的超时独自判为文件进程退出；等待原进程完成，不反复重启。

本轮预算为一次故障状态检查、一次恢复刷新及一次Postman重装，零Linux测试窗口，不重跑完整矩阵；达到下载/安装及入口恢复证据后停止。底层建议：该故障属于开发供给服务与连接，暂无PRoot、Linux公共环境或应用补丁依据；保留签名、TLS及目录唯一安装来源，使用现有服务和设备配置入口恢复。

复现与恢复入口（从项目根目录执行）：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 AppCenterServer/scripts/service.py status
```

文件服务完成冷启动后，双服务健康检查通过。对当前全部19个完整合集逐个执行验证证书的HTTPS HEAD，均返回200，Content-Length及ETag分别匹配签名目录的size与sha256，并声明Range支持；这些合集覆盖21个下载入口。通过现有Debug入口调用产品StoreController.requestInstall一次重装Postman，文件服务实际传输676537704字节，与Postman签名合集大小完全相等；签名包事务Completed、error=null、reindexFailed=false，刷新后installed=true、action=OPEN、discoverCount=21、installedCount=23。原故障的目录/下载/安装范围已解决，未打开Linux测试窗口、未清除个人资料；账号、请求工作流与头显体验仍未复验，不授予应用审核完成。

本次仅恢复现有本地开发供给，不修改客户端或服务代码，不切换目录或制品版本。开发机服务与USB/ADB转发仍为当前来源的必要条件；断开后按上述入口恢复，不能把本次恢复描述为已部署独立远端服务。TODO结构校验通过；临时证据与检查脚本位于项目忽略的tmp，设备端调试回执已由公共入口取回并删除。

## 扩展初始中文与符号字体供给

2026-10-16用户要求初始环境提供更多字体，复用共享Emoji字体的APK离线供给路径，新增Noto Sans CJK SC 2.004与Noto Sans Symbols 2 2.008。前者锁定notofonts/noto-cjk commit`523d033d6cb47f4a80c58a35753646f5c3608a78`，后者锁定Google Fonts commit`7b6724ac7ececc713e9ba93af309f7520c9a80a3`；两者均为OFL-1.1，各自完整许可随字体进入APK和Guest，固定来源、大小及摘要分别见[scripts/fonts/noto-sans-cjk-sc.json](../../scripts/fonts/noto-sans-cjk-sc.json)与[noto-sans-symbols2.json](../../scripts/fonts/noto-sans-symbols2.json)。没有修改上游字体、做子集或复制宿主机器的字体。

Noto Sans CJK SC为16,437,364字节、SHA-256为`2c76254f6fc379fddfce0a7e84fb5385bb135d3e399294f6eeb6680d0365b74b`；Noto Sans Symbols 2为1,233,128字节、SHA-256为`7d5fb73b7ca67a6798101741f5d280a3d016a56a197afcd4199dbb57b4b82a21`。新增字体合计17,670,492字节，另加8,684字节许可，原Noto Color Emoji版本及摘要不变。中日韩字体含44,810个Unicode映射，符号字体含2,955个；这些是各字体映射数量，不能相加为新增独立字符数，也不代表覆盖全部Unicode。

候选字体静态核验发现Noto Sans CJK SC同时包含原昵称基础汉字、U+20DD及U+20DE，U+20DE有实际非空轮廓，填补此前同一字体联合覆盖为空的缺口；还包含部分CJK扩展字，例如U+20BB7。没有选用字形更粗糙的Unifont候选，也没有为微信指定字体或把Emoji全局置顶；保留标准Fontconfig规则、用户字体及包管理器字体。

构建准备脚本对三份固定字体清单先校验commit及字体/许可文件的名称、大小、摘要和来源，再生成六项资源的合并manifest；Gradle把三份清单纳入输入。SharedFontProvisioner继续按固定允许名称、大小和摘要离线写入原目录，新rootfs首次安装及已有环境每次会话启动都会执行，原Emoji文件匹配时不重写；缺少任一新增字体或许可、重复名称、重定向目录、错误摘要仍拒绝成功。

最终Debug的rootfs-manager单元检查50项通过，含7项共享字体供给检查；新增旧Emoji环境升级及不完整/重复清单拒绝，既有新rootfs在READY前供给、摘要错误保留旧文件、祖先/目标链接拒绝等边界保持。Debug构建与模块边界通过，APK SHA-256为`1d76f3b67537d5f88458617370efb3e536612e62514c853e828168b9723fdfb7`，六项字体/许可的APK内字节与锁定摘要全部匹配。

普通同签名覆盖安装成功、dataReset=false；仅通过应用中心正常入口打开微信，已有rootfs20260815启动后六项资源自动落盘，逐项hash与APK一致，没有手工推送字体、重装rootfs或执行fc-cache。普通UID1000复查显示Noto Sans Symbols 2及原Noto Color Emoji均已注册，原来联合覆盖为空的“汉字+U+20DE”现在由Noto Sans CJK SC覆盖，联合匹配也返回同一字体。新rootfs的首次安装路径由单元测试覆盖，本轮没有清数据重新安装新rootfs。证据摘要位于tmp/wechat-font/expanded/build-result.json、device-fonts.json及before/after-font-coverage.json。

同一APK内GPU资产仍为`ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`，设备Turnip仍为修订17、库hash为`6aaba86008015a0ff6727b548956e11c7219bfe1e5576460f8048e4265f67cbd`。本轮完整GPU矩阵0次、独立测试窗口0个，只打开一个微信登录窗；正常入口取得有效640×475实际Surface，点击登录后微信提示手机确认。原昵称视觉复验当前等待该认证，I04保持待验证，不以字形覆盖枚举替代实际微信显示；应用整体审核、全部Unicode与Android Release未授予通过。

## 应用中心静态清单与按需下载

2026-10-16按用户明确要求调整应用中心列表与服务的职责。Debug客户端清单1.0.39使用相同21个官方应用、原包版本与deepseek-harness-20261015-r3供给；APK SHA-256为aa8a335af77135c50ed76fc847c04c47eeb51a2cca4bf668a369c065169b836f。同签名覆盖安装保留rootfs、Linux home及用户应用资料，本轮不涉及Android Release或新增应用审核。

官方身份、分类、网站、许可与文案由配方选择清单生成并编译到APK；初始快照在本地扫描前就提供21个下载入口及内置播放器。后续只扫描实际desktop/包所有权合并安装动作，未知用户应用动态归其他应用；环境替换清除旧安装资格时仍保留静态官方卡片。浏览、搜索和刷新不请求服务器；点击安装后才由统一包管理路径取得并验证签名目录、精确版本直链和合集。目录或文件连接失败显示“服务连接失败，请检查网络连接后重试”，签名/版本等元数据错误显示“应用中心下载信息校验失败”；失败不移除卡片、不创建包提交。静态展示不授予远端下载信任，原签名、TLS及完整升级校验保持。

主机验证：82项目录、74项包管理、101项app单元测试及模块边界通过；32项配方检查通过，覆盖编译身份/网站/许可与下载注册表匹配、首次未扫描列表、无Linux环境、卸载后卡片保留、用户入口动态增删、旧卡片拒绝启动、环境替换与连接失败后重试。Debug构建通过，不重编Linux制品或改写已签供给。

真机验证预算为零Linux测试窗口、一轮Postman普通卸载/离线安装失败/恢复重装，不清个人资料；最终快照初始化补充后只针对最终APK做离线冷启动及未安装Remmina的一次失败反馈，不重复卸载和重装。实际客户端刷新前后目录服务健康计数完全相同，证明浏览未请求目录。移除配置中的目录USB reverse后，Postman普通卸载Completed，21个官方入口、22个全部条目及原其他应用列表保持；Postman动作恢复INSTALL。离线安装Failed且返回固定连接失败提示，列表与安装状态不变；恢复原转发后通过同一StoreController签名安装Completed、reindexFailed=false，Postman恢复OPEN。

最终APK在目录转发断开时同签覆盖并冷启动，首次只读state在本地扫描前即返回21个下载入口、22个全部条目，随后扫描正确恢复Postman已安装状态；未安装Remmina点击安装返回同一连接失败提示，官方与其他列表不变、服务器计数无变化。测试后由既有device.py精确恢复转发，Postman保持安装，未安装Remmina未被修改。最终管理窗口1760×1200实际PixelCopy显示应用中心全部列表、开发分类及Postman卡片，文字、图标和分类布局保持；此像素仅证明Android窗口内容，不能代替头显最终合成。设备回执已由公共入口取回并删除，临时报告与截图留项目忽略的tmp。

历史1.0.38及以前的“目录不可达时未安装官方卡片消失”行为不再适用于当前实现；早先服务恢复记录仅说明该次供给链路，不能替代本节的客户端修复。G0～G6、应用审核、账号功能、头显最终合成及Android Release范围均不因列表修复而改变。

## 播放器Spatial UI与绝对定位进度条

2026-10-16按用户要求重构内置播放器，目标为真实PICO侧窗、简洁图标控件、小窗口可操作及本地媒体设置，不更换既有GPU视频输出路线。目标仍为Swan、Android16/API36、PICO OS6.2.0；本轮冻结Spatial SDK BOM6.0.0、libmpv0.41.0，仅使用Debug客户端1.0.40及既有本地testing供给，同签名覆盖安装保留rootfs、Linux home和应用资料。APK SHA-256为`f41f2bf89043a6a8087ed1fc30767bdce9dc7ddcfc1557ce7c8ebd58c1427300`，未新增Linux制品或修改既有应用审核。

调研于当日联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，其声明语料覆盖OS6.1；Web读取失败后以有界curl取得同一官方页面。直接核对[自定义Activity](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_自定义空间容器的-activity.md)、[Subwindow](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_subwindow.md)、[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)、[SegmentControl](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_segmentcontrol.md)及项目解析的同版AAR签名。官方要求自定义Activity以SpatialActivityDelegate设置Spatial内容，Subwindow固定360dp且与主窗等高；本轮用一个右侧Subwindow切换文件/设置内容，不复用Android PopupMenu或独立左侧窗。菜单和悬停使用Spatial UI Menu/tooltip；动态语料没有整套复制入库。文档只证明API声明，实际布局与交互另取真机证据。

播放控制栏为约50%不透明度的深色底、白色图标与细进度轨道；播放/暂停、文件夹、更多、返回上级和关闭均为代码绘制符号，文字文件行与选项使用统一浅色小圆角按钮。解码器只显示“自动/硬件解码/软件解码”，没有实际解码状态或字幕自动加载说明。播放中无操作4秒渐隐，画面点击切换显隐，拖动或侧窗打开时保持可操作；侧窗高度不足时可滚动，底栏文件名可省略。

文件浏览只列当前Linux home目录下的文件夹及对应媒体类型，默认过滤点文件/目录，以显式开关开启；有界后台读取不跟随符号链接。播放后及字幕浏览从当前视频目录开始。目录和Activity保存路径统一canonical后再算相对路径，避免Android私有目录别名产生越界相对路径。异步刷新使用不可变列表快照，修复旧LazyColumn布局在列表清空期间空指针闪退；最终版本需逐项复验I03/I04，不以编译成功标解决。

控制协议升级为v3：类型化倍速、三档渲染质量、解码请求、字幕开关和音频偏移；实际decodePath继续单独记指标，硬解模式不允许软件回退，自动模式保留回退。字幕默认开启并加载同目录同名srt/ass/ssa/vtt，菜单包含内嵌及同目录外部字幕，长名省略并由SDK悬停显示完整名称；其它字幕选择复用侧窗。声音包含音轨、音量和±10秒偏移。Surface恢复保留媒体位置、暂停、音量、倍速、质量、解码、音轨、外部字幕及字幕开关；framework只报告实际支持的能力，不借Debug libmpv结果授予Release通过。属性语义核对[mpv官方手册](https://mpv.io/manual/stable/)，同时读取固定v0.41.0源码选项说明。

用户报告的两项进度条故障属于Host交互定位：SDK Slider的相对拖动在越界后回移过早，空白处起拖仍按原滑块位置累计。产品进度条改用绝对局部坐标，按下即定位，按轨道两端限制显示值但不累计clamped delta；鼠标仍在外侧时保持端点，回到轨道内才改变。提交seek后短暂保持用户选择位置直到引擎快照跟上，避免旧播放位置造成闪回。音量仍使用SDK Slider，不引入任意mpv属性或CPU视频上传。

主机验证：media-bridge13项、spatial-window-host67项、app102项单元检查、模块边界及Debug构建通过，合计182项；新增隐藏文件显式开关、目录与符号链接边界、字幕同名优先及类型化状态恢复覆盖。构建与主机测试不代替实际播放、空间位置或头显体验。

真机最终APK只开一轮自有播放器，复用同窗执行各项；完整媒体/共存/性能矩阵0次。主窗口1968×1128，文件和设置侧窗720×1128；文件切换到更多时侧窗rootId完全相同，内容替换，未额外保留文件窗。默认隐藏样例点文件/目录，显示开关后两者出现并可进入；目录刷新与上级返回无异常，播放后重新浏览及其它字幕选择均从视频目录开始。早期刷新空指针和路径别名故障按I03/I04修复，最终APK相同原操作复验通过。

最终UI交互代码与同轮前版相同：原位拖动实际帧显示右端轨道约x1843，指针1950→2200→2100→1990时滑块均停在1843，回到1800时才到1800；左端约x125，指针30→−200→−100→60时停在125，回到250才到250。空白处按下x600和1500时第一张帧的滑块立即分别到600和1500；松开后也保留选择位置，未闪回旧位置。该证据来自精确存活播放器root上的单次完整指针序列和每步View树图片，不是纯函数或坐标累计模型测试。最终APK还检查640×360内容（含透明frame为688×408）：底栏三个图标、文件名和双端时间均完整，进度条仍有可操作宽度；720×408侧窗内容可实际滚动，恢复1920×1080后布局恢复。SDK固定360dp侧窗可能比缩小后的主窗宽，属于官方窗口约束，不强行压缩侧窗控件。

实际播放使用20秒1920×1080 H.264、双AAC音轨和三份自有字幕样例。默认同名字幕自动加载；下拉可改选长名字幕，省略标题可见；“选择其它字幕”在同一侧窗进入视频目录，再进入子文件夹并选择srt，回到字幕页。最终TextureView真实帧显示所选子文件夹字幕，原同名字幕也取得实际像素证据；未把引用帧当作播放器输出。音轨下拉从Original切换到Alternate，音频偏移按钮后实际快照100ms且界面+0.1s。倍速1.25、质量省电/高质量均通过实际类型化控制，最终重建使用高质量。

I05根因为运行时直接改mpv hwdec后视频链可丢失：音频位置继续但width/height为0、current-vo与hwdec-current为空，不能按设置项值宣称硬解成功。责任在Host媒体会话；现由同一owner线程停止旧producer，在原Surface重新创建相同backend，并携带当前快照和新模式，不切framework、不伪造视频指标。最终AUTO→SOFTWARE→HARDWARE及恢复另一字幕后SOFTWARE→HARDWARE均恢复1920×1080；真实指标分别为FFMPEG_SOFTWARE/hwdec=no和MEDIACODEC/hwdec=mediacodec，currentVo=gpu、错误0。显式软件选择不再被日志误记为自动回退。

最终Surface故障注入一次，保留暂停9秒、1.25倍、高质量、硬解、100ms偏移、备用音轨和三份字幕，恢复后真实纹理帧仍显示所选外部字幕。像素与状态分别核对；具体generation及显隐检查见同节收尾结果。日志不记录视频或字幕正文、完整私有路径；自有媒体只用于本轮tmp及设备私有测试目录。

证据边界：Spatial UI拆分RenderNode/材质，主窗PixelCopy及侧窗View树不包含完整空间合成；TextureView.getBitmap证明实际视频及字幕，不证明最终光学观感。旧媒体整窗alpha/参考帧组合断言在新承载中未通过（原native根View画布不含完整Spatial内容，字幕也使无字幕参考帧相关度变化），不能借本轮contentPass授予完整媒体像素Gate。SDK长名tooltip已接入，普通ADB hover未取得可确认的完整浮窗像素，实体鼠标悬停、侧窗空间位置、半透明最终观感、实听/同步、完整媒体矩阵与佩戴长稳仍需头显验证；Android Release不在本轮范围。P6-020与应用审核保持开放，G0～G6不因本轮专项改写。

收尾：最终Surface generation1→2、destroyedCount0→1，9秒暂停位置及上述设置保持，硬解GPU输出恢复、错误0。播放中静置后底栏隐藏；暂停态连续两次画面点击分别显示/隐藏，底栏采样alpha依次128→0，避免采样耗时跨过4秒自动隐藏造成误判。精确关闭自建播放器后存活root为空，已删除本轮设备私有样例目录及调试回执/PNG，用户视频、字幕、Linux home与应用资料保持；本轮不提交、不push。

## 播放器固定深色浮窗与初始控制栏

2026-10-16按用户进一步要求，Debug客户端1.0.41将等高侧窗改为固定360×400dp浮窗，统一深色配色，并在未选片时常驻底栏。APK SHA-256为`8b87209fa6ae523242d674fc86d8c93aaca35dac4e21fcf0eec4037b5ba93c71`；同签名覆盖安装保留rootfs、Linux home和应用资料，client selection仅提高客户端版本，包版本、签名供给与应用审核不变。

当日重新读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[Subwindow](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_subwindow.md)、[SpatialPopup](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)、[主题](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_主题.md)。语料仍声明OS6.1，项目BOM6.0.0、目标设备OS6.2.0；同版AAR确认Subwindow强制360dp宽且主窗等高，无法满足此次固定高度要求。改用官方SpatialPopup的自定义PopupPositionProvider及固定尺寸，PopupProperties禁止屏幕裁剪，允许部分覆盖主窗口并超出右边缘；未使用文档中较新而6.0.0签名不存在的disableMaterialBackground参数，也未复制SDK内部窗口实现。官方API只证明声明，下面的尺寸与布局值来自目标真机。

面板始终位于物理右侧：右边缘比主窗口右边缘外凸24dp，下沿距离实测底栏上沿12dp，宽高固定360×400dp；默认主窗下顶部留44dp。定位消费底栏实际高度，错误提示使底栏变高时同步避让。缩小主窗不会压缩面板，为保持底栏露出，固定面板可向主窗口上方延伸；这是固定高度与底栏可用同时满足时的布局选择，不将面板裁在缩小后的主窗内。文件与更多在打开期间共用一个浮窗，初始选片和播放使用同一定位器，不是两个位置不同的弹窗。

底栏只保留上方20dp圆角，下方为直角；此设置仅改变产品底栏，不改变PICO系统外框圆角。底栏沿用半透明深色，浮窗、列表按钮、分段控件与下拉使用同一深色色系和白色内容。I06来自Spatial UI的LocalContentColor仍继承黑色，而只改ColorScheme不足以覆盖Text默认色；现在显式提供白色LocalContentColor，最终截图确认标题、路径、标签及启用选项均可读，禁用选项保留弱化颜色。未选视频时也绘制完整底栏，播放/拖动禁用，点击画面或静置均不隐藏；打开浮窗时底栏保持显示。

主机检查为spatial-window-host69项、app102项，共171项，模块边界及Debug构建通过；新增几何检查覆盖尺寸变化后的固定外凸、底栏避让及物理右侧不随文字方向翻转。此前媒体协议和解码复验保持，本轮没有修改媒体引擎或重跑完整矩阵。

真机预算为一个自有播放器加其浮窗，完整媒体/性能矩阵0次；发现I06后仅针对最终版本复验主题、布局和正常播放。初始页面实际PixelCopy显示底栏，画面点击后静置5秒仍在；中心选择按钮打开720×800浮窗。默认主窗1968×1128时浮窗布局坐标为(1296,88)，右缘2016，相对主窗外凸48px；下沿888，底栏上沿912，相隔24px。文件切换更多后rootId不变，白字深色页面及下拉菜单均取得实际View树像素。

最终APK同窗正常入口选择1920×1080 H.264视频并暂停9秒，1.25倍切换生效；实际指标为MEDIACODEC、hwdec=mediacodec、currentVo=gpu、错误0。播放页面浮窗仍为720×800及(1296,88)，与初始选片一致。缩小为640×360内容、含frame688×408后，浮窗仍为720×800，位置变为(16,−632)，右缘736，仍外凸48px；面板下沿168，底栏上沿192，仍相隔24px。恢复1920×1080后回到默认位置。以上实测density为2，24dp对应48px；没有按窗口百分比缩放面板或间距。

尺寸、布局参数、Android像素和TextureView视频分别取证，不扩大为PICO最终光学合成。固定面板超出缩小主窗的部分虽有未裁剪布局及完整800px高View树截图，最终空间位置、近场/射线触达、世界空间整体缩放、悬停及光学观感仍待头显确认；此前完整媒体像素Gate未通过的边界不因本轮布局专项改变。Android Release不在本轮范围，P6-020与应用审核保持开放。

收尾已查看最终TextureView真实视频帧，内容正常；精确关闭自建播放器后root列表为空，设备自有样例目录及本轮抓图回执已删除，rootfs与用户媒体未清理。171项本轮单元检查、模块边界、TODO结构与差异空白检查通过；本轮保持未提交、不push。

## 播放器底栏继承主窗口小圆角裁切

2026-10-16用户指出1.0.41底栏取消自身下方圆角后，直角仍覆盖了主窗口的小圆角透明区。旧版实际PixelCopy在左下(24,1103)及右下(1943,1103)均为alpha128，证实不是仅有措辞差异。问题属于Host控件绘制边界，未发现媒体解码、PRoot或Guest合成器修改依据。

Debug1.0.42将底栏放入按共同edgePx/cornerPx构建的内容viewport，先保留透明frame，再以主窗口的小圆角裁切整个底栏。底栏自身仍只定义上方20dp圆角，下方轮廓由共同内容8dp圆角裁切得到，不额外设计一组底栏下角，也不以直角填满透明frame。浮窗仍在独立SpatialPopup，不受底栏viewport裁切。内边距按内容边界与底栏间距共同计算，避免非默认frame宽度时底栏越界；浮窗避让消费相同实际底部距离。复用当日[官方主题文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_主题.md)的clip组合方式，SDK仍为BOM6.0.0、设备OS6.2.0；没有新增窗口协议或改变视频GPU路径。

APK SHA-256为`1a1818d4c4f888dd39724a0d9e156932f63f9edc3eabd749d67dc7e583710993`，客户端选择1.0.42仅调整版本，Linux包与签名供给保持。spatial-window-host69项单元检查、模块边界及Debug构建通过；同签名覆盖安装保留rootfs、Linux home和用户资料。

真机原故障复验：初始页1968×1128的上述左右两点及相邻原溢出点全部恢复alpha0，弧线内底栏保留正常颜色；初始页背景与控件完整。正常入口选取本轮自有H.264文件，实际1920×1080、MEDIACODEC及gpu输出、错误0；9秒暂停态主窗1968×1128及缩小后688×408（内容640×360）左右下角安全区采样均透明，底栏内部仍可见，三枚图标及进度条完整。恢复默认尺寸后取得TextureView真实视频帧，没有以空白帧代替出图证据；未改原生视频裁切或重跑完整媒体矩阵。

本轮最大一个自有播放器及其选片浮窗。首个初始页取证窗口随后已退役，精确root查询为空，未向其他窗口投递输入；无新崩溃记录，仅另开一次窗口完成播放与缩小范围。此像素修复证明Android控件不再填充内容圆角外区域，不能扩大为头显最终光学验收；此前浮窗空间触达、悬停与完整媒体像素Gate的未证明项保持，Android Release不在本轮范围。

收尾：初始、播放默认尺寸和缩小状态各检查84个下角弧线外安全采样点，最大alpha均为0；弧线内底栏保留，未通过整体隐藏控件消除越界。自建窗口已关闭，设备自有测试视频及调试图像回执已清理，用户资料保留；TODO与差异检查通过，本轮未提交或push。

## 管理页底部反馈改为官方 Snackbar

2026-10-17，安装、启动和事务结果的底部提示从自定义 Row/圆角底改为官方 `SnackbarHost`/`LocalSnackbarHostState`：进度使用 leading `CircularProgressIndicator`，结果使用默认 Snackbar 玻璃底和系统动画，取消/检查/重试作为 trailing action。PICO Emulator 6.1 实际画面确认启动失败提示显示在管理窗口底部、无自定义深色条；安装进行中的进度 Snackbar 与真实取消操作仍需在下一轮实际安装中复核。`assembleDebug`、JVM、模块边界与 design-style 校验通过。

## 首次引导与首页最近使用（PICO Emulator 6.1）

2026-10-17，按用户要求实现首次引导和首页最近使用，验证环境仍为 PICO Emulator 6.1.0 bundle（x86_64、API 36），Debug APK 同签名安装；用户当前没有真机，本节只记录模拟器证据。首次启动关闭默认管理窗口，打开一个关闭材质背景、标题栏自动隐藏的非默认 WindowContainer `onboarding-ui` 作为文字层；不做 Stage、skybox、IBL 或压暗，文字和按钮直接叠在环境上，没有面板底色或标题栏。未接入手势、眼动或任何校准/权限。

引导为欢迎页、三段说明页和完成页。欢迎页点击“开始”之前不会启动 rootfs 安装；点击后才开始解压运行环境，并在底部以正文大小显示转圈和“正在准备运行环境”。转圈文字从上方下沉到底部，随后进入说明页；说明页分三页展示应用、文件互通和一次准备，每页点击“继续”前进；翻页时旧页向左滑出、新页从右侧滑入，底部准备状态保持不动。环境在引导途中完成时，底部只显示小号绿色对勾和“运行环境已就绪”，不播放音效；走完引导时环境已就绪，在完成页显示对勾、“一切就绪”和“开始使用”，此时播放一次 `SpatialSoundEffect.StateSuccess`；走完引导但环境未完成时，转圈从底部移到屏幕中央并放大，完成后在中央显示绿色圆圈对勾和音效。环境失败时显示重试。

完成“开始使用”后关闭 Stage 并重新打开 `launcher` 窗口进入管理页；设置页新增“引导”分段和“重新播放引导”按钮，只把引导标记写为未完成并重新打开 Stage，不删除应用、设置或 rootfs，用于重复预览；`files/onboarding-completed` 写入后，force-stop 再启动直接进入管理页，不再显示引导。首页只保留“最近应用”和“最近文件”两个区块，整页 LazyColumn 可滚动；应用为小胶囊（20dp 图标+名称，最多 8 个），文件行显示图标、文件名、目录和相对时间。最近应用只记录用户在应用中心或首页手动打开的成功启动，最多 8 条；最近文件只解析 Guest 的 `~/.local/share/recently-used.xbel`，限定 `/home/spatialdesktop` 与 `/mnt/shared`，过滤隐藏目录、日志/临时/配置文件，最多 8 条，不扫描文件系统、不监听变化。模拟器中写入一条 foot 最近应用和一条 Documents PDF 记录后，胶囊与文件行均正确显示；空数据时显示对应空状态。

`verify-design-style.sh` PASS、`:app:compileDebugKotlin`、`:app:testDebugUnitTest`、`checkModuleBoundaries` 通过；模拟器画面确认欢迎页、说明页、底部状态、完成页、最终对勾和首页；文字直接叠在模拟器房间上，无面板底色、无压暗、无 Stage。唤醒/推进通过 ADB TAB/DPAD_CENTER 完成，未注入空间射线。未验证：真机/头显上的实际叠加观感、系统成功音的实际音量、首页文件点击的 `xdg-open` 路径、真实应用启动后的最近应用落盘、英文界面、TabBar hover、关闭默认窗口后画面底部出现的小蓝图标（疑似系统最小化/最近窗口标识）以及 Release。完成页音效最初没有声音：原因不是模拟器静音，而是自定义 WindowContainer 没有注入 `LocalAudioEffectPlayer`，默认的 `InvalidSpatialAudioEffectPlayer` 只打印 “None SpatialAudioEffectPlayer provider”。改为在 WindowContainer 内注入 SDK 的 `SpatialAudioEffectPlayerImpl` 后，logcat 确认实际类为 `SpatialAudioEffectPlayerImpl`，不再走空实现；模拟器上仍无法确认实际可听音量。设置页“引导”分段与“重新播放引导”按钮已显示；模拟器空间输入无法直接点中按钮，重播通过将引导标记写回未完成后重启验证，按钮调用同一 reset。探针结论：Stage 默认面板的 Compose 内容不渲染；AttachmentPanel 的 ViewLink 带默认浅色面片，清除 ComposeView 背景无效；最终改用 `enableMaterialBackground=false`、`CaptionBarType.AutomaticHide` 的 WindowContainer，文字层无底色和标题栏。临时探针代码已移除，未进入最终 APK；截图与 seed 文件已清理，未提交。

## PICO Emulator 6.1 管理页窗口化导航

2026-10-17用户要求管理页按PICO窗口模型重构并根据实际画面迭代。六个模块由窗口外TabBar（默认仅图标，hover展开标签，supportContent；图标固定24dp、文字固定字号/行高）；六个官方分类由窗口外左侧无标题Augment（130dp，SideNavigation内容）常驻展示，左侧12dp/右侧6dp内边距，条目104dp并加spatialHoverEffect，标签默认可见；刷新按钮位于应用中心标题行搜索框右侧，使用等宽描边圆形箭头并在点击时旋转600ms；刷新按钮容器使用fillTertiary（与搜索框同级底色），安装等主按钮使用SpatialUI默认主色，设置SegmentControl选中项使用fillPrimary/labelPrimaryLight；详情返回为窗口上方左对齐的圆形IconButton Augment（透明容器，透出Augment玻璃），不再占用左上缩放角；应用中心搜索并入窗口标题行；底部Toolbar移除；应用卡片补充分类与版本并改为三列；“其他应用”分类标签缩短为“其他”。官方Subwindow宽度固定360dp且高度随主窗，无法满足“更窄、常驻、无标题”的要求，因此分类面板改用Augment。

验证环境为PICO Emulator 6.1.0 bundle（x86_64、API 36），Debug APK同签名安装。`adb exec-out screencap`仅得到空间背景，不含空间合成窗口；视觉核对使用宿主窗口PrintWindow捕获：应用中心确认左侧分类Augment（无标题）、标题行搜索与刷新、三列卡片；详情页确认左上返回Augment；设置页确认顶部SegmentControl与单列内容。TabBar仍使用supportContent的hover展开；模拟器内未能稳定取得展开过程画面，拉伸问题保留待真机复核。临时默认页/详情探针只用于对应截图，随后恢复首页默认。

`verify-design-style.sh`（app源码，传入5个app自有颜色）无错误；`:app:assembleDebug`、`:app:testDebugUnitTest`与`checkModuleBoundaries`通过。TabBar悬停展开动画、头显射线/近场交互、英文界面、列表/横向溢出与Release均未验证，不能由模拟器画面扩大为真机或头显验收。

截图与浏览器依赖沙箱只保留在项目忽略的`tmp/`，未提交。
