# 应用中心签名直链与本地 HTTPS 真机验证

> 日期：2026-10-04；设备基线：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 范围：Debug testing 供给、完整入口分类、实际图标与安装管理；应用保持 candidate，未安装 Release。

## 当前供给

|项目|当前值|
|---|---|
|APK|Debug 1.0/code 1；836256957 字节；SHA-256 `580f73b41efe8d127b1cba1336f18d19d8b88ca1a30632fb4f42aa8652cf54c9`|
|发布|`note-apps-catalog-20261004`；schema v2；runtime `arch-arm-20260815-overlay-v1`|
|目录|177964 字节；SHA-256 `1805c6b48c543c0fa86d4d6c91459058c8397d66610edb6212bc2ddb7dc1bbd0`|
|ZIP|915458574 字节，约873MiB；SHA-256 `b322a3656eefb4740ca5d284caba8df45f89e0f2e00fbda493963cf2d7522abb`|
|成员|324 包及分离签名、仓库 DB/签名，共650成员；九入口对应七个主应用包|
|应用版本|Mousepad 0.7.0-1、Chromium 153.0.8010.36-1、Thunar 4.20.10-1、GIMP 3.2.6-2、mpv 1:0.41.0-6、imv 5.0.1-2、LibreOffice fresh 26.8.0-2|
|共享入口包|`spatialdesktop-app-entries 2.0.0-1`，any；APK注册表固定身份/版本，项目 OpenPGP 签名|

目录进程只提供签名元数据，独立本地 HTTPS 文件进程提供完整 ZIP；两个 USB reverse
接入真机。开发 CA 仅信任 Debug 回环域。正式 GitCode/CDN/大陆网络未证明。
实际客户端从文件进程取得915458574字节新ZIP；目录进程未承载ZIP。
323个原始上游包及其签名共646成员与已验签快照逐成员完全一致；只重新生成共享入口包、
仓库DB/签名及目录/ZIP。没有关闭包签名、改上游包或重新追随rolling版本。

## 完整入口分类

构建扫描固定 rootfs、基础 overlay 和全部323个上游包中的 applications desktop，
解析包内软链接。31条源记录对应30个不同desktopId（Vim同时在base与升级包中）；
30项全部明确分类，任何新可见但未审查的入口会阻断发布，所有公开项必须有APK图标。
审查清单随共享入口包签名，不作为运行时用户应用白名单。

实际真机30个desktopId与签名审查清单完全一致。共享包提供以下16个同ID NoDisplay覆盖：

|入口|默认隐藏原因|
|---|---|
|`foot-server.desktop`|后台终端服务，不是独立窗口入口|
|`footclient.desktop`|需要已运行的 Foot Server；平台使用内置独立终端|
|`avahi-discover.desktop`|当前平台未提供 Avahi 服务发现会话|
|`bssh.desktop`|当前平台未提供 Avahi 服务发现会话|
|`bvnc.desktop`|当前平台未提供 Avahi 服务发现会话|
|`foot.desktop`|与平台内置终端重复，终端只保留一个主入口|
|`libreoffice-base.desktop`|当前套件供给仅公开 Writer/Calc/Impress；Base 尚无平台功能审核|
|`libreoffice-draw.desktop`|当前套件供给仅公开 Writer/Calc/Impress；Draw 尚无平台功能审核|
|`libreoffice-math.desktop`|公式编辑作为文档内功能，不单列应用卡片|
|`libreoffice-startcenter.desktop`|套件启动中心与 Writer/Calc/Impress 主入口重复|
|`lstopo.desktop`|hwloc 依赖附带的硬件拓扑诊断工具|
|`qv4l2.desktop`|依赖附带的 Linux V4L2 诊断；平台不提供该设备接口|
|`qvidcap.desktop`|依赖附带的 Linux V4L2 采集；平台不提供该设备接口|
|`thunar-bulk-rename.desktop`|文件管理器子功能，由 Thunar 内部访问，不单列卡片|
|`thunar-settings.desktop`|文件管理器设置，由 Thunar 内部访问，不单列卡片|
|`xfce4-about.desktop`|Xfce 桌面关于工具，当前会话不是 Xfce|

另有四项由上游NoDisplay隐藏：Pinentry、imv-dir、Mousepad设置、LibreOffice XSLT过滤器。
公开主入口为NOTE九款、Vim、内置终端，共11张卡片；Vim保持未验证发现项。
Base/Draw属于真实应用，批量重命名也可独立运行；隐藏是当前平台主入口策略，不能解释为
在通用Linux上不可运行。终端/Avahi/V4L2/hwloc原二进制均保留，依赖包记录不变。

主包与共享入口包在同一libalpm安装事务中选择，共享包禁止商店单独卸载；应用卸载保留
全局规则和home。`/usr/share`→`/usr/local/share`→用户home按同ID覆盖；NoDisplay/Hidden
及SpatialDesktop/PICO的OnlyShowIn/NotShowIn生效。扫描TryExec检查guest/home文件及
执行位；排除身份保留以阻止低优先级入口重新出现。已安装策略按精确desktop匹配，
不能借同一包内其它入口的“已验证”状态。未知本地程序仍可通过desktop发现。

## 图标的实际消费

11张卡片全部在真机通过相同资源映射取得图标，并实际解码/在Android Canvas绘制：
10项APK PNG均512×512，像素颜色数分别大于2；imv为APK矢量，实际256×256绘制有174种
像素值。APK内十份原PNG逐字节对照sources.json的hash与512px尺寸通过。
Vim使用官网公开SVG，固定SHA-256、原SVG及Vim完整许可随APK分发。
已安装列表不存在字母或通用占位图。Fit保持比例；头显最终光学清晰度未证明。

未知程序的desktop Icon保留到快照，支持guest/home绝对PNG/JXL、用户hicolor与系统
hicolor/pixmaps的有界查找，再由既有decoder异步解码。未提供可解码图标的未知用户
程序仍保留通用图形，不因为缺图标删除程序；完整SVG/主题继承不在当前范围。
公开来源与许可见[图标声明](../../SpatialStudio/app/src/main/assets/store-icons/NOTICES.md)，
规则依据见[应用管理](application-management-and-terminal.md)。

## 主机与 Debug 真机结果

主机：app-catalog59项、package-manager67项、app76项，共202项单测通过；Debug构建、
模块边界通过；服务器20项、TODO117项结构校验通过。新增回归覆盖环境过滤、未知本地
图标/TryExec、同包策略不误借、完整供给软链接审查、未知依赖入口和缺APK图标阻断。

设备已安装当前Debug APK和2.0.0-1规则包，无签名冲突或数据清除。真实应用中心列表从
22项收敛到11项。七个主应用包通过实际StoreController逐一执行卸载→停止两服务→
离线刷新→恢复服务→缓存重装；每一步检查16项辅助入口隐藏、内置终端及无关应用保留。
LibreOffice Writer/Calc/Impress一起消失并一起恢复。

|验证|结果|
|---|---|
|Mousepad / Thunar / GIMP / mpv / imv / LibreOffice / Chromium|七包完整循环通过，完成后全部恢复，完整供给非主入口不泄漏|
|完整根目录审查|30个实际desktopId与签名清单一致，16个覆盖逐个NoDisplay=true|
|完整图标审查|最终11项均APK实际绘制，十份512px PNG + imv矢量，没有占位|
|未知本地入口|离线可发现，home TryExec执行位生效，命名hicolor PNG实际解码256px|
|用户同ID覆盖|home bssh可恢复显示，绝对home PNG实际解码256px，删除后默认隐藏恢复|
|无效入口|缺失TryExec、OnlyShowIn=XFCE的用户入口均隐藏|
|测试清理|四个测试desktop、图标与临时可执行文件删除，刷新恢复11项；两服务保留|
|基础Debug smoke|17.6秒通过，targetSdk36、arm64-only、Debug probes、rootfs READY、guest-base/AppStream|

设备循环与安装APK严格顺序执行；中断的只读刷新不计通过，恢复应用后已重跑对应完整循环。
基础smoke只检查安装/静态项，未重跑G3/G5、GPU或应用完整功能矩阵。

## 保持的行为与限制

内置终端不可下载安装/卸载；LibreOffice三入口共包，卸载影响整个套件。
APK本地LO wrapper只在真实soffice.bin存在时提供，gtk3/Wayland并有限处理首次退出81。
启动期间同desktopId跨页禁用，终态恢复；此前实际双提交BUSY/仅一个Mousepad窗口的
证据仍有效，本轮未重跑应用窗口防重。Chromium153的L0/GPU初始化失败、PRoot沙箱禁用
和GIMP首次欢迎裁边/可选组件警告仍开放。本轮不证明保存、IME、媒体、性能或头显审核。

## 复现与清理

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew :app-catalog:test :package-manager:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app mousepad --mode audit
python3 scripts/appcenter_device_gate.py --app mousepad --mode cycle
# 然后逐一执行：thunar/gimp/mpv/imv/libreoffice-writer/chromium；不要并行安装APK与事务Gate。
```

完整本地包位于`downloads/appcenter/packages/note-apps-catalog-20261004.zip`。
重新制作必须选新release ID，命令见[本地使用](../../AppCenterServer/docs/local-testing.md)。
运行中包服务禁止换源，切换release先结束旧会话再重启APK；没有绕过来源保护。
本地服务和已装候选保留供手测；停止：`python3 AppCenterServer/scripts/service.py stop`。
私钥、ZIP与日志只在项目忽略目录，不进入Git。

## Release 用户验证

未构建/安装/测试Release；testing来源和开发CA不进入Release。准备正式
`SpatialStudio/keystore/keystore.properties`后：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签需卸载重装；`--allow-data-reset`清应用数据/rootfs/Linux home，之后重新安装离线环境。
Release必须正式keystore；smoke主要断言dumpsys无Debug probe、非DEBUGGABLE等静态项，
不覆盖头显最终画面、键鼠/IME、网页、音视频或长稳，不证明Debug testing来源的在线安装。
