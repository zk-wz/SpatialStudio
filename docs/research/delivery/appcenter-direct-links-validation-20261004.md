# 应用中心本地HTTPS供给与验收

[构建、安装与分发](README.md)

> 日期：2026-10-07；设备：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 应用可用性由管理员确认；安装、像素、主机检查和APK Release证据分别注明范围。

## 当前供给

|项目|值|
|---|---|
|本轮设备验收APK|Debug 1.0/code 1，clientVersion 1.0.5；838211572字节；SHA-256 `9ddc8378bf7731f686b692e85f8ad03c1244cb78df2407f0c8474e759eab9ce4`|
|当前服务发布|vscode-cli-20261007；clientVersion 1.0.5；schema v4；runtime arch-arm-20260815-overlay-v1|
|当前签名目录|6823字节；SHA-256 `64134472346f1a6ebded5efc22d18fdb20334b889a559dfd7db660850cb9164f`|
|冻结集合|内部冻结361个标准包；对外12个完整依赖tar.gz，十四个下载入口；总计7083538182字节|
|当前共享入口包|spatialdesktop-app-entries 2.0.5-3，any，项目OpenPGP签名|
|入口规则|16项NoDisplay覆盖；内置终端及Vim保持可见|
|公开卡片配置|十四个下载入口、内置终端、Vim，共16；未确认入口保持unverified|

目录服务与HTTPS文件服务为两个进程；目录按appId+精确版本返回签名直链，包不经过目录代理。
APK固定安装/卸载目标、启动argv和描述。当前两个独立origin均按配置使用USB reverse，HTTPS链与主机名验证保持。
目录使用RSA-3072/SHA-256签名，每次安装下载唯一完整依赖合集，整体校验后本地安全解包；内部包与DB继续OpenPGP验签；开发CA只在Debug精确下载域受信。
供给采用Arch官方签名二进制、项目源码重建/厂商封装包和共享入口签名数据包。
当前目录包含并行更新的VS Code 1.140.0-4；最新1.0.5合集经主机逐一核验，并完成单包下载、离线卸载及缓存恢复。旧驻留包服务拒绝切换来源后，正常停止受管会话再安装成功；未强杀写事务。
上传目录为`downloads/appcenter/packages/vscode-cli-20261007/`，仅有12个tar.gz；各目录的URL/版本不可混用。
当前配置及维护操作见[本地部署](../../../AppCenterServer/docs/local-testing.md)。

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
具体配置与证据见[Firefox](../../evidence/browsers/firefox.md#firefox-供给与验收)。

## 安装与呈现证据

|对象与来源|已验证|范围|
|---|---|---|
|Firefox图标与文本|实际512×512绘制，11942种像素值；简介与生成配置一致|Android资源消费，不代替头显光学画面|
|Firefox适配Debug|基础smoke21.5秒通过，rootfs/overlay READY 20260815|基础检查，完整窗口/GPU/输入矩阵未运行|
|Firefox收录APK|verified和适配argv已入包，同签名覆盖安装，数据保留|构建、配置核对及安装；普通profile页面未追加验证|
|imv单合集安装|schema v4按ID/版本请求1次；独立HTTPS只传输490729542字节，事务Completed、实际包5.0.1-3和入口2.0.5-3通过；16入口/图标审核通过|Debug客户端1.0.5与vscode-cli-20261007；其它应用及终端保留，无清数据|
|imv离线/缓存循环|目录离线卸载Completed，恢复目录后缓存重装Completed；HTTPS文件服务累计字节前后均490729542，增量0|Debug 1.0.5；其它已装入口和终端保留，无数据重置|
|imv图片|4032×2268 JPEG在1600×900实际Surface有内容|固定图片出图，不授予GPU或全部格式结论|
|QQ供给与分类|签名HTTPS整包大小/hash/TLS通过；设备16入口均有具体类别，QQ归社交；512×512图标实际绘制通过|管理员确认QQ可启动使用；保持既有有效配置|

供给/服务66项主机检查通过；当前工作区客户端package-manager 72项、app 93项、runtime-supervisor 68项及模块边界通过。
12个真实合集已逐一通过整体size/hash、全部内部成员hash、gzip CRC、应用版本和统一DB核验。
Debug最终基础smoke17.1秒通过，rootfs/overlay READY 20260815，同签名覆盖安装，无数据重置。
主机检查不替代设备功能；用户确认不补写保存、IME、媒体、性能或APK Release结果。
设备已安装APK的大小和hash通过设备实际文件核对。缓存恢复证据为`tmp/bundle-current-imv-restore-final/`，最终基础smoke报告为`tmp/smoke-device-20261007-005100/report.md`。
当前签名目录与冻结成员完整性已核验，本地TLS拒绝错CA和错主机名；故障恢复在独立任务维护。

## 客户端与入口规则

SpatialStudio管理页提供首页、应用中心、窗口管理、下载更新和设置；应用中心承担安装管理。
客户端维护简介、使用说明、版本与全部列表顺序；descriptionSources只作为配方编辑依据。
分类依次为全部、办公、图像、影音、工具、社交、开发；每个入口至少属于一个具体类别。QQ归社交，未知分类回落工具，全部汇总供给与本机入口。
详细交互以[应用管理设计](../runtime/application-management-and-terminal.md)为准。

共享入口包在同一安装事务中加入，禁止应用中心单独卸载；应用卸载保留全局规则及home。
NoDisplay覆盖Foot重复/服务入口、Avahi、lstopo、V4L2、Thunar辅助入口、Xfce关于以及
未公开的LibreOffice Base/Draw/Math/启动中心；依赖和套件文件保留。
原始包的Pinentry、imv-dir、Mousepad设置、LibreOffice XSLT过滤器采用上游隐藏声明。
TryExec、Hidden和SpatialDesktop/PICO的OnlyShowIn/NotShowIn按实际desktop执行，用户home覆盖优先。
未知本机程序继续发现，Icon支持有界PNG/JXL及hicolor/pixmaps解析；完整SVG/主题继承未实现。
官方来源、图标hash及许可见[图标声明](../../../SpatialStudio/app/src/main/assets/store-icons/NOTICES.md)。

## 当前限制

LibreOffice三入口共包，卸载影响整个套件；内置终端不提供下载安装和卸载。
运行中的应用先正常关闭，源切换需安全结束受管会话/包服务，保护中的写事务不得强杀。
真实低空间、写入中断及完整取消/恢复矩阵、头显页面与输入体验、GPU/性能和APK Release分别待验。
应用中心“显示窗口”接口及其验收由P6.1-019维护，GIMP首次欢迎裁边/可选组件警告保留。

## 复现与清理

按[本地操作](../../../AppCenterServer/docs/local-testing.md)选择新release并准备制品、目录与匹配客户端。
以下为可选Debug复现入口，运行范围按任务选择：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json :app-catalog:test :package-manager:test :app:testDebugUnitTest :app:assembleDebug checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app firefox --mode install
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app firefox --mode open
```

服务及已安装应用保留供使用；停止服务使用python3 AppCenterServer/scripts/service.py stop。
必要产品适配和用户profile保留，临时探针/profile及测试文件精确清理；私钥、包和日志仅在忽略目录。

## Release 用户验证

Android Release未安装/运行；当前testing来源与开发CA只在Debug提供。正式keystore配置后：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签重装会清APK数据/rootfs/Linux home，之后需重新准备离线环境。Release静态smoke断言
无Debug probes、非DEBUGGABLE等，不证明网页、输入、音视频、保存、长稳或头显最终画面。

