# osu! Linux ARM64 安装与运行尝试

[应用与系统工具](README.md)

更新：2026-11-12；客户端任务：P6.3-044。用户本轮选择优先构建原生Linux ARM64版并授权安装、运行尝试；Android Release及正式应用中心收录不在本轮范围。

## 官方发布与原生构建边界

核对[官方README](https://github.com/ppy/osu/blob/2026.1005.0-lazer/README.md)、[发布附件](https://github.com/ppy/osu/releases/tag/2026.1005.0-lazer)及[Linux发布器](https://github.com/ppy/osu-deploy/blob/master/Builders/LinuxBuilder.cs)：最新稳定标签为2026.1005.0-lazer，Linux发布目标为linux-x64，无官方Linux ARM64安装包；macOS Apple Silicon和Android附件不能作为Linux ARM64包使用。[Flathub](https://flathub.org/en/apps/sh.ppy.osu)也只列出x86_64。

[框架原生库目录](https://github.com/ppy/osu-framework/tree/master/osu.Framework.NativeLibs/runtimes/linux-arm64/native)含Linux ARM64的BASS及FFmpeg库；[Realm更新记录](https://realm.github.io/realm-dotnet/CHANGELOG.html)记载Linux Arm/Arm64支持。这些只支持源码尝试的可行性，不证明指定发布标签的依赖闭包、目标设备运行或游戏可玩。

## 固定输入与方法

使用官方标签2026.1005.0-lazer的源码归档，URL为https://api.github.com/repos/ppy/osu/tarball/2026.1005.0-lazer，25069979字节，SHA-256为cd72172d683cbd3afd45f82f4f62e5201f580c237ca99700cfde2eaff43d0a10。源码及构建材料留在AppCenterServer/apps/osu/workspace/2026.1005.0-native1，不分发未验证安装包。

.NET SDK固定10.0.100，使用[微软发布元数据](https://builds.dotnet.microsoft.com/dotnet/release-metadata/10.0/releases.json)列出的Linux x64工具链归档并核对SHA-512：f78dbac30c9af2230d67ff5c224de3a5dbf63f8a78d1c206594dedb80e6909d2cc8a9d865d5105c72c2fd2aa266fc0c6c77dedac60408cbccf272b116bd11b07。SDK进入标准用户工具目录，复用标准NuGet缓存；主机缺少ICU时仅为构建进程引用项目已有受控Arch构建域的ICU库，不改Guest环境。

构建使用dotnet publish osu.Desktop/osu.Desktop.csproj -c Release -r linux-arm64 --self-contained true -p:PublishReadyToRun=false -p:RunAnalyzers=false；此Release仅为Guest程序编译优化，不是Android Release授权。本轮publish返回0，400个文件共329436812字节；27个ELF逐个检查e_machine均为183（AArch64），无外架构ELF。主程序osu!的SHA-256为e6aef09ca7afaea7a8b7613d00a3b2e3d000e21f0ba4dff2baa63921786ef2b1。指定版本NuGet中已实查Realm 20.1.0、ppy.Veldrid.SPIRV 1.0.15-g5911265ec3和ppy.osu.Framework.NativeLibs 2025.806.0-nativelibs的linux-arm64目录，关键数据库、着色器及音频库齐全。构建未运行源码测试；NuGet仍报告固定上游版本部分依赖的NU1902/NU1903，未擅自升级依赖，当前产物仅作兼容尝试，不代表正式供给或安全审核。

## 真机预算与停止线

复用现有Debug APK、固定rootfs20260815和单PRoot/Smithay路径，不重装APK、不升级系统包、不清除现有数据。先检查目标ARM64 ELF及动态依赖，再部署独立home目录和标准desktop入口；最多一次原始启动，明确修正前置条件后仅针对受影响项复验，不原样重复失败。最多一个osu!自有窗口，取得实际画面或确定错误后结束，不扩展为性能或多窗口矩阵。

## 首次部署与启动结果

目标PICO Swan为Android16、PICO OS6.2.0、固件build 20261022073002，现有APK为Debug、targetSdk36，客户端清单1.0.56。试用产物部署至Guest的~/.local/opt/osu-arm64-trial/2026.1005.0-native1；标准入口为~/.local/share/applications/osu-arm64-trial.desktop，应用中心刷新后将其识别为LOCAL、OTHER、OPEN，显示“osu! lazer (ARM64)”，没有注册为官方可下载应用或授予verified。

九项关键库在真实Guest通过ldd检查：CoreCLR、Realm、Veldrid SPIRV、SDL3、BASS、BASS Mix/FX、FFmpeg及SQLite。初始FFmpeg检查发现同目录libavutil.so.56未被找到；仅为该应用子进程设置私有LD_LIBRARY_PATH至产物目录后复查无缺项，不写系统ld配置或修改GPU驱动。启动器保留最多1MiB的启动stderr，正常stdout丢弃，不采样CPU或重复校验大型资源。

应用中心正常OPEN后回执Command:TimedOut；这只表示长驻命令未在请求期限内退出，不能判断成功或失败。运行日志显示.NET10.0.0、SDL3 Wayland、OpenGL4.6/Mesa26.2.2、Zink Vulkan1.4/Adreno840/Turnip初始化成功，Realm打开并完成首轮数据库处理。原生桥记录一个toplevel及L1缓冲，宿主container_opened请求被接受；observe-windows确认一个注册Linux窗口，但list-windows尚无实际Surface，不能确认游戏实际画面。

本次构建未注入发行版本号，游戏内部报告0.0.0.0；标签来源仍为2026.1005.0-lazer，不能将其冒充厂商二进制发布。纹理解码缺少可选stbi库时由引擎回退ImageSharp；音频BASS虽初始化，选中设备为No sound，声音未通过。未登录账号、导入用户谱面或开展性能验证。

设备前台检查显示串流Activity处于topResumed，SpatialStudio主Activity为visible=false；目前事实只能说明未取得前台显示证据，不能认定osu!默认全屏设置是原因。已询问用户佩戴及前台状态，暂保留本次运行，不重启、不修改其WindowMode=Fullscreen。

生命周期查阅使用spatial-sdk-guideline：项目SpatialStudio/gradle/libs.versions.toml固定BOM6.1.9，项目无.pico-env.json，因此未查询全局知识图谱；本轮联网[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)已声明文档分组6.2，[容器生命周期页面](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分打开、可见及前台交互状态。没有新增SDK调用，未用6.2文档推导6.1.9接口兼容或固件回调顺序。

## 游戏分类、官方图标与正常出窗复验

2026-11-12，用户指出分类及图标遗漏，并报告点击后没有窗口。原入口仅有Categories=Game但未进入APK localLaunchers注册，因此此前按未知本地来源归OTHER；这不符合用户要求。现按精确osu-arm64-trial.desktop加入客户端1.0.56的localLaunchers，类别Game、名称osu! lazer、版本2026.1005.0-native1，进入游戏及全部，退出其他应用；没有增加安装源或执行覆盖。

图标使用锁定源码assets/lazer.png的1024×1024原始PNG，SHA-256为30cf4df3fd76006b08a0bcb6a325fb2fdcf6a4371f77001da3c38cbce871bd51；APK资源为store_osu，原图和来源归属随APK保存。StoreAppIcon取消注册游戏统一使用分类图案的分支，按精确desktopId选择真实应用图标；Guest desktop也改为同源官方图标的绝对Guest路径，不再使用input-gaming。

Debug构建、模块边界及以Main.kt为主题组合根的定向SpatialUI样式静态检查通过，保留数据--no-launch安装成功。该APK88577568字节，SHA-256为63bf61714fea05fa3d9509bdab1c850c19d63c8b0a0aa6a7f1cdecae6c16c507。仅安装后按当前会话原有运行尝试授权，将SpatialStudio恢复前台并经应用中心标准OPEN启动一次osu!，未重建rootfs、未升级系统包、未修改WindowMode或GPU路径。

本次真实Surface为1706×960、状态OPEN、visibility=2、surfaceValid=true、contentReady=true；PixelCopy成功，图像直接确认中文首次启动设置欢迎页及背景，游戏日志已进入MainMenu。实测PNG共788987字节，SHA-256为c546884129d501cec3cce33db991ff7d965e9f3086715273549ed9b436d4af21。说明当前前台正常入口可实际出窗，不能外推完整游玩、后台恢复或永久修复旧会话。保留现有游戏窗口交用户继续，不再另开实例。

设备目录实际确认REGISTERED_LOCAL、GAMES、OPEN，并进入allItems、未出现在otherItems；图标审计确认iconSource=apk、iconResource=store_osu、1024×1024及1952种采样像素。前轮残留原生窗口没有Surface且主Activity不可见，后续点击的命令退出；官方Program.cs对非主实例通过IPC交给已有实例。前台恢复和本次新会话已经出窗，但未单独做因果干预，故不将IPC、全屏或串流中的任何单项认定为唯一根因。音频仍未验收，BASS No sound保持问题记录，未登录账号或执行完整谱面测试。

## 低帧率测量与共享同步延期候选

2026-11-12，用户报告严重卡顿并要求测当前FPS及修复。先按P6.3-044-I04记录故障，再复用已存在教程窗口采集；只恢复该窗显示，没有批量开窗。最近29.995秒的原生逐帧记录共895次frame_presented、436次L1真实纹理刷新及459次fence超时，窗口提交约29.80fps，成功新内容约14.50fps；新内容率按真实上传次数计算，不把重复旧图或头显刷新率算作游戏帧率。host呈现函数平均8.08ms/P95 14.16ms，等待平均2.79ms，纹理刷新平均3.77ms；这些是CPU侧调用时长，不是GPU执行或头显光学时间。

本轮同时取得134201491字节Perfetto trace，SHA-256为1200fc35a6119e95b9c25ea62ad354fca7691c5ae735f4ed6bc9badf1c18cc35；请求30秒，但文件上限使有效trace为24.319秒，范围为47700709632843至47725028486480纳秒。原生telemetry记录覆盖更长的81.135秒，FPS统计只取最后29.995秒，未把两个采样窗混为同一完整30秒。trace身份按实际process/thread行重新定位，Guest绘制、更新和PRoot各有运行、可运行及tracing-stop代价；宿主953次doFrame仅1次超过16.67ms，最大22.11ms，不足以独自解释持续低FPS。没有同窗GPU执行时间证据，不能认定GPU饱和或某个最长线程为唯一根因。

源代码核对发现公共L1处理缺陷：有last_good时，未就绪fence的缓冲返回旧纹理但不设置deferred，backend仍进行swap并按成功收敛pending状态，frame callback继续催产。候选让所有fence未就绪结果在FBO清空前标为FrameDeferred，保留Android目标上一幅真实画面；同一root的callback保持排队，由既有维护timer重试，成功消费或原有重试期限结束后恢复节奏，独立窗口不受影响。保留真实fence及START/END检查、5ms单次等待上限、1秒重试期限及GPU主路径，不按osu名称特判，不降分辨率、不改亲和性或权限。依据为[Wayland frame callback语义](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface-request-frame)和[Linux dma-buf同步说明](https://docs.kernel.org/driver-api/dma-buf.html)。这确认的是处理缺陷；它对实际FPS的收益仍须同场景复验。

改动文件定向rustfmt、Debug构建及模块边界通过；顺带修正工作区已有GuestCredentialSession代码的语句分隔编译错误，未更改该处解包行为。冻结候选APK SHA-256为b65e7306a0fb9e1eab5c86790b6ffb6cc0151f172ed1022a80ce33d30cc37839，已保留数据--no-launch安装。原会话已不在当前设备窗口中，授权范围内仅经正常入口重新打开一个osu!窗；初始Surface为1706×960、contentReady=true，随后Surface消失，抓图返回target_unavailable。已请求用户保持头显佩戴及窗口可见30秒，未得到有效后测前不标修复完成。仅启用游戏正常ShowFpsDisplay设置，未修改其它游戏偏好；内置计数器反映GameHost DrawThread，与宿主新内容率分开记录。

使用spatial-app-performance-analysis及pico-env-doctor：CLI0.6.1/public、插件0.6.1、知识6.1；项目BOM仍6.1.9，doctor未识别嵌套工程且工具自己的PICO_HOME/SDK未配置，没有修复或升级工具环境，实际设备操作始终使用项目ADB包装器。PerformanceKB后端未暴露，按不可用回退只依据实测及一手协议；自动Spatial诊断缺少OpenXRClientSpatialFrames等表，自动probe和report-data查询失败，保留错误并使用现有pico-cli SQL会话核对CPU/线程，未直接启动trace_processor或伪造Spatial结果。专题输出、路由记录、分类及HTML报告位于忽略的本轮性能session目录，分类保持undetermined。CPU/PRoot及GPU生产侧仍是候选，Binder、Memory及Audio未见同窗内容关键路径依赖，不额外扩展实验。Android Release不在本轮范围。

## 失焦自动最小化、窗口模式与输入对照

2026-11-12，用户澄清并非闪退，而是点击其它应用后osu!自动最小化且窗口仍存在，并补充鼠标经常点不到内容。宿主进程未退出、crash buffer无新增崩溃；同窗失焦后约19～44ms出现container_minimize_request，随后surface_destroyed。Native的xdg_toplevel.minimize_request明确转交Host，符合Guest发起的最小化路径，不能继续写成宿主崩溃。

当前游戏Framework设置为WindowMode=Fullscreen。SDL3官方[失焦最小化提示](https://wiki.libsdl.org/SDL3/SDL_HINT_VIDEO_MINIMIZE_ON_FOCUS_LOSS)说明默认auto会在独占全屏时最小化；使用[osu!标准Alt+Enter快捷键](https://osu.ppy.sh/wiki/en/Client/Keyboard_shortcuts)在既有实例切到Windowed作单项对照，没有新开Guest窗口、重启游戏、降鼠标倍率或改变输入协议。实测WindowedSize仍1366×768，Host Surface为1708×960，UI比例保持；将焦点切回既有管理页后，游戏visibility=1但surfaceValid和contentReady仍为true，恢复后visibility=2、同window/peer/generation/tag保持，自动最小化在该配置的单次复验通过。Fullscreen配置下其余表现不据此标通过。

窗口模式下原生telemetry与游戏内置FPS显示分别取证：原始采集记录的原生时间跨度46.352秒，记录4737次提交、4163次刷新、1005次延期；宿主采集时钟约30秒，故不把它直接称为同一30秒区间。另按原生单调时间最后29.996秒截取，得到3177次提交与2782次真实刷新，即提交105.88fps、新内容92.71fps。原始记录未见重复行或时间倒退；游戏截图计数器约116～121fps，计数器代表GameHost绘制线程，不是最终头显呈现。与修订前14.5fps相比，场景由教程变为主菜单且WindowMode改变，不能把差值单独归因于共享同步代码，也不能据菜单结果宣称完整谱面或头显光学120fps通过。

窗口模式输入定向对照：向生产Wayland输入入口发送物理像素位置(427,240)，1708×960实际截图中的客体光标热点位于相同目标附近；再向(854,480)发送普通左键，中央图标正常响应并打开主菜单。该结果验证当前窗口内的共享逻辑转换与菜单实际命中，不覆盖实体鼠标从Android/头显射线到Surface的前段。已请求用户确认真实鼠标是否仍偏移；用户确认前，P6.3-044-I06保持待验证。输入配置仍保留Sensitivity=1.0、CursorSensitivity=1.0；MouseHandler.UseRelativeMode=true及游玩时约束没有擅自改动，谱面输入单独待验。

2026-11-12，用户明确确认当前流畅程度已经验证，本轮范围收敛为音频。P6.3-044-I04按用户实测验收关闭，保留上述场景和因果归属限制，不再追加帧率、输入或教程对照。

## ALSA接入共享PulseAudio与游戏音频复验

2026-11-12，目标仍为PICO OS 6.2.0、Android 16/API 36及Debug宿主。先做一次无窗口检查：共享PULSE_SERVER=unix:/run/spatialdesktop/pulse.sock可连接，PulseAudio 17.0+r134+g77d25a1e6-1及spatial管道sink正常；BASS能列出Default，但BASS_Init(-1,48000,0,NULL,NULL)失败，错误码3，不能把枚举成功当作设备可用。实际缺少libasound_module_pcm_pulse.so及默认ALSA→Pulse路由，原有alsa-lib为1.2.16.1-1，libpulse已安装。

依据[BASS_Init官方设备语义](https://www.un4seen.com/doc/bass/BASS_Init.html)、[设备枚举说明](https://www.un4seen.com/doc/bass/BASS_GetDeviceInfo.html)和[ALSA官方Pulse插件说明](https://github.com/alsa-project/alsa-plugins/blob/master/doc/README-pulse)，先在独立诊断目录放置标准Pulse插件，以仅对探针生效的ALSA_CONFIG_PATH和ALSA_PLUGIN_DIR验证同一个Default设备。BASS初始化成功、错误码0、设备1，确认缺的是公共ALSA适配而非游戏混音、音量或宿主音频权限；没有替换BASS、重启Pulse、访问Android声卡、添加软件无声回退或按应用名特判。

当前Guest通过一次离线pacman -U --needed --noconfirm事务补齐标准alsa-plugins和pulseaudio-alsa，均为1:1.2.12-6/aarch64，仅新增两个包约1.19MiB，没有-Sy/-Su/-Syu或更改原有配置、包锁、版本账本。两包均来自Arch Linux ARM extra的固定镜像URL：[alsa-plugins](https://mirror.iscas.ac.cn/archlinuxarm/aarch64/extra/alsa-plugins-1%3A1.2.12-6-aarch64.pkg.tar.xz)、[pulseaudio-alsa](https://mirror.iscas.ac.cn/archlinuxarm/aarch64/extra/pulseaudio-alsa-1%3A1.2.12-6-aarch64.pkg.tar.xz)。后置pacman -Qk分别为78和4个文件、0缺失。pulseaudio-alsa使用上游99-pulseaudio-default.conf标准链接，尊重原有PULSE_SERVER，不新增用户.asoundrc或覆盖/etc/asound.conf。官方包网页对pulseaudio-alsa仍显示旧2-5，实际镜像包内.PKGINFO为上述拆包版本，采用实际负载元数据，不复用旧网页版本。

移除独立诊断配置和插件后，以正常Guest环境再次验证BASS默认设备初始化成功。随后仅经应用中心正常入口打开一个osu!窗口，Surface和内容就绪；本次runtime日志1794457362.runtime.log明确BASS 2.4.17.48的Device为Default。共享Pulse仅有一个ALSA plug-in [osu!]播放流，float32le/stereo/44100Hz，corked=false、mute=false、左右100%；接入spatial的s16le/stereo/48000Hz输出。独立monitor只聚合5.028秒PCM，不保存音频正文：480000个样本、475496非零、峰值9028、RMS1771.24；前后播放流一致。Android dumpsys audio确认本宿主AudioTrack为started、48000Hz双声道、mutedState=none，输出设备2。用户随后明确确认声音有效，P6.3-044-I02关闭；不据此声称已完成专项延迟、断续或节奏同步测量。

原始脱敏结果位于本应用workspace/2026.1005.0-native1/audio/{baseline,candidate,installed,install-result,observe}.json及game-runtime-audio.log；探针、诊断模块和临时安装材料在拉取证据后从设备精确清理。音频修复本身没有Android代码变更或APK换装，已有已验流畅度设置保留；这是当前Guest标准依赖安装，不修改固定rootfs或环境补丁发布清单。随后制作的正式osu!安装合集已声明并包含这两个运行依赖，见下节供给记录。

## 2026.1005正式安装包与应用中心供给

2026-11-12，用户确认声音有效，并要求缩短版本号，将当前osu!整理成安装包提供到应用中心和GitCode。展示版本采用2026.1005，实际包版本2026.1005-2，固定上游源码仍为2026.1005.0-lazer。程序复用已验证的ARM64 self-contained发布目录，移除试用启动器和探针；正式启动器继续使用程序自身目录的原生库，并仅在framework.ini缺失时初始化已验证的窗口模式默认值，已有设置与用户游戏数据不改写。

完整合集osu-2026.1005-2-e0eea8fc4211c1d5-aarch64.tar.gz为652289047字节，89个软件包，包含真实递归依赖、标准ALSA/Pulse路由和许可证文件，单附件发布至[GitCode apps-2026-11-12](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-11-12)。[配方](../../../AppCenterServer/apps/osu/app.json)、[版本锁](../../../AppCenterServer/apps/osu/versions/2026.1005.json)和[公开成品描述](../../../AppCenterServer/bootstrap/gitcode-apps-2026-11-12-artifact.json)已准备；默认恢复清单已登记osu!，旧应用未重传。当前程序按用户确认设置verified，目录candidate、正式合集安装验收及Android APK类型仍分别记录。

应用中心将原localLaunchers仅打开注册改为正式Game下载条目，沿用desktop ID、官方图标和推荐位置。原受管试用desktop在内容精确匹配且路径无链接时移到~/.local/share/spatialstudio-retired-shortcuts/osu-arm64-trial.desktop.pre-package，避免遮蔽包内入口；不删除旧试用程序或用户游戏目录。新程序安装位置为/usr/lib/osu-lazer，安装与普通卸载由固定PackageService处理，未新增数据清除功能。

本地testing目录apps-osu-261112保留已有入口及其来源并新增osu。头显HTTP/HTTPS健康、实际目录、osu版本安装响应以及新合集1字节Range/总长度检查通过；修复了共享链路检查脚本旧url字段与schema6 parts不兼容的问题，未按应用名特判。制作时的合并工作区客户端注册表生成28入口，Debug构建及checkModuleBoundaries通过；APK内实际核对osu包版本、Game分类及softwareVersions短版本映射，已保留数据--no-launch安装。没有启动正式包或自动执行游戏测试；后续由用户在应用中心完成首次下载、安装及标准入口启动验收，不能把链路检查或APK安装成功写成该路径已通过。供给细节见[独立发布记录](../../../AppCenterServer/docs/releases/osu-release.md)。

