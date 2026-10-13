# SpatialDesktop 当前进展

> 更新：2026-10-13；完整任务状态见阶段 TODO。

## 当前阶段

当前构建、部署及所有设备实验统一使用Debug和本地testing供给，默认不安排或交接Android Release。服务切版撤销旧固定发布路由已修复，保留已签路由并存；Debug14入口与imv实际HTTPS下载/签名安装通过，本轮未换装APK或清数据，见[固定来源恢复](../research/device-validation-phase6.md#debug应用中心固定发布路由恢复)。

当前Debug客户端1.0.17已同签覆盖安装，保留现有数据；SpatialStudio播放器默认内置并进入应用中心影音，正常入口选片和实际画面通过。原生4K60硬/软解各3样本的GPU输出更新中位数59.99/8.00fps，约7.50倍；管理员审核、长稳及头显最终合成开放，不推导Chromium标准硬解可用，见[播放器对照](../research/device-validation-phase6.md#spatialstudio播放器4k60软硬解对照与默认内置)。

Phase 1～5 底座已完成；Phase 6、6.1、6.2、6.3 进行中。
G3-A/G3-B 的 L1 路径通过基线验证，G4=L2 在目标设备链路不可用。
完整输入/恢复、ARM 中断矩阵、性能及 Release/头显验收仍开放。
用户换装正式签名Release清除了旧rootfs、home及已装应用，Release未接入下载来源。该次真机被换回Debug1.0.14，实际日志确认基础环境READY，恢复丢失的USB转发后14个下载项恢复，Mousepad实际下载、签名安装及列表更新通过；完整数据恢复及正式供给开放，见[换签与来源边界](../research/device-validation-phase6.md#release换签清数据与应用中心空列表)。此前Debug客户端1.0.13的14入口、Firefox/code/imv升级与文件核验属于已删除环境的验证证据。兼容复核已撤回保护降级/假成功，GIMP迟到父关系迁移已生效，首次独立阶段由上游窗口策略补齐，Debug1.0.16新建直接嵌入复验通过，LibreOffice的当前限制按对应任务维护，受影响新profile为unverified；见[兼容回退](../research/device-validation-phase6.md#已测应用兼容改动复核与暂时回退)。此前客户端1.0.6的Chromium网页全屏与透明blit已修复，完整GPU/窗口矩阵64/64通过，本轮同签名覆盖未清数据；本次范围见[网页全屏](../research/device-validation-phase6.md#chromium-网页视频全屏立即退出)，前次换签及home/设置备份见[尺寸验证](../research/device-validation-phase6.md#按字号放大的首窗上限)。

2026-10-07按用户明确要求完成1.0.5的Release构建、独立持久签名、安装与15.0秒静态smoke。
该次Release换签已清除应用数据和Linux环境，home与设置已备份但未回写。
该次Release的离线环境恢复、头显及应用功能未验；Release未接入本地测试应用中心，VS Code不能经该来源重装。
证据及恢复边界见[Release验证](../research/device-validation-phase6.md#vs-code-修复版本的-release-构建与安装)。

2026-10-09按用户要求试用公共滚轮8连续单位/格，v120同步保持格数；Debug客户端1.0.15已覆盖安装，无清数据，窗口模块64项及基础smoke通过。imv5.0.1-4原始缩放源码/制品摘要与签名重装核对通过，最终带图启动仍无有效Surface，动态缩放及实体手感未验，保持unverified，见[滚轮试用](../research/device-validation-phase6.md#鼠标滚轮8单位与原版imv测试)。


2026-10-09 VS Code终端错位已由共享Fontconfig规则恢复解决，用户实际复验确认；设备等宽匹配及离线生成检查通过，新底座资产和APK尚未重建部署，其它验证范围不变，见[字体诊断](../research/device-validation-phase6.md#vs-code-集成终端字体诊断)。

应用中心使用schema v4签名目录，每应用或套件只下载一个完整依赖tar.gz，校验解包后本地安装。
当前14个下载入口共12个合集；LibreOffice三入口共用一个套件包，foot内置。独立HTTPS文件服务仅提供合集，目录和文件origin按配置使用USB reverse或LAN。各款配方与版本清单统一生成
APK安装/启动规则及服务输入；展示文案、审核状态和全部列表顺序在客户端维护。
应用使用说明默认留空，仅在用户明确指定该应用的说明内容时准备文案及其翻译；VS Code与imv说明及imv英文说明已删除并覆盖安装Debug客户端1.0.6。78项目录测试、实际已安装/发现字段清空及16.2秒基础smoke通过，无清数据、无Linux测试窗口；头显中英文详情及本次Release待验，见[说明清空验证](../research/device-validation-phase6.md#应用使用说明清空)。
旧配置的管理员确认作为指定版本/启动契约证据；客户端1.0.7已撤回共享bwrap、Firefox保护关闭、LibreOffice直启和imv倍率，受影响任务重新开放，新profile不继承旧verified。foot/mpv既有范围保留；完整安全隔离、Chromium GPU及其他受影响应用的功能仍未完成。
应用可用性、自动矩阵、平台Gate和APK Release分别维护；文档/skill整理不触发设备补测。
供给规则见[供给规范](../../AppCenterServer/apps/README.md)，
当前版本及安装/网页证据见[应用中心验证](../research/appcenter-direct-links-validation-20261004.md)。

SpatialStudio管理页已包含首页、应用中心、窗口管理、下载更新、设置；应用中心只是安装管理子模块。
“全部”只汇总应用中心官方可下载入口；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
顶部透明黑色加粗标签以细下划线标明选中；分类默认全部，透明圆角图标条目、选中浅底深色。
卡片/按钮协调浅色；详情返回栏及简介/说明/信息/卸载分层。卸载直接执行并保留详情，
底部单行覆盖提示在完成后自动隐藏；真机imv离线卸载/单次点击缓存重装通过，安装无需二次确认。
设置按常规/文件/关于分组左右呈现；文字大小默认中，大150%/中125%/小100%各占一行，
重启单独置于下方；本机路径注明对应设备位置，两个版本独立。真机16入口/分类已在clientVersion 1.0.4核对通过；Thunar/Firefox前置，QQ/Moonlight/Remmina后置，imv按普通应用规则直接打开，文件关联保持；配置主机检查通过，更新后的APK界面及实际启动未验。
管理页Debug布局证据保持；当前真机为Debug，下载目录和基础环境已恢复，完整用户数据及应用功能恢复、头显逐页布局与点击仍待验。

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


Chromium硬解已完成：当前商城仅提供Chromium特供版153.0.8010.36-4，使用r9 Host v2后端、原登录profile与有界软件视频重采样。Debug1.0.20同签更新和商城签名事务完成；窗口仍软件呈现，内部沙箱受限，完整审核、长稳与头显最终合成开放，见[供给与硬解完成](../research/device-validation-phase6.md#chromium特供版商城供给与硬解完成)。

Chromium最小硬解r13（153.0.8010.36-5）与Debug1.0.21已完成签名供给、商城安装及正常入口复验；保留Host解码接入、必要编译修复和公共平台正确性处理，撤除附加绘制补丁与动画实验，约25GB重复产物已清理。首次自动播放一次断连后重播正常，保留一份r12回退；原因、完整应用审核及长稳仍开放，见[最小硬解修订](../research/device-validation-phase6.md#chromium-最小硬解修订)。

P6.1-025：应用中心已增加有确认的“卸载并清除应用数据”和“重置应用”，普通卸载保留资料；8款/10入口已按版本核实配置，另4款不启用。Debug1.0.15保留数据部署，221项客户端、122项服务器及11项Android夹具检查，imv实际重置/清除卸载/恢复、普通卸载保留与四象限像素通过；自有测试已清理，头显交互独立待验，见[数据管理验证](../research/device-validation-phase6.md#应用数据清除与重置)。

## 下一步

- P6.3-024-I06：用户确认VS Code视频整体流畅但音画偶发卡顿；现场原厂媒体库映射、Host硬解调用及Android codec资源核对指向软件解码，具体卡顿因果未证，见[现场监控](../research/device-validation-phase6.md#vs-code-视频解码路径现场监控)；共享GPU及按ABI媒体库适配仍为候选，见[批量适配调研](../research/electron-performance-adaptation.md)。

- P6-019：标准FFmpeg真实硬解与Guest GPU证据保持，用户态V4L2仍为明确启用的局部适配；Chromium特供版通过专用源码后端完成硬解，不能据此宣布普通Linux设备、VA-API、跨进程FD或编码完善，见[标准适配边界](../research/linux-standard-video-decode-plan.md)。

- P6.3-003/024：最终Debug的Thunar符号图标及目录导航已复验通过，另有PNG拒绝待关联具体资源；VS Code已部署CLI修订7与Debug1.0.15，正常命令无额外提示；当前无Surface及进程重启使本轮画面复验开放，旧修订6的项目/终端证据保留；宿主原隔离能力仍受限，见[现场区分](../research/device-validation-phase6.md#多应用启动失败的现场区分)。

- P6.3-004/P6-017：共享解析补齐有界XML包含及CSS优先级，Debug1.0.13保留数据部署；主机10项、真机产品传输11项及真实GTK六种调色通过，GIMP/Thunar实际图标与对应操作通过。管理员确认GIMP3.2.6-2及当前配置全部处理完成，标记verified并结束应用专项；共享窗口层的晚到父关系迁移有效；2026-10-09定位到GIMP默认策略漏报已知父关系，采用上游配置在显示前声明，Debug1.0.16首次直接嵌入与取消后主窗保留通过；既有通用设父/换父/清父与resize/recreate像素通过，见[父子关系修复](../research/device-validation-phase6.md#gimp-新建图像对话框的迟到父子关系)。系统首次默认已生效；重装保留的小尺寸已按用户要求修正，Debug1.0.14原窗口及保留会话副本首启均2150×1266，其余配置保持，见[尺寸验证](../research/device-validation-phase6.md#gimp重装后的初始窗口尺寸)。

- 应用安装与验证使用[问题记录格式](todo-format.md#应用问题记录)和[逐款TODO](phases/phase-6.3.md)；按[故障处理流程](../../.agents/skills/spatial-app-deployment/references/application-troubleshooting.md)先确定真机支持范围与具体根因，再判断责任层修复、能力受限或已接受降级，不以启动成功强行扩展兼容。取消目标和过程删除，当前限制保留；实施修改后实际复验，通过后原位保留解决摘要。规范更新不触发设备补测。

- P6.3-027：已完成已测入口历史/当前兼容代码复核及暂时回退；PRoot如实反馈namespace和memfd，ARM64最小对照通过，code5/imv4实际签名升级与摘要核验通过。当前宿主namespace能力不足，原始保护失败保留；详见[复核清单](../research/application-compatibility-audit.md)。

- P6.1-024：完整升级计划已能复核同签名目录中的其它已缓存应用合集，原PackageService事务通过；缺缓存仍拒绝，未缓存跨应用合集的准备/取消策略待设计。

- P6.3-011：157.0-2封印适配及签名文件已核验；最终Debug越过公共图标断言并显示浏览器，页面为空且子进程调用99、信号31持续失败，拒绝来源待定位。未放宽保护；网页、媒体及完整隔离仍开放，见[当前部署](../research/device-validation-phase6.md#交付制品与部署状态)。

- P6-007/011：Chromium哔哩哔哩视频全屏回执缺失已修复，透明blit补clear消除圆角alpha积累；Debug 1.0.6完整64/64矩阵、实际网页进退/全屏缩放/重建及约36秒播放通过，无清数据。对应共享修复保留，用户确认当前全屏有效；其余头显及Release待验，见[网页全屏](../research/device-validation-phase6.md#chromium-网页视频全屏立即退出)。

- P6.3-010-I05：已解决；r9源码补丁、编译与导入方法已进入商城配方，153.0.8010.36-2正常入口实际QTI硬解通过；4K60同版送合成软/硬52.63/52.41次每秒，Guest CPU约降低50.6%，独立显示FPS优势未证明，见[最新对照](../research/device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。

- 开发供给恢复已完成：Git跟踪12个GitCode合集直链/大小/hash及匹配1.0.5清单，脚本依次下载并生成本机签名目录/TLS，运行目录只含本地HTTPS链接；97项主机检查、真实下载及本地双服务验证通过，未改变真机或Release来源。流程见根目录[应用中心指南](../../APP-CENTER.md)。

- 应用中心来源失配已修复：Debug 1.0.5匹配已发布目录，完整14项恢复，无清数据；构建前校验发布及完整应用契约，拒绝未发布来源。详见[来源恢复](../research/appcenter-source-repair-20261007.md)。


- 当前本地供给为compatibility-audit-20261007，匹配客户端1.0.7、共享入口包2.0.5-6、code5/imv4及新启动profile，12合集/14下载入口；新配置仍待功能确认。Remmina-RDP的1.0.6冻结输入作为复用来源，其既有安装/GPU证据不扩大为当前兼容配置通过。GitCode已上传的1.0.5用于恢复开发机本地供给；1.0.6与1.0.7尚未纳入公共下载清单，公网客户端/Release供给仍待验。

- P6.3-024：用户接受的沙箱关闭配置及收录身份保持；code1.140.0-7、客户端1.0.15和入口包2.0.5-10已签名部署，未清数据。真实CLI正常输出空、未知参数仍提示；两次逻辑出窗未取得Surface画面，停止追加测试，图形复验开放。旧修订6项目/终端范围与当前CLI结果分别保留，见[CLI与设备范围](../research/device-validation-phase6.md#vs-code-正常命令的额外提示)。
- P6.3-026：Remmina已补齐FreeRDP 3.32.1官方依赖，clientVersion 1.0.6实际加载RDP/VNC，Remmina与Thunar普通启动像素通过；图形准备阻塞已恢复。头显误连Wi-Fi导致TCP超时，切换正确网络后头显及实际Guest的3389连接与RDP协商通过；Debug现场核验实际Windows画面与native键鼠事件，管理员确认本次头显键鼠可控制Windows；管理员对照确认PICO互联连接未断时RDP键鼠失效，须先完全断开互联；窗口消失不等于断联，底层机制与正式审核/性能/Release仍待验，保持unverified，见[连接诊断](../research/device-validation-phase6.md#remmina-连接-windows-的协议与网络诊断)。
- P6.3-025：Moonlight6.1.0-9本机AVC/HEVC硬解通过；Mesa rev16修正A840清屏分支，源帧94/94正常，完整GPU/窗口回归及原弹窗头显复验通过，既有公共修复保留；串流未配对及应用审核未完成，保持unverified，见[弹窗诊断](../research/device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。

- P6.1-019：顶部目录状态提示删除、窗口操作间距与单击安装已装Debug；89项app单测、16.4秒基础smoke及imv安装循环通过，无清数据。显示窗口无法调回视野已由头显确认，当前调用只激活并保留原位置；需核对PICO Shared Space重新定位接口，页面/设置和Release待验。

- P6-013：首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp，管理主窗口仍880×600dp。447项JVM、63项window-model和Debug foot三档/3000×2000 resize/重建/显示/像素通过；完整矩阵51/54，EGL中心像素与关闭收敛三项失败。换签已清数据，rootfs/overlay、GPU及GIMP恢复，旧home/偏好未回写；当前安装包GIMP中档正式启动/150%独立进程外沿宽1099.5/1320dp、欢迎页像素通过，管理员确认当前比例正常；平台头显三档/远近及Release开放，见[验证](../research/device-validation-phase6.md#按字号放大的首窗上限)。

本地GUI在WSLg下默认改走Wayland，用户对照确认点击、跨窗与拖拽正常；三后端foot
smoke通过。仍使用软件渲染，完整图形与冻结资产验收开放，见[宿主证据](../research/development-environment.md#本地-gui-输入验证)。

- P6-012：头显确认多窗口导航栏显示应用名及标题，复核实际最小化/恢复与正式Release。

- P6-011：当前显示改动完整Debug矩阵55/56，popup configure/commit失败；最终基础smoke16.8秒与显示专项通过，无清数据。popup、文件剪贴板实体复验和头显/Release仍开放。
- P6-005：复制文件后各窗口ANR已由两份系统栈定位为焦点回调coerceToText无界读URI/内存耗尽；修复为inline文字及64KiB UTF-8上限，Debug已装，354项JVM/6项ClipData契约/基础smoke17.8秒通过。原文件复制后的实体点击待用户复验；共享文件授权证据保留，见[验证](../research/device-validation-phase6.md#文件剪贴板触发的-anr)。
- P6-018：核对系统关闭后重新承载保存提示的空间位置恢复能力；GIMP已完成，后续按共享宿主机制诊断。
- P6.1-009：维护统一关闭与空间窗口契约的自动回归。
- P6.1-006/007：下载取消、空间准入及实际中断恢复。
- 新应用逐款维护Phase 6.3条目，部署完成且管理员确认指定版本及有效配置后勾选并标记verified。
- P6.3-012/017/019：接入Evince、Geany和File Roller；其余新应用按逐款清单推进。
- SRV-A4-005：元数据保留和直链失效恢复。

本地目录和HTTPS文件服务保留供应用使用；配置见
[本地使用](../../AppCenterServer/docs/local-testing.md)。Release 交由用户使用正式 keystore，
命令、换签数据清除和目视验收范围见 [验证说明](../research/appcenter-direct-links-validation-20261004.md)。

B站正常入口纹理放大回退已由r9修复，用户确认小屏/全屏流畅；r10仅补媒体trace，实际B站播放器全屏短采样确认软件绘制P95约26ms与调度尾延迟，解码吞吐仍约60帧；默认恢复r9并保留登录资料，持续60帧、供给与长稳开放，见[出帧延迟诊断](../research/device-validation-phase6.md#chromium剩余出帧延迟诊断与r10采样)。

2026-10-11按用户要求停止Chromium优化修改，仅复测默认r9同版4K60软硬解；送合成次数约52.63/52.41，Guest CPU约2.01/0.99核，未证明独立显示帧率优势。自编译Host播放器复测软/硬解GPU输出7.39/59.63次每秒，原生硬解收益保持；默认入口与登录资料保留，见[最新对照](../research/device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。
