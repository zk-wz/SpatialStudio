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

目录服务与HTTPS文件服务为两个进程；目录按appId+精确版本返回签名直链，包不经过目录代理。
APK固定安装/卸载目标、启动argv和描述。USB reverse仅服务回环元数据；文件直接访问LAN HTTPS。
目录使用RSA-3072/SHA-256签名，包与DB继续OpenPGP验签；开发CA只在Debug精确下载域受信。
供给采用Arch官方签名二进制、项目源码重建/厂商封装包和共享入口签名数据包。
当前配置及维护操作见[本地部署](../../AppCenterServer/docs/local-testing.md)。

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

## 当前限制

LibreOffice三入口共包，卸载影响整个套件；内置终端不提供下载安装和卸载。
运行中的应用先正常关闭，源切换需安全结束受管会话/包服务，保护中的写事务不得强杀。
真实低空间、写入中断及完整取消/恢复矩阵、头显页面与输入体验、GPU/性能和APK Release分别待验。
应用中心“显示窗口”接口及其验收由P6.1-019维护，GIMP首次欢迎裁边/可选组件警告保留。

## 复现与清理

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.3.json :app-catalog:test :package-manager:test :app:testDebugUnitTest :app:assembleDebug checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app firefox --mode install
python3 scripts/appcenter_device_gate.py --app firefox --mode open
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
