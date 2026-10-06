# 应用中心本地HTTPS供给与验收

> 日期：2026-10-06；设备：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 应用可用性由管理员确认；安装、像素、主机检查和APK Release证据分别注明范围。

## 当前供给

|项目|值|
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

## 当前应用验收

管理员于2026-10-06确认下列版本可用；客户端版本清单validation=verified。
应用收录表示当前本地服务与匹配客户端供给完成。审核更新不改变服务通道或授予自动矩阵结果。
升级包、实质改变启动适配或相关运行环境时重新确认受影响范围。

|应用入口|确认版本|
|---|---|
|foot内置终端|1.28.0-2|
|Mousepad|0.7.0-1|
|Thunar|4.20.10-1|
|GIMP|3.2.6-2|
|LibreOffice Writer / Calc / Impress|26.8.0-2|
|mpv|1:0.41.0-6|
|imv|5.0.1-3|
|Chromium|153.0.8010.36-1|
|Firefox|157.0-1|
|QQ|5:3.2.34_53644-1|

imv鼠标指数输入倍率0.05，管理员接受当前缩放表现，反控偶发单格无可见缩放作为限制保留。
Chromium为L0渲染，GPU初始化失败且沙箱禁用。Firefox关闭内容沙箱与共享内存sealing保护，
管理员确认百度访问可用；GPU/WebGL、媒体、保存和完整自动矩阵未证明。
具体配置与证据见[Firefox](device-validation-phase6.md#firefox-供给与验收)。

## 安装与呈现证据

|对象与来源|已验证|范围|
|---|---|---|
|Firefox / note-firefox-20261006|实际计划新增Firefox/mailcap两包、升级共享入口包一包、无移除；HTTPS文件流量72102105字节，安装请求1次，已装其它应用保留|实际StoreController签名安装与状态更新|
|Firefox图标与文本|实际512×512绘制，11942种像素值；简介与生成配置一致|Android资源消费，不代替头显光学画面|
|Firefox适配Debug|基础smoke21.5秒通过，rootfs/overlay READY 20260815|基础检查，完整窗口/GPU/输入矩阵未运行|
|Firefox收录APK|verified和适配argv已入包，同签名覆盖安装，数据保留|构建、配置核对及安装；普通profile页面未追加验证|
|imv 5.0.1-3 / note-imv-direct-packages-20261006|实际LAN下载DB/签名及主包/签名350919字节，离线卸载/缓存重装；源码ELF匹配|该发布的安装及图片证据|
|imv图片|4032×2268 JPEG在1600×900实际Surface有内容|固定图片出图，不授予GPU或全部格式结论|
|QQ供给与分类|签名HTTPS整包大小/hash/TLS通过；设备16入口均有具体类别，QQ归社交；512×512图标实际绘制通过|管理员确认QQ可启动使用；保持既有有效配置|
|当前分类客户端|clientVersion 1.0.3、签名目录可用；Debug基础smoke 16.3秒通过，同签名覆盖安装保留数据|分类与基础检查，不授予完整功能矩阵结论|

供给/服务53项主机检查通过；客户端app/catalog/package-manager单测及模块边界通过。
主机检查不替代设备功能；用户确认不补写保存、IME、媒体、性能或APK Release结果。
当前签名目录与冻结成员完整性已核验，本地TLS拒绝错CA和错主机名；故障恢复在独立任务维护。

## 客户端与入口规则

SpatialStudio管理页提供首页、应用中心、窗口管理、下载更新和设置；应用中心承担安装管理。
客户端维护简介、使用说明、版本与全部列表顺序；descriptionSources只作为配方编辑依据。
分类依次为全部、办公、图像、影音、工具、社交、开发；每个入口至少属于一个具体类别。QQ归社交，未知分类回落工具，全部汇总供给与本机入口。
详细交互以[应用管理设计](application-management-and-terminal.md)为准。

共享入口包在同一安装事务中加入，禁止应用中心单独卸载；应用卸载保留全局规则及home。
NoDisplay覆盖Foot重复/服务入口、Avahi、lstopo、V4L2、Thunar辅助入口、Xfce关于以及
未公开的LibreOffice Base/Draw/Math/启动中心；依赖和套件文件保留。
原始包的Pinentry、imv-dir、Mousepad设置、LibreOffice XSLT过滤器采用上游隐藏声明。
TryExec、Hidden和SpatialDesktop/PICO的OnlyShowIn/NotShowIn按实际desktop执行，用户home覆盖优先。
未知本机程序继续发现，Icon支持有界PNG/JXL及hicolor/pixmaps解析；完整SVG/主题继承未实现。
官方来源、图标hash及许可见[图标声明](../../SpatialStudio/app/src/main/assets/store-icons/NOTICES.md)。

## 当前限制

LibreOffice三入口共包，卸载影响整个套件；内置终端不提供下载安装和卸载。
运行中的应用先正常关闭，源切换需安全结束受管会话/包服务，保护中的写事务不得强杀。
真实低空间、写入中断及完整取消/恢复矩阵、头显页面与输入体验、GPU/性能和APK Release分别待验。
应用中心“显示窗口”接口及其验收由P6.1-019维护，GIMP首次欢迎裁边/可选组件警告保留。

## 复现与清理

按[本地操作](../../AppCenterServer/docs/local-testing.md)选择新release并准备制品、目录与匹配客户端。
以下为可选Debug复现入口，运行范围按任务选择：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.3.json :app-catalog:test :package-manager:test :app:testDebugUnitTest :app:assembleDebug checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app firefox --mode install
python3 scripts/appcenter_device_gate.py --app firefox --mode open
```

服务及已安装应用保留供使用；停止服务使用python3 AppCenterServer/scripts/service.py stop。
必要产品适配和用户profile保留，临时探针/profile及测试文件精确清理；私钥、包和日志仅在忽略目录。

## Release 用户验证

Android Release未安装/运行；当前testing来源与开发CA只在Debug提供。正式keystore配置后：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签重装会清APK数据/rootfs/Linux home，之后需重新准备离线环境。Release静态smoke断言
无Debug probes、非DEBUGGABLE等，不证明网页、输入、音视频、保存、长稳或头显最终画面。
