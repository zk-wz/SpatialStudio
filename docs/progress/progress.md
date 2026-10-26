# SpatialDesktop 当前进展

2026-10-17，首次引导与首页最近使用已实现：首次启动关闭管理窗口，改用关闭材质背景和自动隐藏标题栏的 WindowContainer 作为文字层，直接叠加环境；欢迎页点击“开始”后才准备环境，三段说明页右进左出滑动、底部状态保持、完成页转圈/对勾/成功音效按状态切换，完成标记使重启直接进入管理页，设置页可重新播放引导且不删除运行环境；管理页安装/启动/事务反馈改用官方 Snackbar。首页改为可滚动的最近应用胶囊与最近文件行，最近应用只记录手动成功启动，最近文件只读 XBEL 并过滤日志/临时/隐藏路径。PICO Emulator 6.1 画面、编译/JVM/模块边界/design-style 通过；真机/头显可听音量、文件点击及关闭窗口后小蓝图标开放，见 [P6.1-027](phases/phase-6.1.md) 与[首次引导与最近使用](../research/device-validation-phase6.md#首次引导与首页最近使用pico-emulator-61)。

2026-10-17，管理页按PICO窗口模型重构：窗口外TabBar（默认图标、hover展开标签）、左侧无标题分类Augment、左上返回Augment、标题行搜索+旋转刷新按钮；设置页改为SegmentControl，应用卡片补充分类/版本并改为三列；Debug在PICO Emulator 6.1实际画面确认首页、应用中心、设置与详情，app JVM、模块边界与design-style校验通过，见[P6.1-019](phases/phase-6.1.md)与[窗口化导航](../research/device-validation-phase6.md#pico-emulator-61-管理页窗口化导航)。TabBar hover动画、头显交互、英文运行、列表溢出与Release未验证。

2026-10-17，UI优化分支已完成全局宿主环境迁移及 PICO SDK 6.1.9 升级，版本目录、版本清单与诊断常量一致；补齐全局 sense/tracking 缓存，删除 6.0.0 制品、描述符和专属转换缓存后，离线 Debug 编译、模块测试、依赖解析、JNI 与签名检查通过，见 [P1-005/P1-006](phases/phase-1.md) 与[环境证据](../research/development-environment.md)。ADB 无在线设备，SDK 运行和画面未验证；Ubuntu 未实测，不改变现有应用或真机验收状态。

2026-10-16，GitCode日期批次已发布当前19个应用合集（7新增、7版本更新、5合集更新，约11.48 GiB），默认恢复直链匹配1.0.42，旧批次保留；运行目录及HTTPS来源保持。整体Debug构建及主机审核通过，改动按目标分组整理；详见[发布核对](../../AppCenterServer/docs/gitcode-release-audit-20261016.md)及[审核记录](../research/pre-push-review-20261016.md)。

2026-10-18，用户从正常入口打开Blender牛油果工程推翻了应用级早停结论：4秒KGSL退休监控结束Blender进程组后，GMU抢占故障、context unregister失败和平台全局GPU恢复仍然发生。修订18源码、制品、配置、运行器环境过滤及后续看门狗设计已全部撤销，恢复普通rev17启动路径；SpatialStudio不再判断或关闭疑似GPU卡死应用。客户端1.0.45和`no-blender-20261018-r1`已从应用中心及本地列表下架Blender，合集核验、Debug构建和真机静态目录检查通过，只保留命令行操作文档并等待厂商隔离能力，见[下架验证](../research/device-validation-phase6.md#blender应用中心下架与普通运行路径恢复)及[构建与故障记录](../../AppCenterServer/docs/blender-validation.md)。

2026-10-16，内置播放器Debug1.0.42保留数据部署，底栏自身不加下方圆角，但整体按主窗口共享小圆角裁切；69项本轮主机检查、初始/播放/缩小状态下角透明区及实际播放通过。固定深色浮窗与控制恢复保持，头显、完整像素Gate和应用审核开放，见[底栏边界修复](../research/device-validation-phase6.md#播放器底栏继承主窗口小圆角裁切)。

2026-10-16，应用中心官方应用已改为APK静态清单，用户自装入口动态扫描；浏览不联网，点击安装才请求签名供给，连接失败明确反馈。Debug1.0.39保留数据部署，21个下载入口及内置播放器离线冷启动、Postman卸载卡片保留和恢复重装通过；289项主机检查及模块边界通过，见[静态清单与按需下载](../research/device-validation-phase6.md#应用中心静态清单与按需下载)。

2026-10-15，ChatGPT官方ARM64桌面应用26.1007.71326修订3与Debug客户端1.0.36已部署，名称修正、实际签名升级及数据保留通过；修订3仅包元信息变化，原修订2登录画面证据与用户接受的图形配置保持，认证地区限制、命令隔离及审核仍开放，见[兼容核验](../research/device-validation-phase6.md#codex官方桌面应用兼容核验)。

> 更新：2026-10-18；完整任务状态见阶段 TODO。

浏览器安装后默认关联已随Chromium153.0.8010.36-7、Firefox157.0.1-4及Debug1.0.35部署，供给为browser-defaults-20261015-r2；缺省初始化、保留选择及正确桌面身份通过，Firefox设置页与Chromium原生改选成功，Chromium按钮目视开放，见[默认浏览器](../research/device-validation-phase6.md#浏览器安装后的默认关联与设置页切换)。

DeepSeek Harness官方0.2.1-alpha.3修订3及Debug1.0.38已签名升级，供给为deepseek-harness-20261015-r3（376包/19合集/21下载入口）。两份捆绑依赖的空帧写入已修复，主页面60秒58次心跳应答且零断开，临时观察器已清理；保留关闭图形沙箱的既有参数，命令权限和管理员审核仍开放，见[真机记录](../research/device-validation-phase6.md#空websocket帧发送修复与复验)。

## 当前阶段

共享Emoji字体已随APK离线供给，新rootfs初始化和已有环境会话启动自动补齐；Debug保留数据升级、132项主机检查及Discord正常入口复验通过，原空框恢复彩色表情。现有字体与标准回退规则保持，见[自动供给与复验](../research/device-validation-phase6.md#共享emoji字体自动供给与复验)。

主窗口已新增“高级”说明页，按审核文案分段介绍PRoot架构、能力/限制、Guest root与联系占位，配套中英文资源；所有页面滚动区域统一接入位置滑块及淡出样式。Debug1.0.38保留数据部署，99项app JVM、基础smoke及中文内容/网格/分类侧栏滚动像素通过；同轮APK画面范围、英文运行与头显未验项见[高级与滚动条验证](../research/device-validation-phase6.md#高级说明页与管理窗口统一滚动条)。

Linux内容圆角已由整像素阶梯裁切改为GPU亚像素抗锯齿，保留12dp透明留边与8dp半径；Debug1.0.37保留数据覆盖安装，四角11档alpha、方向/颜色、重复呈现及终端resize/recreate通过。头显最终观感待确认，见[圆角验证](../research/device-validation-phase6.md#linux内容圆角抗锯齿)。

无文字旋转占位已实现并包含在设备当前Debug中，真实窗口首个空提交后出现，实际内容成功交换后同窗切换；自然尺寸、提前退出、重建及当前版Chromium正常入口通过。resize排序已修正，双窗、父关系迁移与菜单回归通过；不同APK证据分开记录，最小平面几何裁剪及头显体验开放，启动耗时本身未优化，见[旋转占位](../research/device-validation-phase6.md#linux窗口旋转占位与首帧切换)。

2026-10-14，当次应用中心20项全部包含19个下载入口及内置播放器，自装程序只归其他应用；Chromium普通简介下方独立红字使用用户原句，Debug清单1.0.32已覆盖安装，Chromium与Slack的实际详情画面通过，未清数据，见[简介与红字](../research/device-validation-phase6.md#chromium普通简介与独立红字提示)。搜索占位文字强制单行、播放器默认播放工具文案、审核通过的SVG图标及滚动条保持，见[搜索与文案](../research/device-validation-phase6.md#应用中心搜索单行与播放器文案)和[列表与滚动条](../research/device-validation-phase6.md#应用中心全部列表滚动条与播放器svg图标)，头显体验待确认。

当前构建、部署及所有设备实验统一使用Debug和本地testing供给，默认不安排或交接Android Release。服务切版撤销旧固定发布路由已修复，保留已签路由并存；应用中心现使用deepseek-harness-20261015-r3签名供给，Debug客户端1.0.38已同签名覆盖安装且未清数据；此前1.0.25的Electron应用范围保持，见[Electron应用验证](../research/device-validation-phase6.md#electron新应用接入)。

SpatialStudio播放器默认内置并进入应用中心全部与影音，现使用用户审核通过的原创SVG图标；正常入口选片和实际画面通过。原生4K60硬/软解各3样本的GPU输出更新中位数59.99/8.00fps，约7.50倍；管理员审核、长稳及头显最终合成开放，不推导Chromium标准硬解可用，见[播放器对照](../research/device-validation-phase6.md#spatialstudio播放器4k60软硬解对照与默认内置)。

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
当前21个下载入口共19个合集；LibreOffice三入口共用一个套件包，foot内置。独立HTTPS文件服务仅提供合集，目录和文件origin按配置使用USB reverse或LAN。各款配方与版本清单统一生成
APK安装/启动规则及服务输入；展示文案、审核状态和全部列表顺序在客户端维护。
应用使用说明默认留空，仅在用户明确指定该应用的说明内容时准备文案及其翻译；VS Code与imv说明及imv英文说明已删除并覆盖安装Debug客户端1.0.6。78项目录测试、实际已安装/发现字段清空及16.2秒基础smoke通过，无清数据、无Linux测试窗口；头显中英文详情及本次Release待验，见[说明清空验证](../research/device-validation-phase6.md#应用使用说明清空)。
旧配置的管理员确认作为指定版本/启动契约证据；客户端1.0.7已撤回共享bwrap、Firefox保护关闭、LibreOffice直启和imv倍率，受影响任务重新开放，新profile不继承旧verified。foot/mpv既有范围保留；完整安全隔离、Chromium GPU及其他受影响应用的功能仍未完成。
应用可用性、自动矩阵、平台Gate和APK Release分别维护；文档/skill整理不触发设备补测。
供给规则见[供给规范](../../AppCenterServer/apps/README.md)，
当前版本及安装/网页证据见[应用中心验证](../research/appcenter-direct-links-validation-20261004.md)。

SpatialStudio管理页已包含首页、应用中心、窗口管理、下载更新、设置；应用中心只是安装管理子模块。
“全部”汇总应用中心所有官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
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
维护与准备见 [TEST-CASES.md](../../TEST-CASES.md)。
6个完整素材大小/hash核对通过；629MB WebM本轮未重新完整下载，其余5个通过直连下载。

管理页已支持中文/英文及跟随系统，所有zh默认中文，其余英文；选择即时生效并持久保存，应用中心名称/简介和固定状态提示同步切换。英文搜索占位为Search。Linux每次启动独立使用系统语言；Debug实测管理页英文时Guest仍为zh_CN.UTF-8，glibc加载通过。主机与最终基础smoke通过，无清数据；系统实际切为英文/繁体的真机扩展、其他应用自身语言包、头显和Release开放，见[语言验证](../research/device-validation-phase6.md#管理页语言与guest系统语言)。

官方与本地分类已接入：Vim专门展示/图标/动作策略删除，所有客户端清单只保留平台内置终端额外入口；同包辅助入口及同名应用不借用官方规则。Debug实际全部14项，Vim和临时同名多分类desktop只归其他；图标及16.5秒基础smoke通过，无清数据。P6.1-022的头显中英文分类交互与Release APK待验，见[分类验证](../research/device-validation-phase6.md#官方供给与其他应用分类)。

P6-016：设置 → 常规 → 键盘使用一句简短说明及显示/隐藏虚拟键盘入口按钮，缺省隐藏、已有选择保留；可隐藏Linux窗口点击后的软键盘入口，立即生效并持久保存；当前Debug已安装并选隐藏。370项JVM、真实Android连接19项、终端窗口开关/编辑焦点/重建恢复及基础smoke17.5秒通过，无清数据。完整矩阵39/46、GPU供给相关7项失败；用户头显确认图标不出现且中文候选正常，并测试采纳简短文案及默认隐藏，P6-016完成；候选选择/切窗/缩放扩展及Release独立待验，见[键盘设置](../research/device-validation-phase6.md#linux软键盘入口设置)。


Chromium硬解已完成：当前商城仅提供Chromium特供版153.0.8010.36-4，使用r9 Host v2后端、原登录profile与有界软件视频重采样。Debug1.0.20同签更新和商城签名事务完成；窗口仍软件呈现，内部沙箱受限，完整审核、长稳与头显最终合成开放，见[供给与硬解完成](../research/device-validation-phase6.md#chromium特供版商城供给与硬解完成)。

Chromium最小硬解r13（153.0.8010.36-5）与Debug1.0.21已完成签名供给、商城安装及正常入口复验；保留Host解码接入、必要编译修复和公共平台正确性处理，撤除附加绘制补丁与动画实验，约25GB重复产物已清理。首次自动播放一次断连后重播正常，保留一份r12回退；原因、完整应用审核及长稳仍开放，见[最小硬解修订](../research/device-validation-phase6.md#chromium-最小硬解修订)。

P6.1-025：应用中心已增加有确认的“卸载并清除应用数据”和“重置应用”，普通卸载保留资料；8款/10入口已按版本核实配置，另4款不启用。Debug1.0.15保留数据部署，221项客户端、122项服务器及11项Android夹具检查，imv实际重置/清除卸载/恢复、普通卸载保留与四象限像素通过；自有测试已清理，头显交互独立待验，见[数据管理验证](../research/device-validation-phase6.md#应用数据清除与重置)。

## 下一步

- P6.3-010-I11：Chromium启动采样发现音频前置等待常驻命令退出3秒，浏览器命令至首图约5秒；首图后宿主首帧约0.19秒，开窗由图像提交事件触发。Linux链接新进程首帧约5.4秒、已运行同窗转交约3.15秒，直接调用对照约2秒。普通Arch Wayland同样等首buffer，额外宿主承载约0.18～0.19秒整段，并非原生对照净差。服务就绪等待与重复准备优先优化，尚未修改，见[桌面对照](../research/device-validation-phase6.md#普通arch桌面与空间窗口启动时序对照)及[启动分段诊断](../research/device-validation-phase6.md#chromium启动耗时分段诊断)。

- P6.3-005/006/007：LibreOffice公共路径与启动器检查已修复，26.8.0-3签名升级、Debug正常三入口、图标及代表性保存通过；保存重开、公式与幻灯播放通过，管理员与头显确认待完成，见[启动修复](../research/device-validation-phase6.md#libreoffice启动链与历史配置复核)。

- P6.3-010-I10/024-I08：系统因默认32子进程上限清退PRoot；用户接受调至256，最终Debug双应用启动、交互和正常关闭通过，数据保留。共享退出检测真机及79项单测通过，见[并发启动](../research/device-validation-phase6.md#chromium与vs-code并发启动失效)。

- P6.3-024-I06：用户确认VS Code视频整体流畅但音画偶发卡顿；现场原厂媒体库映射、Host硬解调用及Android codec资源核对指向软件解码，具体卡顿因果未证，见[现场监控](../research/device-validation-phase6.md#vs-code-视频解码路径现场监控)；共享GPU及按ABI媒体库适配仍为候选，见[批量适配调研](../research/electron-performance-adaptation.md)。

- P6-019：标准FFmpeg真实硬解与Guest GPU证据保持，用户态V4L2仍为明确启用的局部适配；Chromium特供版通过专用源码后端完成硬解，不能据此宣布普通Linux设备、VA-API、跨进程FD或编码完善，见[标准适配边界](../research/linux-standard-video-decode-plan.md)。

- P6.3-003/024：最终Debug的Thunar符号图标及目录导航已复验通过，另有PNG拒绝待关联具体资源；VS Code已部署CLI修订7与Debug1.0.15，正常命令无额外提示；当前无Surface及进程重启使本轮画面复验开放，旧修订6的项目/终端证据保留；宿主原隔离能力仍受限，见[现场区分](../research/device-validation-phase6.md#多应用启动失败的现场区分)。

- P6.3-004/P6-017：共享解析补齐有界XML包含及CSS优先级，Debug1.0.13保留数据部署；主机10项、真机产品传输11项及真实GTK六种调色通过，GIMP/Thunar实际图标与对应操作通过。管理员确认GIMP3.2.6-2及当前配置全部处理完成，标记verified并结束应用专项；共享窗口层的晚到父关系迁移有效；2026-10-09定位到GIMP默认策略漏报已知父关系，采用上游配置在显示前声明，Debug1.0.16首次直接嵌入与取消后主窗保留通过；既有通用设父/换父/清父与resize/recreate像素通过，见[父子关系修复](../research/device-validation-phase6.md#gimp-新建图像对话框的迟到父子关系)。系统首次默认已生效；重装保留的小尺寸已按用户要求修正，Debug1.0.14原窗口及保留会话副本首启均2150×1266，其余配置保持，见[尺寸验证](../research/device-validation-phase6.md#gimp重装后的初始窗口尺寸)。

- 应用安装与验证使用[问题记录格式](todo-format.md#应用问题记录)和[逐款TODO](phases/phase-6.3.md)；按[故障处理流程](../../AGENTS.md#32-开始编码前的调研)先确定真机支持范围与具体根因，再判断责任层修复、能力受限或已接受降级，不以启动成功强行扩展兼容。取消目标和过程删除，当前限制保留；实施修改后实际复验，通过后原位保留解决摘要。规范更新不触发设备补测。

- P6.3-027：已完成已测入口历史/当前兼容代码复核及暂时回退；PRoot如实反馈namespace和memfd，ARM64最小对照通过，code5/imv4实际签名升级与摘要核验通过。当前宿主namespace能力不足，原始保护失败保留；详见[复核清单](../research/application-compatibility-audit.md)。

- P6.1-024：当前代码已支持完整升级计划缺失的跨应用签名合集下载及缓存修复，主机检查通过；既有Debug事务证据仅覆盖缓存复核，未缓存分支及取消仍待针对性验证。

- P6.3-011-I09已解决：Firefox157.0.1-2及Debug客户端1.0.29已安装，应用中心返回软件版本157.0.1；正常入口百度HTTPS实图、点击及正常关闭通过，未清浏览资料。新版媒体与完整审核未验，旧157.0-2的H.264软解证据不代替新版实播，见[版本与供给](../research/device-validation-phase6.md#firefox15701供给与软件版本展示)。
- P6.3-011-I08：用户原Firefox窗口新HTTPS请求停滞；同UID Guest curl返回200且Firefox DNS成功，具体失败原因未定位。设备后续更新并重启至Debug1.0.25，新Firefox进程同页加载成功；旧会话进入恢复页面，见[网络诊断](../research/device-validation-phase6.md#firefox现有窗口新网页连接停滞)。

- P6-007/011：Chromium哔哩哔哩视频全屏回执缺失已修复，透明blit补clear消除圆角alpha积累；Debug 1.0.6完整64/64矩阵、实际网页进退/全屏缩放/重建及约36秒播放通过，无清数据。对应共享修复保留，用户确认当前全屏有效；其余头显及Release待验，见[网页全屏](../research/device-validation-phase6.md#chromium-网页视频全屏立即退出)。

- P6.3-010-I05：已解决；r9源码补丁、编译与导入方法已进入商城配方，153.0.8010.36-2正常入口实际QTI硬解通过；4K60同版送合成软/硬52.63/52.41次每秒，Guest CPU约降低50.6%，独立显示FPS优势未证明，见[最新对照](../research/device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。

- 开发供给恢复已完成：Git跟踪19个GitCode合集直链/大小/hash及匹配1.0.42清单，旧1.0.5清单与批次保留，脚本依次下载并生成本机签名目录/TLS，运行目录只含本地HTTPS链接；97项主机检查、真实下载及本地双服务验证通过，未改变真机或Release来源。流程见根目录[应用中心指南](../../APP-CENTER.md)。

- 应用中心来源失配已修复：Debug 1.0.5匹配已发布目录，完整14项恢复，无清数据；构建前校验发布及完整应用契约，拒绝未发布来源。详见[来源恢复](../research/appcenter-source-repair-20261007.md)。


- 当前本地供给为no-blender-20261018-r1，匹配客户端1.0.45、19合集及21下载入口；Blender仅保留命令行候选，各应用审核按Phase 6.3独立维护，公网客户端及正式APK供给仍待验。

- P6.3-005：LibreOffice恢复弹窗被迟到交互回调缩回旧边界，实际按钮裁切；精确点击证明应用仍处理输入。共享临时尺寸状态已修复并保留数据安装，用户确认恢复弹窗点击正常；72项窗口单测及完整Debug62/62通过，完整办公审核开放，见[恢复弹窗诊断](../research/device-validation-phase6.md#libreoffice恢复弹窗裁切与输入诊断)。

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

2026-10-13：四款Electron供给已更新至Debug客户端1.0.25，商店名称、正式简介、图标及Discord/Slack社区客户端提示已接入；两款社区包共升级通过，正常入口均有实际画面。SpatialStudio播放器换用独立原创图标；账号及完整功能验收仍开放，见[Electron应用验证](../research/device-validation-phase6.md#electron新应用接入)。
QQ 3.2.34-53644修订3已在Debug客户端1.0.28通过签名更新；仅QQ恢复获用户接受的无沙箱与早期图形参数，应用中心正常入口显示实际登录窗，原秒退已解决。登录后功能与管理员确认待验，审核保持unverified；当前宿主仍不支持其原始内部沙箱，见[QQ验证](../research/device-validation-phase6.md#qq-linux-安装验证)。

2026-10-16：微信4.1.13.26-2已在应用中心社交分类，用户确认GPU修订17公众号花屏解决，见[产品复验](../research/device-validation-phase6.md#公共驱动修复与修订17复验)。共享初始字体新增中日韩与扩展符号两款，Debug保留数据部署，50项检查及真机自动补齐、联合字形覆盖通过，见[字体供给](../research/device-validation-phase6.md#扩展初始中文与符号字体供给)；微信原昵称待手机登录后复验，主窗另一问题及应用审核开放。
