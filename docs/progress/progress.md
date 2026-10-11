# SpatialDesktop 当前进展

> 更新：2026-10-09；完整任务状态见阶段 TODO。

## 当前阶段

Phase 1～5 底座已完成；Phase 6、6.1、6.2、6.3 进行中。
G3-A/G3-B 的 L1 路径通过基线验证，G4=L2 在目标设备链路不可用。
完整输入/恢复、ARM 中断矩阵、性能及 Release/头显验收仍开放。
当前真机为匹配已发布来源的Debug客户端1.0.5；应用中心14入口、imv/GIMP安装及rootfs/overlay已恢复。首窗尺寸与重建专项通过，完整GPU/窗口矩阵51/54，EGL像素与关闭三项失败；换签清数据与未回写的home/设置备份见[尺寸验证](../research/device-validation-phase6.md#按字号放大的首窗上限)。

2026-10-07按用户明确要求完成1.0.5的Release构建、独立持久签名、安装与15.0秒静态smoke。
该次Release换签已清除应用数据和Linux环境，home与设置已备份但未回写。
离线环境恢复、头显及应用功能未验；Release未接入本地测试应用中心，VS Code不能经该来源重装。
证据及恢复边界见[Release验证](../research/device-validation-phase6.md#vs-code-修复版本的-release-构建与安装)。

2026-10-09 VS Code终端错位已由共享Fontconfig规则恢复解决，用户实际复验确认；设备等宽匹配及离线生成检查通过，新底座资产和APK尚未重建部署，其它验证范围不变，见[字体诊断](../research/device-validation-phase6.md#vs-code-集成终端字体诊断)。

应用中心使用schema v4签名目录，每应用或套件只下载一个完整依赖tar.gz，校验解包后本地安装。
当前14个下载入口共12个合集；LibreOffice三入口共用一个套件包，foot内置。独立HTTPS文件服务仅提供合集，目录和文件origin按配置使用USB reverse或LAN。各款配方与版本清单统一生成
APK安装/启动规则及服务输入；展示文案、审核状态和全部列表顺序在客户端维护。
当前十一个下载入口和内置foot由管理员确认，QQ 3.2.34-53644与Firefox 157.0-1均为verified，P6.3-023/011完成。
Firefox的内容沙箱/sealing保护降低、Chromium L0/GPU失败及沙箱禁用作为已知限制记录。
应用可用性、自动矩阵、平台Gate和APK Release分别维护；文档/skill整理不触发设备补测。
供给规则见[供给规范](../../AppCenterServer/apps/README.md)，
当前版本及安装/网页证据见[应用中心验证](../research/appcenter-direct-links-validation-20261004.md)。

SpatialStudio管理页已包含首页、应用中心、窗口管理、下载更新、设置；应用中心只是安装管理子模块。
“全部”只汇总应用中心官方可下载入口；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
顶部透明黑色加粗标签以细下划线标明选中；分类默认全部，透明圆角图标条目、选中浅底深色。
卡片/按钮协调浅色；详情返回栏及简介/说明/信息/卸载分层。卸载直接执行并保留详情，
底部单行覆盖提示在完成后自动隐藏；真机imv离线卸载/单次点击缓存重装通过，安装无需二次确认。
设置按常规/文件/关于分组左右呈现；文字大小默认中，大150%/中125%/小100%各占一行，
重启单独置于下方；本机路径注明对应设备位置，两个版本独立。真机16入口/分类已在clientVersion 1.0.4核对通过；Thunar/Firefox前置，QQ/Moonlight/Remmina后置，imv中心“打开”显示禁用，文件关联保持。
管理页Debug布局证据保持；当前真机已换装Release，头显逐页布局与点击待用户验收。

本机文件入口 `/mnt/android`（头显文件系统）与 `/mnt/shared`（主共享存储）及系统授权已接入。
Debug 产品 UID 通过 Documents/Pictures/Download 双向读写、编辑/复制/移动/删除、
授权/撤销、绝对软链接和会话重启保留；用户已开启授权，测试恢复原状态，无清数据。
同签名覆盖安装保留授权；头显文件管理器操作、外接卷和 Release 未证。
文件验证所用前序APK仅方向全帧hash未通过；本轮命名APK完整通过，前序差异根因仍待核实，见 [Phase 6](../research/device-validation-phase6.md)。

空间窗口已接入目录/启动/Wayland peer身份识别，Linux及Host媒体共用Task显示名绑定。
Debug独立Task、晚到app_id/连续标题、PRoot程序名、重建/缩放/恢复、Vim指定名与终端派生18项通过；最终APK完整56项通过，无清数据。导航栏目视及Release开放。

P6-003正常关闭/文档保存与P6-004中文IME/键鼠组合输入已按管理员决定完成阶段任务。
通用系统X重新承载、Writer/Mousepad提示恢复及统一IME实现与已有验证保持；未覆盖的
扩展矩阵、头显/Release仍独立记录，见[关闭与输入证据](../research/device-validation-phase6.md)。

内置foot默认初始尺寸1280×800，受管配置随APK同步，用户覆盖保留。
Debug基础smoke及实际Surface1270×778（字符网格取整）通过，头显舒适度与Release待用户验收。

测试集改为Git直接追踪分类小文件及大文件直连，生成目录为`SpatialStudioTestCases/`。
Debug应用及本地模拟器支持整体替换、仅按相对路径名称补缺及指定路径替换，
模拟器使用持久home独立副本；主机、Debug复制和两端文件访问/修改独立性通过，P6-014完成。
维护与准备使用仓库skill [`spatial-test-cases`](../../.agents/skills/spatial-test-cases/SKILL.md)。
6个完整素材大小/hash核对通过；629MB WebM本轮未重新完整下载，其余5个通过直连下载。

管理页已支持中文/英文及跟随系统，所有zh默认中文，其余英文；选择即时生效并持久保存，应用中心名称/简介和固定状态提示同步切换。英文搜索占位为Search。Linux每次启动独立使用系统语言；Debug实测管理页英文时Guest仍为zh_CN.UTF-8，glibc加载通过。主机与最终基础smoke通过，无清数据；系统实际切为英文/繁体的真机扩展、其他应用自身语言包、头显和Release开放，见[语言验证](../research/device-validation-phase6.md#管理页语言与guest系统语言)。

官方与本地分类已接入：Vim专门展示/图标/动作策略删除，所有客户端清单只保留平台内置终端额外入口；同包辅助入口及同名应用不借用官方规则。Debug实际全部14项，Vim和临时同名多分类desktop只归其他；图标及16.5秒基础smoke通过，无清数据。P6.1-022的头显中英文分类交互与Release APK待验，见[分类验证](../research/device-validation-phase6.md#官方供给与其他应用分类)。

P6-016：设置 → 常规 → 键盘使用一句简短说明及显示/隐藏虚拟键盘入口按钮，缺省隐藏、已有选择保留；可隐藏Linux窗口点击后的软键盘入口，立即生效并持久保存；当前Debug已安装并选隐藏。370项JVM、真实Android连接19项、终端窗口开关/编辑焦点/重建恢复及基础smoke17.5秒通过，无清数据。完整矩阵39/46、GPU供给相关7项失败；用户头显确认图标不出现且中文候选正常，并测试采纳简短文案及默认隐藏，P6-016完成；候选选择/切窗/缩放扩展及Release独立待验，见[键盘设置](../research/device-validation-phase6.md#linux软键盘入口设置)。

## 下一步

- 开发供给恢复已完成：Git跟踪12个GitCode合集直链/大小/hash及匹配1.0.5清单，脚本依次下载并生成本机签名目录/TLS，运行目录只含本地HTTPS链接；97项主机检查、真实下载及本地双服务验证通过，未改变真机或Release来源。流程见根目录[应用中心指南](../../APP-CENTER.md)。

- 应用中心来源失配已修复：Debug 1.0.5匹配已发布目录，完整14项恢复，无清数据；构建前校验发布及完整应用契约，拒绝未发布来源。详见[来源恢复](../research/appcenter-source-repair-20261007.md)。

- P6-011：GIMP画布滚轮源码诊断确认GTK3平滑增量乘画布步长，平台48倍/16下限会放大；输入控制器可改小步动作但非倍率调节，尚未应用。真机分数输入已核对，画布PixelCopy无数据，位移/配置/共享回归待验，见[诊断](../research/device-validation-phase6.md#gimp-画布滚轮消费与配置边界)。

- 单应用合集覆盖12款/套件、14个下载入口；当前上传目录为`downloads/appcenter/packages/remmina-rdp-20261007/`，匹配客户端1.0.6和共享入口包2.0.5-5，含VS Code 1.140.0-4与补齐RDP依赖的Remmina。12个合集完整核验、Debug实际签名安装/来源版本图标检查、16.3秒基础smoke和独立Turnip/Zink GPU专项通过；本轮覆盖未清数据。GitCode已上传的1.0.5批次用于开发机恢复本地HTTPS供给；1.0.6为独立的新批次，尚未纳入公共下载清单。当前客户端保持内网来源，公网客户端/Release供给仍待验。

- P6.3-024：VS Code 1.140.0-4包内code命令与Wayland适配已通过Debug终端/项目树实图；匹配1.0.5的Release构建、正式签名安装和静态smoke通过，换签已清除数据并保留home/设置备份。Release应用中心来源、CLI功能及管理员确认仍开放，见[CLI](../research/device-validation-phase6.md#vs-code-终端命令入口)与[Release范围](../research/device-validation-phase6.md#vs-code-修复版本的-release-构建与安装)。
- P6.3-026：Remmina已补齐FreeRDP 3.32.1官方依赖，clientVersion 1.0.6实际加载RDP/VNC，Remmina与Thunar普通启动像素通过；图形准备阻塞已恢复。头显误连Wi-Fi导致TCP超时，切换正确网络后头显及实际Guest的3389连接与RDP协商通过；Debug现场核验实际Windows画面与native键鼠事件，管理员确认本次头显键鼠可控制Windows；管理员对照确认PICO互联连接未断时RDP键鼠失效，须先完全断开互联；窗口消失不等于断联，底层机制与正式审核/性能/Release仍待验，保持unverified，见[连接诊断](../research/device-validation-phase6.md#remmina-连接-windows-的协议与网络诊断)。
- P6.3-025：Moonlight6.1.0-9/Mesa rev16修正A840清屏分支，源帧94/94正常，完整GPU/窗口回归及原弹窗头显复验通过，既有公共修复保留；串流未配对及整体审核未完成，保持unverified，见[闪屏根因及验证](../research/device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。

- P6.1-019：顶部目录状态提示删除、窗口操作间距与单击安装已装Debug；89项app单测、16.4秒基础smoke及imv安装循环通过，无清数据。显示窗口无法调回视野已由头显确认，当前调用只激活并保留原位置；需核对PICO Shared Space重新定位接口，页面/设置和Release待验。

- P6-013：首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp，管理主窗口仍880×600dp。447项JVM、63项window-model和Debug foot三档/3000×2000 resize/重建/显示/像素通过；完整矩阵51/54，EGL中心像素与关闭收敛三项失败。换签已清数据，rootfs/overlay、GPU及GIMP恢复，旧home/偏好未回写；当前安装包GIMP中档正式启动/150%独立进程外沿宽1099.5/1320dp、欢迎页像素通过，管理员确认当前比例正常；头显三档/远近、GIMP画布及Release开放，见[验证](../research/device-validation-phase6.md#按字号放大的首窗上限)。

本地GUI在WSLg下默认改走Wayland，用户对照确认点击、跨窗与拖拽正常；三后端foot
smoke通过。仍使用软件渲染，完整图形与冻结资产验收开放，见[宿主证据](../research/development-environment.md#本地-gui-输入验证)。

- P6-012：头显确认多窗口导航栏显示应用名及标题，复核实际最小化/恢复与正式Release。

- P6-011：当前显示改动完整Debug矩阵55/56，popup configure/commit失败；最终基础smoke16.8秒与显示专项通过，无清数据。popup、文件剪贴板实体复验和头显/Release仍开放。
- P6-005：复制文件后各窗口ANR已由两份系统栈定位为焦点回调coerceToText无界读URI/内存耗尽；修复为inline文字及64KiB UTF-8上限，Debug已装，354项JVM/6项ClipData契约/基础smoke17.8秒通过。原文件复制后的实体点击待用户复验；共享文件授权证据保留，见[验证](../research/device-validation-phase6.md#文件剪贴板触发的-anr)。
- P6.1-009：维护统一关闭与空间窗口契约的自动回归。
- P6.1-006/007：下载取消、空间准入及实际中断恢复。
- 新应用逐款维护Phase 6.3条目，部署完成且管理员确认指定版本及有效配置后勾选并标记verified。
- P6.3-012/017/019：接入Evince、Geany和File Roller；其余新应用按逐款清单推进。
- SRV-A4-005：元数据保留和直链失效恢复。

本地目录和HTTPS文件服务保留供应用使用；配置见
[本地使用](../../AppCenterServer/docs/local-testing.md)。Release 交由用户使用正式 keystore，
命令、换签数据清除和目视验收范围见 [验证说明](../research/appcenter-direct-links-validation-20261004.md)。

Chromium硬解已完成：当前商城仅提供Chromium特供版153.0.8010.36-2，使用r9 Host v2后端、原登录profile与有界软件视频重采样。Debug1.0.18同签更新和商城签名事务完成；窗口仍软件呈现，内部沙箱受限，完整审核、长稳与头显最终合成开放，见[供给与硬解完成](../research/device-validation-phase6.md#chromium特供版商城供给与硬解完成)。

- P6-019：标准FFmpeg真实硬解与Guest GPU证据保持，用户态V4L2仍为明确启用的局部适配；Chromium特供版通过专用源码后端完成硬解，不能据此宣布普通Linux设备、VA-API、跨进程FD或编码完善，见[标准适配边界](../research/linux-standard-video-decode-plan.md)。

- P6.3-010-I05：已解决；r9源码补丁、编译与导入方法已进入商城配方，153.0.8010.36-2正常入口实际QTI硬解通过；4K60同版送合成软/硬52.63/52.41次每秒，Guest CPU约降低50.6%，独立显示FPS优势未证明，见[最新对照](../research/device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。

2026-10-11按用户要求停止Chromium优化修改，仅复测默认r9同版4K60软硬解；送合成次数约52.63/52.41，Guest CPU约2.01/0.99核，未证明独立显示帧率优势。自编译Host播放器复测软/硬解GPU输出7.39/59.63次每秒，原生硬解收益保持；默认入口与登录资料保留，见[最新对照](../research/device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。
