# 初始化、版本与预装

[安装、应用目录与供给](README.md)

## 独立初始化进度Debug仅安装

2026-11-02，初始化验证使用独立包com.zkwz.spatialstudio.initialization.progress。初始化配方提供15项操作分段，签名本地安装与后置检查、文件原子替换及rootfs使用权保持；主机测试、构建与设备运行分别验收。当前版本规则及构造检查见[实现记录](../../research/delivery/initialization-progress-20261102.md)。本轮格式调整不新增设备初始化或图形验证结论，Release不在范围。

## 清空数据后的冷构建Debug仅安装

2026-11-02，用户授权清空旧SpatialStudio及数据后要求从零构建，随后明确限定只编译安装、运行由用户测试。主包、初始化验证包和仪器测试包均清数据卸载；原rootfs、Linux HOME和已装Guest软件未恢复。最终正常包名Debug为Android版本1.0（1），应用中心选择1.0.56，APK为2074045576字节，SHA-256为9aea308f583867422e945cf76f9874b62928fc9ed16d25118ca7016ba25dc985。

完整冷构建重试、768项JVM、213项供给检查（7跳过）、最终APK固定载荷/签名检查通过，使用--no-launch安装成功。安装后的首次静态检查为stopped=true、notLaunched=true且进程不存在；交接前复查进程已出现、这两个标记已为false。本轮没有执行启动命令，没有停止或干预后续进程；没有执行rootfs初始化、Guest命令、图形操作或GPU运行验证。使用与环境可用性由用户后续测试，Android Release不在范围。

本地testing来源initial-a1-20261102-r1含24个合集，APK公钥/来源、实际a1基线和签名目录匹配；目录/HTTPS服务均ready=true。仅通过系统curl经USB反向端口取得健康状态、签名安装信息与HTTPS包Range 206/1字节，不启动SpatialStudio。旧供给保留，新供给采用独立本机目录信任和数据根；真实包依赖规划通过不代表应用功能已审核。清理、问题修正及复用命令见[冷构建记录](../../research/delivery/clean-build-install-20261102.md)。

## 干净目录系统初始化与只读文件覆盖

2026-11-01，客户端1.0.56、Spatial SDK6.1.9、目标B3110/PICO OS6.2.0/Android16/API36，仅Debug。新源码目录不带已有downloads、tools、rootfs/overlay或初始快照，复用全局工具链和标准缓存；自行下载官方rootfs并转码，完成guest-base真实包事务、共享字体和三款默认应用的公开合集下载及初始化资源生成。无关工具链、源码、补丁和发布包校验保持，仅取消系统初始化对原开发机产物的固定字节约束。

独立`initialization.coldinit`包从ABSENT/IDLE经正式RootfsInstallWorkflow进入INSTALLING，约13秒后以4002失败，会话仍STOPPED；正常应用未改动。失败定位到guest-base覆盖`usr/bin/dhcpcd`时Permission denied。归档核对基础镜像与升级包中的该文件均为0555；解包器只替换末端软链接，普通文件仍直接File::create截断，因而无法覆盖只读旧文件。主机回归已复现同样的EACCES；替换旧inode后11项提取器检查通过，真机复验已进入READY/RUNNING。随后默认应用真实安装成功，但GPU依赖事务因显式请求旧仓库systemd-libs262-1而降级已安装262.1-1，破坏systemd的精确依赖并进入PREPARE_FAILED；初始化前已增加pacman -T查询，只将缺少的运行依赖传入完整签名-Syu事务，常规GPU入口、Mesa配方/资产和既有marker不变；3项新JVM用例覆盖已安装项保留、缺失项选择及未知/失败查询拒绝，最终同一初始化用例重新从ABSENT/IDLE开始，已完整返回SUCCEEDED/READY/RUNNING。

依赖查询依据[pacman官方手册](https://man.archlinux.org/man/pacman.8.en)，未关闭ALPM依赖检查或包签名验证。Rust官方[File::create](https://doc.rust-lang.org/std/fs/struct.File.html#method.create)说明其会以写方式打开并截断既有文件，[remove_file](https://doc.rust-lang.org/std/fs/fn.remove_file.html)在Unix对应unlink。修复在既有路径与祖先检查后替换普通文件或软链接，保留归档权限；不能全局放宽权限、吞掉错误或按程序名称特判。独立安装仅由本轮创建记录清理，Release及完整图形应用审核不在范围内。

最终14项只读检查通过：foot、git、GCC、yay、AppStream、三套Noto字体、Firefox/imv/Mousepad、GPU供给标记、初始化完成标记及base-devel安装数据库均齐备；覆盖后的只读程序权限仍为555。独立安装已按本轮创建记录精确卸载，正常应用与个人数据未清除。最终普通Debug总构建、3项初始化依赖JVM、11项提取器Rust检查及11项初始化资源检查通过；213项服务检查通过（7跳过），TODO与本轮文档相对路径检查通过。没有主动打开Linux图形应用，不宣告图形应用审核、头显体验或新的G0～G6结论。

复现只使用独立Debug包；cleanup只卸载同标识且有本轮创建记录的验证应用：

```bash
source scripts/lib/linux-common.sh
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug -PinitializationGate=true -PinitializationGateId=initialization.coldinit --console=plain
python3 scripts/initialization_gate.py --id initialization.coldinit prepare --apk SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
python3 scripts/initialization_gate.py --id initialization.coldinit cleanup
```

## 初始环境默认软件与旧环境补装

2026-10-27，用户要求环境准备后默认具备Thunar、Firefox、imv、Mousepad以及原生播放器。播放器已具备上一节的标准desktop/MIME和实际Host桥；其余四款由客户端1.0.46声明精确包版本，使用原有适配与签名包，不添加按窗口标题或应用现象判断的兼容规则。

APK另带去重的222包/446成员离线仓库，保持原rootfs及guest-base冻结基线。首次准备先完成基础树，再以包写租约执行真实pacman最低版本检查、完整签名Syu及GPU供给，最后检查desktop并刷新目录。已有READY环境补缺不重新提取rootfs，完成记录按desktop保存；较新版本、个人资料和主动卸载选择保留，未来默认名单增加应用也不重新安装已主动卸载项。首次欢迎页仍须点击开始，不能据rootfs READY提前显示整体成功。

主机262项相关JVM、45项供给/配方检查及模块边界通过，最终Debug已构建；空APK基线254包的四软件组合计划为219包，全部位于固定快照，证明离线依赖闭包，不代表ARM实际提交或图形运行。资产核对逐一验证446个成员，固定快照与供给说明见[默认软件供给](../../../AppCenterServer/docs/validation/initial-apps-validation.md)。pacman依赖/脚本语义依据[官方手册](https://man.archlinux.org/man/pacman.8.en)，标准desktop/MIME仍按[默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)处理，不覆盖既有用户关联。

既有环境已通过真实签名事务补齐imv及Mousepad，并保留Tabby、rootfs/home和个人MIME配置；具体文件入口复验见下节。首次准备链另用独立Debug私有目录从空白安装验证，最终结果见[全新初始化](#全新初始化的默认程序验证)，没有清除原应用数据或要求用户关闭Tabby。本轮未安排Android Release。

## 全新初始化的默认程序验证

2026-10-27，用户要求确认首次准备即可获得正确软件和默认文件入口。目标为PICO Swan、Android16/API36、PICO OS6.2.0、Arch Linux ARM20260815、客户端清单1.0.46，使用Debug及本地testing供给；本轮没有Android Release。已按授权补齐宿主bison/autotools/flex及Python venv，将用户级Meson更新至1.11.0，完整Debug原生产物与APK构建成功，相关342项JVM和模块边界通过。

为保留用户正在使用的Tabby及原rootfs/home，使用Debug专用applicationId后缀`.initialization`建立独立Android UID、私有目录和窗口；每个安装仍为单PRoot、单Smithay。该验证入口只允许ABSENT/IDLE触发正式RootfsInstallWorkflow的request/confirm，不预放软件包数据库、完成标记、HOME配置或包装脚本；安装失败保留现场，不自动重装。该方法依据[Android构建变体说明](https://developer.android.com/build/build-variants)，验证包不进入Release，清理入口拒绝普通应用、无本轮所有权或已清理记录。

普通无参数Debug构建现在读取`AppCenterServer/apps/defaults.json`，共同锁定当前客户端清单和guest-base摘要，避免沿用历史公开下载批次1.0.42而遗漏新初始化策略。最终普通APK SHA-256为`42e7ae95770f42d2c2f028de7e42786bab69f2b40ff4121bd73460de8e5d8bfd`，独立验证APK为`f77b3d1b8f881bf2734475426e0390e43e1ca4007ad7b63c07ca1b2fa0e5db96`；两者574个assets/native条目逐项摘要完全一致。该记录绑定已冻结产物，不以共享构建输出后来发生的变化替代证据。

首次空白实验暴露了旧环境热补无法发现的问题：包安装和MIME查询虽然成功，但Thunar与Mousepad所依赖的公共启动脚本尚未准备。已把既有ensureProvisionedWithLease公共环境准备纳入初始软件完成标记之前；已有完成环境也先校验该公共准备。修复复用共享GTK/D-Bus/Wayland供给，不添加按应用现象判断的新规则。修正后卸载自有验证安装，从新的ABSENT/IDLE再次走完整流程；最终产物因共享PRoot更新补一轮同样检查，未重复无关GPU或完整应用矩阵。

最终空白环境依次经过INSTALLING、PREPARING、REFRESHING并达到SUCCEEDED；签名离线仓库真实完成完整pacman事务，随后GPU、公共启动脚本、desktop覆盖和MIME准备完成。没有手动补包、复制旧HOME或在查询前修正默认项。Thunar4.20.10-1、Firefox157.0.1-4、imv5.0.1-4、Mousepad0.7.0-1均可执行，foot1.28.0-2、初始软件/GPU完成标记和34条Fontconfig规则亦存在。

| 类型 | xdg-mime与普通Guest GIO实际默认 |
|---|---|
| JPEG、PNG、WebP | imv.desktop |
| MP4、M4V、MKV、WebM、MOV | spatialstudio-player.desktop |
| text/plain | org.xfce.mousepad.desktop |
| inode/directory | thunar.desktop |
| HTML、HTTP、HTTPS | firefox.desktop |

以上13项两套查询全部一致；仅设置目标desktop真实声明的MIME，HOME及系统已有明确选择仍优先。通过初始化并不把所有文件扩展名、codec或应用整体审核自动标为通过。

实际文件用标准测试集上传入口提供，逐项通过`/usr/bin/gio open <测试路径>`打开，测试未指定目标应用argv或单独注入启动环境。按文件夹、JPEG、UTF-8文本、本地HTML和MP4串行开窗，取得实际Surface图像：Thunar显示文件列表，imv显示4032×2268雪山图，Mousepad显示中英文文本，Firefox显示测试网页且主进程带齐五项既有启动配置，未出现崩溃页；内置播放器进入PLAYING，暂停后实际Texture帧与同时间参考内容核对通过，亮度相关系数0.999955。每项完成后关闭自有窗口，不以出窗、IPC回执或MIME查询替代图像和播放证据。共享存储路径沿用前节已核实桥接，本轮冷初始化实际视频来自Linux home。

真实完整事务包含冻结官方基线的kernel/firmware依赖，mkinitcpio的post-transaction钩子在Android普通应用UID下报告/sys访问受限；没有屏蔽钩子、替换程序或伪造成功。包事务返回及桌面应用检查通过不代表PRoot可以控制宿主内核或执行裸机启动；[ALPM钩子手册](https://man.archlinux.org/man/alpm-hooks.5.en)说明事务钩子的执行语义。本轮结论限于已测桌面环境准备和默认入口，不新增裸机、systemd、硬件权限或完整GPU/媒体Gate结论。

复现先构建专用Debug，再从不存在该验证包的设备执行以下入口；prepare只负责真实空白准备，之后逐项检查上表默认和实际内容。测试素材仍使用既有上传流程，不增加归档方式。

```bash
bash SpatialStudio/gradlew -p SpatialStudio -PinitializationGate=true :app:assembleDebug --console=plain
python3 scripts/initialization_gate.py prepare --apk SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
python3 scripts/initialization_gate.py state
./scripts/push-test-case-linux.sh device images/checker-gradient.png --package com.zkwz.spatialstudio.initialization
python3 scripts/initialization_gate.py cleanup
```

最终仅卸载本轮自有验证包，原应用、Tabby窗口、rootfs/home目录身份和用户mimeapps.list摘要均保留；正常应用没有被本轮替换或重启。新普通Debug已构建并冻结，初始化结论来自其同资产独立安装；当前用户环境的既有补包/文件关联修复保持。凭据没有写入代码、日志或配置。初始化、默认查询、实际图像及清理证据留在被忽略的本轮目录；宿主检查另有47项供给/配方、17项验证隔离/上传安全检查通过，应用管理员审核、头显光学体验及Android Release不在本轮范围。

## 全部列表加入内置终端并安装新Debug

2026-10-28，按用户最新要求，“全部”同时包含官方可下载应用与平台内置播放器、终端；终端排在列表末尾，仍归开发且保留首页入口。此前按单独标记排除终端的条件已移除，使用已有BUILTIN来源统一纳入，顺序由当前客户端1.0.46的recommendationOrder配置；未收录的本地程序仍只归其他应用，终端没有新增下载、卸载或应用数据清理能力。

相关280项JVM、35项配方检查、模块边界与Debug构建通过。使用包含当前启动恢复修复及默认环境准备的源码构建并冻结APK，SHA-256为`240bc7e11b2b7cef03bc5adb76febc27c6ac56a85f9fc2589d575b73b98e5586`；目标仍为PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815及本地testing来源。本轮同签覆盖安装dataReset=false，设备base.apk摘要与冻结产物一致，没有卸载应用或重新提取rootfs。

实际CatalogStore刷新后，供给和内置全部共24项，末项为spatialdesktop-terminal.desktop；该项实际为BUILTIN、DEVELOPMENT、OPEN、launchable=true、installed=true，且不进入其他应用。通过应用中心相同StoreController.open路径启动一个新终端，真实窗口contentReady且Surface图像显示正常Shell提示符；长驻命令回执为Command:TimedOut，不把回执本身当作成功或失败，实际画面与窗口状态独立确认。随后精确关闭本轮测试窗口，未运行完整GPU/窗口矩阵或新增应用功能审核。管理页PixelCopy确认首页终端入口仍在；应用中心的外置PICO导航及列表末项头显目视体验不由本次目录状态检查代替。

覆盖安装前后rootfs/home目录inode及用户mimeapps.list摘要相同，个人资料保留。覆盖后的生产自动准备达到SUCCEEDED、rootfs READY；13项GIO/xdg默认关联再次全部通过，Firefox/imv/Mousepad/Thunar/foot实际程序、初始软件与GPU标记及34条Fontconfig规则均存在，未手工补配置。本轮没有Android Release、公开供给上传或Git提交。

## 环境版本兼容与Debug仅安装

2026-11-03，日期环境版本261102-1、基础镜像版本20260815；Debug内应用供给配置选择environment-261102-1-20261103，目录schema v5及合集schema 2使用版本字段兼容，不再使用本机生成归档摘要。APK静态资产、Debug构建及模块边界通过，执行install-linux.sh --configuration Debug --no-launch保留数据安装成功。

本轮未启动或重启应用、未运行Guest、未初始化环境、未开窗或执行主机/设备测试；公开下载核验及包签名/依赖构造属于发布检查。应用中心原下载、安装和使用由用户手动确认；未新增运行Gate结论，Android Release不在本轮范围。

## 初始化离线安装与顺序失败停止

2026-11-03，当前环境配方261102-1，Debug APK由当前工作区构建；本轮仅静态修改、构建和保留数据安装，未启动应用、初始化rootfs或运行主机/设备测试，未重新采集固件信息，不形成新的运行结论；Android Release不在本轮范围。

初始化预装应用及GPU依赖安装改为pacman -S --needed，只读取APK直接复制并核对大小/摘要的本地签名同步数据库及唯一file仓库；删除-Syu、仓库刷新及下载超时参数，包源配置不匹配或缺包时停止。包密钥环配置no-auto-key-retrieve、auto-key-locate clear及disable-dirmngr，仅导入随APK提供的公钥，不向远程取钥。语义依据为[pacman官方手册](https://man.archlinux.org/man/pacman.8.en)与[GnuPG配置文档](https://www.gnupg.org/documentation/manuals/gnupg/GPG-Configuration-Options.html)；当前固定输入的GnuPG包为2.4.9-3。

删除rootfs安装备份切换、旧版本自动恢复、启动overlay重放、构造sysroot时的previous备份及recovery.json；进度仍按15项逐条完成，失败后不继续，不自动回滚、降级或补偿。单文件原子替换、签名验证、依赖检查和实际命令终态保护保持；中断的未发布staging清理后记FAILED，不自动启用旧目录。

静态检查包括TODO一致性、git diff --check、补丁归档不含recovery配方及APK当前离线代码标识/15项分段检查；已静态检索离线包中的39项安装脚本和hook，没有执行这些脚本。assembleDebug与checkModuleBoundaries通过，rootfs-manager/runtime-supervisor的compileDebugUnitTestKotlin通过，测试未执行；install-linux.sh --configuration Debug --no-launch成功，未清数据或启动应用。

尚未证明项为断网条件下完整初始化、依赖/签名缺失时停止及中断后表现，由用户手动验证。已有guest-base固定负载仍声明替换77项旧包记录，本轮未重制；应用中心的alpm_sync_sysupgrade也未在本轮修改，因此不能声明原始rootfs包版本完全固定或商店已收敛系统升级。

## 应用中心安装后排除常规系统升级

2026-11-03，当前客户端清单1.0.56。用户要求仅应用中心显式安装事务可以升级其目标，常规系统升级跳过商店应用，终端用户显式强制修改由用户管理。本轮没有启动应用、运行Guest、执行包事务或主机/设备测试，Android Release不在范围；没有修改设备上的实际排除名单。

机制采用标准IgnorePkg与Include，依据[pacman.conf官方手册](https://man.archlinux.org/man/pacman.conf.5.en)、[pacman-conf官方手册](https://man.archlinux.org/man/pacman-conf.8.en)和[libalpm忽略选项](https://man.archlinux.org/man/libalpm_options.3.en)。Guest包服务每次计划与提交用pacman-conf只读解析默认配置的IgnorePkg/IgnoreGroup，保留Include、通配符和用户规则，再交libalpm执行；句柄重载保留名单，确认期间名单变化使planHash失效。常规sysupgrade没有放行目标，商店只有本次明确选择的应用及显式适配包可越过忽略规则，准备结果牵连其他被忽略应用时拒绝，依赖不兼容不强行处理。

安装ALPM事务成功后确认显式目标实际存在，再检查并向/etc/pacman.d/spatialstudio-ignore.conf补缺少的真实包名，默认和项目配置均通过options中的Include读取；已被用户规则覆盖的不重复添加，普通卸载保留名单。保留原配置与注释，不把全部传递系统依赖加入名单；写入失败返回7007并说明包已安装，保留实际结果，不自动回滚。仓库切版不再整体覆盖用户默认pacman.conf，只更新项目spatial仓库的旧Server行。

核心版本Debug构建、模块边界和APK内AArch64包服务/代码标识静态检查通过，已用install-linux.sh --configuration Debug --no-launch保留数据仅安装。C生产源码及扩展的数据库规格源码经受控Arch构建域以-Wall -Wextra -Werror -fsyntax-only检查通过，Python规格准备脚本语法通过，测试未执行。当前源码已随[网络初始化Debug交付](../../research/delivery/network-initialization-20261103.md)完成构建、模块边界及APK检查，并保留数据仅安装；此安装结果不代替上述升级行为的运行验证。

增量环境补丁261103按客户端1.0.56的包身份补齐已装应用、显式附加包、入口包、定制glycin和pacman；预装应用及已有商店应用无需再次安装即可补名单，不改其程序或用户数据，不按标题猜测安装来源。名单和实现随补丁成品交付，默认与项目配置均核对Include及有效IgnorePkg；20480字节成品已发布并匿名完整核验，未在Guest执行，详见[发布与静态范围](../../research/delivery/network-initialization-20261103.md)。

待用户手动确认：执行增量补丁后pacman-conf IgnorePkg包含实际已装的上述身份；商店后续成功事务继续补真实目标；常规升级计划跳过受保护包；安装另一应用不顺带改变它们；显式商店目标允许更新；重复操作保留用户规则。glycin排除保护共享定制图片后端，pacman排除保护当前libalpm.so.16提供包；其余传递系统库没有因此全部被冻结。编译、发布和仅安装不代替升级行为验证。

---

[前篇：应用审核、入口与合集（2）](supply-2.md) · [后篇：文件访问、资源缓存与中断恢复](cache.md)
