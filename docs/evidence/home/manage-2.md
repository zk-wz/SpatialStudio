# 应用列表、设置与管理页（2）

[首页、窗口与系统协作](README.md)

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

复现：按[Debug构建与安装](../../research/delivery/appcenter-direct-links-validation-20261004.md#复现与清理)生成
Debug并安装；运行`python3 scripts/appcenter_device_gate.py --app imv --mode cycle`核对直接卸载
与缓存重装。打开SpatialStudio检查顶部和详情，卸载后核对停留原页/安装按钮、底部提示不挤布局
及完成后自动隐藏；设置和窗口关闭用实体输入验收。编辑app.json的display后重编客户端可修改文案。

官方资料（2026-10-06，索引OS6.1，项目SDK BOM6.0.0、设备OS6.2）：
[Spatial UI概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_spatial-ui-概览.md)、
[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)。
本实现沿用DefaultWindowContainer与PicoTheme/Button/Text，通过ButtonDefaults.buttonColors
调整操作按钮，没有新增SDK窗口或生命周期调用；资料不代替当前固件头显布局验收。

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

## 管理页底部反馈改为官方 Snackbar

2026-10-17，安装、启动和事务结果的底部提示从自定义 Row/圆角底改为官方 `SnackbarHost`/`LocalSnackbarHostState`：进度使用 leading `CircularProgressIndicator`，结果使用默认 Snackbar 玻璃底和系统动画，取消/检查/重试作为 trailing action。PICO Emulator 6.1 实际画面确认启动失败提示显示在管理窗口底部、无自定义深色条；安装进行中的进度 Snackbar 与真实取消操作仍需在下一轮实际安装中复核。`assembleDebug`、JVM、模块边界与 design-style 校验通过。

## 首次引导与首页最近使用（PICO Emulator 6.1）

2026-10-17，按用户要求实现首次引导和首页最近使用，验证环境仍为 PICO Emulator 6.1.0 bundle（x86_64、API 36），Debug APK 同签名安装；用户当前没有真机，本节只记录模拟器证据。首次启动关闭默认管理窗口，打开一个关闭材质背景、标题栏自动隐藏的非默认 WindowContainer `onboarding-ui` 作为文字层；不做 Stage、skybox、IBL 或压暗，文字和按钮直接叠在环境上，没有面板底色或标题栏。未接入手势、眼动或任何校准/权限。

引导为欢迎页、三段说明页和完成页。欢迎页点击“开始”之前不会启动 rootfs 安装；点击后才开始解压运行环境，并在底部以正文大小显示转圈和“正在准备运行环境”。转圈文字从上方下沉到底部，随后进入说明页；说明页分三页展示应用、文件互通和一次准备，每页点击“继续”前进；翻页时旧页向左滑出、新页从右侧滑入，底部准备状态保持不动。环境在引导途中完成时，底部只显示小号绿色对勾和“运行环境已就绪”，不播放音效；走完引导时环境已就绪，在完成页显示对勾、“一切就绪”和“开始使用”，此时播放一次 `SpatialSoundEffect.StateSuccess`；走完引导但环境未完成时，转圈从底部移到屏幕中央并放大，完成后在中央显示绿色圆圈对勾和音效。环境失败时显示重试。

完成“开始使用”后关闭 Stage 并重新打开 `launcher` 窗口进入管理页；设置页新增“引导”分段和“重新播放引导”按钮，只把引导标记写为未完成并重新打开 Stage，不删除应用、设置或 rootfs，用于重复预览；`files/onboarding-completed` 写入后，force-stop 再启动直接进入管理页，不再显示引导。首页只保留“最近应用”和“最近文件”两个区块，整页 LazyColumn 可滚动；应用为小胶囊（20dp 图标+名称，最多 8 个），文件行显示图标、文件名、目录和相对时间。最近应用只记录用户在应用中心或首页手动打开的成功启动，最多 8 条；最近文件只解析 Guest 的 `~/.local/share/recently-used.xbel`，限定 `/home/spatialdesktop` 与 `/mnt/shared`，过滤隐藏目录、日志/临时/配置文件，最多 8 条，不扫描文件系统、不监听变化。模拟器中写入一条 foot 最近应用和一条 Documents PDF 记录后，胶囊与文件行均正确显示；空数据时显示对应空状态。

`verify-design-style.sh` PASS、`:app:compileDebugKotlin`、`:app:testDebugUnitTest`、`checkModuleBoundaries` 通过；模拟器画面确认欢迎页、说明页、底部状态、完成页、最终对勾和首页；文字直接叠在模拟器房间上，无面板底色、无压暗、无 Stage。唤醒/推进通过 ADB TAB/DPAD_CENTER 完成，未注入空间射线。未验证：真机/头显上的实际叠加观感、系统成功音的实际音量、首页文件点击的 `xdg-open` 路径、真实应用启动后的最近应用落盘、英文界面、TabBar hover、关闭默认窗口后画面底部出现的小蓝图标（疑似系统最小化/最近窗口标识）以及 Release。完成页音效最初没有声音：原因不是模拟器静音，而是自定义 WindowContainer 没有注入 `LocalAudioEffectPlayer`，默认的 `InvalidSpatialAudioEffectPlayer` 只打印 “None SpatialAudioEffectPlayer provider”。改为在 WindowContainer 内注入 SDK 的 `SpatialAudioEffectPlayerImpl` 后，logcat 确认实际类为 `SpatialAudioEffectPlayerImpl`，不再走空实现；模拟器上仍无法确认实际可听音量。设置页“引导”分段与“重新播放引导”按钮已显示；模拟器空间输入无法直接点中按钮，重播通过将引导标记写回未完成后重启验证，按钮调用同一 reset。探针结论：Stage 默认面板的 Compose 内容不渲染；AttachmentPanel 的 ViewLink 带默认浅色面片，清除 ComposeView 背景无效；最终改用 `enableMaterialBackground=false`、`CaptionBarType.AutomaticHide` 的 WindowContainer，文字层无底色和标题栏。临时探针代码已移除，未进入最终 APK；截图与 seed 文件已清理，未提交。

---

[前篇：应用列表、设置与管理页（1）](manage.md) · [后篇：快捷方式、托盘与最小化（1）](activation.md)
