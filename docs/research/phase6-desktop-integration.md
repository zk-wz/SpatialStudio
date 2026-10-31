# Phase 6：运行时与桌面集成

## 离线基线

`scripts/fetch-guest-base-linux.sh` 制作 APK overlay，版本/hash 由 `versions/manifest.json`
固定；foot、terminfo、字体、基础工具离线可用。rootfs 解压及 overlay 完成后才发布 READY，
不能为打开终端在设备侧执行在线安装。yay 为高级工具，不参与正式应用目录。

RootfsManager 处理原子安装、基线文件和使用权；GuestProvisioner 处理受控资产 staging、
运行环境及签名来源；PackageService/libalpm 负责依赖事务。覆盖运行中 ELF 必须原子 rename，
只有完整供给成功才写 marker。

## 首选终端

离线foot同时作为Xfce的缺省终端，公共`TerminalDefaults`供给`/usr/local/share/xfce4/helpers/foot.desktop`及`/etc/xdg/xfce4/helpers.rc`的缺项，不改上游包文件。系统缺省为foot且HOME未声明终端时，补`~/.config/xfce4/helpers.rc`的`TerminalEmulator=foot`；既有系统/用户选择、其它应用偏好及自定义helper保留，更新原子发布并拒绝链接重定向。安装、已有环境恢复及应用准备共用此路径，不依赖重装rootfs或在线包事务。

[Thunar4.20默认菜单](https://github.com/xfce-mirror/thunar/blob/thunar-4.20.0/plugins/thunar-uca/uca.xml.in)通过`exo-open --working-directory %f --launch TerminalEmulator`启动。[exo4.20实现](https://github.com/xfce-mirror/exo/blob/exo-4.20.0/exo/exo-execute.c)在没有`xfce4-mime-helper`时仅读用户helpers.rc，并把值作为可执行程序名；只写系统配置不足以覆盖当前精简环境。`foot`同时作为二进制名和helper ID，兼容该路径以及[Xfce4.20标准helper](https://github.com/xfce-mirror/xfce4-settings/blob/xfce4-settings-4.20.0/dialogs/mime-settings/xfce-mime-helper.c)，不安装完整桌面组件或伪造终端身份。目录由上游工作目录参数传递，空格和中文路径不交给shell拼接。

## 应用中心

`:app-catalog` 结构化解析 desktop 和已安装所有权，签名项目目录投影决定在线安装范围。
`:package-manager` 使用 [v5 协议](../../protocol/package-schema/v5.md)，会话控制为
[v7](../../protocol/control-schema/v1.md)。终端始终内置，Mousepad 为首个 testing 候选。
直链发布及本地服务布局见 [服务器设计](../../AppCenterServer/docs/plan.md)。

## 输入、剪贴板与音频

Android IME 经 Smithay text-input；中文组合/密码框完整真机矩阵待完成。
文本剪贴板双向，以 origin 防循环，无焦点不读宿主剪贴板，正文不入日志。
Pulse pipe-sink 输出 s16le/48kHz/stereo，经 FIFO 到 Android AudioTrack。
音频准备属于所有普通用户应用的统一 launcher，session PID/socket 按代清理。
Back 根据兼容能力声明和输入事务去重，不能以画面是否变化推断应用已处理。

设备范围和待验项见 [Phase 6 验证](device-validation-phase6.md)；不在本页另建任务清单。

## Shared Space窗口召回视野的SDK边界

2026-10-31复核，项目Spatial SDK BOM为6.1.9，声明见[版本目录](../../SpatialStudio/gradle/libs.versions.toml)；目标为PICO OS6.2.0的Shared Space Planar窗口。问题为对一个既存窗口执行显式显示时，既恢复最小化状态，也应在视野外时移动回当前视野，且保留原窗口身份、内容和手动尺寸。成功证据必须包括最终空间位置；Android焦点、Activity前台或请求成功不能代替。当前问题只核对公开SDK及已有真机证据，不重新开窗或修改运行代码。

本轮联网读取[官方中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[打开或关闭WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)、生命周期/状态及[更新说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_更新说明.md)成功。索引仍声明PICO OS6.1，更新说明最高列6.1.9（2026-09-02）；项目没有.pico-env.json，未使用未对齐的全局MCP知识作为版本依据。随后只对本机已解析的6.1.9 AAR作符号和委托路径核验，没有新增依赖或升级SDK。

| 入口 | 当前版本的行为与约束 | 能否据此保证Dock召回效果 |
| --- | --- | --- |
| 项目SpatialWindowHost.restoreWindow | 用原containerName和非空tag调用SpatialContainerManager.openWindowContainer | 同实例复用并请求前台；没有强制重新定位参数 |
| Context.openWindowContainer / SpatialNavigator.openWindowContainer | 6.1.9的SpatialNavigator经过Context扩展、SUISpatialContainerManager后调用与项目相同的core方法 | 替换调用包装不会增加视野召回能力 |
| SpatialNavigator.restoreWindowContainer | 官方明确要求已有Stage打开；6.1.9实现检查Stage并设置容器visible | 不适用于当前Shared Space模型 |
| Android ActivityManager.moveTaskToFront | Android契约是任务调前，未承诺PICO空间位置 | 既有设备对照已失败，不能当作位置接口 |
| WindowContainerParamsUpdater / SpatialContainerUtils | 公开功能为标题栏、尺寸约束、底座、材质及尺寸更新 | 没有已公开的recenter/召回入口 |

官方依据为[openWindowContainer 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/open-window-container.html)、[SpatialNavigator 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-spatial-navigator/index.html)、[WindowContainerParamsUpdater 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-window-container-params-updater/index.html)及[Android任务调前](https://developer.android.com/reference/android/app/ActivityManager#moveTaskToFront(int,%20int))。没有查到高于当前6.1.9且公开承诺该能力的可核实SDK版本；不能仅按PICO OS6.2.0推断存在相同版本号的可用Spatial SDK。

既有[管理页真机对照](device-validation-phase6.md#spatialstudio管理页面)已记录用户从系统Dock召回视野外窗口时RecalcTransform=true、NormalContainerRecenterNeeded=true；普通任务调前虽进入位置判断，仍为RecalcTransform=false并保留原坐标。该对照属于原SDK6.0.0/原APK范围，不能写成6.1.9新真机结果。2026-10-31补做[当前系统组件只读检查](device-validation-phase6.md#系统dock召回窗口的实际路径与权限)，已确认Dock对既存容器经SpaceActivityOptions.setCallerTaskId附Dock任务ID，再走SpaceActivityManager.startActivityFromRecents；服务端将调用来源转为callerContainerId/callerPkg并执行任务调前。入口明确检查START_TASKS_FROM_RECENTS，设备保护级别signature|privileged|recents，SystemUI为系统UID而本应用为普通UID。该系统入口不属于普通Spatial SDK复用开窗的可直接替换接口；不能把新启动分支的enter_from额外参数视作召回开关。调用来源与权限边界已确定，最终引擎选择位置重算的所有条件仍未证明。

当前结论是SDK调用与官方复用/前台语义相符，产品需要的“召回视野”仍受限。需要PICO明确提供Shared Space普通应用可用、能精确指向既有非默认容器实例的窗口召回接口，或确认该固件的复用开窗行为是否缺陷并给出修复版本；目前不能给出一个已证实换上即可实现的SDK名称或版本。不得改用Stage/Full Space、重建窗口、重设尺寸或未经证实的系统私有参数冒充完成。拿到受支持入口后才在一个自有窗口上验证最小化、仍显示但在视野外两种情况，并检查原ID、内容和尺寸保留；达到证据阈值即停止。

同日实际PackageManager权限复核确认SpatialStudio的START_TASKS_FROM_RECENTS为PERMISSION_DENIED（-1），INTERNET正对照为PERMISSION_GRANTED（0）；普通安装状态不满足signature|privileged|recents授权条件。用户要求的“普通应用可以用才实施”条件不成立，未接入系统Dock受保护调用，也未添加无效权限声明；命令、来源和系统UID区别见[权限证据](device-validation-phase6.md#系统dock召回窗口的实际路径与权限)。

### 指定窗口的主动视觉提醒

2026-10-31用户要求查找SDK是否能引导用户看向指定窗口，例如窗口高亮或短暂弹动；未提供正式能力时不强行改动。核对项目BOM6.1.9、同版官方文档/更新说明及已解析AAR的公开窗口接口，范围为SpatialContainerManager、SpatialContainer、WindowContainer、WindowContainerProperties、SpatialContainerState、SpatialNavigator和WindowContainerParamsUpdater；未找到接受目标WindowContainer并主动触发高亮、闪烁、弹动或视野外方向提示的公开入口。isFocused/isSighted为状态读取，不是主动提醒命令；此结论限当前版本和已核实公开接口，不宣称系统内部绝对不存在能力。

| 相近公开能力 | 官方作用范围 | 对本需求的边界 |
| --- | --- | --- |
| SpatialHoverEffect / SpatialHoverStyle.Highlight | 悬停、注视或指向UI元素时，由系统呈现高亮及动画 | 触发于交互器已到达元素，未提供按目标窗口ID主动闪动的入口 |
| SpatialHoverEffectGroup | 一组UI元素之间协调悬停效果 | 6.1.9公开接口只有分组/行为配置，未提供强制激活方法 |
| HoverEffectComponent | 视线、手柄或手指靠近可交互3D实体时高亮 | 属于场景实体交互，不能作为Shared Space窗口提醒接口 |
| CoachmarkBox / SimpleCoachmark等 | 在UI锚点旁显示说明气泡 | 参数针对锚点视图，不接收目标窗口身份或提供视野外方向引导 |

依据为[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)、[spatialHoverEffect 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.hover/spatial-hover-effect.html)、[3D悬停高亮](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-悬停高亮.md)、[Coachmark](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_coachmark.md)及前述窗口API。中文索引仍声明OS6.1，项目知识选择文件缺失，未使用未对齐MCP推断能力。按用户要求不修改产品运行代码/UI，不增加自绘箭头、边框闪烁或窗口尺寸/材质切换来模拟系统提醒；没有构建、安装或设备开窗实验。后续只有取得版本匹配、普通UID可用的正式窗口提醒接口后才重新评估。
